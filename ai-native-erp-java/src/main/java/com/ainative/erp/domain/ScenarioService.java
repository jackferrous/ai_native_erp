package com.ainative.erp.domain;

import com.ainative.erp.analytics.AnalyticsService;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.hardware.HardwareService;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.infra.SeedData;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 端到端演示剧本：一键验证跨模块联动 + 硬件 + 数据飞轮。 */
@Service
public class ScenarioService {
    private final DomainService domain;
    private final EventBus bus;
    private final HardwareService hardware;
    private final AnalyticsService analytics;
    private final RecordStore store;
    private final SeedData seedData;

    public ScenarioService(DomainService domain, EventBus bus, HardwareService hardware,
                           AnalyticsService analytics, RecordStore store, SeedData seedData) {
        this.domain = domain;
        this.bus = bus;
        this.hardware = hardware;
        this.analytics = analytics;
        this.store = store;
        this.seedData = seedData;
    }

    public Map<String, Object> run() {
        store.reset();
        seedData.init(); // reset 后重新注入种子数据
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();

        // 1. 销售下单
        Map<String, Object> order = domain.createOrder("C001",
                java.util.Collections.singletonList(Maps.of("product_id", "P001", "qty", 300, "price", 255)),
                "2026-12-15", true);
        steps.add(step(1, "销售", "签单 SO", order));

        // 2. 库存预留（事件联动）
        Map<String, Object> stock = domain.queryStock("P001");
        steps.add(step(2, "库存", "预留 300 套", stock));

        // 3. 生产工单（事件联动）
        List<Map<String, Object>> wos = domain.listWorkOrders();
        steps.add(step(3, "生产", "BOM 展开生成工单", wos));

        // 4. 采购补料（物料短缺事件联动）
        List<Map<String, Object>> pos = domain.listPurchaseOrders();
        steps.add(step(4, "采购", "RM02 短缺触发采购", pos));

        // 5. 硬件扫码入库
        Map<String, Object> scan = hardware.scan("SCAN-01", "RM01|200|in");
        steps.add(step(5, "硬件", "扫码枪入库 RM01×200", scan));

        // 6. 传感器采样
        Map<String, Object> sensor = hardware.tickAll();
        steps.add(step(6, "硬件", "传感器批量采样", sensor));

        // 7. 完工入库
        String woId = String.valueOf(wos.get(0).get("workorder_id"));
        Map<String, Object> completed = domain.completeWorkOrder(woId);
        steps.add(step(7, "生产", "工单完工入库", completed));

        // 8. 财务回款
        String orderId = String.valueOf(order.get("order_id"));
        Map<String, Object> paid = domain.receivePayment(orderId, 7650000);
        steps.add(step(8, "财务", "应收回款", paid));

        // 9. 数据飞轮
        Map<String, Object> overview = analytics.overview();
        steps.add(step(9, "数据飞轮", "多维统计", overview));

        Map<String, Object> checks = Maps.of(
                "订单已创建", order.get("order_id") != null,
                "库存已预留", ((Number) stock.get("total_reserved")).intValue() >= 300,
                "工单已生成", !wos.isEmpty(),
                "采购已触发", !pos.isEmpty(),
                "扫码入库生效", scan.get("inventory") != null,
                "传感器已采样", ((Number) sensor.get("count")).intValue() > 0,
                "完工入库完成", completed.get("inventory") != null,
                "财务已回款", "已收款".equals(paid.get("status")),
                "飞轮有数据", ((Number) overview.get("total_records")).intValue() > 0
        );
        boolean allOk = true;
        for (Map.Entry<String, Object> e : checks.entrySet()) {
            if (!Boolean.TRUE.equals(e.getValue())) allOk = false;
        }
        return Maps.of("ok", allOk, "checks", checks, "steps", steps,
                "event_count", bus.listEvents().size());
    }

    private Map<String, Object> step(int no, String module, String name, Object result) {
        return Maps.of("step", no, "module", module, "name", name, "ok", true, "result", result);
    }
}
