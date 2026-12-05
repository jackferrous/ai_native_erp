package com.ainative.erp.feishu;

import com.ainative.erp.agent.AgentOrchestrator;
import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.security.AuthContext;
import com.ainative.erp.security.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 飞书消息处理器：落库 → 发布领域事件 → 转发 AI 助理。
 *
 * <p>关键点：飞书 SDK 回调运行在 SDK 自己的线程池，不在 Web 请求线程内，
 * 因此调用 AgentOrchestrator 前必须显式设置 AuthContext（与 SSE 异步线程同理），
 * 否则会按 SYSTEM 用户查模型配置，导致 AI 助理降级到规则引擎。</p>
 */
@Component
public class FeishuMessageProcessor {

    public static final String EVENT_TYPE = "feishu.message.received";

    private static final Logger log = LoggerFactory.getLogger(FeishuMessageProcessor.class);

    private final FeishuMessageStore messageStore;
    private final FeishuProperties properties;
    private final EventBus eventBus;
    private final AgentOrchestrator agent;
    private final FeishuReplyClient replyClient;
    private final AuthService authService;

    public FeishuMessageProcessor(FeishuMessageStore messageStore, FeishuProperties properties,
                                  EventBus eventBus, AgentOrchestrator agent,
                                  FeishuReplyClient replyClient, AuthService authService) {
        this.messageStore = messageStore;
        this.properties = properties;
        this.eventBus = eventBus;
        this.agent = agent;
        this.replyClient = replyClient;
        this.authService = authService;
    }

    /** 处理一条标准化消息，返回 AI 助理回复（未转发时返回空串）。 */
    public String process(FeishuMessage message) {
        if (message == null) return "";
        boolean ackSent = false;
        boolean resultSent = false;

        // 1. 幂等落库
        boolean isNew = messageStore.saveIfAbsent(message);
        if (!isNew) {
            log.debug("飞书消息重复推送，跳过处理：messageId={}", message.getMessageId());
            return "";
        }

        // 回写本次处理状态到调用方 DTO（测试端点用它展示真实结果）
        message.setStatus("received");

        // 1.5 即时回执：先让用户知道机器人已收到，AI 处理完成后再发最终结果
        ackSent = replyClient.sendAck(message);

        // 2. 发布领域事件（事件即事实，进入 outbox 等待投递）
        Map<String, Object> payload = Maps.of(
                "message_id", message.getMessageId(),
                "chat_id", message.getChatId(),
                "chat_type", message.getChatType(),
                "sender_id", message.getSenderId(),
                "message_type", message.getMessageType(),
                "text", message.getText(),
                "bot_name", message.getBotName(),
                "app_id", message.getAppId()
        );
        eventBus.publish(EVENT_TYPE, payload);

        // 3. 确定转发给 AI 的内容：默认原样转发飞书 content，不提取、不按类型过滤
        String forwardText = resolveForwardText(message);
        if (forwardText == null || forwardText.trim().isEmpty()) {
            message.setStatus("ignored");
            message.setError("空消息");
            messageStore.updateStatus(message.getMessageId(), "ignored", "空消息");
            return "";
        }

        // 4. 转发 AI 助理（显式注入身份上下文，避免异步线程丢失）
        if (!properties.isForwardToAgent()) {
            return "";
        }
        Map<String, Object> previous = AuthContext.get();
        try {
            // 绝不硬编码管理员身份：配置了 agent-user-id 时按真实 ERP 用户解析其角色与数据范围；
            // 未配置时沿用调用方身份（真实回调为 U_SYSTEM，无业务权限）。
            Map<String, Object> identity = resolveAgentIdentity();
            if (identity != null) AuthContext.set(identity);
            // 群聊内不同发送人必须会话隔离，否则 A 的高风险待确认计划会被 B 回复“确认”执行。
            String sessionId = properties.getAgentSessionPrefix() + ":"
                    + safePart(message.getChatId()) + ":" + safePart(message.getSenderId());
            // 原样转发：forwardText 即飞书消息原文（如 {"text":"你好"}、{"image_key":"..."}）
            Map<String, Object> result = agent.handle(forwardText, sessionId);
            String reply = String.valueOf(result.get("message") == null ? "" : result.get("message"));
            message.setStatus("forwarded");
            message.setError("");
            messageStore.updateStatus(message.getMessageId(), "forwarded", "");

            // 5. AI 有返回结果时，把最终文本回复给飞书用户
            resultSent = replyClient.sendResult(message, reply);

            // 6. 投递领域事件，让订阅者（如数据飞轮）消费
            eventBus.publish("feishu.message.forwarded", Maps.of(
                    "message_id", message.getMessageId(),
                    "session_id", sessionId,
                    "forward_message", forwardText,
                    "forward_raw", properties.isForwardRaw(),
                    "message_type", message.getMessageType(),
                    "intent", result.get("intent"),
                    "request_id", result.get("request_id"),
                    "reply", reply,
                    "ack_sent", ackSent,
                    "reply_sent", resultSent
            ));
            return reply;
        } catch (RuntimeException e) {
            log.warn("飞书消息转发 AI 助理失败：messageId={}, err={}", message.getMessageId(), e.getMessage());
            message.setStatus("failed");
            message.setError(e.getMessage());
            messageStore.updateStatus(message.getMessageId(), "failed", e.getMessage());
            return "";
        } finally {
            AuthContext.set(previous);
        }
    }

    /**
     * 解析转发给 AI 助理的内容。
     * 原样模式（默认）：直接返回飞书消息 content 原文，例如 {"text":"你好"}、{"image_key":"img_v2_xxx"}，
     * 不提取、不改写、不按消息类型过滤；content 为空时回退到 text（兼容手动测试消息）。
     * 兼容模式（forward-raw=false）：按 text-only 过滤后返回提取的纯文本。
     */
    private String resolveForwardText(FeishuMessage message) {
        if (properties.isForwardRaw()) {
            String content = message.getContent();
            if (content != null && !content.trim().isEmpty()) return content;
            return message.getText();
        }
        // 兼容旧行为：只提取文本消息
        if (properties.isTextOnly() && !"text".equalsIgnoreCase(message.getMessageType())) return "";
        return message.getText();
    }

    /**
     * 解析飞书转发使用的 ERP 身份。
     *
     * <p>修复点：旧实现直接构造 role_code=admin / data_scope=all 的虚拟身份，任何飞书用户
     * 都能借机器人获得管理员权限执行 AI 工具。现在只接受配置里显式指定的真实 ERP 用户，
     * 并沿用其数据库中的角色、数据范围与状态；找不到或停用则拒绝转发，绝不降级为管理员。</p>
     */
    private Map<String, Object> resolveAgentIdentity() {
        String configured = properties.getAgentUserId();
        if (configured == null || configured.trim().isEmpty()) return null;
        Map<String, Object> user = authService.findById(configured);
        if (user == null) user = authService.findByUsername(configured.trim());
        if (user == null) {
            throw AppError.invalidState("飞书 AI 身份不存在：" + configured + "，请检查 feishu.agent-user-id");
        }
        if (!"active".equals(String.valueOf(user.getOrDefault("status", "active")))) {
            throw AppError.invalidState("飞书 AI 身份已停用：" + configured);
        }
        return AuthService.publicUser(user);
    }

    /** 会话键 segments 防 null/字面量污染。 */
    private static String safePart(String value) {
        if (value == null || value.trim().isEmpty() || "null".equals(value)) return "-";
        return value.trim();
    }
}
