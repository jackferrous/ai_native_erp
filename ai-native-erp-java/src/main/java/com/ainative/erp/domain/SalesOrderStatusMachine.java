package com.ainative.erp.domain;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Maps;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 销售单状态机（v4.5）。
 *
 * <p>状态流转（单向、不可回退，退货为独立终态）：
 * 待确认 → 已确认 → 已排产 → 生产中 → 已入库 → 已出库 → 已交割 → 部分回款 → 已完成。</p>
 *
 * <p>状态由关联单据（生产工单 / 入库单 / 物流单 / 应收收款）驱动，通过重算而非直接赋值保证幂等；
 * 一旦进入「已排产」及之后状态，销售单禁止修改（生产已占用，改动会造成资损）。</p>
 */
public final class SalesOrderStatusMachine {

    /** 状态顺序（越小越早）；退货/取消为旁路终态，不参与顺序比较。 */
    public static final List<String> FLOW = Arrays.asList(
            "待确认", "已确认", "已排产", "生产中", "已入库", "已出库", "已交割", "部分回款", "已完成");

    public static final String RETURNED = "已退货";
    public static final String CANCELLED = "已取消";
    public static final String PREVIEW = "预览";

    private SalesOrderStatusMachine() { }

    /** 状态序号；不在主流程中返回 -1。 */
    public static int index(String status) {
        if (status == null) return -1;
        return FLOW.indexOf(String.valueOf(status));
    }

    /** 是否终态（不可再推进）。 */
    public static boolean isFinal(String status) {
        return "已完成".equals(status) || RETURNED.equals(status) || CANCELLED.equals(status);
    }

    /** 是否已进入生产占用阶段（此时销售单禁止修改）。 */
    public static boolean isLocked(String status) {
        int i = index(status);
        return i >= index("已排产") || RETURNED.equals(status);
    }

    /** 校验状态推进是否合法（只能前进、不能回退；终态不可变）。 */
    public static void assertTransition(String from, String to) {
        if (from == null || to == null) return;
        if (RETURNED.equals(from) || CANCELLED.equals(from)) {
            throw AppError.invalidState("订单已处于终态「" + from + "」，不能变更为「" + to + "」");
        }
        int a = index(from), b = index(to);
        if (a < 0 || b < 0) return; // 预览/退货等旁路状态不比较
        if (b < a) {
            throw AppError.invalidState("销售单状态不能回退：" + from + " → " + to);
        }
    }

    /** 取两个状态中更靠后的一个（用于幂等重算）。 */
    public static String later(String a, String b) {
        if (a == null) return b;
        if (b == null) return a;
        if (RETURNED.equals(a) || RETURNED.equals(b)) return RETURNED;
        int ia = index(a), ib = index(b);
        if (ia < 0) return b;
        if (ib < 0) return a;
        return ia >= ib ? a : b;
    }

    /** 校验订单是否可修改；已排产及之后拒绝。 */
    public static void assertEditable(String status, String orderId) {
        if (isLocked(status)) {
            throw AppError.invalidState("销售单 " + orderId + " 已进入「" + status
                    + "」阶段，生产已排产，禁止修改（如需变更请走退货/变更流程）");
        }
    }

    /** 状态机元信息（供前端/工具目录展示）。 */
    public static Map<String, Object> describe() {
        List<Map<String, Object>> states = new ArrayList<Map<String, Object>>();
        for (String s : FLOW) {
            states.add(Maps.of("status", s, "order", index(s), "locked", isLocked(s), "final", isFinal(s)));
        }
        return Maps.of("states", states, "side_states", Arrays.asList(RETURNED, CANCELLED),
                "rule", "单向流转，由关联单据驱动重算；已排产及之后禁止修改；退货/取消为旁路终态");
    }
}
