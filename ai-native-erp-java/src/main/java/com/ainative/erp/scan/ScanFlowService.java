package com.ainative.erp.scan;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.domain.DomainService;
import com.ainative.erp.domain.DocumentStatusRules;
import com.ainative.erp.domain.ManufacturingGateService;
import com.ainative.erp.domain.MesService;
import com.ainative.erp.domain.QualityGateService;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.security.AuthContext;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 扫码全流程编排服务（采购 → 质量 → 生产 → 成品入库）。
 *
 * <p>把二维码解析结果与现有领域服务、QMS/制造强制门控串成移动端作业链：
 * <ol>
 *   <li>采购收货：扫 PO 码 → IQC 门控 → 采购收货入库 → 记录扫码流水；</li>
 *   <li>质量检验：扫检验批码 → 检验判定(pass/fail) → 门控放行；</li>
 *   <li>生产报工：扫工单码(含工序) → IPQC 门控 → MES 报工；</li>
 *   <li>工单下达：扫工单码 → 齐套门控 → 严格下达；</li>
 *   <li>成品入库：扫工单码 → OQC 门控 → 完工入库；</li>
 *   <li>全流程追溯：按业务ID聚合采购/质检/生产/入库事件。</li>
 * </ol>
 * 每次扫码落 barcode_inputs 表并发 scan.* 事件，形成审计闭环。</p>
 */
@Service
public class ScanFlowService {

    private final QrCodeService qr;
    private final DomainService domain;
    private final QualityGateService quality;
    private final ManufacturingGateService mfg;
    private final MesService mes;
    private final RecordStore store;
    private final EventBus bus;

    public ScanFlowService(QrCodeService qr, DomainService domain, QualityGateService quality,
                           ManufacturingGateService mfg, MesService mes,
                           RecordStore store, EventBus bus) {
        this.qr = qr;
        this.domain = domain;
        this.quality = quality;
        this.mfg = mfg;
        this.mes = mes;
        this.store = store;
        this.bus = bus;
    }

    /** 扫码解析（不执行业务），用于小程序扫码后确认。 */
    public Map<String, Object> resolve(String code) {
        Map<String, Object> parsed = qr.parse(code);
        // 附带业务对象摘要
        Map<String, Object> summary = summarize(String.valueOf(parsed.get("type")), String.valueOf(parsed.get("id")));
        return Maps.of("parsed", parsed, "summary", summary,
                "next_action", nextAction(String.valueOf(parsed.get("type"))));
    }

    /** 采购扫码收货：PO码 → IQC门控 → 收货入库。 */
    public Map<String, Object> purchaseReceive(String code, String productId, int qty, boolean forceIqc) {
        Map<String, Object> parsed = qr.parse(code);
        String type = str(parsed.get("type"));
        String poId = str(parsed.get("id"));
        if (!"PO".equals(type)) throw AppError.badRequest("请扫描采购订单(PO)二维码，当前为：" + type);
        if (qty <= 0) throw AppError.badRequest("收货数量必须大于0");
        // 1) IQC 强制放行门控
        Map<String, Object> gate = quality.gateReceive(poId, forceIqc);
        // 2) 采购收货入库
        String pid = productId == null || productId.isEmpty() ? str(parsed.get("extra")) : productId;
        if (pid.isEmpty()) {
            Map<String, Object> po = store.find("purchase_orders", "purchase_id", poId);
            pid = po == null ? "" : str(po.get("product_id"));
        }
        if (pid.isEmpty()) throw AppError.badRequest("二维码未含物料信息，请传 product_id");
        Map<String, Object> received = domain.receivePurchase(poId, pid, qty);
        record(code, "PURCHASE_RECEIVE", poId, Maps.of("product_id", pid, "qty", qty,
                "iqc_forced", gate.get("forced")));
        bus.publish("scan.purchase.received", Maps.of("po_id", poId, "product_id", pid,
                "qty", qty, "iqc_forced", gate.get("forced")));
        bus.dispatchAll();
        return Maps.of("action", "采购收货", "po_id", poId, "product_id", pid, "qty", qty,
                "iqc_gate", gate, "receive", received);
    }

