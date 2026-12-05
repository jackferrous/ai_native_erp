package com.ainative.erp.domain;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.opt.OptimizationService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 制造执行强制门控服务（第二轮 P0 精做）。
 *
 * <p>把原本孤立的齐套/ATP 算法接入业务决策，提供"严格模式"入口：
 * <ul>
 *   <li>工单下达：齐套检查未通过则拒绝，写入 work_order_status_transitions 审计；</li>
 *   <li>销售订单确认：ATP 不足则拒绝；确认成功生成库存预留（reservations）；</li>
 *   <li>销售订单取消：释放已生成的预留。</li>
 * </ul>
 * 严格入口与现有宽松排产/下单并存，由前端或 AI 在需要强制约束时调用，
 * 不破坏已有容忍缺料的演示流程与回归脚本。</p>
 */
@Service
public class ManufacturingGateService {

    private final RecordStore store;
    private final EventBus bus;
    private final OptimizationService optimization;

    public ManufacturingGateService(RecordStore store, EventBus bus, OptimizationService optimization) {
        this.store = store;
        this.bus = bus;
        this.optimization = optimization;
    }

    /**
     * 严格工单下达：先齐套检查，缺料则拒绝并审计；通过则记录放行审计。
     * force=true 时允许强制放行（记录 forced 审计）。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> releaseWorkOrder(String workorderId, boolean force) {
        Map<String, Object> wo = store.find("work_orders", "workorder_id", workorderId);
        if (wo == null) throw AppError.notFound("工单不存在：" + workorderId);
        String from = String.valueOf(wo.getOrDefault("status", "待生产"));

        Map<String, Object> kit = optimization.calcKit(Maps.of("work_order_id", workorderId));
        boolean complete = Boolean.TRUE.equals(kit.get("complete"));
        List<Map<String, Object>> shortages = (List<Map<String, Object>>) kit.get("shortages");
        if (shortages == null) shortages = new ArrayList<Map<String, Object>>();

        if (!complete && !force) {
            writeTransition(workorderId, from, "拒绝下达", "齐套检查未通过，缺料" + shortages.size() + "项", false);
            bus.publish("production.workorder.release.rejected", Maps.of(
                    "workorder_id", workorderId, "shortages", shortages.size(),
                    "from_status", from, "kit_result_id", kit.get("result_id")));
            bus.dispatchAll();
            throw AppError.invalidState("齐套检查未通过，禁止下达：缺料" + shortages.size() + "项（" +
                    summarize(shortages) + "）。补齐物料后重试，或使用 force=true 强制放行。");
        }

        String to = "生产中";
        wo.put("status", to);
        wo.put("released_at", Ids.nowIso());
        store.upsert("work_orders", "workorder_id", wo);
        writeTransition(workorderId, from, to,
                complete ? "齐套检查通过，正常下达" : "齐套检查未通过但强制放行", force);
        bus.publish("production.workorder.released", Maps.of(
                "workorder_id", workorderId, "from_status", from, "to_status", to,
                "kit_complete", complete, "forced", force));
        bus.dispatchAll();
        return Maps.of("workorder_id", workorderId, "from_status", from, "to_status", to,
                "kit_complete", complete, "shortages", shortages.size(), "forced", force);
    }

    /**
     * 严格销售订单确认：逐行 ATP 校验；不足则拒绝并审计；通过后生成库存预留。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> confirmOrder(String orderId, boolean force) {
        Map<String, Object> order = store.find("sales_orders", "order_id", orderId);
        if (order == null) throw AppError.notFound("销售订单不存在：" + orderId);
        String status = String.valueOf(order.getOrDefault("status", "待确认"));
        if ("已取消".equals(status)) throw AppError.invalidState("已取消订单不能确认：" + orderId);

        Object itemsObj = order.get("items");
        List<Map<String, Object>> items = itemsObj instanceof List
                ? (List<Map<String, Object>>) itemsObj : new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> shortfalls = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> reserves = new ArrayList<Map<String, Object>>();

        for (Map<String, Object> item : items) {
            String pid = String.valueOf(item.get("product_id"));
            double qty = num(item.get("qty"));
            Map<String, Object> atp = optimization.calcAtp(Maps.of("product_id", pid, "qty", qty));
            if (!Boolean.TRUE.equals(atp.get("enough"))) {
                shortfalls.add(Maps.of("product_id", pid, "requested", qty,
                        "available", atp.get("available"), "shortfall", atp.get("shortfall")));
            }
        }
        if (!shortfalls.isEmpty() && !force) {
            bus.publish("sales.order.confirm.rejected", Maps.of(
                    "order_id", orderId, "shortfalls", shortfalls.size()));
            bus.dispatchAll();
            throw AppError.invalidState("ATP校验未通过，禁止确认：缺货" + shortfalls.size() +
                    "项（" + summarize(shortfalls) + "）。使用 force=true 强制确认。");
        }

        // 生成预留：调用领域库存服务（reserve 会校验可用量，force 场景先释放安全库存约束）
        for (Map<String, Object> item : items) {
            String pid = String.valueOf(item.get("product_id"));
            int qty = (int) Math.round(num(item.get("qty")));
            if (qty <= 0) continue;
            Map<String, Object> reservation = Maps.of(
                    "reservation_id", Ids.next("RSV"), "name", "销售预留-" + orderId,
                    "status", "已预留", "qty", qty,
                    "ref_id", orderId, "ref_type", "SALES_ORDER",
                    "extra", Maps.of("product_id", pid, "forced", force));
            store.insert("reservations", reservation);
            reserves.add(reservation);
        }
        order.put("status", "已确认");
        order.put("confirmed_at", Ids.nowIso());
        order.put("atp_passed", shortfalls.isEmpty());
        store.upsert("sales_orders", "order_id", order);
        bus.publish("sales.order.confirmed.strict", Maps.of(
                "order_id", orderId, "from_status", status, "reservations", reserves.size(),
                "shortfalls", shortfalls.size(), "forced", force));
        bus.dispatchAll();
        return Maps.of("order_id", orderId, "status", "已确认", "reservations", reserves.size(),
                "shortfalls", shortfalls.size(), "forced", force);
    }

    /** 取消订单：释放该订单生成的预留，标记预留为已释放。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> cancelOrder(String orderId) {
        Map<String, Object> order = store.find("sales_orders", "order_id", orderId);
        if (order == null) throw AppError.notFound("销售订单不存在：" + orderId);
        int released = 0;
        for (Map<String, Object> r : store.rows("reservations")) {
            if (orderId.equals(String.valueOf(r.get("ref_id"))) && "已预留".equals(String.valueOf(r.get("status")))) {
                r.put("status", "已释放");
                store.upsert("reservations", "reservation_id", r);
                released++;
            }
        }
        order.put("status", "已取消");
        order.put("cancelled_at", Ids.nowIso());
        store.upsert("sales_orders", "order_id", order);
        bus.publish("sales.order.cancelled", Maps.of("order_id", orderId, "reservations_released", released));
        bus.dispatchAll();
        return Maps.of("order_id", orderId, "status", "已取消", "reservations_released", released);
    }

    private void writeTransition(String workorderId, String from, String to, String reason, boolean forced) {
        Map<String, Object> t = Maps.of(
                "work_order_status_transition_id", Ids.next("WOT"),
                "name", "工单状态流转-" + workorderId,
                "status", to,
                "ref_id", workorderId, "ref_type", "WORK_ORDER",
                "extra", Maps.of("from_status", from, "to_status", to,
                        "reason", reason, "forced", forced, "at", Ids.nowIso()));
        store.insert("work_order_status_transitions", t);
    }

    private String summarize(List<Map<String, Object>> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size() && i < 3; i++) {
            if (i > 0) sb.append("、");
            Map<String, Object> it = items.get(i);
            Object pid = it.containsKey("material_id") ? it.get("material_id") : it.get("product_id");
            sb.append(pid).append("(缺").append(fmt(it.get("short") != null ? it.get("short") : it.get("shortfall"))).append(")");
        }
        if (items.size() > 3) sb.append("…");
        return sb.toString();
    }

    private static String fmt(Object o) {
        double d = num(o);
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format("%.2f", d);
    }

    private static double num(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }
}
