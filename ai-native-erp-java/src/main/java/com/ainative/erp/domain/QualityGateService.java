package com.ainative.erp.domain;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 质量强制放行门控（第二轮 P0 精做，轮33/34）。
 *
 * <p>激活原本空壳的 inspection_lots / inspection_gates / oqc_releases 表：
 * <ul>
 *   <li>收货放行：采购收货前必须有 IQC 检验批且判定合格，否则拒绝；</li>
 *   <li>报工放行：工序报工前必须有 IPQC/FAI 检验批且判定合格，否则拒绝；</li>
 *   <li>成品放行：完工入库前必须有 OQC 放行记录，否则拒绝；</li>
 *   <li>检验判定：pass/fail 写入 inspection_results，驱动上述门控。</li>
 * </ul>
 * 严格门控为独立入口，不改动旧宽松流程，保证回归兼容。</p>
 */
@Service
public class QualityGateService {

    private final RecordStore store;
    private final EventBus bus;

    public QualityGateService(RecordStore store, EventBus bus) {
        this.store = store;
        this.bus = bus;
    }

    /** 创建检验批：type=IQC/IPQC/FAI/OQC，关联业务单据。 */
    public Map<String, Object> createLot(Map<String, Object> body) {
        String type = String.valueOf(body.getOrDefault("type", "IQC"));
        String refType = String.valueOf(body.getOrDefault("ref_type", "PURCHASE"));
        String refId = String.valueOf(body.getOrDefault("ref_id", ""));
        String productId = String.valueOf(body.getOrDefault("product_id", ""));
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        Map<String, Object> lot = Maps.of(
                "inspection_lot_id", Ids.next("ILT"),
                "name", type + "检验批-" + refId,
                "status", "待检验",
                "qty", qty,
                "ref_id", refId, "ref_type", type,
                "extra", Maps.of("inspection_type", type, "biz_ref_type", refType,
                        "product_id", productId, "result", "pending"));
        store.insert("inspection_lots", lot);
        bus.publish("quality.lot.created", Maps.of("lot_id", lot.get("inspection_lot_id"),
                "type", type, "ref_id", refId));
        bus.dispatchAll();
        return lot;
    }

    /** 检验判定：写入 inspection_results，pass 时更新检验批状态为已放行。 */
    public Map<String, Object> judge(Map<String, Object> body) {
        String lotId = String.valueOf(body.getOrDefault("lot_id", ""));
        Map<String, Object> lot = store.find("inspection_lots", "inspection_lot_id", lotId);
        if (lot == null) throw AppError.notFound("检验批不存在：" + lotId);
        String result = String.valueOf(body.getOrDefault("result", "pass"));
        int passedQty = body.get("passed_qty") == null
                ? num(lot.get("qty")) : ((Number) body.get("passed_qty")).intValue();

        Map<String, Object> r = Maps.of(
                "inspection_result_id", Ids.next("IRS"),
                "name", "检验结果-" + lotId,
                "status", "pass".equals(result) ? "合格" : "不合格",
                "qty", passedQty,
                "ref_id", lotId, "ref_type", "INSPECTION_LOT",
                "extra", Maps.of("lot_id", lotId, "result", result,
                        "passed_qty", passedQty, "inspector", str(body.get("inspector")),
                        "remark", str(body.get("remark")), "at", Ids.nowIso()));
        store.insert("inspection_results", r);
        lot.put("status", "pass".equals(result) ? "已放行" : "已判定不合格");
        Map<String, Object> extra = mutableExtra(lot);
        extra.put("result", result);
        extra.put("passed_qty", passedQty);
        lot.put("extra", extra);
        store.upsert("inspection_lots", "inspection_lot_id", lot);
        bus.publish("quality.lot.judged", Maps.of("lot_id", lotId, "result", result,
                "result_id", r.get("inspection_result_id")));
        bus.dispatchAll();
        return r;
    }