    /** 质量扫码判定：检验批码 → pass/fail 判定。 */
    public Map<String, Object> qualityJudge(String code, String result, int passedQty,
                                            String inspector, String remark) {
        Map<String, Object> parsed = qr.parse(code);
        String type = str(parsed.get("type"));
        String lotId = str(parsed.get("id"));
        if (!"IQC".equals(type) && !"IPQC".equals(type) && !"FAI".equals(type)
                && !"OQC".equals(type) && !"LOT".equals(type)) {
            throw AppError.badRequest("请扫描检验批二维码，当前为：" + type);
        }
        Map<String, Object> body = Maps.of("lot_id", lotId,
                "result", result == null || result.isEmpty() ? "pass" : result,
                "inspector", inspector == null ? AuthContext.userName() : inspector,
                "remark", remark == null ? "" : remark);
        if (passedQty > 0) body.put("passed_qty", passedQty);
        Map<String, Object> judged = quality.judge(body);
        record(code, "QUALITY_JUDGE", lotId, Maps.of("inspection_type", type,
                "result", body.get("result"), "passed_qty", passedQty));
        bus.publish("scan.quality.judged", Maps.of("lot_id", lotId, "type", type,
                "result", body.get("result")));
        bus.dispatchAll();
        return Maps.of("action", "质量判定", "lot_id", lotId, "type", type,
                "result", body.get("result"), "judge", judged);
    }

    /** 生产扫码报工：工单码(含工序) → IPQC门控 → MES报工。 */
    public Map<String, Object> productionReport(String code, int qty, String operator, boolean forceIpqc) {
        Map<String, Object> parsed = qr.parse(code);
        String type = str(parsed.get("type"));
        String woId = str(parsed.get("id"));
        String operationId = str(parsed.get("extra"));
        if (!"WO".equals(type)) throw AppError.badRequest("请扫描生产工单(WO)二维码，当前为：" + type);
        if (qty <= 0) throw AppError.badRequest("报工数量必须大于0");
        // 1) IPQC/FAI 强制放行门控
        Map<String, Object> gate = quality.gateReport(woId, operationId, forceIpqc);
        // 2) MES 报工
        Map<String, Object> report = Maps.of("workorder_id", woId, "qty", qty,
                "operation_id", operationId, "operator",
                operator == null || operator.isEmpty() ? AuthContext.userId() : operator,
                "source", "SCAN");
        Map<String, Object> saved = mes.reportWork(report);
        record(code, "PRODUCTION_REPORT", woId, Maps.of("operation_id", operationId,
                "qty", qty, "ipqc_forced", gate.get("forced")));
        bus.publish("scan.production.reported", Maps.of("workorder_id", woId,
                "operation_id", operationId, "qty", qty, "ipqc_forced", gate.get("forced")));
        bus.dispatchAll();
        return Maps.of("action", "生产报工", "workorder_id", woId, "operation_id", operationId,
                "qty", qty, "ipqc_gate", gate, "report", saved);
    }

    /** 生产扫码下达：工单码 → 齐套门控 → 严格下达。 */
    public Map<String, Object> productionRelease(String code, boolean force) {
        Map<String, Object> parsed = qr.parse(code);
        if (!"WO".equals(str(parsed.get("type")))) throw AppError.badRequest("请扫描生产工单(WO)二维码");
        String woId = str(parsed.get("id"));
        Map<String, Object> released = mfg.releaseWorkOrder(woId, force);
        record(code, "PRODUCTION_RELEASE", woId, Maps.of("forced", force));
        return Maps.of("action", "工单下达", "workorder_id", woId, "release", released);
    }

    /** 成品扫码入库：工单码 → OQC门控 → 完工入库。 */
    public Map<String, Object> finishedInbound(String code, boolean forceOqc) {
        Map<String, Object> parsed = qr.parse(code);
        if (!"WO".equals(str(parsed.get("type")))) throw AppError.badRequest("请扫描生产工单(WO)二维码");
        String woId = str(parsed.get("id"));
        Map<String, Object> gate = quality.gateShip(woId, forceOqc);
        Map<String, Object> completed = domain.completeWorkOrder(woId);
        record(code, "FINISHED_INBOUND", woId, Maps.of("oqc_forced", gate.get("forced")));
        bus.publish("scan.finished.inbound", Maps.of("workorder_id", woId, "oqc_forced", gate.get("forced")));
        bus.dispatchAll();
        return Maps.of("action", "成品入库", "workorder_id", woId,
                "oqc_gate", gate, "complete", completed);
    }

