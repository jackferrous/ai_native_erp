package com.ainative.erp.analytics;

import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 数据飞轮：记录开工生产/销售/物流数据，提供多维度统计。
 * 飞轮逻辑：业务动作 → 事件 → 指标沉淀 → 看板洞察 → 驱动下一轮业务决策。
 */
@Service
public class AnalyticsService {
    private final RecordStore store;

    public AnalyticsService(RecordStore store) {
        this.store = store;
    }

    /** 多维统计：按时间/类型/客户/产品/方向聚合。 */
    public Map<String, Object> overview() {
        List<Map<String, Object>> fw = store.rows("flywheel");
        long salesAmount = 0, prodQty = 0, logisticsQty = 0;

        Map<String, Long> byKind = new TreeMap<String, Long>();
        Map<String, Long> byDate = new TreeMap<String, Long>();
        Map<String, Long> byProduct = new TreeMap<String, Long>();
        Map<String, Long> byCustomer = new TreeMap<String, Long>();
        Map<String, Long> byDirection = new TreeMap<String, Long>();

        for (Map<String, Object> r : fw) {
            String kind = str(r.get("kind"));
            byKind.put(kind, inc(byKind, kind));
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) r.get("metrics");
            if (m == null) continue;
            String date = str(m.get("date"));
            if (!date.isEmpty()) byDate.put(date, inc(byDate, date));

            if ("sales".equals(kind)) {
                salesAmount += num(m.get("amount"));
                String cid = str(m.get("customer_id"));
                if (!cid.isEmpty()) byCustomer.put(cid, byCustomer.getOrDefault(cid, 0L) + num(m.get("amount")));
            } else if ("production".equals(kind)) {
                prodQty += num(m.get("qty"));
                String pid = str(m.get("product_id"));
                if (!pid.isEmpty()) byProduct.put(pid, byProduct.getOrDefault(pid, 0L) + num(m.get("qty")));
            } else if ("logistics".equals(kind)) {
                logisticsQty += num(m.get("qty"));
                String dir = str(m.get("direction"));
                if (!dir.isEmpty()) byDirection.put(dir, byDirection.getOrDefault(dir, 0L) + num(m.get("qty")));
            }
        }

        // 飞轮阶段指标
        List<Map<String, Object>> stages = new ArrayList<Map<String, Object>>();
        stages.add(stage("洞察", "销售/生产/物流数据沉淀", fw.size()));
        stages.add(stage("决策", "事件驱动跨模块联动", store.rows("events").size()));
        stages.add(stage("执行", "工单/订单/运单落地", store.rows("work_orders").size() + store.rows("sales_orders").size()));
        stages.add(stage("反馈", "传感器/扫码实时回流", store.rows("device_events").size()));

        return Maps.of("total_records", fw.size(), "sales_amount_fen", salesAmount,
                "production_qty", prodQty, "logistics_qty", logisticsQty,
                "by_kind", byKind, "by_date", byDate, "by_product", byProduct,
                "by_customer", byCustomer, "by_direction", byDirection, "stages", stages);
    }

    /** 时间趋势：按天聚合各类型数量。 */
    public List<Map<String, Object>> trend() {
        Map<String, Map<String, Object>> days = new TreeMap<String, Map<String, Object>>();
        for (Map<String, Object> r : store.rows("flywheel")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) r.get("metrics");
            if (m == null) continue;
            String date = str(m.get("date"));
            if (date.isEmpty()) continue;
            Map<String, Object> d = days.computeIfAbsent(date, k -> Maps.of("date", k, "sales", 0, "production", 0, "logistics", 0));
            String kind = str(r.get("kind"));
            if ("sales".equals(kind)) d.put("sales", num(d.get("sales")) + 1);
            else if ("production".equals(kind)) d.put("production", num(d.get("production")) + num(m.get("qty")));
            else if ("logistics".equals(kind)) d.put("logistics", num(d.get("logistics")) + num(m.get("qty")));
        }
        return new ArrayList<Map<String, Object>>(days.values());
    }

    /** 明细记录。 */
    public List<Map<String, Object>> records(String kind, int limit) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> fw = new ArrayList<Map<String, Object>>(store.rows("flywheel"));
        Collections.reverse(fw);
        for (Map<String, Object> r : fw) {
            if (kind != null && !kind.isEmpty() && !kind.equals(r.get("kind"))) continue;
            result.add(r);
            if (result.size() >= limit) break;
        }
        return result;
    }

    private Map<String, Object> stage(String name, String desc, long value) {
        return Maps.of("name", name, "desc", desc, "value", value);
    }

    private static long inc(Map<String, Long> m, String key) {
        return m.getOrDefault(key, 0L) + 1;
    }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        return 0;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
