package com.ainative.erp.api;

import com.ainative.erp.agent.AgentOrchestrator;
import com.ainative.erp.analytics.AnalyticsService;
import com.ainative.erp.common.ApiResponse;
import com.ainative.erp.common.Maps;
import com.ainative.erp.domain.DomainService;
import com.ainative.erp.domain.ScenarioService;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.hardware.HardwareService;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.infra.SeedData;
import com.ainative.erp.pipeline.PipelineService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 统一 REST API 控制器。 */
@RestController
@RequestMapping("/api")
public class ApiController {
    private final DomainService domain;
    private final EventBus bus;
    private final HardwareService hardware;
    private final PipelineService pipeline;
    private final AnalyticsService analytics;
    private final AgentOrchestrator agent;
    private final ScenarioService scenario;
    private final RecordStore store;
    private final SeedData seedData;

    public ApiController(DomainService domain, EventBus bus, HardwareService hardware,
                         PipelineService pipeline, AnalyticsService analytics,
                         AgentOrchestrator agent, ScenarioService scenario, RecordStore store, SeedData seedData) {
        this.domain = domain;
        this.bus = bus;
        this.hardware = hardware;
        this.pipeline = pipeline;
        this.analytics = analytics;
        this.agent = agent;
        this.scenario = scenario;
        this.store = store;
        this.seedData = seedData;
    }

    // ---------- 基础 ----------
    @GetMapping("/health")
    public Map<String, Object> health() {
        return ApiResponse.ok(Maps.of("status", "healthy", "service", "AI-Native-ERP-Java", "version", "1.0.0"));
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        return ApiResponse.ok(store.snapshot());
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        store.reset();
        seedData.init();
        return ApiResponse.ok();
    }

    @GetMapping("/modules")
    public Map<String, Object> modules() {
        List<Map<String, Object>> list = new java.util.ArrayList<Map<String, Object>>();
        String[][] defs = {{"copilot", "AI 助理"}, {"sales", "销售"}, {"production", "生产"}, {"inventory", "库存"},
                {"procurement", "采购"}, {"finance", "财务"}, {"hr", "人事"}, {"service", "客服"},
                {"hardware", "硬件接入"}, {"pipeline", "流水线管理"}, {"analytics", "数据飞轮"}};
        for (String[] d : defs) list.add(Maps.of("id", d[0], "name", d[1]));
        return ApiResponse.ok(list);
    }

    // ---------- 领域模块 ----------
    @GetMapping("/customers") public Map<String, Object> customers() { return ApiResponse.ok(domain.listCustomers()); }
    @GetMapping("/products") public Map<String, Object> products() { return ApiResponse.ok(domain.listProducts()); }
    @GetMapping("/orders") public Map<String, Object> orders() { return ApiResponse.ok(domain.listOrders()); }
    @GetMapping("/workorders") public Map<String, Object> workorders() { return ApiResponse.ok(domain.listWorkOrders()); }
    @GetMapping("/purchase-orders") public Map<String, Object> purchaseOrders() { return ApiResponse.ok(domain.listPurchaseOrders()); }
    @GetMapping("/ars") public Map<String, Object> ars() { return ApiResponse.ok(domain.listArs()); }
    @GetMapping("/aps") public Map<String, Object> aps() { return ApiResponse.ok(domain.listAps()); }
    @GetMapping("/employees") public Map<String, Object> employees() { return ApiResponse.ok(domain.listEmployees()); }

    @GetMapping("/stock")
    public Map<String, Object> stock(@RequestParam(required = false) String productId) {
        if (productId == null || productId.isEmpty()) return ApiResponse.ok(store.rows("stock"));
        return ApiResponse.ok(domain.queryStock(productId));
    }

    @PostMapping("/orders")
    public Map<String, Object> createOrder(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
        boolean confirmed = Boolean.TRUE.equals(body.get("confirmed"));
        return ApiResponse.ok(domain.createOrder(String.valueOf(body.get("customer_id")), items,
                String.valueOf(body.get("delivery_date")), confirmed));
    }

    @PostMapping("/inventory")
    public Map<String, Object> inventory(@RequestBody Map<String, Object> body) {
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        return ApiResponse.ok(domain.inventory(String.valueOf(body.get("action")),
                String.valueOf(body.get("product_id")),
                body.get("warehouse") == null ? null : String.valueOf(body.get("warehouse")),
                qty, body.get("order_id") == null ? null : String.valueOf(body.get("order_id"))));
    }

    @PostMapping("/production/complete")
    public Map<String, Object> complete(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(domain.completeWorkOrder(String.valueOf(body.get("workorder_id"))));
    }

    @PostMapping("/finance/payment")
    public Map<String, Object> payment(@RequestBody Map<String, Object> body) {
        long amount = ((Number) body.get("amount")).longValue();
        return ApiResponse.ok(domain.receivePayment(String.valueOf(body.get("order_id")), amount));
    }

    @PostMapping("/service/return")
    public Map<String, Object> returnOrder(@RequestBody Map<String, Object> body) {
        int qty = ((Number) body.get("qty")).intValue();
        return ApiResponse.ok(domain.returnOrder(String.valueOf(body.get("order_id")), qty));
    }

    // ---------- 事件 ----------
    @GetMapping("/events") public Map<String, Object> events() { return ApiResponse.ok(bus.listEvents()); }
    @GetMapping("/dead-letters") public Map<String, Object> deadLetters() { return ApiResponse.ok(bus.listDeadLetters()); }
    @PostMapping("/events/dispatch") public Map<String, Object> dispatch() { return ApiResponse.ok(bus.dispatchAll()); }

