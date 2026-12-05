package com.ainative.erp.domain;

import com.ainative.erp.common.Maps;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 助理：确定性意图路由 + 两段式确认门控。 */
@Service
public class CopilotService {
    private final DomainService domain;
    private final Map<String, Map<String, Object>> pending = new java.util.concurrent.ConcurrentHashMap<String, Map<String, Object>>();

    public CopilotService(DomainService domain) {
        this.domain = domain;
    }

    public Map<String, Object> chat(String message, String sessionId) {
        if (message == null) return Maps.of("ok", false, "message", "请输入指令");
        String m = message.trim();

        if (m.contains("确认") || m.contains("确定") || m.contains("是的")) {
            Map<String, Object> p = pending.get(sessionId);
            if (p != null) {
                pending.remove(sessionId);
                Map<String, Object> result = execute(p);
                return Maps.of("ok", true, "intent", p.get("intent"), "confirmed", true, "result", result,
                        "message", "已确认并执行");
            }
        }

        if (m.contains("下单") || m.contains("订单")) {
            String cid = extract(m, "C\\d+", "C001");
            int qty = extractInt(m, "(\\d+)\\s*套", 100);
            String pid = m.contains("L5") || m.contains("P001") ? "P001" : "P002";
            long price = m.contains("元") ? extractInt(m, "(\\d+)\\s*元", 255) : 255;
            String date = m.contains("月") ? m.replaceAll(".*?(\\d+月\\d+日).*", "$1") : "2026-12-15";

            Map<String, Object> params = Maps.of("intent", "create_order", "customer_id", cid,
                    "product_id", pid, "qty", qty, "price", price, "delivery_date", date);
            pending.put(sessionId, params);
            Map<String, Object> draft = domain.createOrder(cid,
                    java.util.Collections.singletonList(Maps.of("product_id", pid, "qty", qty, "price", price)), date, false);
            return Maps.of("ok", true, "intent", "create_order", "confirmation_required", true,
                    "preview", draft, "message", "请确认是否下单（回复“确认下单”）");
        }

        if (m.contains("库存")) {
            return Maps.of("ok", true, "intent", "query_stock", "result", domain.queryStock(
                    m.contains("T3") || m.contains("P002") ? "P002" : "P001"), "message", "库存查询结果");
        }

        if (m.contains("拜访")) {
            String cid = extract(m, "C\\d+", "C001");
            Map<String, Object> c = domain.customer(cid);
            return Maps.of("ok", true, "intent", "plan_visit",
                    "result", Maps.of("customer", c, "suggest_date", "2026-11-27", "time", "14:00-16:00",
                            "agenda", java.util.Arrays.asList("技术方案讲解", "认证资料核对", "商务条款确认")),
                    "message", "拜访规划已生成");
        }

        if (m.contains("物流") || m.contains("运单")) {
            return Maps.of("ok", true, "intent", "logistics", "result", domain.listOrders(), "message", "物流概览");
        }

        if (m.contains("飞轮") || m.contains("统计")) {
            return Maps.of("ok", true, "intent", "analytics", "message", "请前往数据飞轮菜单查看多维统计");
        }

        return Maps.of("ok", true, "intent", "unknown", "message",
                "我理解你是想：" + m + "。目前支持：下单/查库存/拜访规划/物流/统计。");
    }

    private Map<String, Object> execute(Map<String, Object> p) {
        String cid = String.valueOf(p.get("customer_id"));
        String pid = String.valueOf(p.get("product_id"));
        int qty = ((Number) p.get("qty")).intValue();
        long price = ((Number) p.get("price")).longValue();
        String date = String.valueOf(p.get("delivery_date"));
        Map<String, Object> order = domain.createOrder(cid,
                java.util.Collections.singletonList(Maps.of("product_id", pid, "qty", qty, "price", price)), date, true);
        domain.bus().dispatchAll();
        return order;
    }

    private static String extract(String text, String regex, String def) {
        Matcher mm = Pattern.compile(regex).matcher(text);
        return mm.find() ? mm.group() : def;
    }

    private static int extractInt(String text, String regex, int def) {
        Matcher mm = Pattern.compile(regex).matcher(text);
        if (mm.find()) {
            try { return Integer.parseInt(mm.group(1)); } catch (Exception e) { return def; }
        }
        return def;
    }
}