    /**
     * 单据扫码状态更新（统一入口）：按码制 TYPE 路由到质检单/入库单/物流单/物料领用单。
     * - INS 质检单：status=pass/fail，qty 作为 passed_qty（pass 时自动生成入库单并入库）
     * - INB 入库单：确认 pending→done，postStock=true 时补做库存事务
     * - LOG 物流单：状态机推进（pending→shipped→delivered）
     * - MISS 物料领用单：确认领用（shortage/issued→done）
     */
    public Map<String, Object> updateDocumentStatus(String code, String status, Integer qty,
                                                    String remark, boolean postStock) {
        Map<String, Object> parsed = qr.parse(code);
        String type = str(parsed.get("type"));
        String id = str(parsed.get("id"));
        Map<String, Object> result;
        String action;
        if ("INS".equals(type)) {
            String target = status == null || status.isEmpty() ? DocumentStatusRules.QC_PASS : status.trim();
            DocumentStatusRules.assertInspectionResult(target); // 只允许 pass / fail
            Map<String, Object> body = Maps.of("inspection_id", id, "result", target,
                    "inspector", AuthContext.userName(), "remark", remark == null ? "" : remark);
            if (qty != null && qty > 0) body.put("passed_qty", qty);
            result = domain.inspect(body);
            action = "质检单判定";
        } else if ("INB".equals(type)) {
            String target = status == null || status.isEmpty()
                    ? DocumentStatusRules.IN_DONE : status.trim();
            if (!DocumentStatusRules.IN_DONE.equals(target) && !"已入库".equals(target)) {
                throw AppError.badRequest("入库单扫码只允许确认到 done，当前目标状态：" + target);
            }
            result = domain.confirmInbound(id, postStock);
            action = "入库单确认";
        } else if ("LOG".equals(type)) {
            String target = status == null || status.isEmpty() ? nextLogisticsStatus(id) : status.trim();
            result = Maps.of("logistics", domain.updateLogisticsStatus(id, target), "status", target);
            action = "物流单更新";
        } else if ("MISS".equals(type)) {
            String target = status == null || status.isEmpty()
                    ? DocumentStatusRules.ISSUE_DONE : status.trim();
            if (!DocumentStatusRules.ISSUE_ISSUED.equals(target) && !DocumentStatusRules.ISSUE_DONE.equals(target)) {
                throw AppError.badRequest("物料领用单扫码目标状态只允许 issued / done，当前：" + target);
            }
            result = domain.completeMaterialIssue(id, target);
            action = "物料领用单完成";
        } else {
            throw AppError.badRequest("该二维码类型不支持扫码状态更新：" + type
                    + "（支持 INS/INB/LOG/MISS）");
        }
        record(code, action, id, Maps.of("type", type, "status", status, "qty", qty,
                "remark", remark, "post_stock", postStock));
        bus.publish("scan.document.status.updated", Maps.of("type", type, "id", id, "status", status));
        bus.dispatchAll();
        return Maps.of("action", action, "type", type, "doc_id", id, "result", result);
    }

    /** 物流单下一状态：pending→shipped→delivered；终态保持（统一状态机）。 */
    private String nextLogisticsStatus(String id) {
        Map<String, Object> log = store.find("logistics", "logistics_id", id);
        String cur = log == null ? DocumentStatusRules.LOG_PENDING : str(log.get("status"));
        return DocumentStatusRules.nextLogistics(cur);
    }

