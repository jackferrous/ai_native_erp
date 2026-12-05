package com.ainative.erp.api.v1;

import com.ainative.erp.agent.AgentOrchestrator;
import com.ainative.erp.analytics.AnalyticsService;
import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Maps;
import com.ainative.erp.domain.DomainService;
import com.ainative.erp.domain.InventoryLedgerService;
import com.ainative.erp.domain.ScenarioService;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.hardware.HardwareService;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.infra.SeedData;
import com.ainative.erp.pipeline.PipelineService;
import com.ainative.erp.security.AuthContext;
import com.ainative.erp.security.AuthService;
import com.ainative.erp.security.PermissionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * /api/v1 正式对外 REST API。
 *
 * <p>约定：统一 envelope（code/message/request_id/data/meta）、分页 page 从 1 起、
 * 时间 ISO-8601、金额单位分；旧 /api 端点保留兼容但不推荐新客户端使用。</p>
 */
@RestController
@RequestMapping("/api/v1")
public class ApiV1Controller {

    private final DomainService domain;
    private final EventBus bus;
    private final HardwareService hardware;
    private final PipelineService pipeline;
    private final AnalyticsService analytics;
    private final AgentOrchestrator agent;
    private final com.ainative.erp.agent.AgentToolRegistry toolRegistry;
    private final ScenarioService scenario;
    private final RecordStore store;
    private final SeedData seedData;
    private final AuthService authService;
    private final PermissionService permissionService;
    private final InventoryLedgerService inventoryLedger;
    private final com.ainative.erp.domain.MesService mesService;

    public ApiV1Controller(DomainService domain, EventBus bus, HardwareService hardware,
                           PipelineService pipeline, AnalyticsService analytics, AgentOrchestrator agent,
                           com.ainative.erp.agent.AgentToolRegistry toolRegistry,
                           ScenarioService scenario, RecordStore store, SeedData seedData,
                           AuthService authService, PermissionService permissionService,
                           InventoryLedgerService inventoryLedger,
                           com.ainative.erp.domain.MesService mesService) {
        this.domain = domain;
        this.bus = bus;
        this.hardware = hardware;
        this.pipeline = pipeline;
        this.analytics = analytics;
        this.agent = agent;
        this.toolRegistry = toolRegistry;
        this.scenario = scenario;
        this.store = store;
        this.seedData = seedData;
        this.authService = authService;
        this.permissionService = permissionService;
        this.inventoryLedger = inventoryLedger;
        this.mesService = mesService;
    }

    // ==================== 认证与权限 ====================

    @PostMapping("/auth/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body) {
        return V1Response.ok(authService.login(str(body.get("username")), str(body.get("password"))));
    }

    @GetMapping("/auth/me")
    public Map<String, Object> me(@RequestParam(required = false) String auth_token) {
        Map<String, Object> u = authService.currentUser(auth_token == null ? AuthContext.userId() : auth_token);
        return V1Response.ok(u == null ? com.ainative.erp.security.AuthService.publicUser(AuthContext.get()) : u);
    }

    @PostMapping("/auth/logout")
    public Map<String, Object> logout(@RequestBody(required = false) Map<String, Object> body) {
        authService.logout(body == null ? null : str(body.get("token")));
        return V1Response.ok(Maps.of("logout", true));
    }

    @GetMapping("/auth/permissions")
    public Map<String, Object> myPermissions() {
        return V1Response.ok(permissionService.myPermissions());
    }

    @GetMapping("/auth/catalog")
    public Map<String, Object> permissionCatalog() {
        return V1Response.ok(permissionService.catalog());
    }

