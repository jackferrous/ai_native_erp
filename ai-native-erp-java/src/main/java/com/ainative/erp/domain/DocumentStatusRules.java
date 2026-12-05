package com.ainative.erp.domain;

import com.ainative.erp.common.AppError;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 单据状态统一规则（出库 / 入库 / 质检 / 物流 / 领用 / 采购 / 工单）。
 *
 * <p>所有状态写入前必须先经过本类校验：白名单 + 终态不可变 + 禁止倒挂。
 * 中文展示状态由前端负责，领域层只存 here 定义的英文/既有中文状态码。</p>
 */
public final class DocumentStatusRules {

    // 出库单
    public static final String OUT_PENDING = "pending";
    public static final String OUT_DONE = "done";
    public static final String OUT_CANCELLED = "cancelled";

    // 入库单
    public static final String IN_PENDING = "pending";
    public static final String IN_DONE = "done";
    public static final String IN_CANCELLED = "cancelled";

    // 质检判定
    public static final String QC_PENDING = "pending";
    public static final String QC_PASS = "pass";
    public static final String QC_FAIL = "fail";

    // 物流单
    public static final String LOG_PENDING = "pending";
    public static final String LOG_SHIPPED = "shipped";
    public static final String LOG_DELIVERED = "delivered";
    public static final String LOG_CANCELLED = "cancelled";

    // 领用单
    public static final String ISSUE_PENDING = "pending";
    public static final String ISSUE_SHORTAGE = "shortage";
    public static final String ISSUE_ISSUED = "issued";
    public static final String ISSUE_DONE = "done";

    private static final Set<String> PURCHASE_TERMINAL = new HashSet<String>(Arrays.asList(
            "已收货", "已入库", "已完成", "已取消", IN_DONE, IN_CANCELLED));
    private static final List<String> LOG_FLOW = Arrays.asList(LOG_PENDING, LOG_SHIPPED, LOG_DELIVERED);

    private DocumentStatusRules() { }

    private static String s(Object v) { return v == null ? "" : String.valueOf(v).trim(); }

    private static AppError bad(String doc, String from, String to, String hint) {
        return AppError.invalidState(doc + "状态变更非法：" + (s(from).isEmpty() ? "空" : s(from))
                + " → " + (s(to).isEmpty() ? "空" : s(to)) + "；" + hint);
    }

    // ---------------- 出库单 ----------------

    /** 出库单终态：done / cancelled。 */
    public static boolean isOutboundFinal(String status) {
        return OUT_DONE.equals(s(status)) || OUT_CANCELLED.equals(s(status));
    }

    /** 出库单只允许 pending → done / cancelled，终态不可再变。 */
    public static void assertOutboundTransition(String from, String to) {
        String a = s(from), b = s(to);
        if (!OUT_PENDING.equals(a) && !a.isEmpty()) {
            throw bad("出库单", a, b, "仅 pending 可确认或取消，终态不可重复操作");
        }
        if (!OUT_DONE.equals(b) && !OUT_CANCELLED.equals(b)) {
            throw bad("出库单", a, b, "目标状态仅允许 done / cancelled");
        }
    }

    // ---------------- 入库单 ----------------

    public static boolean isInboundFinal(String status) {
        return IN_DONE.equals(s(status)) || IN_CANCELLED.equals(s(status)) || "已入库".equals(s(status));
    }

    /** 入库单只允许 pending → done，终态不可再变。 */
    public static void assertInboundTransition(String from, String to) {
        String a = s(from), b = s(to);
        if (!IN_PENDING.equals(a) && !a.isEmpty()) {
            throw bad("入库单", a, b, "仅 pending 可确认，done/cancelled 为终态");
        }
        if (!IN_DONE.equals(b)) {
            throw bad("入库单", a, b, "目标状态仅允许 done");
        }
    }

    // ---------------- 质检单 ----------------

    /** 扫码/质检判定只允许 pass / fail。 */
    public static void assertInspectionResult(String result) {
        String r = s(result);
        if (!QC_PASS.equals(r) && !QC_FAIL.equals(r)) {
            throw AppError.badRequest("质检结果只允许 pass / fail，当前为：" + (r.isEmpty() ? "空" : r));
        }
    }

    // ---------------- 物流单 ----------------