    /** 全流程追溯：按业务ID聚合采购/质检/生产/入库扫码事件。 */
    public Map<String, Object> trace(String bizId) {
        if (bizId == null || bizId.trim().isEmpty()) throw AppError.badRequest("业务ID不能为空");
        // 兼容调用方传原始二维码/链接：先解析出业务ID，再按业务ID聚合事件。
        String id = bizId.trim();
        try {
            Map<String, Object> parsed = qr.parse(id);
            String parsedId = str(parsed.get("id"));
            if (!parsedId.isEmpty()) id = parsedId;
        } catch (RuntimeException ignored) {
            // 非二维码格式的裸业务ID保持原样
        }
        List<Map<String, Object>> timeline = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : store.rows("barcode_inputs")) {
            if (id.equals(str(row.get("ref_id")))) {
                timeline.add(Maps.of("action", row.get("name"), "code", row.get("code"),
                        "at", row.get("created_at"), "operator", row.get("created_by"),
                        "detail", row.get("extra")));
            }
        }
        // 补充业务对象当前状态
        Map<String, Object> po = store.find("purchase_orders", "purchase_id", id);
        Map<String, Object> wo = store.find("work_orders", "workorder_id", id);
        Map<String, Object> status = Maps.of(
                "purchase_status", po == null ? "" : po.get("status"),
                "workorder_status", wo == null ? "" : wo.get("status"));
        return Maps.of("biz_id", id, "status", status, "events", timeline,
                "event_count", timeline.size());
    }

    /** 扫码流水列表。 */
    public List<Map<String, Object>> scanLog(int limit) {
        List<Map<String, Object>> rows = store.rows("barcode_inputs");
        int n = Math.min(limit <= 0 ? 50 : limit, rows.size());
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < n; i++) {
            Map<String, Object> r = rows.get(rows.size() - 1 - i);
            out.add(Maps.of("id", r.get("barcode_input_id"), "action", r.get("name"),
                    "code", r.get("code"), "ref_id", r.get("ref_id"),
                    "operator", r.get("created_by"), "at", r.get("created_at"),
                    "detail", r.get("extra")));
        }
        return out;
    }

    private void record(String code, String action, String refId, Map<String, Object> detail) {
        Map<String, Object> extra = new LinkedHashMap<String, Object>(detail);
        extra.put("qr", qr.parse(code));
        extra.put("operator", AuthContext.userId());
        Map<String, Object> row = Maps.of("barcode_input_id", Ids.next("BCI"),
                "name", action, "status", "已处理", "code", code,
                "ref_id", refId, "ref_type", action, "extra", extra);
        store.insert("barcode_inputs", row);
    }

    private Map<String, Object> summarize(String type, String id) {
        Map<String, Object> obj = null;
        if ("PO".equals(type)) obj = store.find("purchase_orders", "purchase_id", id);
        else if ("WO".equals(type)) obj = store.find("work_orders", "workorder_id", id);
        else if ("IQC".equals(type) || "IPQC".equals(type) || "FAI".equals(type)
                || "OQC".equals(type) || "LOT".equals(type))
            obj = store.find("inspection_lots", "inspection_lot_id", id);
        else if ("ITEM".equals(type)) obj = store.find("products", "product_id", id);
        else if ("SO".equals(type)) obj = store.find("sales_orders", "order_id", id);
        else if ("INS".equals(type)) obj = store.find("inspections", "inspection_id", id);
        else if ("INB".equals(type)) obj = store.find("inbound_orders", "inbound_id", id);
        else if ("LOG".equals(type)) obj = store.find("logistics", "logistics_id", id);
        else if ("MISS".equals(type)) obj = store.find("material_issues", "issue_id", id);
        if (obj == null) return Maps.of("found", false, "id", id);
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("found", true);
        s.put("id", id);
        for (String k : new String[]{"status", "result", "product_id", "material_id", "qty", "quantity",
                "supplier", "product_name", "name", "warehouse", "carrier", "tracking_no",
                "delivery_date", "created_at"}) {
            if (obj.containsKey(k)) s.put(k, obj.get(k));
        }
        return s;
    }

    private String nextAction(String type) {
        if ("PO".equals(type)) return "purchase_receive";
        if ("IQC".equals(type) || "IPQC".equals(type) || "FAI".equals(type)
                || "OQC".equals(type) || "LOT".equals(type)) return "quality_judge";
        if ("WO".equals(type)) return "production_report";
        if ("INS".equals(type) || "INB".equals(type) || "LOG".equals(type) || "MISS".equals(type)) {
            return "document_status_update";
        }
        if ("ITEM".equals(type) || "LOC".equals(type)) return "none";
        return "none";
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
