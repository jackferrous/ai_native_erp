package com.ainative.erp.feishu;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lark.oapi.Client;
import com.lark.oapi.service.im.v1.model.CreateMessageReq;
import com.lark.oapi.service.im.v1.model.CreateMessageReqBody;
import com.lark.oapi.service.im.v1.model.CreateMessageResp;
import com.lark.oapi.service.im.v1.model.ReplyMessageReq;
import com.lark.oapi.service.im.v1.model.ReplyMessageReqBody;
import com.lark.oapi.service.im.v1.model.ReplyMessageResp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 飞书回复客户端。
 *
 * <p>与长连接 {@link FeishuConnector} 分开：长连接负责收消息，本类通过飞书 OpenAPI
 * 把「收到，正在思考」即时回执和 AI 助理最终结果发回原会话。</p>
 *
 * <p>单聊（p2p）按官方示例走 create message 到 chat_id；群聊走 reply message
 * 到原消息，保持会话上下文。所有发送失败只记录日志与计数，不阻断主处理链路。</p>
 */
@Component
public class FeishuReplyClient {

    private static final Logger log = LoggerFactory.getLogger(FeishuReplyClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final FeishuProperties properties;
    private volatile Client openClient;

    private final AtomicInteger ackAttempts = new AtomicInteger();
    private final AtomicInteger ackSuccess = new AtomicInteger();
    private final AtomicInteger resultAttempts = new AtomicInteger();
    private final AtomicInteger resultSuccess = new AtomicInteger();
    private volatile String lastReplyError = "";

    public FeishuReplyClient(FeishuProperties properties) {
        this.properties = properties;
        this.openClient = buildClient();
    }

    /** 发送即时回执；只在 reply-enabled=true 时生效。 */
    public boolean sendAck(FeishuMessage message) {
        if (!properties.isReplyEnabled()) return false;
        String text = properties.getAckText();
        if (text == null || text.trim().isEmpty()) text = "收到，正在思考";
        return sendText(message, text, true);
    }

    /** 发送 AI 助理最终结果；结果为空时不发送。 */
    public boolean sendResult(FeishuMessage message, String reply) {
        if (!properties.isReplyEnabled()) return false;
        if (reply == null || reply.trim().isEmpty()) return false;
        return sendText(message, abbreviate(reply, properties.getReplyMaxChars()), false);
    }

    /** 运行时状态摘要，供 /api/v1/feishu/status 使用。 */
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("reply_enabled", properties.isReplyEnabled());
        m.put("ack_text", properties.getAckText());
        m.put("ack_attempts", ackAttempts.get());
        m.put("ack_success", ackSuccess.get());
        m.put("result_attempts", resultAttempts.get());
        m.put("result_success", resultSuccess.get());
        m.put("last_reply_error", lastReplyError);
        m.put("open_base_url_configured", properties.getOpenBaseUrl() != null
                && !properties.getOpenBaseUrl().trim().isEmpty());
        return m;
    }

    private boolean sendText(FeishuMessage message, String text, boolean ack) {
        if (message == null || text == null || text.isEmpty()) return false;
        Client client = client();
        if (client == null) {
            lastReplyError = "未配置 app-id / app-secret，无法回复飞书消息";
            log.warn("飞书回复跳过：{}", lastReplyError);
            return false;
        }

        if (ack) ackAttempts.incrementAndGet(); else resultAttempts.incrementAndGet();
        try {
            String content = buildTextContent(text);
            if ("p2p".equalsIgnoreCase(message.getChatType())) {
                CreateMessageReq req = CreateMessageReq.newBuilder()
                        .receiveIdType("chat_id")
                        .createMessageReqBody(CreateMessageReqBody.newBuilder()
                                .receiveId(message.getChatId())
                                .msgType("text")
                                .content(content)
                                .build())
                        .build();
                CreateMessageResp resp = client.im().message().create(req);
                checkResponse(resp.getCode(), resp.getRequestId(), resp.getMsg(), "create");
            } else {
                ReplyMessageReq req = ReplyMessageReq.newBuilder()
                        .messageId(message.getMessageId())
                        .replyMessageReqBody(ReplyMessageReqBody.newBuilder()
                                .content(content)
                                .msgType("text")
                                .build())
                        .build();
                ReplyMessageResp resp = client.im().message().reply(req);
                checkResponse(resp.getCode(), resp.getRequestId(), resp.getMsg(), "reply");
            }
            if (ack) ackSuccess.incrementAndGet(); else resultSuccess.incrementAndGet();
            lastReplyError = "";
            log.info("飞书{}回复成功：messageId={}, chatType={}, length={}",
                    ack ? "即时回执" : "最终结果", message.getMessageId(),
                    message.getChatType(), text.length());
            return true;
        } catch (Exception e) {
            lastReplyError = e.getMessage() == null ? e.toString() : e.getMessage();
            log.warn("飞书{}回复失败：messageId={}, err={}",
                    ack ? "即时回执" : "最终结果", message.getMessageId(), lastReplyError);
            return false;
        }
    }

    private Client client() {
        Client c = openClient;
        if (c != null) return c;
        synchronized (this) {
            if (openClient == null) openClient = buildClient();
            return openClient;
        }
    }

    private Client buildClient() {
        if (!properties.hasCredentials()) return null;
        Client.Builder builder = Client.newBuilder(
                properties.getAppId().trim(), properties.getAppSecret().trim());
        String base = properties.getOpenBaseUrl();
        if (base != null && !base.trim().isEmpty()) {
            builder.openBaseUrl(base.trim());
        }
        return builder.build();
    }

    /**
     * 构造飞书 text 消息的 content（必须是合法 JSON 字符串）。
     *
     * <p>不要用 SDK 的 {@code MessageText.newBuilder().text(...).build()}：它只做字符串拼接
     * "{@code {"text":"..."}}"，对换行、引号、反斜杠等字符不做 JSON 转义，AI 回复含这些字符时
     * 会生成非法 JSON，导致飞书返回 230001 / "content is not a string in json format"。</p>
     */
    private static String buildTextContent(String text) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("text", text == null ? "" : text);
        try {
            return MAPPER.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            // 极端情况下兜底：手工转义，保证仍是合法 JSON 字符串
            String safe = (text == null ? "" : text)
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
                    .replace("\t", "\\t");
            return "{\"text\":\"" + safe + "\"}";
        }
    }

    private static void checkResponse(int code, String requestId, String msg, String api) {
        if (code != 0) {
            throw new IllegalStateException(api + " 返回错误 code=" + code
                    + ", requestId=" + requestId + ", msg=" + msg);
        }
    }

    private static String abbreviate(String s, int max) {
        int limit = max <= 0 ? 4000 : max;
        if (s == null) return "";
        return s.length() <= limit ? s : s.substring(0, limit) + "\n…（回复已截断）";
    }
}
