package com.ainative.erp.opt;

import com.ainative.erp.common.Maps;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * SPC 判异规则引擎（Nelson / Western Electric 八规则）。
 *
 * <p>按时间顺序扫描点序列，返回触发的判异信号。规则独立于数据存储与事件，
 * 可被 SPC 计算、质量预警、前端控制图复用。</p>
 *
 * <p>规则定义（sigma 为标准差，mean 为中心线）：</p>
 * <ol>
 *   <li>规则1：1 点超出 3σ 控制限（区外点）</li>
 *   <li>规则2：连续 9 点位于中心线同侧</li>
 *   <li>规则3：连续 6 点递增或递减（单调趋势）</li>
 *   <li>规则4：连续 14 点上下交替</li>
 *   <li>规则5：连续 3 点中有 2 点位于中心线同侧 2σ 以外</li>
 *   <li>规则6：连续 5 点中有 4 点位于中心线同侧 1σ 以外</li>
 *   <li>规则7：连续 15 点均位于中心线 ±1σ 以内（exceptionally narrow）</li>
 *   <li>规则8：连续 8 点均位于中心线 ±1σ 以外（无点落在中心线附近）</li>
 * </ol>
 */
public final class SpcRuleEngine {

    private SpcRuleEngine() {}

    /** 对点序列执行全部判异规则。 */
    public static List<Map<String, Object>> detect(List<Double> points, double mean, double sigma) {
        List<Map<String, Object>> violations = new ArrayList<Map<String, Object>>();
        if (points == null || points.isEmpty() || sigma <= 0) return violations;
        double[] x = new double[points.size()];
        for (int i = 0; i < points.size(); i++) x[i] = points.get(i);

        rule1(x, mean, sigma, violations);
        rule2(x, mean, violations);
        rule3(x, violations);
        rule4(x, violations);
        rule5(x, mean, sigma, violations);
        rule6(x, mean, sigma, violations);
        rule7(x, mean, sigma, violations);
        rule8(x, mean, sigma, violations);
        return violations;
    }

    /** 规则1：1 点超出 ±3σ。 */
    private static void rule1(double[] x, double mean, double sigma, List<Map<String, Object>> out) {
        double upper = mean + 3 * sigma, lower = mean - 3 * sigma;
        for (int i = 0; i < x.length; i++) {
            if (x[i] > upper || x[i] < lower) {
                add(out, 1, i, x[i], "点超出3σ控制限", "high");
            }
        }
    }

    /** 规则2：连续 9 点位于中心线同侧。 */
    private static void rule2(double[] x, double mean, List<Map<String, Object>> out) {
        int run = 0;
        String side = null;
        for (int i = 0; i < x.length; i++) {
            String cur = x[i] > mean ? "上" : (x[i] < mean ? "下" : null);
            if (cur == null) { run = 0; side = null; continue; }
            if (cur.equals(side)) {
                run++;
            } else {
                run = 1;
                side = cur;
            }
            if (run == 9) {
                add(out, 2, i, x[i], "连续9点位于中心线" + side + "侧", "medium");
                run = 0; // 每 9 点只报一次
            }
        }
    }

    /** 规则3：连续 6 点递增或递减。 */
    private static void rule3(double[] x, List<Map<String, Object>> out) {
        if (x.length < 6) return;
        int up = 1, down = 1;
        for (int i = 1; i < x.length; i++) {
            if (x[i] > x[i - 1]) { up++; down = 1; }
            else if (x[i] < x[i - 1]) { down++; up = 1; }
            else { up = 1; down = 1; }
            if (up == 6) { add(out, 3, i, x[i], "连续6点递增", "medium"); up = 1; }
            if (down == 6) { add(out, 3, i, x[i], "连续6点递减", "medium"); down = 1; }
        }
    }

    /** 规则4：连续 14 点上下交替。 */
    private static void rule4(double[] x, List<Map<String, Object>> out) {
        if (x.length < 14) return;
        // alternating[i] = 以 i 为终点时，相邻点方向交替的连续段长度
        int[] alt = new int[x.length];
        alt[0] = 1;
        for (int i = 1; i < x.length; i++) {
            if (x[i] != x[i - 1]) {
                if (i >= 2 && ((x[i - 1] > x[i - 2]) != (x[i] > x[i - 1]))) {
                    alt[i] = alt[i - 1] + 1;
                } else {
                    alt[i] = 2;
                }
            } else {
                alt[i] = 1;
            }
            if (alt[i] == 14) { add(out, 4, i, x[i], "连续14点上下交替", "medium"); alt[i] = 1; }
        }
    }

    /** 规则5：连续 3 点中有 2 点同侧 2σ 以外。 */
    private static void rule5(double[] x, double mean, double sigma, List<Map<String, Object>> out) {
        double upper2 = mean + 2 * sigma, lower2 = mean - 2 * sigma;
        for (int i = 2; i < x.length; i++) {
            int above = 0, below = 0;
            for (int j = i - 2; j <= i; j++) {
                if (x[j] > upper2) above++;
                else if (x[j] < lower2) below++;
            }
            if (above >= 2) add(out, 5, i, x[i], "连续3点中2点处于上侧2σ外", "high");
            if (below >= 2) add(out, 5, i, x[i], "连续3点中2点处于下侧2σ外", "high");
        }
    }

    /** 规则6：连续 5 点中有 4 点同侧 1σ 以外。 */
    private static void rule6(double[] x, double mean, double sigma, List<Map<String, Object>> out) {
        double upper1 = mean + sigma, lower1 = mean - sigma;
        for (int i = 4; i < x.length; i++) {
            int above = 0, below = 0;
            for (int j = i - 4; j <= i; j++) {
                if (x[j] > upper1) above++;
                else if (x[j] < lower1) below++;
            }
            if (above >= 4) add(out, 6, i, x[i], "连续5点中4点处于上侧1σ外", "high");
            if (below >= 4) add(out, 6, i, x[i], "连续5点中4点处于下侧1σ外", "high");
        }
    }

    /** 规则7：连续 15 点均位于 ±1σ 内。 */
    private static void rule7(double[] x, double mean, double sigma, List<Map<String, Object>> out) {
        if (x.length < 15) return;
        int run = 0;
        for (int i = 0; i < x.length; i++) {
            if (Math.abs(x[i] - mean) <= sigma) run++;
            else run = 0;
            if (run == 15) { add(out, 7, i, x[i], "连续15点位于±1σ内（过度集中）", "low"); run = 0; }
        }
    }

    /** 规则8：连续 8 点均位于 ±1σ 外。 */
    private static void rule8(double[] x, double mean, double sigma, List<Map<String, Object>> out) {
        if (x.length < 8) return;
        int run = 0;
        for (int i = 0; i < x.length; i++) {
            if (Math.abs(x[i] - mean) > sigma) run++;
            else run = 0;
            if (run == 8) { add(out, 8, i, x[i], "连续8点位于±1σ外", "medium"); run = 0; }
        }
    }

    private static void add(List<Map<String, Object>> out, int rule, int index,
                            double value, String description, String severity) {
        out.add(Maps.of("rule", rule, "point_index", index, "value", value,
                "description", description, "severity", severity));
    }
}