    /** 兼容历史中文状态：已出库→shipped，已交割→delivered，已取消→cancelled。 */
    public static String normalizeLogistics(String status) {
        String v = s(status);
        if ("已出库".equals(v)) return LOG_SHIPPED;
        if ("已交割".equals(v)) return LOG_DELIVERED;
        if ("已取消".equals(v)) return LOG_CANCELLED;
        return v;
    }

    /** 物流下一状态：pending → shipped → delivered；终态保持。 */
    public static String nextLogistics(String current) {
        String c = normalizeLogistics(current);
        if (LOG_PENDING.equals(c)) return LOG_SHIPPED;
        if (LOG_SHIPPED.equals(c)) return LOG_DELIVERED;
        return c;
    }

    /** 物流状态机：pending → shipped → delivered；cancelled/delivered 为终态，禁止倒挂或复活。 */
    public static void assertLogisticsTransition(String from, String to) {
        String a = normalizeLogistics(from), b = normalizeLogistics(to);
        if (!LOG_PENDING.equals(a) && !LOG_SHIPPED.equals(a) && !a.isEmpty()) {
            throw bad("物流单", from, to, "delivered/cancelled 为终态，不可再变更");
        }
        if (!LOG_FLOW.contains(b) && !LOG_CANCELLED.equals(b)) {
            throw bad("物流单", from, to, "目标状态仅允许 pending/shipped/delivered/cancelled");
        }
        int ai = LOG_FLOW.indexOf(a), bi = LOG_FLOW.indexOf(b);
        if (ai < 0) ai = 0;
        if (bi < 0) bi = 0;
        if (bi < ai) throw bad("物流单", from, to, "状态不能倒挂");
    }

    /** 物流是否已发货（shipped/已出库 或 delivered/已交割）。 */
    public static boolean logisticsShipped(String status) {
        String c = normalizeLogistics(status);
        return LOG_SHIPPED.equals(c) || LOG_DELIVERED.equals(c);
    }

    /** 物流是否已交割。 */
    public static boolean logisticsDelivered(String status) {
        return LOG_DELIVERED.equals(normalizeLogistics(status));
    }

    // ---------------- 领用单 ----------------

    /** 领用单只允许 pending/shortage → issued/done；issued → done；终态 done 不可再改。 */
    public static void assertIssueTransition(String from, String to) {
        String a = s(from), b = s(to);
        if (!ISSUE_PENDING.equals(a) && !ISSUE_SHORTAGE.equals(a) && !ISSUE_ISSUED.equals(a)) {
            throw bad("物料领用单", a, b, "仅 pending/shortage/issued 可确认，done 为终态");
        }
        if (!ISSUE_ISSUED.equals(b) && !ISSUE_DONE.equals(b)) {
            throw bad("物料领用单", a, b, "目标状态仅允许 issued / done");
        }
        if (ISSUE_ISSUED.equals(a) && ISSUE_ISSUED.equals(b)) {
            return; // 幂等
        }
        if (ISSUE_ISSUED.equals(a) && ISSUE_DONE.equals(b)) return;
        if ((ISSUE_PENDING.equals(a) || ISSUE_SHORTAGE.equals(a))
                && (ISSUE_ISSUED.equals(b) || ISSUE_DONE.equals(b))) return;
        throw bad("物料领用单", a, b, "不允许该状态跳转");
    }

    public static boolean isIssueFinal(String status) {
        return ISSUE_DONE.equals(s(status));
    }

    // ---------------- 采购 / 工单 ----------------

    /** 采购终态：已收货/已入库/已完成/已取消，不得再改为待质检。 */
    public static boolean isPurchaseTerminal(String status) {
        return PURCHASE_TERMINAL.contains(s(status));
    }

    public static boolean isWorkOrderFinal(String status) {
        return "已完工".equals(s(status));
    }

    /** 通用终态判断（供扫码入口等按单据类型调用）。 */
    public static boolean isTerminal(String docType, String status) {
        if (docType == null) return false;
        if ("OUT".equals(docType) || "OUTBOUND".equals(docType)) return isOutboundFinal(status);
        if ("INB".equals(docType) || "INBOUND".equals(docType)) return isInboundFinal(status);
        if ("LOG".equals(docType)) {
            String c = normalizeLogistics(status);
            return LOG_DELIVERED.equals(c) || LOG_CANCELLED.equals(c);
        }
        if ("MISS".equals(docType)) return isIssueFinal(status);
        if ("PO".equals(docType)) return isPurchaseTerminal(status);
        if ("WO".equals(docType)) return isWorkOrderFinal(status);
        return false;
    }
}
