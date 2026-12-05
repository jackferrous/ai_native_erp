package com.ainative.erp.api.v1;

import com.ainative.erp.common.Maps;
import com.ainative.erp.domain.ManufacturingGateService;
import com.ainative.erp.domain.QualityGateService;
import com.ainative.erp.security.PermissionService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 制造执行强制门控 API（第二轮 P0 精做）。
 *
 * <p>提供严格模式的工单下达与销售订单确认/取消，齐套与 ATP 未通过时拒绝执行。</p>
 */
@RestController
@RequestMapping("/api/v1/mfg")
public class ManufacturingGateController {

    private final ManufacturingGateService gate;
    private final QualityGateService quality;
    private final PermissionService permissionService;

    public ManufacturingGateController(ManufacturingGateService gate, QualityGateService quality,
                                       PermissionService permissionService) {
        this.gate = gate;
        this.quality = quality;
        this.permissionService = permissionService;
    }

    /** 严格工单下达：齐套检查未通过则拒绝。 */
    @PostMapping("/work-orders/{workorderId}/release")
    public Map<String, Object> release(@PathVariable String workorderId,
                                       @RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("production:workorder:update");
        boolean force = body != null && Boolean.TRUE.equals(body.get("force"));
        return V1Response.ok(gate.releaseWorkOrder(workorderId, force));
    }

    /** 严格销售订单确认：ATP 不足则拒绝，通过后生成预留。 */
    @PostMapping("/sales-orders/{orderId}/confirm")
    public Map<String, Object> confirm(@PathVariable String orderId,
                                       @RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("sales:order:update");
        boolean force = body != null && Boolean.TRUE.equals(body.get("force"));
        return V1Response.ok(gate.confirmOrder(orderId, force));
    }

    /** 取消订单：释放预留。 */
    @PostMapping("/sales-orders/{orderId}/cancel")
    public Map<String, Object> cancel(@PathVariable String orderId,
                                      @RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("sales:order:update");
        return V1Response.ok(gate.cancelOrder(orderId));
    }

    // -------------------- QMS 强制放行 --------------------

    /** 创建检验批（IQC/IPQC/FAI/OQC）。 */
    @PostMapping("/quality/lots")
    public Map<String, Object> createLot(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:quality:create");
        return V1Response.ok(quality.createLot(body));
    }

    /** 检验判定（pass/fail），驱动放行门控。 */
    @PostMapping("/quality/judge")
    public Map<String, Object> judge(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:quality:update");
        return V1Response.ok(quality.judge(body));
    }

    /** IQC 收货放行门控。 */
    @PostMapping("/quality/gate-receive/{refId}")
    public Map<String, Object> gateReceive(@PathVariable String refId,
                                           @RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("inventory:quality:list");
        boolean force = body != null && Boolean.TRUE.equals(body.get("force"));
        return V1Response.ok(quality.gateReceive(refId, force));
    }

    /** IPQC/FAI 报工放行门控。 */
    @PostMapping("/quality/gate-report")
    public Map<String, Object> gateReport(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:quality:list");
        String wo = String.valueOf(body.get("workorder_id"));
        String op = body.get("operation_id") == null ? "" : String.valueOf(body.get("operation_id"));
        boolean force = Boolean.TRUE.equals(body.get("force"));
        return V1Response.ok(quality.gateReport(wo, op, force));
    }

    /** OQC 成品放行门控。 */
    @PostMapping("/quality/gate-ship/{workorderId}")
    public Map<String, Object> gateShip(@PathVariable String workorderId,
                                        @RequestBody(required = false) Map<String, Object> body) {
        permissionService.require("inventory:quality:list");
        boolean force = body != null && Boolean.TRUE.equals(body.get("force"));
        return V1Response.ok(quality.gateShip(workorderId, force));
    }
}
