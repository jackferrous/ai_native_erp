package com.ainative.erp.feishu;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 飞书连接器配置（单个机器人，开箱即用）。
 *
 * <p>对应 application.properties 中的 feishu.* 前缀。默认 enabled=false，
 * 填写 app-id / app-secret 并置 enabled=true 后，服务启动即建立长连接监听消息。</p>
 */
@Component
@ConfigurationProperties(prefix = "feishu")
public class FeishuProperties {

    /** 是否启用长连接监听器 */
    private boolean enabled = false;

    /** 应用 App ID（cli_ 开头） */
    private String appId = "";

    /** 应用 App Secret（敏感，日志中不打印） */
    private String appSecret = "";

    /** 事件订阅校验令牌（长连接模式可留空） */
    private String verificationToken = "";

    /** 事件加密密钥（长连接模式可留空） */
    private String encryptKey = "";

    /** 机器人别名，用于日志与消息记录标识 */
    private String botName = "飞书机器人";

    /** 是否自动重连 */
    private boolean autoReconnect = true;

    /**
     * 指定监听的会话 ID 白名单（chat_id）。为空表示监听该机器人收到的全部消息。
     * 群聊 oc_xxx / 单聊 ou_xxx（取决于 open_id 形式）。
     */
    private List<String> allowedChatIds = new ArrayList<String>();

    /** 指定监听的发送人 open_id 白名单。为空表示不按发送人过滤。 */
    private List<String> allowedSenderIds = new ArrayList<String>();

    /**
     * 是否原样转发：true（默认）= 把飞书消息原始 content（如 {"text":"..."}）原封不动交给 AI，
     * 不提取纯文本、不按消息类型过滤；false = 兼容旧行为，提取 text 且受 text-only 限制。
     */
    private boolean forwardRaw = true;

    /** 仅 forward-raw=false 时生效：是否只提取文本消息（兼容旧行为）。 */
    private boolean textOnly = false;

    /** 收到消息后是否转发给 AI 助理（AgentOrchestrator）处理 */
    private boolean forwardToAgent = true;

    /** 转发 AI 助理时使用的会话 ID 前缀（会拼接 messageId 保证会话隔离） */
    private String agentSessionPrefix = "feishu";

    /**
     * 转发 AI 助理时使用的 ERP 用户 ID 或用户名。
     * 留空（默认）= 沿用当前上下文身份：真实飞书回调为 U_SYSTEM（无业务权限），联调测试接口为登录用户；
     * 填写则按数据库中真实用户解析其角色与数据范围，绝不硬编码管理员。
     * 注意 AI 模型配置按用户隔离，需确保该用户已配置真实模型；用户不存在/停用会拒绝转发。
     */
    private String agentUserId = "";

    /** 是否把即时回执与 AI 助理回复通过飞书 API 发回会话（需机器人具备发消息权限） */
    private boolean replyEnabled = true;

    /** 收到消息后立即发送的回执文案 */
    private String ackText = "收到，正在思考";

    /** 单条回复最大字符数，超出部分截断，避免触发飞书消息长度限制 */
    private int replyMaxChars = 4000;

    /** OpenAPI 基础地址；留空=飞书官方地址，仅本地联调时改为 Mock 服务 */
    private String openBaseUrl = "";

    /** 自定义事件订阅 key 列表（可选，例如 out_approval） */
    private List<String> customEvents = new ArrayList<String>();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getAppId() { return appId; }
    public void setAppId(String appId) { this.appId = appId; }
    public String getAppSecret() { return appSecret; }
    public void setAppSecret(String appSecret) { this.appSecret = appSecret; }
    public String getVerificationToken() { return verificationToken; }
    public void setVerificationToken(String verificationToken) { this.verificationToken = verificationToken; }
    public String getEncryptKey() { return encryptKey; }
    public void setEncryptKey(String encryptKey) { this.encryptKey = encryptKey; }
    public String getBotName() { return botName; }
    public void setBotName(String botName) { this.botName = botName; }
    public boolean isAutoReconnect() { return autoReconnect; }
    public void setAutoReconnect(boolean autoReconnect) { this.autoReconnect = autoReconnect; }
    public List<String> getAllowedChatIds() { return allowedChatIds; }
    public void setAllowedChatIds(List<String> allowedChatIds) { this.allowedChatIds = allowedChatIds; }
    public List<String> getAllowedSenderIds() { return allowedSenderIds; }
    public void setAllowedSenderIds(List<String> allowedSenderIds) { this.allowedSenderIds = allowedSenderIds; }
    public boolean isForwardRaw() { return forwardRaw; }
    public void setForwardRaw(boolean forwardRaw) { this.forwardRaw = forwardRaw; }
    public boolean isTextOnly() { return textOnly; }
    public void setTextOnly(boolean textOnly) { this.textOnly = textOnly; }
    public boolean isForwardToAgent() { return forwardToAgent; }
    public void setForwardToAgent(boolean forwardToAgent) { this.forwardToAgent = forwardToAgent; }
    public String getAgentSessionPrefix() { return agentSessionPrefix; }
    public void setAgentSessionPrefix(String agentSessionPrefix) { this.agentSessionPrefix = agentSessionPrefix; }
    public String getAgentUserId() { return agentUserId; }
    public void setAgentUserId(String agentUserId) { this.agentUserId = agentUserId; }
    public boolean isReplyEnabled() { return replyEnabled; }
    public void setReplyEnabled(boolean replyEnabled) { this.replyEnabled = replyEnabled; }
    public String getAckText() { return ackText; }
    public void setAckText(String ackText) { this.ackText = ackText; }
    public int getReplyMaxChars() { return replyMaxChars; }
    public void setReplyMaxChars(int replyMaxChars) { this.replyMaxChars = replyMaxChars; }
    public String getOpenBaseUrl() { return openBaseUrl; }
    public void setOpenBaseUrl(String openBaseUrl) { this.openBaseUrl = openBaseUrl; }
    public List<String> getCustomEvents() { return customEvents; }
    public void setCustomEvents(List<String> customEvents) { this.customEvents = customEvents; }

    /** 是否配置了有效的密钥（用于判断是否可启动） */
    public boolean hasCredentials() {
        return appId != null && !appId.trim().isEmpty()
                && appSecret != null && !appSecret.trim().isEmpty();
    }

    /** 配置摘要（不含密钥），供 API 展示 */
    public java.util.Map<String, Object> summary() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
        m.put("enabled", enabled);
        m.put("app_id", appId == null || appId.isEmpty() ? "" : mask(appId));
        m.put("bot_name", botName);
        m.put("auto_reconnect", autoReconnect);
        m.put("allowed_chat_ids", allowedChatIds);
        m.put("allowed_sender_ids", allowedSenderIds);
        m.put("forward_raw", forwardRaw);
        m.put("text_only", textOnly);
        m.put("forward_to_agent", forwardToAgent);
        m.put("agent_user_id", agentUserId == null ? "" : agentUserId);
        m.put("reply_enabled", replyEnabled);
        m.put("ack_text", ackText);
        m.put("reply_max_chars", replyMaxChars);
        m.put("custom_events", customEvents);
        m.put("credential_configured", hasCredentials());
        return m;
    }

    private static String mask(String s) {
        if (s.length() <= 6) return s.substring(0, 1) + "****";
        return s.substring(0, 4) + "****" + s.substring(s.length() - 4);
    }
}
