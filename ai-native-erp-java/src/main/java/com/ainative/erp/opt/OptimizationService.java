package com.ainative.erp.opt;

import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 50轮优化业务计算服务。
 *
 * <p>把专家清单中"必须算出来"的能力做成可验证的最小闭环：ATP、MRP 净需求、
 * 齐套检查、OEE、SPC 控制限、毛利分析。第二轮精做后，MRP 支持多层级 BOM 展开、
 * 替代料分摊、批量规则与真实倒排；SPC 支持 Nelson 八大判异规则与 Cp/Cpk。</p>
 */
@Service
public class OptimizationService {

    private final RecordStore store;
    private final EventBus eventBus;

    public OptimizationService(RecordStore store, EventBus eventBus) {
        this.store = store;
        this.eventBus = eventBus;
    }

    /** ATP：可用量 = 可用库存 − 预留 − 安全库存。 */
    public Map<String, Object> calcAtp(Map<String, Object> body) {
        String productId = str(body.get("product_id"));
        double qty = num(body.get("qty"));
        Map<String, Object> stock = store.find("stock", "product_id", productId);
        double onHand = stock == null ? 0 : num(stock.get("on_hand"));
        double reserved = stock == null ? 0 : num(stock.get("reserved"));
        double safety = stock == null ? 0 : num(stock.get("safety"));
        double available = Math.max(0, onHand - reserved - safety);
        double shortfall = Math.max(0, qty - available);
        boolean enough = shortfall <= 0;

        Map<String, Object> row = base("atp_results", "ATP计算", productId, "ATP");
        row.put("qty", (long) qty);
        row.put("amount", (long) shortfall);
        row.put("status", enough ? "可承诺" : "缺货");
        row.put("plan_date", str(body.get("demand_date")));
        row.put("extra", Maps.of("on_hand", onHand, "reserved", reserved,
                "safety", safety, "available", available, "shortfall", shortfall));
        save("atp_results", row);
        eventBus.publish("optimization.atp.calculated", Maps.of(
                "product_id", productId, "qty", qty, "available", available, "shortfall", shortfall));
        return Maps.of("product_id", productId, "requested", qty, "available", available,
                "shortfall", shortfall, "enough", enough, "result_id", row.get("atp_result_id"));
    }

    /**
     * MRP：多层级 BOM 展开 + 净需求 + 替代料分摊 + 批量规则 + 倒排。
     *
     * <p>参数：product_id / qty / demand_date / lead_days，
     * 可选 lot_rule(FOQ|POQ|MOQ) / lot_size / use_substitutes。</p>
     */
    public Map<String, Object> calcMrp(Map<String, Object> body) {
        String productId = str(body.get("product_id"));
        double qty = num(body.get("qty"));
        String demandDate = str(body.get("demand_date"));
        double leadDays = num(body.get("lead_days"));
        String lotRule = str(body.get("lot_rule"));
        double lotSize = num(body.get("lot_size"));
        boolean useSubstitutes = Boolean.TRUE.equals(body.get("use_substitutes"));

        Map<String, Object> run = base("mrp_runs", "MRP-" + productId, productId, "MRP");
        run.put("plan_date", demandDate);
        save("mrp_runs", run);
        String runId = str(run.get("mrp_run_id"));

        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        Set<String> visited = new HashSet<String>();
        visited.add(productId); // 防循环嵌套
        explodeMrp(productId, qty, 0, demandDate, leadDays, lotRule, lotSize,
                useSubstitutes, runId, results, visited);

        double totalNet = 0;
        for (Map<String, Object> r : results) totalNet += num(r.get("amount"));
        run.put("qty", (long) results.size());
        run.put("amount", (long) totalNet);
        store.upsert("mrp_runs", "mrp_run_id", run);
        eventBus.publish("optimization.mrp.calculated", Maps.of(
                "product_id", productId, "materials", results.size(), "net_total", totalNet,
                "use_substitutes", useSubstitutes, "lot_rule", lotRule));
        return Maps.of("run_id", runId, "product_id", productId,
                "materials", results.size(), "net_total", totalNet, "results", results);
    }

    /** 递归展开某父项的一层 BOM；半成品继续向下展开，成品/原料项生成计划订单。 */
    private void explodeMrp(String parentId, double parentQty, int level, String demandDate,
                            double leadDays, String lotRule, double lotSize, boolean useSubstitutes,
                            String runId, List<Map<String, Object>> results, Set<String> visited) {
        List<Map<String, Object>> bomLines = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> bom : store.rows("product_bom")) {
            if (parentId.equals(str(bom.get("product_id")))) bomLines.add(bom);
        }
        if (bomLines.isEmpty()) return; // 底层原料，不再展开