    @GetMapping("/system/users")
    public Map<String, Object> users(@RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "20") int page_size,
                                     @RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) String sort_by,
                                     @RequestParam(required = false) String sort_order) {
        permissionService.require("system:user:list");
        return paged(authService.listUsers(), page, page_size, sort_by, sort_order, keyword,
                "user_id", "username", "real_name", "dept", "role_code");
    }

    @PostMapping("/system/users")
    public Map<String, Object> saveUser(@RequestBody Map<String, Object> body) {
        permissionService.require("system:user:create");
        return V1Response.ok(authService.saveUser(body));
    }

    @PostMapping("/system/users/{userId}/delete")
    public Map<String, Object> deleteUser(@PathVariable String userId) {
        permissionService.require("system:user:delete");
        return V1Response.ok(Maps.of("deleted", authService.deleteUser(userId)));
    }

    @PostMapping("/system/roles/{roleId}/permissions")
    public Map<String, Object> saveRolePermissions(@PathVariable String roleId,
                                                   @RequestBody Map<String, Object> body) {
        permissionService.require("system:role:update");
        Object p = body.get("permissions");
        List<String> codes = new ArrayList<String>();
        if (p instanceof List) for (Object o : (List<?>) p) codes.add(String.valueOf(o));
        else if (p instanceof String) codes.addAll(Arrays.asList(String.valueOf(p).split(",")));
        return V1Response.ok(permissionService.saveRolePermissions(roleId, codes));
    }

    // ==================== 系统 ====================

    @GetMapping("/health")
    public Map<String, Object> health() {
        return V1Response.ok(Maps.of("status", "healthy", "service", "ai-native-erp",
                "api_version", "v1", "server_version", "2.0.0"));
    }

    @GetMapping("/modules")
    public Map<String, Object> modules() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        String[][] defs = {{"copilot", "AI 助理"}, {"sales", "销售"}, {"production", "生产"},
                {"inventory", "库存"}, {"procurement", "采购"}, {"finance", "财务"},
                {"hr", "人事"}, {"service", "客服"}, {"hardware", "硬件接入"},
                {"pipeline", "流水线管理"}, {"analytics", "数据飞轮"}, {"events", "事件流"}};
        for (String[] d : defs) list.add(Maps.of("id", d[0], "name", d[1]));
        return V1Response.ok(list);
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        return V1Response.ok(store.snapshot());
    }

    @PostMapping("/system/reset")
    public Map<String, Object> reset() {
        permissionService.require("system:dict:update");
        store.reset();
        seedData.init();
        return V1Response.ok(Maps.of("reset", true));
    }

    // ==================== 主数据 ====================

    @GetMapping("/customers")
    public Map<String, Object> customers(@RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int page_size,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String sort_by,
                                         @RequestParam(required = false) String sort_order) {
        return paged(domain.listCustomers(), page, page_size, sort_by, sort_order, keyword,
                "customer_id", "company", "contact", "industry", "region", "level");
    }

    @PostMapping("/customers")
    public Map<String, Object> createCustomer(@RequestBody Map<String, Object> body) {
        permissionService.require("sales:customer:create");
        return V1Response.ok(domain.createCustomer(body));
    }

    @GetMapping("/customers/{customerId}")
    public Map<String, Object> customer(@PathVariable String customerId) {
        Map<String, Object> c = domain.customer(customerId);
        checkDataScope(c);
        return V1Response.ok(c);
    }

    @PostMapping("/customers/{customerId}/transfer")
    public Map<String, Object> transferCustomer(@PathVariable String customerId,
                                                @RequestBody Map<String, Object> body) {
        permissionService.require("sales:customer:update");
        Map<String, Object> customer = domain.customer(customerId);
        checkDataScope(customer);
        String toUserId = require(body, "to_user_id");
        if (!permissionService.visibleUserIds().contains(toUserId)) {
            throw AppError.forbidden("目标用户不在当前可见范围内");
        }
        return V1Response.ok(domain.transferCustomer(customerId, toUserId));
    }

    @GetMapping("/products")
    public Map<String, Object> products(@RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int page_size,
                                        @RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) String category,
                                        @RequestParam(name = "category_not", required = false) String categoryNot,
                                        @RequestParam(name = "category_in", required = false) String categoryIn,
                                        @RequestParam(name = "category_not_in", required = false) String categoryNotIn,
                                        @RequestParam(required = false) String sort_by,
                                        @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = enrichProducts(domain.listProducts());
        if (category != null && !category.isEmpty()) rows = filterEquals(rows, "category", category);
        // 分类多值过滤（逗号分隔）：原料品=生产性质分类集合，销售产品=排除生产性质分类
        if (categoryIn != null && !categoryIn.isEmpty()) {
            Set<String> allowed = new HashSet<String>(Arrays.asList(categoryIn.split(",")));
            List<Map<String, Object>> kept = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> r : rows) if (allowed.contains(str(r.get("category")))) kept.add(r);
            rows = kept;
        }
        if (categoryNotIn != null && !categoryNotIn.isEmpty()) {
            Set<String> denied = new HashSet<String>(Arrays.asList(categoryNotIn.split(",")));
            List<Map<String, Object>> kept = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> r : rows) if (!denied.contains(str(r.get("category")))) kept.add(r);
            rows = kept;
        }
        if (categoryNot != null && !categoryNot.isEmpty()) {
            List<Map<String, Object>> kept = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> r : rows) {
                if (!categoryNot.equals(str(r.get("category")))) kept.add(r);
            }
            rows = kept;
        }
        return paged(rows, page, page_size, sort_by, sort_order, keyword,
                "product_id", "name", "category", "status", "pipeline_names", "bom_names");
    }

    @PatchMapping("/products/{productId}")
    public Map<String, Object> updateProduct(@PathVariable String productId,
                                             @RequestBody Map<String, Object> body) {
        permissionService.require("sales:product:update");
        return V1Response.ok(domain.updateProduct(productId, body));
    }

    /** 删除产品（级联清理产线关联与 BOM；被引用时默认拒绝，force=true 强制）。 */
    @DeleteMapping("/products/{productId}")
    public Map<String, Object> deleteProduct(@PathVariable String productId,
                                             @RequestParam(defaultValue = "false") boolean force) {
        permissionService.require("sales:product:delete");
        return V1Response.ok(domain.deleteProduct(productId, force));
    }

    // ==================== 销售 ====================

    /** confirmed=false 仅预览；confirmed=true 才真正落库并触发事件级联。 */
    @PostMapping("/sales/orders")
    public ResponseEntity<Map<String, Object>> createOrder(@RequestBody Map<String, Object> body) {
        permissionService.require("sales:order:create");
        String customerId = require(body, "customer_id");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
        if (items == null || items.isEmpty()) throw AppError.badRequest("items 不能为空");
        boolean confirmed = Boolean.TRUE.equals(body.get("confirmed"));
        Map<String, Object> order = domain.createOrder(customerId, items,
                str(body.get("delivery_date")), confirmed);
        return ResponseEntity.status(confirmed ? HttpStatus.CREATED : HttpStatus.OK)
                .body(V1Response.ok(order));
    }

    /** 交期预估：按产线排产/待排产/日产量计算兜底交付日期（前端创建订单时调用）。 */
    @PostMapping("/sales/orders/estimate-delivery")
    public Map<String, Object> estimateDelivery(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
        return V1Response.ok(domain.estimateDelivery(items));
    }

    @GetMapping("/sales/orders")
    public Map<String, Object> orders(@RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "20") int page_size,
                                      @RequestParam(required = false) String customer_id,
                                      @RequestParam(required = false) String status,
                                      @RequestParam(required = false) String keyword,
                                      @RequestParam(required = false) String sort_by,
                                      @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = enrichOrders(domain.listOrders());
        if (customer_id != null && !customer_id.isEmpty()) rows = filterEquals(rows, "customer_id", customer_id);
        if (status != null && !status.isEmpty()) rows = filterEquals(rows, "status", status);
        return paged(rows, page, page_size, sort_by, sort_order, keyword,
                "order_id", "customer_id", "company", "product_names", "created_by_name",
                "status", "delivery_date");
    }

    @GetMapping("/sales/orders/{orderId}")
    public Map<String, Object> order(@PathVariable String orderId) {
        Map<String, Object> o = domain.getOrder(orderId);
        checkDataScope(o);
        List<Map<String, Object>> wrapped = enrichOrders(java.util.Collections.<Map<String, Object>>singletonList(o));
        return V1Response.ok(wrapped.get(0));
    }

    /** 销售单状态机元信息（供前端展示状态流转与锁定规则）。 */
    @GetMapping("/sales/orders/status-machine")
    public Map<String, Object> salesOrderStatusMachine() {
        return V1Response.ok(domain.salesOrderStatusMachine());
    }

    /** 修改销售单：进入「已排产」及之后状态将被拒绝（幂等锁定）。 */
    @PutMapping("/sales/orders/{orderId}")
    public Map<String, Object> updateOrder(@PathVariable String orderId, @RequestBody Map<String, Object> body) {
        permissionService.require("sales:order:update");
        checkDataScope(domain.getOrder(orderId));
        return V1Response.ok(domain.updateOrder(orderId, body));
    }

    @PostMapping("/sales/orders/{orderId}/payment")
    public Map<String, Object> payment(@PathVariable String orderId, @RequestBody Map<String, Object> body) {
        permissionService.require("sales:order:update");
        long amount = body.get("amount") == null ? 0 : ((Number) body.get("amount")).longValue();
        if (amount <= 0) throw AppError.badRequest("amount 必须大于 0");
        return V1Response.ok(domain.receivePayment(orderId, amount));
    }

    @PostMapping("/sales/orders/{orderId}/return")
    public Map<String, Object> returnOrder(@PathVariable String orderId, @RequestBody Map<String, Object> body) {
        permissionService.require("sales:order:update");
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        if (qty <= 0) throw AppError.badRequest("qty 必须大于 0");
        return V1Response.ok(domain.returnOrder(orderId, qty));
    }

    // ==================== 库存 ====================

    @GetMapping("/inventory/stock")
    public Map<String, Object> stock(@RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "20") int page_size,
                                     @RequestParam(required = false) String product_id,
                                     @RequestParam(required = false) String category,
                                     @RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) String sort_by,
                                     @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = enrichStock(store.rows("stock"));
        if (product_id != null && !product_id.isEmpty()) rows = filterEquals(rows, "product_id", product_id);
        if (category != null && !category.isEmpty()) rows = filterEquals(rows, "category", category);
        return paged(rows, page, page_size, sort_by, sort_order, keyword,
                "product_id", "material_id", "product_name", "category_name", "warehouse");
    }

    /** 采购/生产选料：只返回生产资料类库存，供下拉组件使用。 */
    @GetMapping("/inventory/materials")
    public Map<String, Object> materials(@RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "100") int page_size,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String sort_by,
                                         @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = filterEquals(store.rows("stock"), "category", "material");
        return paged(rows, page, page_size, sort_by, sort_order, keyword, "product_id", "warehouse");
    }

    @GetMapping("/inventory/alerts")
    public Map<String, Object> inventoryAlerts() {
        return V1Response.ok(domain.inventory("alert", "", "", 0, ""));
    }

    @PostMapping("/inventory/movements")
    public Map<String, Object> inventoryMovement(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:stock:update");
        String action = require(body, "action");
        String productId = require(body, "product_id");
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        if (qty <= 0) throw AppError.badRequest("qty 必须大于 0");
        if ("deduct_force".equals(action)) {
            throw AppError.badRequest("生产倒冲需通过工单排产链路，不支持手工库存变动");
        }
        return V1Response.ok(domain.inventory(action, productId,
                body.get("warehouse") == null ? null : str(body.get("warehouse")),
                qty, body.get("order_id") == null ? null : str(body.get("order_id")),
                body.get("biz_type") == null ? null : str(body.get("biz_type")),
                body.get("biz_id") == null ? null : str(body.get("biz_id"))));
    }

    @GetMapping("/inventory/movements")
    public Map<String, Object> inventoryMovements(@RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int page_size,
                                                  @RequestParam(required = false) String product_id,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) String sort_by,
                                                  @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = store.rows("stock_movements");
        if (product_id != null && !product_id.isEmpty()) rows = filterEquals(rows, "product_id", product_id);
        return paged(rows, page, page_size, sort_by, sort_order, keyword,
                "movement_id", "product_id", "action", "order_id");
    }

    // ======== 标准化库存台账（WMS）========

    /** 库存明细账：产品×仓库×库位×批次 粒度，含可用/冻结/在途口径。 */
    @GetMapping("/inventory/items")
    public Map<String, Object> inventoryItems(@RequestParam(required = false) String product_id,
                                              @RequestParam(required = false) String warehouse,
                                              @RequestParam(required = false) String location_code,
                                              @RequestParam(required = false) String batch_no) {
        return V1Response.ok(inventoryLedger.queryItems(product_id, warehouse, location_code, batch_no));
    }

    /** 统一库存事务入口（幂等 + 乐观锁 + FEFO + 不可变流水）。 */
    @PostMapping("/inventory/transactions")
    public Map<String, Object> postInventoryTransaction(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:stock:update");
        return V1Response.ok(inventoryLedger.post(body));
    }

    /** 冲销事务（负数冲正留痕）。 */
    @PostMapping("/inventory/transactions/{transactionId}/reverse")
    public Map<String, Object> reverseInventoryTransaction(@PathVariable String transactionId,
                                                           @RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("inventory:stock:update");
        String reason = body == null ? "" : str(body.get("reason"));
        return V1Response.ok(inventoryLedger.reverse(transactionId, reason));
    }

    /** 事务流水账本查询。 */
    @GetMapping("/inventory/transactions")
    public Map<String, Object> inventoryTransactions(@RequestParam(required = false) String product_id,
                                                     @RequestParam(required = false) String biz_type,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int page_size) {
        List<Map<String, Object>> rows = inventoryLedger.listTransactions(product_id, biz_type);
        return paged(rows, page, page_size, "occurred_at", "desc", null,
                "transaction_id", "biz_type", "biz_id", "action", "product_id");
    }

    @GetMapping("/inventory/reservations")
    public Map<String, Object> inventoryReservations(@RequestParam(required = false) String status,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int page_size) {
        return paged(inventoryLedger.listReservations(status), page, page_size,
                "created_at", "desc", null, "reservation_id", "product_id", "biz_id", "status");
    }

    /** 释放过期预留（运维/定时任务调用）。 */
    @PostMapping("/inventory/reservations/release-expired")
    public Map<String, Object> releaseExpiredReservations() {
        permissionService.require("inventory:stock:update");
        return V1Response.ok(Maps.of("released", inventoryLedger.releaseExpiredReservations()));
    }

    @GetMapping("/inventory/warehouses")
    public Map<String, Object> warehouses() {
        return V1Response.ok(inventoryLedger.listWarehouses());
    }

    @PostMapping("/inventory/warehouses")
    public Map<String, Object> createWarehouse(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:stock:create");
        return V1Response.ok(inventoryLedger.createWarehouse(body));
    }

    @GetMapping("/inventory/locations")
    public Map<String, Object> locations(@RequestParam(required = false) String warehouse) {
        return V1Response.ok(inventoryLedger.listLocations(warehouse));
    }

    @PostMapping("/inventory/locations")
    public Map<String, Object> createLocation(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:stock:create");
        return V1Response.ok(inventoryLedger.createLocation(body));
    }

    @GetMapping("/inventory/batches")
    public Map<String, Object> batches(@RequestParam(required = false) String product_id) {
        return V1Response.ok(inventoryLedger.listBatches(product_id));
    }

    @PostMapping("/inventory/batches")
    public Map<String, Object> registerBatch(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:quality:create");
        return V1Response.ok(inventoryLedger.registerBatch(body));
    }

    @GetMapping("/inventory/alerts/v2")
    public Map<String, Object> inventoryAlertsV2() {
        return V1Response.ok(inventoryLedger.alerts());
    }

    @PostMapping("/inventory/counts")
    public Map<String, Object> createCount(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:stock:create");
        return V1Response.ok(inventoryLedger.createCount(body));
    }

    @GetMapping("/inventory/counts")
    public Map<String, Object> listCounts() {
        return V1Response.ok(inventoryLedger.listCounts());
    }

    @GetMapping("/inventory/counts/{countId}")
    public Map<String, Object> countDetail(@PathVariable String countId) {
        return V1Response.ok(inventoryLedger.countDetail(countId));
    }

    @PostMapping("/inventory/counts/{countId}/finish")
    public Map<String, Object> finishCount(@PathVariable String countId,
                                           @RequestBody Map<String, Object> body) {
        permissionService.require("inventory:stock:update");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) body.get("lines");
        return V1Response.ok(inventoryLedger.finishCount(countId, lines));
    }

    // ==================== 生产 ====================

    @PostMapping("/production/work-orders")
    public ResponseEntity<Map<String, Object>> createWorkOrder(@RequestBody Map<String, Object> body) {
        permissionService.require("production:workorder:create");
        String productId = require(body, "product_id");
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        if (qty <= 1) throw AppError.badRequest("生产数量必须为大于 1 的正整数");
        // v4.5：新建工单必须选择流水线
        String pipelineId = require(body, "pipeline_id");
        Map<String, Object> wo = domain.createWorkOrder(
                body.get("order_id") == null ? "" : str(body.get("order_id")), productId, qty, pipelineId);
        return ResponseEntity.status(HttpStatus.CREATED).body(V1Response.ok(wo));
    }

    /** 编辑生产工单：支持修改流水线（限支持该产品的产线）与数量。 */
    @PutMapping("/production/work-orders/{workorderId}")
    public Map<String, Object> updateWorkOrder(@PathVariable String workorderId,
                                                @RequestBody Map<String, Object> body) {
        permissionService.require("production:workorder:update");
        return V1Response.ok(domain.updateWorkOrder(workorderId, body));
    }

    @GetMapping("/production/work-orders")
    public Map<String, Object> workOrders(@RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "20") int page_size,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(required = false) String order_id,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) String sort_by,
                                          @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = enrichWorkOrders(domain.listWorkOrders());
        if (status != null && !status.isEmpty()) rows = filterEquals(rows, "status", status);
        if (order_id != null && !order_id.isEmpty()) rows = filterEquals(rows, "order_id", order_id);
        return paged(rows, page, page_size, sort_by, sort_order, keyword,
                "workorder_id", "order_id", "product_id", "product_name", "status", "pipeline_id", "pipeline_name");
    }

    /** 排产：按 BOM 预生成可修改的领料清单，不立即扣库存。 */
    @PostMapping("/production/work-orders/{workorderId}/schedule-preview")
    public Map<String, Object> schedulePreview(@PathVariable String workorderId) {
        return V1Response.ok(domain.schedulePreview(workorderId));
    }

    /** 确认排产：生成物料领用单并同步扣减库存（库存不足仍允许，记录缺料）。 */
    @PostMapping("/production/work-orders/{workorderId}/schedule")
    public Map<String, Object> schedule(@PathVariable String workorderId,
                                        @RequestBody Map<String, Object> body) {
        permissionService.require("production:workorder:update");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> materials = body.get("materials") instanceof List
                ? (List<Map<String, Object>>) body.get("materials")
                : Collections.<Map<String, Object>>emptyList();
        // 排产确认页用户可修改的产线/起止日期（planned_start/planned_end/pipeline_id）
        Map<String, Object> schedule = new LinkedHashMap<String, Object>();
        for (String key : new String[]{"planned_start", "planned_end", "pipeline_id"}) {
            if (body.containsKey(key)) schedule.put(key, body.get(key));
        }
        return V1Response.ok(domain.scheduleWorkOrder(workorderId, materials, schedule));
    }

    /** 排产计划日历数据：按产线返回工单排产段（含自适应区间）。 */
    @GetMapping("/production/schedule-plan")
    public Map<String, Object> schedulePlan() {
        return V1Response.ok(domain.schedulePlan());
    }

    /** 甘特图拖拽改期：释放鼠标后按小时回写计划开始/结束时间。 */
    @PostMapping("/production/schedule-plan/reschedule")
    public Map<String, Object> reschedulePlan(@RequestBody Map<String, Object> body) {
        permissionService.require("production:workorder:update");
        return V1Response.ok(domain.rescheduleWorkOrder(body));
    }

    /** 归档异常大数量工单（压测遗留），标记已完工，可逆。 */
    @PostMapping("/production/work-orders/archive-abnormal")
    public Map<String, Object> archiveAbnormal(@RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("production:workorder:update");
        int threshold = body == null || body.get("threshold") == null
                ? 10000 : ((Number) body.get("threshold")).intValue();
        int n = domain.archiveAbnormalWorkorders(threshold);
        return V1Response.ok(Maps.of("archived", n, "threshold", threshold));
    }

    @GetMapping("/production/material-issues")
    public Map<String, Object> materialIssues(@RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "20") int page_size,
                                              @RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) String sort_by,
                                              @RequestParam(required = false) String sort_order) {
        permissionService.require("production:issue:list");
        return paged(store.rows("material_issues"), page, page_size, sort_by, sort_order, keyword,
                "issue_id", "workorder_id", "product_id", "material_id", "status",
                "outbound_id", "outbound_no");
    }

    @PostMapping("/production/work-orders/{workorderId}/complete")
    public Map<String, Object> completeWorkOrder(@PathVariable String workorderId) {
        permissionService.require("production:workorder:update");
        return V1Response.ok(domain.completeWorkOrder(workorderId));
    }

    @GetMapping("/production/lines/{pipelineId}")
    public Map<String, Object> productionLine(@PathVariable String pipelineId) {
        Map<String, Object> p = pipeline.get(pipelineId);
        return V1Response.ok(Maps.of("pipeline", p, "stations", p.get("stations"),
                "workorders", domain.listWorkOrders(), "stock", store.rows("stock")));
    }

    // ==================== 采购 / 财务 / 人事 / 客服 ====================

    @GetMapping("/procurement/purchase-orders")
    public Map<String, Object> purchaseOrders(@RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "20") int page_size,
                                              @RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) String sort_by,
                                              @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> src : domain.listPurchaseOrders()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(src);
            Map<String, Object> p = store.find("products", "product_id", String.valueOf(src.getOrDefault("product_id", "")));
            if (p != null) {
                if (p.get("unit") != null) row.put("unit", p.get("unit"));
                if (p.get("name") != null) row.put("product_name", p.get("name"));
            }
            rows.add(row);
        }
        return paged(rows, page, page_size, sort_by, sort_order, keyword,
                "purchase_id", "product_id", "product_name", "category", "supplier", "status");
    }

    /** 采购选料：生产资料库存（与 /inventory/materials 同源，便于采购模块自成闭环）。 */
    @GetMapping("/procurement/materials")
    public Map<String, Object> procurementMaterials(@RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "100") int page_size,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) String sort_by,
                                                    @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = filterEquals(store.rows("stock"), "category", "material");
        return paged(rows, page, page_size, sort_by, sort_order, keyword, "product_id", "warehouse");
    }

    @PostMapping("/procurement/purchase-orders/receive")
    public ResponseEntity<Map<String, Object>> receivePurchase(@RequestBody Map<String, Object> body) {
        permissionService.require("procurement:order:update");
        String poId = require(body, "purchase_id");
        String productId = require(body, "product_id");
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        if (qty <= 0) throw AppError.badRequest("qty 必须大于 0");
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(V1Response.ok(domain.receivePurchase(poId, productId, qty)));
    }

    @GetMapping("/finance/receivables")
    public Map<String, Object> receivables(@RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "20") int page_size,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) String sort_by,
                                           @RequestParam(required = false) String sort_order) {
        return paged(enrichFinance(domain.listArs(), "order_id", "sales_orders", "order_id"),
                page, page_size, sort_by, sort_order, keyword, "ar_id", "order_id", "product_names", "status");
    }

    @GetMapping("/finance/payables")
    public Map<String, Object> payables(@RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int page_size,
                                        @RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) String sort_by,
                                        @RequestParam(required = false) String sort_order) {
        return paged(enrichFinance(domain.listAps(), "purchase_id", "purchase_orders", "purchase_id"),
                page, page_size, sort_by, sort_order, keyword, "ap_id", "purchase_id", "product_name", "status");
    }

    /** 应收确认收款：按应收单找到关联销售订单后收款。 */
    @PostMapping("/finance/receivables/{arId}/receive")
    public Map<String, Object> receiveAr(@PathVariable String arId, @RequestBody Map<String, Object> body) {
        permissionService.require("finance:arap:update");
        Map<String, Object> ar = store.find("ars", "ar_id", arId);
        if (ar == null) throw AppError.notFound("应收单不存在：" + arId);
        String arStatus = String.valueOf(ar.getOrDefault("status", ""));
        if ("已收款".equals(arStatus) || "已冲销".equals(arStatus)) {
            throw AppError.invalidState("应收单已" + arStatus + "，请勿重复确认收款：" + arId);
        }
        String orderId = String.valueOf(ar.get("order_id"));
        long amount = body.get("amount") == null ? ((Number) ar.get("amount")).longValue()
                : ((Number) body.get("amount")).longValue();
        // 传 arId 让领域服务就地更新该应收单，避免再次插入一行「已收款」导致回款双计。
        return V1Response.ok(domain.receivePayment(orderId, amount, arId));
    }

    /** 财务发票：列表与登记。 */
    @GetMapping("/finance/invoices")
    public Map<String, Object> invoices(@RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int page_size,
                                        @RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) String sort_by,
                                        @RequestParam(required = false) String sort_order) {
        return paged(domain.listInvoices(), page, page_size, sort_by, sort_order, keyword,
                "invoice_id", "invoice_no", "title", "ref_id");
    }

    @PostMapping("/finance/invoices")
    public Map<String, Object> createInvoice(@RequestBody Map<String, Object> body) {
        permissionService.require("finance:arap:create");
        return V1Response.ok(domain.createInvoice(body));
    }

    @GetMapping("/hr/employees")
    public Map<String, Object> employees(@RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int page_size,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String sort_by,
                                         @RequestParam(required = false) String sort_order) {
        return paged(domain.listEmployees(), page, page_size, sort_by, sort_order, keyword,
                "employee_id", "name", "dept", "role", "role_id");
    }

    @PatchMapping("/hr/employees/{employeeId}/performance")
    public Map<String, Object> updatePerformance(@PathVariable String employeeId,
                                                 @RequestBody Map<String, Object> body) {
        permissionService.require("hr:employee:update");
        int delta = body.get("delta") == null ? 0 : ((Number) body.get("delta")).intValue();
        return V1Response.ok(domain.updatePerformance(employeeId, delta));
    }

    @GetMapping("/service/tickets")
    public Map<String, Object> tickets(@RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int page_size,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) String sort_by,
                                       @RequestParam(required = false) String sort_order) {
        return paged(store.rows("tickets"), page, page_size, sort_by, sort_order, keyword,
                "ticket_id", "customer_id", "title", "status", "type_code");
    }

    @GetMapping("/service/returns")
    public Map<String, Object> returns(@RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int page_size,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) String sort_by,
                                       @RequestParam(required = false) String sort_order) {
        return paged(store.rows("sagas"), page, page_size, sort_by, sort_order, keyword, "saga_id", "kind", "status");
    }

    // ==================== 硬件接入 ====================

    @GetMapping("/hardware/devices")
    public Map<String, Object> devices(@RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int page_size,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) String sort_by,
                                       @RequestParam(required = false) String sort_order) {
        return paged(hardware.listDevices(), page, page_size, sort_by, sort_order, keyword,
                "device_id", "name", "type", "location", "status");
    }

    @GetMapping("/hardware/events")
    public Map<String, Object> deviceEvents(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int page_size,
                                            @RequestParam(required = false) String device_id,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String sort_by,
                                            @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = hardware.listDeviceEvents();
        if (device_id != null && !device_id.isEmpty()) rows = filterEquals(rows, "device_id", device_id);
        return paged(rows, page, page_size, sort_by, sort_order, keyword, "event_id", "device_id", "action", "code");
    }

    @PostMapping("/hardware/scans")
    public Map<String, Object> scan(@RequestBody Map<String, Object> body) {
        permissionService.require("hardware:device:update");
        String deviceId = require(body, "device_id");
        return V1Response.ok(hardware.scan(deviceId, require(body, "code")));
    }

    @PostMapping("/hardware/sensors/sample")
    public Map<String, Object> sample(@RequestBody Map<String, Object> body) {
        permissionService.require("hardware:device:update");
        return V1Response.ok(hardware.sample(require(body, "device_id")));
    }

    @PostMapping("/hardware/sensors/tick")
    public Map<String, Object> tick() {
        permissionService.require("hardware:device:update");
        return V1Response.ok(hardware.tickAll());
    }

    // ======== 硬件接入高可用能力 ========

    /** 设备类型/协议能力目录（数据驱动）。 */
    @GetMapping("/hardware/catalog")
    public Map<String, Object> hardwareCatalog() {
        return V1Response.ok(hardware.capabilityCatalog());
    }

    @GetMapping("/hardware/types")
    public Map<String, Object> hardwareTypes() {
        return V1Response.ok(hardware.listDeviceTypes());
    }

    /** 注册/更新设备（配置校验 + 自动建适配器）。 */
    @PostMapping("/hardware/devices/register")
    public Map<String, Object> registerDevice(@RequestBody Map<String, Object> body) {
        permissionService.require("hardware:device:create");
        return V1Response.ok(hardware.registerDevice(body));
    }

    @GetMapping("/hardware/devices/{deviceId}")
    public Map<String, Object> deviceDetail(@PathVariable String deviceId) {
        return V1Response.ok(hardware.deviceStatus(deviceId));
    }

    @PostMapping("/hardware/devices/{deviceId}/heartbeat")
    public Map<String, Object> deviceHeartbeat(@PathVariable String deviceId) {
        permissionService.require("hardware:device:update");
        return V1Response.ok(hardware.heartbeat(deviceId));
    }

    @PostMapping("/hardware/heartbeat-all")
    public Map<String, Object> heartbeatAll() {
        permissionService.require("hardware:device:update");
        return V1Response.ok(hardware.heartbeatAll());
    }

    /** 命令下发（AGV/PLC/RFID）。 */
    @PostMapping("/hardware/devices/{deviceId}/commands")
    public Map<String, Object> sendCommand(@PathVariable String deviceId, @RequestBody Map<String, Object> body) {
        permissionService.require("hardware:device:update");
        String command = require(body, "command");
        @SuppressWarnings("unchecked")
        Map<String, Object> params = body.get("params") instanceof Map
                ? (Map<String, Object>) body.get("params") : Maps.of();
        return V1Response.ok(hardware.sendCommand(deviceId, command, params));
    }

    @GetMapping("/hardware/devices/{deviceId}/commands")
    public Map<String, Object> listCommands(@PathVariable String deviceId) {
        return V1Response.ok(hardware.listCommands(deviceId));
    }

    @GetMapping("/hardware/devices/{deviceId}/heartbeats")
    public Map<String, Object> listHeartbeats(@PathVariable String deviceId) {
        return V1Response.ok(hardware.listHeartbeats(deviceId));
    }

    /** 通用设备读取（AGV/PLC/RFID 等），传感器请用 sensors/sample。 */
    @PostMapping("/hardware/devices/{deviceId}/read")
    public Map<String, Object> readDevice(@PathVariable String deviceId) {
        permissionService.require("hardware:device:update");
        return V1Response.ok(hardware.read(deviceId));
    }

    // ==================== MES 生产执行（v4.6） ====================

    /** MES 逻辑模块 → 权限资源前缀。 */
    private String mesPermission(String module) {
        if ("projects".equals(module)) return "mes:project";
        if ("production_tasks".equals(module)) return "mes:task";
        if ("work_reports".equals(module)) return "mes:report";
        if ("routings".equals(module) || "operations".equals(module)
                || "operation_attachments".equals(module)) return "mes:routing";
        if ("alerts".equals(module)) return "mes:alert";
        if ("machines".equals(module) || "shift_assignments".equals(module)
                || "defects".equals(module) || "daily_reports".equals(module)
                || "outsourcing".equals(module) || "cost_allocations".equals(module)) return "mes:shopfloor";
        return "mes:workorder";
    }

    /** 通用 MES 列表接口：/mes/{module}，module 见 MesService 支持的表。 */
    @GetMapping("/mes/{module}")
    public Map<String, Object> mesList(@PathVariable String module,
                                        @RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "50") int page_size,
                                        @RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) String sort_by,
                                        @RequestParam(required = false) String sort_order) {
        if (!mesService.supports(module)) throw AppError.badRequest("不支持的 MES 模块：" + module);
        permissionService.require(mesPermission(module) + ":list");
        return paged(mesService.list(module), page, page_size, sort_by, sort_order, keyword,
                module + "_id", "code", "name", "status", "title", "task_no", "project_no");
    }

    /** 通用 MES 详情。 */
    @GetMapping("/mes/{module}/{id}")
    public Map<String, Object> mesGet(@PathVariable String module, @PathVariable String id) {
        permissionService.require(mesPermission(module) + ":list");
        return V1Response.ok(mesService.get(module, id));
    }

    /** 通用 MES 新建。 */
    @PostMapping("/mes/{module}")
    public ResponseEntity<Map<String, Object>> mesCreate(@PathVariable String module,
                                                          @RequestBody Map<String, Object> body) {
        permissionService.require(mesPermission(module) + ":create");
        return ResponseEntity.status(HttpStatus.CREATED).body(V1Response.ok(mesService.save(module, body)));
    }

    /** 通用 MES 更新。 */
    @PutMapping("/mes/{module}/{id}")
    public Map<String, Object> mesUpdate(@PathVariable String module, @PathVariable String id,
                                          @RequestBody Map<String, Object> body) {
        permissionService.require(mesPermission(module) + ":update");
        Map<String, Object> merged = new LinkedHashMap<String, Object>(mesService.get(module, id));
        merged.putAll(body);
        return V1Response.ok(mesService.save(module, merged));
    }

    /** 通用 MES 删除。 */
    @DeleteMapping("/mes/{module}/{id}")
    public Map<String, Object> mesDelete(@PathVariable String module, @PathVariable String id) {
        permissionService.require(mesPermission(module) + ":delete");
        return V1Response.ok(mesService.remove(module, id));
    }

    /** 批量更新状态（看板批量操作）。 */
    @PostMapping("/mes/{module}/batch-status")
    public Map<String, Object> mesBatchStatus(@PathVariable String module, @RequestBody Map<String, Object> body) {
        permissionService.require(mesPermission(module) + ":update");
        @SuppressWarnings("unchecked")
        List<String> ids = body.get("ids") instanceof List
                ? (List<String>) body.get("ids") : new ArrayList<String>();
        return V1Response.ok(mesService.batchUpdateStatus(module, ids, str(body.get("status"))));
    }

    /** 加工单看板：工单 + 工序进度 + 多维筛选数据。 */
    @GetMapping("/mes/workorder-board")
    public Map<String, Object> mesWorkOrderBoard(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String overdue,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int page_size) {
        permissionService.require("mes:workorder:list");
        List<Map<String, Object>> rows = mesService.workOrderBoard();
        if (status != null && !status.isEmpty() && !"全部".equals(status)) {
            rows = filterEquals(rows, "status", status);
        }
        if (priority != null && !priority.isEmpty() && !"全部".equals(priority)) {
            rows = filterEquals(rows, "priority", priority);
        }
        if ("1".equals(overdue) || "已逾期".equals(overdue)) {
            List<Map<String, Object>> filtered = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> r : rows) {
                if (r.get("overdue") instanceof Number && ((Number) r.get("overdue")).intValue() > 0) filtered.add(r);
            }
            rows = filtered;
        } else if ("0".equals(overdue) || "未逾期".equals(overdue)) {
            List<Map<String, Object>> filtered = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> r : rows) {
                if (!(r.get("overdue") instanceof Number) || ((Number) r.get("overdue")).intValue() == 0) filtered.add(r);
            }
            rows = filtered;
        }
        // 修复：看板之前声明了 keyword 参数却从未使用，搜索框输入后结果不变。
        if (keyword != null && !keyword.trim().isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            List<Map<String, Object>> filtered = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> r : rows) {
                boolean hit = false;
                for (String key : new String[]{"workorder_id", "product_id", "product_name", "product_code", "status"}) {
                    if (str(r.get(key)).toLowerCase().contains(kw)) { hit = true; break; }
                }
                if (hit) filtered.add(r);
            }
            rows = filtered;
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("summary", mesService.boardSummary());
        // 分页
        int total = rows.size();
        int from = Math.max(0, (page - 1) * page_size);
        int to = Math.min(total, from + page_size);
        result.put("items", from <= total ? rows.subList(from, to) : new ArrayList<Map<String, Object>>());
        result.put("total", total);
        result.put("page", page);
        result.put("page_size", page_size);
        return V1Response.ok(result);
    }

    /** 加工单看板批量状态：待生产 / 已排产 / 生产中。 */
    @PostMapping("/mes/workorder-board/batch-status")
    public Map<String, Object> mesBoardBatchStatus(@RequestBody Map<String, Object> body) {
        permissionService.require("mes:workorder:update");
        @SuppressWarnings("unchecked")
        List<String> ids = body.get("ids") instanceof List
                ? (List<String>) body.get("ids") : new ArrayList<String>();
        return V1Response.ok(mesService.batchUpdateBoardStatus(ids, str(body.get("status"))));
    }

    /** 报工。 */
    @PostMapping("/mes/work-report")
    public Map<String, Object> mesReportWork(@RequestBody Map<String, Object> body) {
        permissionService.require("mes:report:create");
        return V1Response.ok(mesService.reportWork(body));
    }

    /** 扫描生成预警。 */
    @PostMapping("/mes/alerts/scan")
    public Map<String, Object> mesScanAlerts() {
        permissionService.require("mes:alert:create");
        List<Map<String, Object>> created = mesService.scanAlerts();
        return V1Response.ok(Maps.of("created", created.size(), "alerts", created));
    }

    /** 产线大屏数据。 */
    @GetMapping("/mes/line-dashboard")
    public Map<String, Object> mesLineDashboard() {
        permissionService.require("mes:dashboard:list");
        return V1Response.ok(mesService.lineDashboard());
    }

    // ==================== 流水线 ====================

    @GetMapping("/pipelines")
    public Map<String, Object> pipelines(@RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int page_size,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String sort_by,
                                         @RequestParam(required = false) String sort_order) {
        return paged(enrichPipelines(pipeline.list()), page, page_size, sort_by, sort_order, keyword,
                "pipeline_id", "name", "status");
    }

    /**
     * 产线富化（v4.5）：
     * - current_tasks：当前在执行的工单（已排产/生产中且未完工）
     * - has_collector：是否有采集设备（设备 location 含产线名核心）
     * - 产量数据（output_today 等）仅在有采集设备时返回，避免无采集设备时显示虚假产量
     */
    private List<Map<String, Object>> enrichPipelines(List<Map<String, Object>> source) {
        List<Map<String, Object>> devices = store.rows("devices");
        List<Map<String, Object>> wos = store.rows("work_orders");
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : source) {
            Map<String, Object> r = new LinkedHashMap<String, Object>(row);
            String lineId = str(r.get("pipeline_id"));
            String lineName = str(r.get("name"));

            // 采集设备判定：设备 location 含产线名核心（仅去空格，保留「线」字以匹配设备 location）
            String core = lineName.replace(" ", "");
            boolean hasCollector = false;
            if (!core.isEmpty()) {
                for (Map<String, Object> d : devices) {
                    String loc = str(d.get("location")).replace(" ", "");
                    String type = str(d.get("type"));
                    if (!loc.isEmpty() && loc.contains(core)
                            && ("sensor".equals(type) || "scanner".equals(type) || "plc".equals(type)
                                || "rfid".equals(type) || "agv".equals(type))) {
                        hasCollector = true; break;
                    }
                }
            }
            r.put("has_collector", hasCollector);

            // 产线支持产品清单：前端工单联动据此前置校验，避免把不支持的工单投到本产线
            List<Map<String, Object>> supportedProducts = domain.productsOfPipeline(lineId);
            List<String> supportedProductIds = new ArrayList<String>();
            for (Map<String, Object> sp : supportedProducts) supportedProductIds.add(str(sp.get("product_id")));
            r.put("supported_product_ids", supportedProductIds);
            r.put("supported_products", supportedProducts);

            // 当前生产任务：未完工且已排产/生产中的工单；同时标注产线-产品兼容性
            List<Map<String, Object>> tasks = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> wo : wos) {
                if (!lineId.equals(str(wo.get("pipeline_id")))) continue;
                String st = str(wo.get("status"));
                if ("已完工".equals(st) || "待生产".equals(st)) continue;
                String productId = str(wo.get("product_id"));
                boolean supported = domain.pipelineSupportsProduct(lineId, productId);
                Map<String, Object> p = store.find("products", "product_id", productId);
                tasks.add(Maps.of("workorder_id", wo.get("workorder_id"),
                        "product_id", productId,
                        "product_name", p == null ? productId : p.get("name"),
                        "qty", wo.get("qty"), "status", st,
                        "planned_start", wo.get("planned_start"), "planned_end", wo.get("planned_end"),
                        "product_supported", supported,
                        "compatibility", supported ? "产线支持该产品" : "产线不支持该产品"));
            }
            r.put("current_tasks", tasks);

            // 产量数据：仅当有采集设备时返回（真实采集口径预留），否则不输出该字段
            if (hasCollector) {
                String todayStr = java.time.LocalDate.now().toString();
                int outputToday = 0;
                for (Map<String, Object> wo : wos) {
                    if (!lineId.equals(str(wo.get("pipeline_id"))) || !"已完工".equals(str(wo.get("status")))) continue;
                    String doneAt = str(wo.get("completed_at"));
                    if (doneAt.isEmpty() || !doneAt.startsWith(todayStr)) continue; // 仅统计今日完工
                    outputToday += wo.get("qty") instanceof Number ? ((Number) wo.get("qty")).intValue() : 0;
                }
                r.put("output_today", outputToday);
            }
            out.add(r);
        }
        return out;
    }

    @GetMapping("/pipelines/components")
    public Map<String, Object> pipelineComponents() {
        return V1Response.ok(pipeline.componentLibrary());
    }

    @GetMapping("/pipelines/{pipelineId}")
    public Map<String, Object> pipeline(@PathVariable String pipelineId) {
        return V1Response.ok(pipeline.get(pipelineId));
    }

    @PostMapping("/pipelines")
    public ResponseEntity<Map<String, Object>> savePipeline(@RequestBody Map<String, Object> body) {
        permissionService.require("production:line:create");
        return ResponseEntity.status(HttpStatus.CREATED).body(V1Response.ok(pipeline.save(body)));
    }

    @DeleteMapping("/pipelines/{pipelineId}")
    public Map<String, Object> deletePipeline(@PathVariable String pipelineId) {
        permissionService.require("production:line:delete");
        return V1Response.ok(Maps.of("deleted", pipeline.delete(pipelineId)));
    }

    @PostMapping("/pipelines/{pipelineId}/status")
    public Map<String, Object> pipelineStatus(@PathVariable String pipelineId,
                                              @RequestBody Map<String, Object> body) {
        permissionService.require("production:line:update");
        return V1Response.ok(pipeline.changeStatus(pipelineId, require(body, "status")));
    }

    // ==================== 数据飞轮 ====================

    @GetMapping("/analytics/overview")
    public Map<String, Object> analyticsOverview() {
        return V1Response.ok(analytics.overview());
    }

    @GetMapping("/analytics/trend")
    public Map<String, Object> analyticsTrend() {
        return V1Response.ok(analytics.trend());
    }

    @GetMapping("/analytics/records")
    public Map<String, Object> analyticsRecords(@RequestParam(required = false) String kind,
                                                @RequestParam(defaultValue = "100") int limit,
                                                @RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "20") int page_size,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String sort_by,
                                                @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = analytics.records(kind, Math.max(1, Math.min(limit, 500)));
        return paged(rows, page, page_size, sort_by, sort_order, keyword, "id", "kind", "ref_id");
    }

    // ==================== 事件 / Saga ====================

    @GetMapping("/events")
    public Map<String, Object> events(@RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "20") int page_size,
                                      @RequestParam(required = false) String event_type,
                                      @RequestParam(required = false) String status,
                                      @RequestParam(required = false) String keyword,
                                      @RequestParam(required = false) String sort_by,
                                      @RequestParam(required = false) String sort_order) {
        List<Map<String, Object>> rows = bus.listEvents();
        if (event_type != null && !event_type.isEmpty()) rows = filterEquals(rows, "event_type", event_type);
        if (status != null && !status.isEmpty()) rows = filterEquals(rows, "status", status);
        return paged(rows, page, page_size, sort_by, sort_order, keyword, "event_id", "event_type", "status");
    }

    @GetMapping("/events/dead-letters")
    public Map<String, Object> deadLetters(@RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "20") int page_size,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) String sort_by,
                                           @RequestParam(required = false) String sort_order) {
        return paged(bus.listDeadLetters(), page, page_size, sort_by, sort_order, keyword,
                "event_id", "consumer", "event_type", "reason");
    }

    @PostMapping("/events/dispatch")
    public Map<String, Object> dispatchEvents() {
        permissionService.require("system:dict:update");
        return V1Response.ok(bus.dispatchAll());
    }

    @GetMapping("/sagas")
    public Map<String, Object> sagas(@RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "20") int page_size,
                                     @RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) String sort_by,
                                     @RequestParam(required = false) String sort_order) {
        return paged(store.rows("sagas"), page, page_size, sort_by, sort_order, keyword, "saga_id", "kind", "status");
    }

    // ==================== AI 助理 ====================

    /** 同步兜底接口；推荐使用 /agent/chat/stream 获取完整过程事件。请求体：{"text":"...", "session_id":"..."}。 */
    @PostMapping("/agent/chat")
    public Map<String, Object> agentChat(@RequestBody Map<String, Object> body) {
        String message = require(body, "text");
        String sessionId = body.get("session_id") == null ? "default" : str(body.get("session_id"));
        return V1Response.ok(agent.handle(message, sessionId));
    }

    /** SSE 流式对话：请求体 {"text":"..."}；text/event-stream，事件名 run_start/plan/thought/gate/tool_start/tool_end/done/error。 */
    @PostMapping(value = "/agent/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter agentChatStream(@RequestBody Map<String, Object> body) {
        String message = require(body, "text");
        String sessionId = body.get("session_id") == null ? "default" : str(body.get("session_id"));
        return agent.stream(message, sessionId);
    }

    @PostMapping("/agent/confirm")
    public Map<String, Object> agentConfirm(@RequestBody Map<String, Object> body) {
        String sessionId = body.get("session_id") == null ? "default" : str(body.get("session_id"));
        return V1Response.ok(agent.confirmAndExecute(sessionId));
    }

    @GetMapping("/agent/traces")
    public Map<String, Object> traces(@RequestParam(required = false) String request_id,
                                      @RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "20") int page_size,
                                      @RequestParam(required = false) String keyword,
                                      @RequestParam(required = false) String sort_by,
                                      @RequestParam(required = false) String sort_order) {
        if (request_id != null && !request_id.isEmpty()) return V1Response.ok(agent.trace(request_id));
        return paged(agent.listTraces(), page, page_size, sort_by, sort_order, keyword,
                "request_id", "intent", "status");
    }

    @GetMapping("/agent/traces/{requestId}")
    public Map<String, Object> trace(@PathVariable String requestId) {
        return V1Response.ok(agent.trace(requestId));
    }

    // ---------- AI 助理工具协议（解耦层：AI 只认工具名 + 参数，不直接调业务接口） ----------

    /** 工具目录：AI/LLM 可调用的全部工具及其 JSON Schema 参数定义。 */
    @GetMapping("/agent/tools")
    public Map<String, Object> agentTools() {
        return V1Response.ok(Maps.of("tools", toolRegistry.catalog(),
                "openai_tools", toolRegistry.openAiTools(),
                "protocol", Maps.of("invoke", "POST /api/v1/agent/tools/invoke",
                        "request", Maps.of("tool", "工具名", "arguments", "参数对象", "confirm", "是否确认高风险动作"),
                        "response", Maps.of("ok", "是否成功", "tool", "工具名", "result", "业务结果",
                                "error", "错误信息", "request_id", "请求号", "elapsed_ms", "耗时"))));
    }

    /** 工具目录（OpenAI Function Calling 格式，便于直接喂给模型）。 */
    @GetMapping("/agent/tools/openai")
    public Map<String, Object> agentToolsOpenAi() {
        return V1Response.ok(Maps.of("tools", toolRegistry.openAiTools()));
    }

    /**
     * AI 动作返回格式契约：每个工具的入参 schema、结果字段、tool_call 示例与返回示例。
     * 用户按此同步修改模型侧返回格式，实现 AI 执行与后端接口解耦。
     */
    @GetMapping("/agent/tools/contract")
    public Map<String, Object> agentToolsContract() {
        return V1Response.ok(toolRegistry.invocationContract());
    }

    /** 角色化助理类型目录（前端展示助理类型选择器）。 */
    @GetMapping("/agent/assistants")
    public Map<String, Object> agentAssistants() {
        return V1Response.ok(Maps.of("assistants", com.ainative.erp.agent.AssistantSkills.catalog(),
                "hint", "不同角色配置不同助理；类型决定专业系统提示与可用工具白名单"));
    }

    /** 单个助理类型的完整 skill（含 system_prompt / 工具白名单 / 推荐问题）。 */
    @GetMapping("/agent/assistants/{code}")
    public Map<String, Object> agentAssistantSkill(@PathVariable String code) {
        if (!com.ainative.erp.agent.AssistantSkills.valid(code)) {
            throw AppError.badRequest("未知助理类型：" + code);
        }
        return V1Response.ok(com.ainative.erp.agent.AssistantSkills.get(code));
    }

    /** 统一工具执行入口：AI 助理/LLM tool_calls 通过这里执行，与后端业务接口解耦。 */
    @PostMapping("/agent/tools/invoke")
    public Map<String, Object> agentToolInvoke(@RequestBody Map<String, Object> body) {
        String tool = require(body, "tool");
        @SuppressWarnings("unchecked")
        Map<String, Object> args = body.get("arguments") instanceof Map
                ? (Map<String, Object>) body.get("arguments") : Maps.of();
        boolean confirmed = Boolean.TRUE.equals(body.get("confirm"));
        String assistant = str(body.get("assistant"));
        List<String> allowed = null;
        if (!assistant.isEmpty()) {
            if (!com.ainative.erp.agent.AssistantSkills.valid(assistant)) {
                throw AppError.badRequest("未知助理类型：" + assistant);
            }
            allowed = com.ainative.erp.agent.AssistantSkills.allowedTools(assistant);
        }
        return V1Response.ok(toolRegistry.invoke(tool, args, confirmed, allowed));
    }

    // ---------- AI 助理聊天记录（按用户隔离） ----------

    /** 会话列表（当前用户，按更新时间倒序）。 */
    @GetMapping("/agent/chats")
    public Map<String, Object> chatSessions(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int page_size) {
        return paged(domain.listChatSessions(), page, page_size, "updated_at", "desc", "",
                "session_id", "title", "last_message");
    }

    /** 某会话的消息明细。 */
    @GetMapping("/agent/chats/{sessionId}/messages")
    public Map<String, Object> chatMessages(@PathVariable String sessionId) {
        return V1Response.ok(domain.listChatMessages(sessionId));
    }

    /** 删除会话及其消息。 */
    @DeleteMapping("/agent/chats/{sessionId}")
    public Map<String, Object> deleteChatSession(@PathVariable String sessionId) {
        return V1Response.ok(Maps.of("deleted", domain.deleteChatSession(sessionId), "session_id", sessionId));
    }

    // ==================== 剧本 ====================

    @PostMapping("/scenarios/run")
    public Map<String, Object> runScenario() {
        permissionService.require("system:dict:update");
        return V1Response.ok(scenario.run());
    }

    // ==================== 生产：产品与产线关联 ====================

    @PostMapping("/products")
    public Map<String, Object> createProduct(@RequestBody Map<String, Object> body) {
        permissionService.require("sales:product:create");
        return V1Response.ok(domain.createProduct(body));
    }

    @GetMapping("/product-pipelines")
    public Map<String, Object> listProductPipelines(@RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "20") int page_size,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) String sort_by,
                                                    @RequestParam(required = false) String sort_order) {
        return paged(store.rows("product_pipelines"), page, page_size, sort_by, sort_order, keyword,
                "id", "product_id", "pipeline_id");
    }

    @GetMapping("/products/{productId}/pipelines")
    public Map<String, Object> pipelinesOfProduct(@PathVariable String productId) {
        return V1Response.ok(domain.pipelinesOfProduct(productId));
    }

    @GetMapping("/pipelines/{pipelineId}/products")
    public Map<String, Object> productsOfPipeline(@PathVariable String pipelineId) {
        return V1Response.ok(domain.productsOfPipeline(pipelineId));
    }

    @PostMapping("/production/work-orders/{workorderId}/complete-v2")
    public Map<String, Object> completeWorkOrderV2(@PathVariable String workorderId) {
        permissionService.require("production:workorder:update");
        return V1Response.ok(domain.completeWorkOrder(workorderId));
    }

    // ==================== 销售：从订单创建客服工单 ====================

    @PostMapping("/service/tickets")
    public Map<String, Object> createTicket(@RequestBody Map<String, Object> body) {
        permissionService.require("service:ticket:create");
        return V1Response.ok(domain.createTicket(body));
    }

    // ==================== 库存：分类 / 质检 / 入库 / 物流 ====================

    @GetMapping("/inventory/by-category")
    public Map<String, Object> stockByCategory() {
        return V1Response.ok(domain.stockByCategory());
    }

    @PostMapping("/inventory/inspections")
    public Map<String, Object> createInspection(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:quality:create");
        return V1Response.ok(domain.createInspection(body));
    }

    @GetMapping("/inventory/inspections")
    public Map<String, Object> listInspections(@RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "20") int page_size,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) String sort_by,
                                               @RequestParam(required = false) String sort_order) {
        return paged(store.rows("inspections"), page, page_size, sort_by, sort_order, keyword,
                "inspection_id", "purchase_id", "product_id", "result", "inspector");
    }

    @GetMapping("/inventory/inspections/{inspectionId}")
    public Map<String, Object> inspection(@PathVariable String inspectionId) {
        return V1Response.ok(domain.inspection(inspectionId));
    }

    @PostMapping("/inventory/inspections/inspect")
    public Map<String, Object> inspect(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:quality:update");
        return V1Response.ok(domain.inspect(body));
    }

    @PostMapping("/inventory/inbounds")
    public Map<String, Object> createInbound(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:inbound:create");
        return V1Response.ok(domain.createInbound(body));
    }

    @GetMapping("/inventory/inbounds")
    public Map<String, Object> listInbounds(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int page_size,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String sort_by,
                                            @RequestParam(required = false) String sort_order) {
        return paged(store.rows("inbound_orders"), page, page_size, sort_by, sort_order, keyword,
                "inbound_id", "inspection_id", "ref_type", "ref_id", "product_id");
    }

    @GetMapping("/inventory/outbounds")
    public Map<String, Object> listOutbounds(@RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "20") int page_size,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String sort_by,
                                             @RequestParam(required = false) String sort_order) {
        permissionService.require("inventory:outbound:list");
        return paged(store.rows("outbound_orders"), page, page_size, sort_by, sort_order, keyword,
                "outbound_id", "outbound_no", "source_type", "source_id", "status", "product_id");
    }

    @GetMapping("/inventory/outbounds/{outboundId}")
    public Map<String, Object> outbound(@PathVariable String outboundId) {
        permissionService.require("inventory:outbound:list");
        return V1Response.ok(domain.outbound(outboundId));
    }

    @PostMapping("/inventory/outbounds/{outboundId}/confirm")
    public Map<String, Object> confirmOutbound(@PathVariable String outboundId,
                                               @RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("inventory:outbound:update");
        String operator = body == null ? "" : str(body.get("operator"));
        return V1Response.ok(domain.confirmOutbound(outboundId, operator));
    }

    @PostMapping("/logistics")
    public Map<String, Object> createLogistics(@RequestBody Map<String, Object> body) {
        permissionService.require("sales:logistics:create");
        return V1Response.ok(domain.createLogistics(body));
    }

    @GetMapping("/logistics")
    public Map<String, Object> listLogistics(@RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "20") int page_size,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String sort_by,
                                             @RequestParam(required = false) String sort_order) {
        return paged(store.rows("logistics"), page, page_size, sort_by, sort_order, keyword,
                "logistics_id", "ref_type", "ref_id", "carrier", "tracking_no");
    }

    @PostMapping("/logistics/{logisticsId}/status")
    public Map<String, Object> updateLogisticsStatus(@PathVariable String logisticsId,
                                                     @RequestBody Map<String, Object> body) {
        permissionService.require("sales:logistics:update");
        return V1Response.ok(domain.updateLogisticsStatus(logisticsId, str(body.get("status"))));
    }

    // ==================== 采购：分类 / 采购单 ====================

    @GetMapping("/procurement/categories")
    public Map<String, Object> listPurchaseCategories(@RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "50") int page_size,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) String sort_by,
                                                      @RequestParam(required = false) String sort_order) {
        return paged(domain.listPurchaseCategories(), page, page_size, sort_by, sort_order, keyword,
                "category_id", "name", "code");
    }

    @PostMapping("/procurement/categories")
    public Map<String, Object> createPurchaseCategory(@RequestBody Map<String, Object> body) {
        permissionService.require("procurement:category:create");
        return V1Response.ok(domain.createPurchaseCategory(body));
    }

    @PostMapping("/procurement/purchase-orders")
    public Map<String, Object> createPurchase(@RequestBody Map<String, Object> body) {
        permissionService.require("procurement:order:create");
        return V1Response.ok(domain.createPurchase(body));
    }

    // ==================== 财务：借贷单据 ====================

    @GetMapping("/finance/ledger")
    public Map<String, Object> listLedger(@RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "20") int page_size,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) String sort_by,
                                          @RequestParam(required = false) String sort_order) {
        return paged(domain.listLedger(), page, page_size, sort_by, sort_order, keyword,
                "entry_id", "voucher_no", "ref_type", "ref_id", "account");
    }

    // ==================== 人事：角色权限 ====================

    @GetMapping("/hr/roles")
    public Map<String, Object> listRoles(@RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "50") int page_size,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String sort_by,
                                         @RequestParam(required = false) String sort_order) {
        return paged(domain.listRoles(), page, page_size, sort_by, sort_order, keyword,
                "role_id", "name", "code");
    }

    @PostMapping("/hr/roles")
    public Map<String, Object> createRole(@RequestBody Map<String, Object> body) {
        permissionService.require("system:role:create");
        return V1Response.ok(domain.createRole(body));
    }

    @PostMapping("/hr/employees/{employeeId}/role")
    public Map<String, Object> assignRole(@PathVariable String employeeId, @RequestBody Map<String, Object> body) {
        permissionService.require("system:role:update");
        return V1Response.ok(domain.assignRole(employeeId, require(body, "role_id")));
    }

    // ==================== 客服：工单类型 ====================

    @GetMapping("/service/ticket-types")
    public Map<String, Object> listTicketTypes(@RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "50") int page_size,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) String sort_by,
                                               @RequestParam(required = false) String sort_order) {
        return paged(domain.listTicketTypes(), page, page_size, sort_by, sort_order, keyword,
                "type_id", "name", "code");
    }

    @PostMapping("/service/ticket-types")
    public Map<String, Object> createTicketType(@RequestBody Map<String, Object> body) {
        permissionService.require("service:ticket:create");
        return V1Response.ok(domain.createTicketType(body));
    }

    // ==================== AI 模型配置 ====================

    @GetMapping("/agent/models")
    public Map<String, Object> listModelConfigs(@RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "50") int page_size,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String sort_by,
                                                @RequestParam(required = false) String sort_order) {
        return paged(domain.listModelConfigs(), page, page_size, sort_by, sort_order, keyword,
                "config_id", "name", "provider", "model");
    }

    /** 当前用户生效的模型配置（一人一条；无配置返回 data=null）。 */
    @GetMapping("/agent/models/active")
    public Map<String, Object> activeModelConfig() {
        Map<String, Object> c = domain.activeModelConfig();
        return V1Response.ok(c == null ? null : domain.maskConfig(c));
    }

    @PostMapping("/agent/models")
    public Map<String, Object> saveModelConfig(@RequestBody Map<String, Object> body) {
        return V1Response.ok(domain.saveModelConfig(body));
    }

    @PatchMapping("/agent/models/{configId}")
    public Map<String, Object> updateModelConfig(@PathVariable String configId, @RequestBody Map<String, Object> body) {
        return V1Response.ok(domain.updateModelConfig(configId, body));
    }

    @DeleteMapping("/agent/models/{configId}")
    public Map<String, Object> deleteModelConfig(@PathVariable String configId) {
        return V1Response.ok(Maps.of("deleted", domain.deleteModelConfig(configId), "config_id", configId));
    }

    // ==================== 工具 ====================

    /** 所有列表接口统一走这里：数据权限过滤 + 关键词搜索 + 排序 + 分页。 */
    private Map<String, Object> paged(List<Map<String, Object>> rows, int page, int pageSize,
                                      String sortBy, String sortOrder, String keyword,
                                      String... searchFields) {
        return V1Response.paged(permissionService.scopeRows(rows), page, pageSize,
                sortBy, sortOrder, keyword, searchFields);
    }

    private static String require(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);
        if (value == null || String.valueOf(value).trim().isEmpty()) {
            throw AppError.badRequest("缺少必填参数：" + key);
        }
        return String.valueOf(value);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 单条记录的数据权限校验：非可见范围的记录按 404 处理，避免越权探测。 */
    private void checkDataScope(Map<String, Object> row) {
        if (permissionService.scopeRows(java.util.Collections.<Map<String, Object>>singletonList(row)).isEmpty()) {
            throw AppError.notFound("记录不存在或无访问权限");
        }
    }

    /** 工单富化：补产品名称、产线名称（v4.5 列表显示名称而非ID）。 */
    private List<Map<String, Object>> enrichWorkOrders(List<Map<String, Object>> source) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : source) {
            Map<String, Object> r = new LinkedHashMap<String, Object>(row);
            Map<String, Object> p = store.find("products", "product_id", str(r.get("product_id")));
            r.put("product_name", p == null ? str(r.get("product_id")) : str(p.get("name")));
            Map<String, Object> line = store.find("pipelines", "pipeline_id", str(r.get("pipeline_id")));
            r.put("pipeline_name", line == null ? str(r.get("pipeline_id")) : str(line.get("name")));
            out.add(r);
        }
        return out;
    }

    /** 财务应收/应付补充产品展示：销售单取 items 产品名，采购单取 product_id 对应产品名。 */
    private List<Map<String, Object>> enrichFinance(List<Map<String, Object>> source,
                                                     String refField, String refTable, String refKey) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> src : source) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(src);
            String refId = String.valueOf(src.getOrDefault(refField, ""));
            Map<String, Object> ref = store.find(refTable, refKey, refId);
            if (ref != null) {
                if ("sales_orders".equals(refTable) && ref.get("items") instanceof List) {
                    StringBuilder names = new StringBuilder();
                    for (Object o : (List<?>) ref.get("items")) {
                        if (o instanceof Map && ((Map<?, ?>) o).get("name") != null) {
                            if (names.length() > 0) names.append("、");
                            names.append(((Map<?, ?>) o).get("name"));
                        }
                    }
                    row.put("product_names", names.toString());
                } else if (ref.get("product_id") != null) {
                    Map<String, Object> p = store.find("products", "product_id", String.valueOf(ref.get("product_id")));
                    row.put("product_name", p == null ? ref.get("product_id") : p.get("name"));
                }
            }
            out.add(row);
        }
        return out;
    }

    /** 产品补充展示字段：关联产线名称、BOM 物料名称、中文阶梯报价。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> enrichProducts(List<Map<String, Object>> source) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> src : source) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(src);
            String pid = String.valueOf(src.get("product_id"));
            // 关联产线名称（来自 product_pipelines + pipelines）
            StringBuilder pnames = new StringBuilder();
            for (Map<String, Object> pp : store.rows("product_pipelines")) {
                if (!pid.equals(String.valueOf(pp.get("product_id")))) continue;
                Map<String, Object> line = store.find("pipelines", "pipeline_id", String.valueOf(pp.get("pipeline_id")));
                String nm = line == null ? String.valueOf(pp.get("pipeline_id")) : String.valueOf(line.getOrDefault("name", pp.get("pipeline_id")));
                if (pnames.length() > 0) pnames.append("、");
                pnames.append(nm);
            }
            row.put("pipeline_names", pnames.toString());
            // BOM 物料名称（来自产品 bom 字段或 product_bom 表）
            StringBuilder bnames = new StringBuilder();
            List<Map<String, Object>> bomList = new ArrayList<Map<String, Object>>();
            if (src.get("bom") instanceof List) {
                bomList.addAll((List<Map<String, Object>>) src.get("bom"));
            }
            if (bomList.isEmpty()) {
                for (Map<String, Object> b : store.rows("product_bom")) {
                    if (pid.equals(String.valueOf(b.get("product_id")))) bomList.add(b);
                }
            }
            for (Map<String, Object> b : bomList) {
                String mid = String.valueOf(b.get("material_id"));
                Map<String, Object> mat = store.find("products", "product_id", mid);
                String nm = mat == null ? mid : String.valueOf(mat.getOrDefault("name", mid));
                Object qty = b.get("qty_per_unit");
                if (bnames.length() > 0) bnames.append("、");
                bnames.append(nm).append(qty == null ? "" : "(×" + qty + ")");
            }
            row.put("bom_names", bnames.toString());
            // 阶梯报价中文：价格以"分"存储，展示换算为"元"并保留两位小数。
            // 如 "1件起 9.99元；100件起 8.99元"
            StringBuilder tiers = new StringBuilder();
            Object tiersObj = src.get("price_tiers");
            String unit = String.valueOf(src.getOrDefault("unit", "件"));
            if (tiersObj instanceof List) {
                for (Object o : (List<Object>) tiersObj) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> t = (Map<?, ?>) o;
                    Object min = t.get("min_qty"), price = t.get("price");
                    if (tiers.length() > 0) tiers.append("；");
                    String priceYuan = "-";
                    if (price instanceof Number) {
                        priceYuan = String.format("%.2f", ((Number) price).doubleValue() / 100.0);
                    } else if (price != null && !String.valueOf(price).isEmpty()) {
                        try {
                            priceYuan = String.format("%.2f", Double.parseDouble(String.valueOf(price)) / 100.0);
                        } catch (NumberFormatException ignored) {
                            priceYuan = String.valueOf(price);
                        }
                    }
                    tiers.append(min == null ? "-" : min).append(unit).append("起 ")
                            .append(priceYuan).append("元");
                }
            }
            row.put("price_tiers_zh", tiers.toString());
            out.add(row);
        }
        return out;
    }

    /** 库存补充展示字段：产品名称、物料ID、中文分类、计量单位。 */
    private List<Map<String, Object>> enrichStock(List<Map<String, Object>> source) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> src : source) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(src);
            String pid = String.valueOf(src.get("product_id"));
            Map<String, Object> product = store.find("products", "product_id", pid);
            row.put("product_name", product == null ? "" : product.getOrDefault("name", ""));
            String unit = product == null ? "" : String.valueOf(product.getOrDefault("unit", ""));
            if (unit.isEmpty()) unit = "件";
            row.put("unit", unit);
            row.put("material_id", pid); // 物料ID与产品ID同源，前端分两列显示
            String cat = String.valueOf(src.getOrDefault("category", ""));
            Map<String, String> labels = new LinkedHashMap<String, String>();
            labels.put("material", "生产资料"); labels.put("semi", "半成品");
            labels.put("finished", "销售成品"); labels.put("scrap", "报废");
            row.put("category_name", labels.containsKey(cat) ? labels.get(cat) : cat);
            out.add(row);
        }
        return out;
    }

    /** 销售订单补充展示字段：产品名称、创建人姓名（列表与详情共用）。 */
    private List<Map<String, Object>> enrichOrders(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> src : rows) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(src);
            StringBuilder names = new StringBuilder();
            String firstProductId = "";
            Object itemsObj = src.get("items");
            if (itemsObj instanceof List) {
                for (Object o : (List<?>) itemsObj) {
                    if (o instanceof Map) {
                        Object n = ((Map<?, ?>) o).get("name");
                        if (n != null) {
                            if (names.length() > 0) names.append("、");
                            names.append(n);
                        }
                        if (firstProductId.isEmpty()) {
                            Object pid = ((Map<?, ?>) o).get("product_id");
                            if (pid != null) firstProductId = String.valueOf(pid);
                        }
                    }
                }
            }
            row.put("product_names", names.toString());
            // 销售单据单位：取首个产品的计量单位（多产品订单以首个为准展示）
            if (!firstProductId.isEmpty()) {
                Map<String, Object> p = store.find("products", "product_id", firstProductId);
                if (p != null && p.get("unit") != null) row.put("unit", p.get("unit"));
            }
            String creator = String.valueOf(src.getOrDefault("created_by", ""));
            if (!creator.isEmpty() && !"U_SYSTEM".equals(creator)) {
                Map<String, Object> u = store.find("users", "user_id", creator);
                row.put("created_by_name", u == null ? creator : u.getOrDefault("real_name", creator));
            } else {
                row.put("created_by_name", "系统");
            }
            out.add(row);
        }
        return out;
    }

    private static List<Map<String, Object>> filterEquals(List<Map<String, Object>> rows,
                                                           String field, String value) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            if (value.equals(str(row.get(field)))) result.add(row);
        }
        return result;
    }

    private static List<Map<String, Object>> filterContains(List<Map<String, Object>> rows,
                                                             String field, String keyword) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            if (str(row.get(field)).contains(keyword)) result.add(row);
        }
        return result;
    }
}
