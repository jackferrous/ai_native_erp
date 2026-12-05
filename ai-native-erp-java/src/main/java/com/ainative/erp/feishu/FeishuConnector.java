package com.ainative.erp.feishu;

import com.lark.oapi.core.request.EventReq;
import com.lark.oapi.core.utils.Jsons;
import com.lark.oapi.event.CustomEventHandler;
import com.lark.oapi.event.EventDispatcher;
import com.lark.oapi.service.im.ImService;
import com.lark.oapi.service.im.v1.model.EventMessage;
import com.lark.oapi.service.im.v1.model.EventSender;
import com.lark.oapi.service.im.v1.model.P2MessageReceiveV1;
import com.lark.oapi.service.im.v1.model.P2MessageReceiveV1Data;
import com.lark.oapi.service.im.v1.model.UserId;
import com.lark.oapi.ws.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 飞书 SDK 长连接连接器（单个机器人，开箱即用）。
 *
 * <p>参考文档：https://open.feishu.cn/document/server-side-sdk/java-sdk-guide/handle-events</p>
 *
 * <p>启动流程：Spring Boot 启动完成后，若 feishu.enabled=true 且密钥已配置，
 * 构建 {@link EventDispatcher} 并调用 {@link Client#start()} 建立长连接。
 * Client.start() 为非阻塞调用，连接与自动重连由 SDK 内部线程维护；
 * 连接器通过 onReconnecting / onReconnected 回调维护运行状态。</p>
 */
@Component
public class FeishuConnector implements ApplicationRunner, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(FeishuConnector.class);

    private final FeishuProperties properties;
    private final FeishuMessageProcessor processor;
    private final FeishuMessageStore messageStore;

    /** 运行状态：stopped / starting / running / failed */
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile String status = "stopped";
    private volatile String lastError = "";
    private volatile long startedAt = 0;
    private volatile int receivedCount = 0;
    private volatile long lastMessageAt = 0;
    private volatile Client client = null;

    public FeishuConnector(FeishuProperties properties, FeishuMessageProcessor processor,
                           FeishuMessageStore messageStore) {
        this.properties = properties;
        this.processor = processor;
        this.messageStore = messageStore;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled()) {
            log.info("飞书连接器未启用（feishu.enabled=false）");
            status = "disabled";
            return;
        }
        if (!properties.hasCredentials()) {
            status = "failed";
            lastError = "未配置 feishu.app-id / feishu.app-secret";
            log.warn("飞书连接器启动失败：{}", lastError);
            return;
        }
        start();
    }

    /** 启动长连接（幂等）。 */
    public synchronized boolean start() {
        if (started.get()) return true;
        if (!properties.hasCredentials()) {
            lastError = "未配置 app-id / app-secret";
            status = "failed";
            return false;
        }
        status = "starting";
        lastError = "";
        try {
            EventDispatcher dispatcher = buildDispatcher();
            // SDK 的 Client.start() 是非阻塞的：内部 connect() 后立即返回，连接由 SDK 自己的
            // executor 线程维护，断线由 autoReconnect 自动重连。因此这里用回调维护状态，
            // 绝不能把 start() 返回当作连接断开（v4.7.1 修复：误判为 stopped 的问题）。
            client = new Client.Builder(properties.getAppId().trim(), properties.getAppSecret().trim())
                    .eventHandler(dispatcher)
                    .autoReconnect(properties.isAutoReconnect())
                    .header("User-Agent", "ai-native-erp-feishu-connector/1.0")
                    .onReconnecting(new Runnable() {
                        @Override
                        public void run() {
                            status = "reconnecting";
                            log.warn("飞书长连接断开，正在重连…");
                        }
                    })
                    .onReconnected(new Runnable() {
                        @Override
                        public void run() {
                            status = "running";
                            lastError = "";
                            log.info("飞书长连接已重连");
                        }
                    })
                    .build();
            client.start(); // 非阻塞：发起连接并返回，后续由 SDK 内部线程维护
            status = "running";
            startedAt = System.currentTimeMillis();
            started.set(true);
            log.info("飞书长连接已启动：appId={}, bot={}, autoReconnect={}",
                    maskAppId(), properties.getBotName(), properties.isAutoReconnect());
            return true;
        } catch (RuntimeException e) {
            status = "failed";
            lastError = e.getMessage() == null ? e.toString() : e.getMessage();
            log.error("飞书连接器启动异常：{}", lastError, e);
            return false;
        }
    }

    /** 构建事件分发器：接收消息 v2.0 + 自定义事件。 */
    private EventDispatcher buildDispatcher() {
        EventDispatcher.Builder builder = EventDispatcher
                .newBuilder(properties.getVerificationToken(), properties.getEncryptKey())
                .onP2MessageReceiveV1(new ImService.P2MessageReceiveV1Handler() {
                    @Override
                    public void handle(P2MessageReceiveV1 event) throws Exception {
                        receivedCount++;
                        lastMessageAt = System.currentTimeMillis();
                        FeishuMessage message = convert(event);
                        if (message == null) return;
                        if (!allowed(message)) {
                            log.debug("飞书消息未通过白名单过滤：chatId={}, senderId={}", message.getChatId(), message.getSenderId());
                            return;
                        }
                        String reply = processor.process(message);
                        // reply 目前由 Processor 记录；自动回复见 replyEnabled（后续可扩展 Client 发消息）
                        if (reply != null && !reply.isEmpty()) {
                            log.debug("飞书消息已转发 AI，回复长度={}", reply.length());
                        }
                    }
                });

        // 自定义事件（可选）
        for (final String key : properties.getCustomEvents()) {
            if (key == null || key.trim().isEmpty()) continue;
            builder = builder.onCustomizedEvent(key.trim(), new CustomEventHandler() {
                @Override
                public void handle(EventReq event) throws Exception {
                    String body = new String(event.getBody(), StandardCharsets.UTF_8);
                    log.info("[飞书自定义事件] key={}, data={}", key, abbreviate(body, 500));
                }
            });
        }
        return builder.build();
    }

    /** 把 SDK 事件对象转换为标准化 DTO。 */
    private FeishuMessage convert(P2MessageReceiveV1 event) {
        try {
            P2MessageReceiveV1Data data = event.getEvent();
            if (data == null) return null;
            EventMessage msg = data.getMessage();
            EventSender sender = data.getSender();
            if (msg == null) return null;

            FeishuMessage m = new FeishuMessage();
            m.setMessageId(str(msg.getMessageId()));
            m.setRootId(str(msg.getRootId()));
            m.setParentId(str(msg.getParentId()));
            m.setChatId(str(msg.getChatId()));
            m.setChatType(str(msg.getChatType()));
            m.setMessageType(str(msg.getMessageType()));
            m.setContent(str(msg.getContent()));
            m.setText(extractText(str(msg.getMessageType()), str(msg.getContent())));
            m.setCreateTime(str(msg.getCreateTime()));
            m.setTenantKey(str(data.getSender() == null ? "" : sender.getTenantKey()));
            if (sender != null) {
                m.setSenderType(str(sender.getSenderType()));
                UserId id = sender.getSenderId();
                if (id != null) {
                    m.setSenderId(str(id.getUserId()));
                    m.setSenderOpenId(str(id.getOpenId()));
                }
            }
            if (event.getHeader() != null) {
                m.setEventId(str(event.getHeader().getEventId()));
                m.setRequestId(str(event.getRequestId()));
                m.setAppId(str(event.getHeader().getAppId()));
            }
            m.setBotName(properties.getBotName());
            m.setReceivedAt(com.ainative.erp.common.Ids.nowIso());
            return m;
        } catch (RuntimeException e) {
            log.warn("飞书消息转换失败：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 从 message.content 提取纯文本。
     * 飞书文本消息 content 形如 {"text":"你好"}；@ 会以 &lt;at user_id=...&gt; 形式出现，一并保留为文本。
     */
    @SuppressWarnings("unchecked")
    private String extractText(String messageType, String content) {
        if (content == null || content.isEmpty()) return "";
        if (!"text".equalsIgnoreCase(messageType)) return "";
        try {
            Map<String, Object> map = Jsons.DEFAULT.fromJson(content, Map.class);
            if (map == null) return content;
            Object text = map.get("text");
            return text == null ? "" : String.valueOf(text);
        } catch (RuntimeException e) {
            return content;
        }
    }

    /** 白名单过滤：机器人自身消息跳过；chat_id / sender(open_id) 命中任一约束才处理。 */
    private boolean allowed(FeishuMessage m) {
        // 机器人发出的消息不再处理，避免“回复→再次收到→再次回复”的循环
        if ("bot".equalsIgnoreCase(m.getSenderType())) return false;
        List<String> chats = properties.getAllowedChatIds();
        if (chats != null && !chats.isEmpty()
                && !containsIgnoreCase(chats, m.getChatId())) return false;
        List<String> senders = properties.getAllowedSenderIds();
        if (senders != null && !senders.isEmpty()
                && !containsIgnoreCase(senders, m.getSenderOpenId())
                && !containsIgnoreCase(senders, m.getSenderId())) return false;
        return true;
    }

    private static boolean containsIgnoreCase(List<String> list, String value) {
        if (value == null) return false;
        for (String s : list) if (s != null && s.trim().equalsIgnoreCase(value.trim())) return true;
        return false;
    }

    /**
     * 处理手动投递的测试消息（与真实回调走同一 Processor 链路：落库→事件→AI）。
     * 不受白名单过滤，便于无飞书凭据时联调。
     */
    public String processForTest(FeishuMessage message) {
        receivedCount++;
        lastMessageAt = System.currentTimeMillis();
        return processor.process(message);
    }

    /** 停止长连接。 */
    @Override
    public synchronized void destroy() {
        try {
            if (client != null) {
                client.close();
                log.info("飞书长连接已关闭");
            }
        } catch (RuntimeException e) {
            log.warn("关闭飞书长连接异常：{}", e.getMessage());
        } finally {
            started.set(false);
            status = "stopped";
        }
    }

    /** 运行时状态摘要，供 API 使用。 */
    public Map<String, Object> status() {
        Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
        m.put("status", status);
        m.put("started", started.get());
        m.put("bot_name", properties.getBotName());
        m.put("app_id_masked", maskAppId());
        m.put("started_at", startedAt == 0 ? "" : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(startedAt)));
        m.put("received_count", receivedCount);
        m.put("last_message_at", lastMessageAt == 0 ? "" : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(lastMessageAt)));
        m.put("stored_count", messageCount());
        m.put("last_error", lastError);
        return m;
    }

    private int messageCount() {
        try {
            return messageStore.count();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private String maskAppId() {
        String id = properties.getAppId();
        if (id == null || id.isEmpty()) return "";
        if (id.length() <= 6) return id.substring(0, 1) + "****";
        return id.substring(0, 4) + "****" + id.substring(id.length() - 4);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String abbreviate(String s, int max) {
        return s == null ? "" : (s.length() > max ? s.substring(0, max) + "…" : s);
    }
}