        for (Map<String, Object> bom : bomLines) {
            String materialId = str(bom.get("material_id"));
            double gross = parentQty * num(bom.get("qty_per_unit"));
            double scrapRate = num(bom.get("scrap_rate")); // 损耗率
            gross = gross * (1 + scrapRate);
            double available = availableOf(materialId);
            double net = Math.max(0, gross - available);
            double ordered = applyLotRule(net, lotRule, lotSize);

            // 替代料分摊：主料净需求按优先级/比例由替代料可用量冲抵
            List<Map<String, Object>> substituteUsage = new ArrayList<Map<String, Object>>();
            if (useSubstitutes && net > 0) {
                double covered = allocateSubstitutes(materialId, net, substituteUsage);
                net = Math.max(0, net - covered);
                ordered = applyLotRule(net, lotRule, lotSize);
            }

            String releaseDate = backSchedule(demandDate, leadDays);
            boolean semiFinished = hasBom(materialId);
            String orderType = semiFinished ? "计划工单" : (net > 0 ? "建议采购" : "库存满足");

            Map<String, Object> row = base("mrp_results", materialId, materialId, "MRP_RUN");
            row.put("qty", (long) Math.round(gross));
            row.put("amount", (long) Math.round(net));
            row.put("status", orderType);
            row.put("plan_date", demandDate);
            row.put("ref_id", runId);
            row.put("ref_type", "MRP_RUN");
            row.put("extra", Maps.of(
                    "level", level, "parent_id", parentId, "material_id", materialId,
                    "gross", gross, "available", available, "net", net,
                    "ordered_qty", ordered, "lot_rule", lotRule, "scrap_rate", scrapRate,
                    "release_date", releaseDate, "lead_days", leadDays,
                    "substitute_usage", substituteUsage,
                    "planned_order_type", semiFinished ? "WORK_ORDER" : "PURCHASE_REQUISITION"));
            save("mrp_results", row);
            results.add(row);

            // 半成品继续向下展开（用计划产出量作为子项毛需求来源）
            if (semiFinished && ordered > 0 && !visited.contains(materialId)) {
                visited.add(materialId);
                explodeMrp(materialId, ordered, level + 1, releaseDate, leadDays,
                        lotRule, lotSize, useSubstitutes, runId, results, visited);
                visited.remove(materialId);
            }
        }
    }

    /** 批量规则：FOQ 固定批量 / POQ 周期批量 / MOQ 最小批量，均向上取整到批量倍数。 */
    private double applyLotRule(double net, String rule, double lotSize) {
        if (net <= 0) return 0;
        if (lotSize <= 0) return Math.ceil(net);
        if ("FOQ".equalsIgnoreCase(rule)) return Math.max(lotSize, Math.ceil(net / lotSize) * lotSize);
        if ("POQ".equalsIgnoreCase(rule)) return Math.ceil(net / lotSize) * lotSize;
        if ("MOQ".equalsIgnoreCase(rule)) return Math.max(lotSize, net);
        return Math.ceil(net);
    }

    /** 按 bom_substitutes 的 priority / ratio 用替代料可用量冲抵主料净需求。 */
    private double allocateSubstitutes(String originalId, double need,
                                       List<Map<String, Object>> usage) {
        List<Map<String, Object>> subs = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> s : store.rows("bom_substitutes")) {
            if (originalId.equals(str(s.get("original_material_id")))
                    || originalId.equals(str(s.get("ref_id")))) subs.add(s);
        }
        Collections.sort(subs, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return Double.compare(num(b.get("priority")), num(a.get("priority")));
            }
        });
        double covered = 0;
        for (Map<String, Object> s : subs) {
            String substituteId = str(s.get("substitute_material_id"));
            if (substituteId.isEmpty()) substituteId = str(s.get("code"));
            if (substituteId.isEmpty()) continue;
            double ratio = num(s.get("ratio"));
            if (ratio <= 0) ratio = 1;
            double cap = need * ratio;
            double take = Math.min(Math.max(0, cap - covered), availableOf(substituteId));
            if (take > 0) {
                covered += take;
                usage.add(Maps.of("original_material_id", originalId, "substitute_material_id", substituteId,
                        "qty", take, "priority", num(s.get("priority")), "ratio", ratio));
            }
            if (covered >= need) break;
        }
        return covered;
    }

    /** 倒排：需求日期 − 提前期（自然日），返回 yyyy-MM-dd。 */
    private String backSchedule(String demandDate, double leadDays) {
        if (leadDays <= 0) return demandDate;
        try {
            String d = demandDate == null ? "" : demandDate.trim();
            if (d.length() > 10) d = d.substring(0, 10);
            LocalDate date = LocalDate.parse(d);
            return date.minusDays((long) leadDays).toString();
        } catch (Exception e) {
            return demandDate; // 无法解析时保留原值
        }
    }

    private boolean hasBom(String productId) {
        for (Map<String, Object> bom : store.rows("product_bom")) {
            if (productId.equals(str(bom.get("product_id")))) return true;
        }
        return false;
    }

    private double availableOf(String materialId) {
        Map<String, Object> stock = store.find("stock", "product_id", materialId);
        if (stock == null) return 0;
        double onHand = num(stock.get("on_hand"));
        double reserved = num(stock.get("reserved"));
        double safety = num(stock.get("safety"));
        return Math.max(0, onHand - reserved - safety);
    }

    /** 齐套检查：BOM 需求量 − 可用库存（含安全库存口径）。 */
    public Map<String, Object> calcKit(Map<String, Object> body) {
        String workOrderId = str(body.get("work_order_id"));
        Map<String, Object> wo = store.find("work_orders", "workorder_id", workOrderId);
        String productId = wo == null ? str(body.get("product_id")) : str(wo.get("product_id"));
        double qty = wo == null ? num(body.get("qty")) : num(wo.get("qty"));

        List<Map<String, Object>> shortages = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> bom : store.rows("product_bom")) {
            if (!productId.equals(str(bom.get("product_id")))) continue;
            String materialId = str(bom.get("material_id"));
            double need = qty * num(bom.get("qty_per_unit"));
            double available = availableOf(materialId);
            if (available < need) {
                shortages.add(Maps.of("material_id", materialId, "need", need, "available", available,
                        "short", need - available));
            }
        }
        Map<String, Object> row = base("kit_check_results", "齐套-" + workOrderId, workOrderId, "KIT");
        row.put("status", shortages.isEmpty() ? "齐套" : "缺料");
        row.put("qty", (long) shortages.size());
        row.put("extra", Maps.of("work_order_id", workOrderId, "product_id", productId, "shortages", shortages));
        save("kit_check_results", row);
        eventBus.publish("optimization.kit.checked", Maps.of(
                "work_order_id", workOrderId, "complete", shortages.isEmpty(), "shortages", shortages.size()));
        return Maps.of("work_order_id", workOrderId, "product_id", productId,
                "complete", shortages.isEmpty(), "shortages", shortages, "result_id", row.get("kit_check_result_id"));
    }

    /** OEE = 可用率 × 性能率 × 质量率（ISO 22400 口径的简化实现）。 */
    public Map<String, Object> calcOee(Map<String, Object> body) {
        double planned = num(body.get("planned_minutes"));
        double downtime = num(body.get("downtime_minutes"));
        double idealCycle = num(body.get("ideal_cycle_sec"));
        double output = num(body.get("output_qty"));
        double good = num(body.get("good_qty"));
        if (planned <= 0 || output <= 0) throw new IllegalArgumentException("plan_minutes 与 output_qty 必须大于 0");
        double run = Math.max(0, planned - downtime);
        double availability = run / planned;
        double performance = idealCycle > 0 ? Math.min(1, (output * idealCycle / 60) / run) : 1;
        double quality = good / output;
        double oee = availability * performance * quality;

        Map<String, Object> row = base("oee_records", "OEE记录", str(body.get("equipment_id")), "OEE");
        row.put("qty", (long) output);
        row.put("amount", (long) Math.round(oee * 10000));
        row.put("status", oee >= 0.85 ? "良好" : "待改善");
        row.put("plan_date", str(body.get("plan_date")));
        row.put("extra", Maps.of("availability", availability, "performance", performance,
                "quality", quality, "oee", oee, "downtime_minutes", downtime));
        save("oee_records", row);
        return Maps.of("availability", availability, "performance", performance,
                "quality", quality, "oee", oee, "result_id", row.get("oee_record_id"));
    }

    /**
     * SPC：3σ 控制限 + Nelson 八大判异规则 + Cp/Cpk 能力指数。
     * 参数可选 usl / lsl / target；判异触发 optimization.spc.violation 事件。
     */
    public Map<String, Object> calcSpc(Map<String, Object> body) {
        Object valuesObj = body.get("values");
        if (!(valuesObj instanceof List)) throw new IllegalArgumentException("values 必须是数组");
        List<?> values = (List<?>) valuesObj;
        if (values.isEmpty()) throw new IllegalArgumentException("values 不能为空");
        double sum = 0, min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        List<Double> points = new ArrayList<Double>();
        for (Object v : values) {
            double d = num(v);
            points.add(d);
            sum += d;
            min = Math.min(min, d);
            max = Math.max(max, d);
        }
        double mean = sum / values.size();
        double variance = 0;
        for (Double d : points) variance += Math.pow(d - mean, 2);
        double sigma = Math.sqrt(variance / points.size());
        double ucl = mean + 3 * sigma;
        double lcl = mean - 3 * sigma;

        // Nelson 八大判异规则
        List<Map<String, Object>> violations = SpcRuleEngine.detect(points, mean, sigma);

        // 过程能力指数 Cp / Cpk / Ca
        double usl = num(body.get("usl")), lsl = num(body.get("lsl")), target = num(body.get("target"));
        double cp = 0, cpk = 0, ca = 0;
        boolean hasSpec = has(body, "usl") && has(body, "lsl") && sigma > 0;
        if (hasSpec) {
            cp = (usl - lsl) / (6 * sigma);
            double cpu = (usl - mean) / (3 * sigma);
            double cpl = (mean - lsl) / (3 * sigma);
            cpk = Math.min(cpu, cpl);
            if (has(body, "target") && usl > lsl) ca = (mean - target) / ((usl - lsl) / 2);
        }

        String status = violations.isEmpty() ? (hasSpec && cpk < 1.33 ? "能力不足" : "受控") : "判异";
        Map<String, Object> row = base("spc_control_charts", "SPC-" + str(body.get("characteristic")),
                str(body.get("characteristic")), "SPC");
        row.put("qty", (long) Math.round(mean * 1000));
        row.put("amount", (long) Math.round(sigma * 1000));
        row.put("status", status);
        row.put("extra", Maps.of("mean", mean, "range", max - min, "sigma", sigma,
                "ucl", ucl, "lcl", lcl, "values", values,
                "cp", cp, "cpk", cpk, "ca", ca, "usl", usl, "lsl", lsl,
                "violations", violations, "violation_count", violations.size()));
        save("spc_control_charts", row);
        if (!violations.isEmpty()) {
            eventBus.publish("optimization.spc.violation", Maps.of(
                    "characteristic", str(body.get("characteristic")),
                    "violation_count", violations.size(), "violations", violations,
                    "result_id", row.get("spc_control_chart_id")));
        }
        return Maps.of("mean", mean, "range", max - min, "sigma", sigma,
                "ucl", ucl, "lcl", lcl, "cp", cp, "cpk", cpk, "ca", ca,
                "status", status, "violations", violations,
                "violation_count", violations.size(), "result_id", row.get("spc_control_chart_id"));
    }

    /** 毛利：收入 − 材料成本 − 人工 − 制造费用。 */
    public Map<String, Object> calcProfitability(Map<String, Object> body) {
        double revenue = num(body.get("revenue"));
        double material = num(body.get("material_cost"));
        double labor = num(body.get("labor_cost"));
        double overhead = num(body.get("overhead_cost"));
        double cost = material + labor + overhead;
        double gross = revenue - cost;
        double margin = revenue == 0 ? 0 : gross / revenue;

        Map<String, Object> row = base("profitability_analyses", "毛利分析", str(body.get("ref_id")), "毛利");
        row.put("amount", (long) gross);
        row.put("qty", (long) revenue);
        row.put("status", gross >= 0 ? "盈利" : "亏损");
        row.put("extra", Maps.of("revenue", revenue, "cost", cost, "gross", gross, "margin", margin));
        save("profitability_analyses", row);
        return Maps.of("revenue", revenue, "cost", cost, "gross", gross,
                "margin", margin, "result_id", row.get("profitability_analysis_id"));
    }

    private Map<String, Object> base(String module, String name, String refId, String refType) {
        Map<String, Object> meta = OptimizationCatalog.find(module);
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        String pk = meta == null ? module + "_id" : String.valueOf(meta.get("id_field"));
        String prefix = meta == null ? "OPT" : String.valueOf(meta.get("prefix"));
        row.put(pk, Ids.next(prefix));
        row.put("code", Ids.next(prefix));
        row.put("name", name);
        row.put("status", "正常");
        row.put("ref_id", refId == null ? "" : refId);
        row.put("ref_type", refType);
        row.put("round_no", meta == null ? 0 : meta.get("round"));
        return row;
    }

    private void save(String module, Map<String, Object> row) {
        Map<String, Object> meta = OptimizationCatalog.find(module);
        String pk = meta == null ? module + "_id" : String.valueOf(meta.get("id_field"));
        store.upsert(module, pk, row);
    }

    private static boolean has(Map<String, Object> body, String key) {
        return body.containsKey(key) && body.get(key) != null;
    }

    private static double num(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
