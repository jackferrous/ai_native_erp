package com.ainative.erp.agent;

import com.ainative.erp.common.Maps;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 意图解析器：把自然语言映射为结构化意图 + 参数。
 * 当前用确定性规则（可离线跑通）；生产环境可替换为 LLM Function Calling，
 * 只要保持输出 Intent 结构不变即可无缝切换。
 */
@Component
public class IntentParser {

    public static final class Intent {
        public final String name;
        public final Map<String, Object> slots;

        Intent(String name, Map<String, Object> slots) {
            this.name = name;
            this.slots = slots;
        }
    }

    public Intent parse(String text) {
        if (text == null || text.trim().isEmpty()) return new Intent("unknown", Maps.of("raw", ""));
        String t = text.trim();

        if (containsAny(t, "确认", "确定", "是的", "同意", "执行")) {
            return new Intent("confirm", Maps.of("raw", t));
        }

        // 下单 / 签单
        if (containsAny(t, "下单", "订货", "签单", "采购订单", "来一单")) {
            Map<String, Object> s = Maps.of(
                    "customer_id", extract(t, "C\\d+", "C001"),
                    "product_id", t.contains("T3") || t.contains("尾灯") ? "P002" : "P001",
                    "qty", extractInt(t, "(\\d+)\\s*(套|件|个)", 100),
                    "price", extractInt(t, "(\\d+)\\s*元", 255),
                    "delivery_date", extractDate(t));
            return new Intent("create_order", s);
        }

        // 退货 / 退款
        if (containsAny(t, "退货", "退回", "退款")) {
            return new Intent("return_order", Maps.of(
                    "order_id", extract(t, "SO\\d+", ""),
                    "qty", extractInt(t, "(\\d+)\\s*(套|件|个)", 1)));
        }

        // 库存 / 缺货 / 预警
        if (containsAny(t, "库存", "缺货", "备货", "还有多少")) {
            return new Intent("query_stock", Maps.of(
                    "product_id", t.contains("T3") || t.contains("尾灯") ? "P002" : "P001"));
        }

        // 补货 / 采购 / 收货
        if (containsAny(t, "补货", "采购", "进货", "收货")) {
            return new Intent("purchase", Maps.of(
                    "product_id", extract(t, "RM\\d+", "RM01"),
                    "qty", extractInt(t, "(\\d+)\\s*(套|件|个)", 200)));
        }

        // 生产 / 工单 / 投产 / 完工
        if (containsAny(t, "投产", "生产", "工单", "完工", "排产")) {
            if (containsAny(t, "完工", "完成", "入库")) return new Intent("complete_workorder", Maps.of("workorder_id", extract(t, "WO\\d+", "")));
            return new Intent("create_workorder", Maps.of(
                    "product_id", t.contains("T3") ? "P002" : "P001",
                    "qty", extractInt(t, "(\\d+)\\s*(套|件|个)", 50)));
        }

        // 拜访
        if (containsAny(t, "拜访", "上门", "见面", "约客户")) {
            return new Intent("plan_visit", Maps.of("customer_id", extract(t, "C\\d+", "C001")));
        }

        // 扫码 / 出入库
        if (containsAny(t, "扫码", "扫码枪", "出库", "入库")) {
            return new Intent("hardware_scan", Maps.of(
                    "device_id", t.contains("出库") ? "SCAN-02" : "SCAN-01",
                    "code", extractScanCode(t)));
        }

        // 传感器 / 设备 / 监测
        if (containsAny(t, "传感器", "设备", "监测", "温度", "震动")) {
            return new Intent("sensor_tick", Maps.of());
        }

        // 流水线 / 组装 / 组件
        if (containsAny(t, "流水线", "产线", "组件", "组装")) {
            return new Intent("pipeline", Maps.of());
        }

        // 飞轮 / 统计 / 报表 / 数据
        if (containsAny(t, "飞轮", "统计", "报表", "分析", "多维度")) {
            return new Intent("analytics", Maps.of());
        }

        // 回款 / 收款
        if (containsAny(t, "回款", "收款", "付款", "到账")) {
            return new Intent("payment", Maps.of(
                    "order_id", extract(t, "SO\\d+", ""),
                    "amount", extractInt(t, "(\\d+)\\s*元", 25500)));
        }

        // 物流 / 运单
        if (containsAny(t, "物流", "运单", "发货", "快递")) {
            return new Intent("logistics", Maps.of());
        }

        return new Intent("unknown", Maps.of("raw", t));
    }

    /** 把意图展开为跨模块执行计划。 */
    public List<Map<String, Object>> plan(Intent intent) {
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        switch (intent.name) {
            case "create_order":
                steps.add(step("query_stock", "库存", "检查可用库存", intent.slots));
                steps.add(step("create_sales_order", "销售", "创建销售订单", intent.slots));
                steps.add(step("event_cascade", "联动", "事件级联：预留/工单/应收/绩效", intent.slots));
                break;
            case "return_order":
                steps.add(step("return_saga", "客服", "退货 Saga：库存回补/退款/订单标记", intent.slots));
                break;
            case "query_stock":
                steps.add(step("query_stock", "库存", "查询库存", intent.slots));
                break;
            case "purchase":
                steps.add(step("purchase_receive", "采购", "采购收货入库+应付", intent.slots));
                break;
            case "complete_workorder":
                steps.add(step("complete_workorder", "生产", "工单完工入库", intent.slots));
                break;
            case "hardware_scan":
                steps.add(step("hardware_scan", "硬件", "扫码触发出入库", intent.slots));
                break;
            case "sensor_tick":
                steps.add(step("sensor_tick", "硬件", "传感器采样+告警", intent.slots));
                break;
            case "analytics":
                steps.add(step("analytics_overview", "数据飞轮", "多维统计总览", intent.slots));
                break;
            default:
                steps.add(step(intent.name, "AI 助理", "执行：" + intent.name, intent.slots));
        }
        return steps;
    }

    private Map<String, Object> step(String tool, String domain, String desc, Map<String, Object> args) {
        return Maps.of("tool", tool, "domain", domain, "desc", desc, "args", args, "status", "pending");
    }

    private static boolean containsAny(String t, String... keys) {
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    private static String extract(String text, String regex, String def) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group() : def;
    }

    private static int extractInt(String text, String regex, int def) {
        Matcher m = Pattern.compile(regex).matcher(text);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { return def; }
        }
        return def;
    }

    private static String extractDate(String text) {
        Matcher m = Pattern.compile("(\\d{1,2}月\\d{1,2}[日号]?)").matcher(text);
        if (m.find()) return "2026-" + m.group(1).replace("日", "").replace("号", "").replace("月", "-");
        return "2026-12-15";
    }

    private static String extractScanCode(String text) {
        Matcher m = Pattern.compile("([A-Z]+\\d+\\|\\d+\\|(in|out))").matcher(text);
        return m.find() ? m.group(1) : "P001|1|in";
    }
}
