package com.ainative.erp.api.v1;

import com.ainative.erp.common.Maps;
import com.ainative.erp.scan.QrCodeService;
import com.ainative.erp.scan.ScanFlowService;
import com.ainative.erp.security.PermissionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 扫码全流程管理 API（采购 / 质量 / 生产 / 成品入库 + 二维码标签）。
 *
 * <p>小程序移动端扫码入口：扫码解析后按业务类型执行对应作业，全部经强制门控。</p>
 */
@RestController
@RequestMapping("/api/v1/scan")
public class ScanController {

    private final QrCodeService qr;
    private final ScanFlowService flow;
    private final PermissionService permissionService;

    public ScanController(QrCodeService qr, ScanFlowService flow, PermissionService permissionService) {
        this.qr = qr;
        this.flow = flow;
        this.permissionService = permissionService;
    }

    /** 二维码类型目录。 */
    @GetMapping("/types")
    public Map<String, Object> types() {
        return V1Response.ok(Maps.of("items", qr.types()));
    }

    /**
     * 生成二维码图片（Data URI），用于打印物料/工单/单据标签。
     * mode=url（默认）：二维码内容为 localhost 可扫码跳转链接（内嵌 EAI 业务码）；
     * mode=code：二维码内容为纯 EAI 码，兼容旧扫码枪。
     */
    @GetMapping("/qrcode")
    public Map<String, Object> qrcode(@RequestParam String type, @RequestParam String id,
                                      @RequestParam(required = false) String extra,
                                      @RequestParam(defaultValue = "url") String mode,
                                      @RequestParam(defaultValue = "240") int size) {
        String text = qr.encode(type, id, extra);
        String payload = "code".equalsIgnoreCase(mode) ? text : qr.toUrl(text);
        return V1Response.ok(Maps.of("text", text, "url", qr.toUrl(text),
                "payload", payload, "mode", "code".equalsIgnoreCase(mode) ? "code" : "url",
                "image", qr.generatePng(payload, size)));
    }

    /** 四类单据二维码（质检单/入库单/物流单/物料领用单）：直接按单据ID生成，内容为 localhost 链接。 */
    @GetMapping("/document-qrcode")
    public Map<String, Object> documentQrcode(@RequestParam String type, @RequestParam String id,
                                              @RequestParam(defaultValue = "240") int size) {
        return V1Response.ok(qr.generateDocQrcode(type, id, size));
    }

    /** 单据扫码状态更新（质检单/入库单/物流单/物料领用单统一入口）。 */
    @PostMapping("/document-status")
    public Map<String, Object> documentStatus(@RequestBody Map<String, Object> body) {
        // 四类单据使用不同权限码；admin 由 PermissionService 默认放行
        String type = str(qr.parse(str(body.get("code"))).get("type"));
        if ("INS".equals(type)) permissionService.require("inventory:quality:update");
        else if ("INB".equals(type)) permissionService.require("inventory:inbound:update");
        else if ("LOG".equals(type)) permissionService.require("sales:logistics:update");
        else if ("MISS".equals(type)) permissionService.require("production:issue:update");
        Integer qty = body.get("qty") == null ? null : num(body.get("qty"));
        return V1Response.ok(flow.updateDocumentStatus(str(body.get("code")), str(body.get("status")),
                qty, str(body.get("remark")), Boolean.TRUE.equals(body.get("post_stock"))));
    }

    /** 扫码解析（不执行业务）。 */
    @PostMapping("/resolve")
    public Map<String, Object> resolve(@RequestBody Map<String, Object> body) {
        return V1Response.ok(flow.resolve(str(body.get("code"))));
    }

    /** 采购扫码收货：IQC门控 → 收货入库。 */
    @PostMapping("/purchase-receive")
    public Map<String, Object> purchaseReceive(@RequestBody Map<String, Object> body) {
        permissionService.require("procurement:order:update");
        return V1Response.ok(flow.purchaseReceive(str(body.get("code")), str(body.get("product_id")),
                num(body.get("qty")), Boolean.TRUE.equals(body.get("force_iqc"))));
    }

    /** 质量扫码判定。 */
    @PostMapping("/quality-judge")
    public Map<String, Object> qualityJudge(@RequestBody Map<String, Object> body) {
        permissionService.require("inventory:quality:update");
        return V1Response.ok(flow.qualityJudge(str(body.get("code")), str(body.get("result")),
                num(body.get("passed_qty")), str(body.get("inspector")), str(body.get("remark"))));
    }

    /** 生产扫码报工：IPQC门控 → MES报工。 */
    @PostMapping("/production-report")
    public Map<String, Object> productionReport(@RequestBody Map<String, Object> body) {
        permissionService.require("mes:report:create");
        return V1Response.ok(flow.productionReport(str(body.get("code")), num(body.get("qty")),
                str(body.get("operator")), Boolean.TRUE.equals(body.get("force_ipqc"))));
    }

    /** 生产扫码下达：齐套门控 → 严格下达。 */
    @PostMapping("/production-release")
    public Map<String, Object> productionRelease(@RequestBody Map<String, Object> body) {
        permissionService.require("production:workorder:update");
        return V1Response.ok(flow.productionRelease(str(body.get("code")),
                Boolean.TRUE.equals(body.get("force"))));
    }

    /** 成品扫码入库：OQC门控 → 完工入库。 */
    @PostMapping("/finished-inbound")
    public Map<String, Object> finishedInbound(@RequestBody Map<String, Object> body) {
        permissionService.require("production:workorder:update");
        return V1Response.ok(flow.finishedInbound(str(body.get("code")),
                Boolean.TRUE.equals(body.get("force_oqc"))));
    }

    /** 全流程追溯。 */
    @GetMapping("/trace")
    public Map<String, Object> trace(@RequestParam String biz_id) {
        return V1Response.ok(flow.trace(biz_id));
    }

    /** 扫码流水。 */
    @GetMapping("/log")
    public Map<String, Object> scanLog(@RequestParam(defaultValue = "50") int limit) {
        return V1Response.ok(Maps.of("items", flow.scanLog(limit)));
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private static int num(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(str(o)); } catch (Exception e) { return 0; }
    }
}
