package com.ainative.erp.api.v1;

import com.ainative.erp.feishu.FeishuConnector;
import com.ainative.erp.feishu.FeishuMessage;
import com.ainative.erp.feishu.FeishuMessageStore;
import com.ainative.erp.feishu.FeishuProperties;
import com.ainative.erp.feishu.FeishuReplyClient;
import com.ainative.erp.security.PermissionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 飞书连接器管理 API（v1）。
 *
 * <p>提供连接状态、配置摘要、消息查询与手动投递测试消息（不需要真实飞书即可联调）。</p>
 */
@RestController
@RequestMapping("/api/v1/feishu")
public class FeishuController {

    private static final String PERM = "integration:feishu:list";

    private final FeishuConnector connector;
    private final FeishuMessageStore messageStore;
    private final FeishuProperties properties;
    private final PermissionService permissionService;
    private final FeishuReplyClient replyClient;

    public FeishuController(FeishuConnector connector, FeishuMessageStore messageStore,
                            FeishuProperties properties, PermissionService permissionService,
                            FeishuReplyClient replyClient) {
        this.connector = connector;
        this.messageStore = messageStore;
        this.properties = properties;
        this.permissionService = permissionService;
        this.replyClient = replyClient;
    }

    /** 连接器运行状态。 */
    @GetMapping("/status")
    public Map<String, Object> status() {
        permissionService.require(PERM);
        Map<String, Object> status = new java.util.LinkedHashMap<String, Object>(connector.status());
        status.putAll(replyClient.status());
        return V1Response.ok(status);
    }

    /** 配置摘要（密钥脱敏，不含明文）。 */
    @GetMapping("/config")
    public Map<String, Object> config() {
        permissionService.require(PERM);
        return V1Response.ok(properties.summary());
    }

    /** 已接收消息列表（最近优先）。 */
    @GetMapping("/messages")
    public Map<String, Object> messages(@RequestParam(defaultValue = "50") int limit,
                                        @RequestParam(required = false) String keyword) {
        permissionService.require(PERM);
        int size = limit <= 0 ? 50 : Math.min(limit, 500);
        List<Map<String, Object>> rows = messageStore.list(size, keyword);
        return V1Response.ok(rows);
    }

    /**
     * 手动投递测试消息（走与真实飞书回调完全相同的处理链路：落库→事件→AI）。
     * 用于在没有飞书凭据时联调消息处理与 AI 转发。
     */
    @PostMapping("/messages/test")
    public Map<String, Object> testMessage(@RequestBody Map<String, Object> body) {
        permissionService.require("integration:feishu:create");
        FeishuMessage m = new FeishuMessage();
        String mid = str(body.get("message_id"));
        if (mid.isEmpty()) mid = "TEST-" + com.ainative.erp.common.Ids.next("FMSG");
        m.setMessageId(mid);
        m.setChatId(str(body.getOrDefault("chat_id", "test_chat")));
        m.setChatType(str(body.getOrDefault("chat_type", "p2p")));
        m.setMessageType(str(body.getOrDefault("message_type", "text")));
        m.setSenderId(str(body.getOrDefault("sender_id", "test_user")));
        m.setSenderOpenId(str(body.getOrDefault("sender_open_id", "ou_test")));
        String text = str(body.getOrDefault("text", ""));
        String content = str(body.getOrDefault("content", ""));
        // 原样转发模式下，用 text 参数时自动包装成飞书原生 content 格式，保证转发的是完整原文
        if (content.isEmpty() && !text.isEmpty() && "text".equalsIgnoreCase(m.getMessageType())) {
            String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
            content = "{\"text\":\"" + escaped + "\"}";
        }
        if (content.isEmpty()) content = "{\"text\":\"\"}";
        m.setContent(content);
        m.setText(text);
        m.setBotName(properties.getBotName());
        m.setReceivedAt(com.ainative.erp.common.Ids.nowIso());

        // 手动测试消息不受白名单过滤限制（由调用方显式投递）
        String reply = connector.processForTest(m);
        Map<String, Object> result = new java.util.LinkedHashMap<String, Object>();
        result.put("message_id", m.getMessageId());
        result.put("reply", reply);
        result.put("status", m.getStatus());
        result.put("error", m.getError());
        return V1Response.ok(result);
    }

    /** 运行时启动/停止长连接（需已配置密钥）。 */
    @PostMapping("/start")
    public Map<String, Object> start() {
        permissionService.require("integration:feishu:update");
        boolean ok = connector.start();
        Map<String, Object> result = new java.util.LinkedHashMap<String, Object>();
        result.put("started", ok);
        result.put("status", connector.status());
        return V1Response.ok(result);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