    /**
     * 收货放行门控：按业务单号查 IQC 检验批，必须存在已放行批。
     */
    public Map<String, Object> gateReceive(String refId, boolean force) {
        Map<String, Object> lot = findReleasedLot("IQC", refId);
        if (lot == null && !force) {
            writeGate("IQC", refId, "拒绝收货", "无已放行的IQC检验批");
            throw AppError.invalidState("IQC 放行门控未通过：业务单 " + refId +
                    " 无已放行的来料检验批，禁止收货入库。");
        }
        writeGate("IQC", refId, force && lot == null ? "强制放行" : "放行",
                lot == null ? "force强制放行，无检验批" : "IQC检验批已放行");
        bus.publish("quality.gate.passed", Maps.of("type", "IQC", "ref_id", refId,
                "forced", lot == null));
        bus.dispatchAll();
        return Maps.of("passed", true, "type", "IQC", "ref_id", refId, "forced", lot == null);
    }

    /**
     * 报工放行门控：按工单+工序查 IPQC/FAI 检验批，必须存在已放行批。
     */
    public Map<String, Object> gateReport(String workorderId, String operationId, boolean force) {
        String refId = operationId == null || operationId.isEmpty() ? workorderId : workorderId + ":" + operationId;
        Map<String, Object> lot = findReleasedLot("IPQC", refId);
        if (lot == null) lot = findReleasedLot("FAI", refId);
        if (lot == null && !force) {
            writeGate("IPQC", refId, "拒绝报工", "无已放行的IPQC/FAI检验批");
            throw AppError.invalidState("IPQC/FAI 放行门控未通过：工单 " + refId +
                    " 无已放行的过程/首件检验批，禁止批量报工。");
        }
        writeGate("IPQC", refId, force && lot == null ? "强制放行" : "放行",
                lot == null ? "force强制放行，无检验批" : "过程检验批已放行");
        bus.publish("quality.gate.passed", Maps.of("type", "IPQC", "ref_id", refId,
                "forced", lot == null));
        bus.dispatchAll();
        return Maps.of("passed", true, "type", "IPQC", "ref_id", refId, "forced", lot == null);
    }

    /** 成品放行门控：完工入库前必须有 OQC 放行记录。 */
    public Map<String, Object> gateShip(String workorderId, boolean force) {
        Map<String, Object> lot = findReleasedLot("OQC", workorderId);
        if (lot == null && !force) {
            writeGate("OQC", workorderId, "拒绝发货", "无已放行的成品检验批");
            throw AppError.invalidState("OQC 放行门控未通过：工单 " + workorderId +
                    " 无已放行的成品检验批，禁止完工入库/发货。");
        }
        writeGate("OQC", workorderId, "放行", "OQC检验批已放行");
        bus.publish("quality.gate.passed", Maps.of("type", "OQC", "ref_id", workorderId,
                "forced", lot == null));
        bus.dispatchAll();
        return Maps.of("passed", true, "type", "OQC", "ref_id", workorderId, "forced", lot == null);
    }

    private Map<String, Object> findReleasedLot(String type, String refId) {
        for (Map<String, Object> lot : store.rows("inspection_lots")) {
            Map<String, Object> extra = extraOf(lot);
            if (type.equals(str(extra.get("inspection_type")))
                    && refId.equals(str(lot.get("ref_id")))
                    && "已放行".equals(str(lot.get("status")))) {
                return lot;
            }
        }
        return null;
    }

    private void writeGate(String type, String refId, String status, String reason) {
        Map<String, Object> gate = Maps.of(
                "inspection_gate_id", Ids.next("GATE"),
                "name", type + "放行钩子-" + refId,
                "status", status,
                "ref_id", refId, "ref_type", type,
                "extra", Maps.of("type", type, "reason", reason, "at", Ids.nowIso()));
        store.insert("inspection_gates", gate);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extraOf(Map<String, Object> row) {
        Object e = row.get("extra");
        return e instanceof Map ? (Map<String, Object>) e : new java.util.LinkedHashMap<String, Object>();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mutableExtra(Map<String, Object> row) {
        Object e = row.get("extra");
        return e instanceof Map
                ? new java.util.LinkedHashMap<String, Object>((Map<String, Object>) e)
                : new java.util.LinkedHashMap<String, Object>();
    }

    private static int num(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