    // ---------- 硬件 ----------
    @GetMapping("/hardware/devices") public Map<String, Object> devices() { return ApiResponse.ok(hardware.listDevices()); }
    @GetMapping("/hardware/events") public Map<String, Object> deviceEvents() { return ApiResponse.ok(hardware.listDeviceEvents()); }
    @PostMapping("/hardware/scan")
    public Map<String, Object> scan(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(hardware.scan(String.valueOf(body.get("device_id")), String.valueOf(body.get("code"))));
    }
    @PostMapping("/hardware/sample")
    public Map<String, Object> sample(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(hardware.sample(String.valueOf(body.get("device_id"))));
    }
    @PostMapping("/hardware/tick") public Map<String, Object> tick() { return ApiResponse.ok(hardware.tickAll()); }

    // ---------- 流水线 ----------
    @GetMapping("/pipelines") public Map<String, Object> pipelines() { return ApiResponse.ok(pipeline.list()); }
    @GetMapping("/pipelines/components") public Map<String, Object> components() { return ApiResponse.ok(pipeline.componentLibrary()); }
    @GetMapping("/pipelines/{id}") public Map<String, Object> pipeline(@PathVariable String id) { return ApiResponse.ok(pipeline.get(id)); }
    @PostMapping("/pipelines") public Map<String, Object> savePipeline(@RequestBody Map<String, Object> body) { return ApiResponse.ok(pipeline.save(body)); }
    @DeleteMapping("/pipelines/{id}") public Map<String, Object> deletePipeline(@PathVariable String id) { return ApiResponse.ok(pipeline.delete(id)); }
    @PostMapping("/pipelines/{id}/status")
    public Map<String, Object> pipelineStatus(@PathVariable String id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(pipeline.changeStatus(id, String.valueOf(body.get("status"))));
    }

    // ---------- 数据飞轮 ----------
    @GetMapping("/analytics/overview") public Map<String, Object> analyticsOverview() { return ApiResponse.ok(analytics.overview()); }
    @GetMapping("/analytics/trend") public Map<String, Object> analyticsTrend() { return ApiResponse.ok(analytics.trend()); }
    @GetMapping("/analytics/records")
    public Map<String, Object> analyticsRecords(@RequestParam(required = false) String kind,
                                               @RequestParam(defaultValue = "100") int limit) {
        return ApiResponse.ok(analytics.records(kind, limit));
    }

    // ---------- AI 助理（AI Native Agent） ----------
    /** 主 Agent 入口：请求体 {"text":"..."}；意图 → 计划 → 工具调用 → 确认门控 → trace */
    @PostMapping("/agent/chat")
    public Map<String, Object> agentChat(@RequestBody Map<String, Object> body) {
        return agent.handle(String.valueOf(body.get("text")),
                body.get("session_id") == null ? "default" : String.valueOf(body.get("session_id")));
    }
    /** trace 回放：按 request_id 查看完整决策链 */
    @GetMapping("/agent/trace")
    public Map<String, Object> agentTrace(@RequestParam(required = false) String requestId) {
        if (requestId == null || requestId.isEmpty()) return ApiResponse.ok(agent.listTraces());
        return agent.trace(requestId);
    }
    /** 兼容旧端点：请求体 {"text":"..."} */
    @PostMapping("/copilot")
    public Map<String, Object> copilot(@RequestBody Map<String, Object> body) {
        return agent.handle(String.valueOf(body.get("text")),
                body.get("session_id") == null ? "default" : String.valueOf(body.get("session_id")));
    }
    @PostMapping("/copilot/confirm")
    public Map<String, Object> copilotConfirm(@RequestBody Map<String, Object> body) {
        return agent.confirmAndExecute(body.get("session_id") == null ? "default" : String.valueOf(body.get("session_id")));
    }

    // ---------- 剧本 ----------
    @PostMapping("/scenario/run") public Map<String, Object> runScenario() { return scenario.run(); }
    @GetMapping("/factory/line")
    public Map<String, Object> factoryLine() {
        return ApiResponse.ok(Maps.of("stations", pipeline.get("PL001").get("stations"),
                "workorders", domain.listWorkOrders(), "stock", store.rows("stock")));
    }

    /** 3D 工厂：记录工位完成事件到事件总线，供事件溯源 / 数据飞轮消费。 */
    @PostMapping("/factory/station_event")
    public Map<String, Object> factoryStationEvent(@RequestBody Map<String, Object> body) {
        Map<String, Object> payload = Maps.of(
                "station", String.valueOf(body.getOrDefault("station", "")),
                "action", String.valueOf(body.getOrDefault("action", "")),
                "workorder_id", String.valueOf(body.getOrDefault("workorder_id", "")),
                "message", String.valueOf(body.getOrDefault("message", "")),
                "source", "factory-3d");
        Map<String, Object> evt = bus.publish("factory.station_event", payload);
        return ApiResponse.ok(evt);
    }

    /** 3D 工厂：一键创建演示工单，供「投产」按钮在无可选工单时调用。 */
    @PostMapping("/factory/demo_order")
    public Map<String, Object> factoryDemoOrder(@RequestBody Map<String, Object> body) {
        String productId = String.valueOf(body.getOrDefault("product_id", "P001"));
        int qty = 60;
        Object q = body.get("qty");
        if (q instanceof Number) qty = ((Number) q).intValue();
        Map<String, Object> wo = domain.createWorkOrder("", productId, qty);
        return ApiResponse.ok(wo);
    }
}
