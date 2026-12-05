package com.ainative.erp.feishu;

import com.ainative.erp.common.Ids;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 飞书消息持久化与幂等控制。
 *
 * <p>以 message_id 作为幂等键，长连接重连或重复推送时不会重复落库、不会重复转发 AI 助理。</p>
 */
@Component
public class FeishuMessageStore {

    public static final String TABLE = "feishu_messages";

    private final RecordStore store;

    public FeishuMessageStore(RecordStore store) {
        this.store = store;
        store.ensureTables(TABLE);
    }

    /** 是否已处理过该消息（幂等）。 */
    public boolean exists(String messageId) {
        if (messageId == null || messageId.isEmpty()) return false;
        return store.find(TABLE, "message_id", messageId) != null;
    }

    /** 新消息落库（含幂等保护），返回 true 表示本次为新消息。 */
    public boolean saveIfAbsent(FeishuMessage message) {
        if (message == null) return false;
        String mid = message.getMessageId();
        if (mid != null && !mid.isEmpty() && store.find(TABLE, "message_id", mid) != null) {
            return false;
        }
        if (message.getReceivedAt() == null || message.getReceivedAt().isEmpty()) {
            message.setReceivedAt(Ids.nowIso());
        }
        Map<String, Object> row = message.toRow();
        row.put("created_at", Ids.nowIso());
        row.put("updated_at", Ids.nowIso());
        store.insert(TABLE, row);
        return true;
    }

    /** 更新处理状态（转发结果回写）。 */
    public void updateStatus(String messageId, String status, String error) {
        Map<String, Object> row = store.find(TABLE, "message_id", messageId);
        if (row == null) return;
        row.put("status", status);
        row.put("error", error == null ? "" : error);
        row.put("updated_at", Ids.nowIso());
        store.flush();
    }

    /** 查询消息（按最近优先），keyword 匹配 text/chat_id/sender_id。 */
    public List<Map<String, Object>> list(int limit, String keyword) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>(store.rows(TABLE));
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        for (int i = rows.size() - 1; i >= 0 && out.size() < limit; i--) {
            Map<String, Object> row = rows.get(i);
            if (!kw.isEmpty()) {
                String hay = String.valueOf(row.get("text")) + " " + String.valueOf(row.get("chat_id"))
                        + " " + String.valueOf(row.get("sender_id"));
                if (hay.toLowerCase().indexOf(kw) < 0) continue;
            }
            out.add(row);
        }
        return out;
    }

    public int count() {
        return store.rows(TABLE).size();
    }
}
