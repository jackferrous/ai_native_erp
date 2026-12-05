package com.ainative.erp.feishu;

import java.util.LinkedHashMap;
import java.util.Map;

/** 飞书入站消息标准化 DTO：屏蔽 SDK 事件对象，便于持久化与转发 AI 助理。 */
public class FeishuMessage {

    private String messageId = "";
    private String rootId = "";
    private String parentId = "";
    private String chatId = "";
    private String chatType = "";
    private String messageType = "";
    private String senderId = "";
    private String senderType = "";
    private String senderOpenId = "";
    private String tenantKey = "";
    private String content = "";          // 原始 content（JSON 字符串）
    private String text = "";             // 提取后的纯文本
    private String createTime = "";       // 飞书事件时间戳（毫秒字符串）
    private String eventId = "";
    private String requestId = "";
    private String appId = "";
    private String botName = "";
    private String receivedAt = "";

    /** 处理状态：received / forwarded / ignored / failed */
    private String status = "received";
    private String error = "";

    public Map<String, Object> toRow() {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("message_id", messageId);
        row.put("root_id", rootId);
        row.put("parent_id", parentId);
        row.put("chat_id", chatId);
        row.put("chat_type", chatType);
        row.put("message_type", messageType);
        row.put("sender_id", senderId);
        row.put("sender_type", senderType);
        row.put("sender_open_id", senderOpenId);
        row.put("tenant_key", tenantKey);
        row.put("content", content);
        row.put("text", text);
        row.put("create_time", createTime);
        row.put("event_id", eventId);
        row.put("request_id", requestId);
        row.put("app_id", appId);
        row.put("bot_name", botName);
        row.put("received_at", receivedAt);
        row.put("status", status);
        row.put("error", error);
        return row;
    }

    public String getMessageId() { return messageId; }
    public void setMessageId(String messageId) { this.messageId = messageId; }
    public String getRootId() { return rootId; }
    public void setRootId(String rootId) { this.rootId = rootId; }
    public String getParentId() { return parentId; }
    public void setParentId(String parentId) { this.parentId = parentId; }
    public String getChatId() { return chatId; }
    public void setChatId(String chatId) { this.chatId = chatId; }
    public String getChatType() { return chatType; }
    public void setChatType(String chatType) { this.chatType = chatType; }
    public String getMessageType() { return messageType; }
    public void setMessageType(String messageType) { this.messageType = messageType; }
    public String getSenderId() { return senderId; }
    public void setSenderId(String senderId) { this.senderId = senderId; }
    public String getSenderType() { return senderType; }
    public void setSenderType(String senderType) { this.senderType = senderType; }
    public String getSenderOpenId() { return senderOpenId; }
    public void setSenderOpenId(String senderOpenId) { this.senderOpenId = senderOpenId; }
    public String getTenantKey() { return tenantKey; }
    public void setTenantKey(String tenantKey) { this.tenantKey = tenantKey; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getCreateTime() { return createTime; }
    public void setCreateTime(String createTime) { this.createTime = createTime; }
    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getAppId() { return appId; }
    public void setAppId(String appId) { this.appId = appId; }
    public String getBotName() { return botName; }
    public void setBotName(String botName) { this.botName = botName; }
    public String getReceivedAt() { return receivedAt; }
    public void setReceivedAt(String receivedAt) { this.receivedAt = receivedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
}
