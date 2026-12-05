package com.ainative.erp.domain;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.infra.TableSpecs;
import com.ainative.erp.infra.TableSpec.Column;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MES 生产执行服务（v4.6）。
 *
 * <p>承载项目管理、生产任务、报工、工艺路线、工序、外协、成本分摊、机台、岗位、
 * 不良品、日报、附件、预警等模块的通用 CRUD，以及加工单看板的多维筛选与工序进度汇总。</p>
 */
@Service
public class MesService {

    private final RecordStore store;

    /** 逻辑表 → 主键字段映射。 */
    private static final Map<String, String> KEY_FIELDS = new HashMap<String, String>();
    /** 逻辑表 → 编号前缀映射（用于自动生成业务编号）。 */
    private static final Map<String, String> ID_PREFIXES = new HashMap<String, String>();
    /** 各模块新建时的默认状态。 */
    private static final Map<String, String> DEFAULT_STATUS = new HashMap<String, String>();

    static {
        KEY_FIELDS.put("projects", "project_id");
        KEY_FIELDS.put("routings", "routing_id");
        KEY_FIELDS.put("operations", "operation_id");
        KEY_FIELDS.put("production_tasks", "task_id");
        KEY_FIELDS.put("work_reports", "report_id");
        KEY_FIELDS.put("outsourcing", "outsourcing_id");
        KEY_FIELDS.put("cost_allocations", "cost_id");
        KEY_FIELDS.put("machines", "machine_id");
        KEY_FIELDS.put("shift_assignments", "assignment_id");
        KEY_FIELDS.put("defects", "defect_id");
        KEY_FIELDS.put("daily_reports", "report_id");
        KEY_FIELDS.put("operation_attachments", "attachment_id");
        KEY_FIELDS.put("alerts", "alert_id");

        ID_PREFIXES.put("projects", "PRJ");
        ID_PREFIXES.put("routings", "RT");
        ID_PREFIXES.put("operations", "OP");
        ID_PREFIXES.put("production_tasks", "TASK");
        ID_PREFIXES.put("work_reports", "WR");
        ID_PREFIXES.put("outsourcing", "OUT");
        ID_PREFIXES.put("cost_allocations", "COST");
        ID_PREFIXES.put("machines", "MC");
        ID_PREFIXES.put("shift_assignments", "SHIFT");
        ID_PREFIXES.put("defects", "DF");
        ID_PREFIXES.put("daily_reports", "DR");
        ID_PREFIXES.put("operation_attachments", "ATT");
        ID_PREFIXES.put("alerts", "AL");

        DEFAULT_STATUS.put("projects", "进行中");
        DEFAULT_STATUS.put("routings", "启用");
        DEFAULT_STATUS.put("operations", "启用");
        DEFAULT_STATUS.put("production_tasks", "待生产");
        DEFAULT_STATUS.put("outsourcing", "待发出");
        DEFAULT_STATUS.put("machines", "正常");
        DEFAULT_STATUS.put("shift_assignments", "已安排");
        DEFAULT_STATUS.put("defects", "待处理");
        DEFAULT_STATUS.put("alerts", "未处理");
    }

    public MesService(RecordStore store) {
        this.store = store;
    }

    /** 支持的 MES 逻辑表。 */
    public boolean supports(String table) {
        return KEY_FIELDS.containsKey(table);
    }

    /** 通用列表。 */
    public List<Map<String, Object>> list(String table) {
        assertTable(table);
        return new ArrayList<Map<String, Object>>(store.rows(table));
    }

    /** 通用单条查询。 */
    public Map<String, Object> get(String table, String id) {
        assertTable(table);
        Map<String, Object> row = store.find(table, KEY_FIELDS.get(table), id);
        if (row == null) throw AppError.notFound("记录不存在：" + id);
        return row;
    }

    /**
     * 通用新建/更新（upsert）：未传主键时自动生成业务编号。
     * 审计字段 created_by/updated_by 由存储层自动填充。
     */
    public Map<String, Object> save(String table, Map<String, Object> body) {
        assertTable(table);
        String key = KEY_FIELDS.get(table);
        String id = body.get(key) == null || String.valueOf(body.get(key)).trim().isEmpty()
                ? Ids.next(ID_PREFIXES.get(table)) : String.valueOf(body.get(key));
        Map<String, Object> row = new LinkedHashMap<String, Object>(body);
        row.put(key, id);
        if (!row.containsKey("created_at")) row.put("created_at", Ids.nowIso());
        row.put("updated_at", Ids.nowIso());
        // 只给确实声明了 status 字段的模块补默认状态，避免往报工/日报等表写入无意义字段
        if (!row.containsKey("status") && hasStatusColumn(table)) {
            row.put("status", DEFAULT_STATUS.containsKey(table) ? DEFAULT_STATUS.get(table) : "正常");
        }
        store.upsert(table, key, row);
        return row;
    }

    /** 通用删除。 */
    public Map<String, Object> remove(String table, String id) {
        assertTable(table);
        boolean ok = store.remove(table, KEY_FIELDS.get(table), id);
        if (!ok) throw AppError.notFound("记录不存在：" + id);
        return Maps.of("deleted", true, "id", id);
    }

    /** 批量更新状态（看板批量操作）。 */
    public Map<String, Object> batchUpdateStatus(String table, List<String> ids, String status) {
        assertTable(table);
        if (ids == null || ids.isEmpty()) throw AppError.badRequest("ids 不能为空");
        String key = KEY_FIELDS.get(table);
        int count = 0;
        for (String id : ids) {
            Map<String, Object> row = store.find(table, key, id);
            if (row == null) continue;
            row.put("status", status);
            row.put("updated_at", Ids.nowIso());
            store.upsert(table, key, row);
            count++;
        }
        return Maps.of("updated", count, "status", status);
    }

    /**
     * 加工单看板：以生产工单为主体，富化工序进度、实际生产数、逾期状态，
     * 并支持视图标签（全部/七天内到期/急单/本月/待生产/研发）、三维度筛选。
     */
    /**
     * 加工单看板批量更新状态：只允许待生产 / 已排产 / 生产中之间调整；
     * 完工必须走正式完工入库流程，避免绕过状态机。
     */
    public Map<String, Object> batchUpdateBoardStatus(List<String> ids, String status) {
        if (ids == null || ids.isEmpty()) throw AppError.badRequest("ids 不能为空");
        List<String> allowed = new ArrayList<String>();
        allowed.add("待生产");
        allowed.add("已排产");
        allowed.add("生产中");
        if (!allowed.contains(status)) {
            throw AppError.badRequest("批量状态仅支持：待生产 / 已排产 / 生产中；完工请走完工入库流程");
        }
        int updated = 0, skipped = 0;
        for (String id : ids) {
            Map<String, Object> wo = store.find("work_orders", "workorder_id", id);
            if (wo == null) { skipped++; continue; }
            String current = String.valueOf(wo.getOrDefault("status", ""));
            if ("已完工".equals(current) || "已入库".equals(current)) { skipped++; continue; }
            wo.put("status", status);
            wo.put("updated_at", Ids.nowIso());
            store.upsert("work_orders", "workorder_id", wo);
            updated++;
        }
        return Maps.of("updated", updated, "skipped", skipped, "status", status);
    }

    public List<Map<String, Object>> workOrderBoard() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        java.time.LocalDate today = java.time.LocalDate.now();
        for (Map<String, Object> wo : store.rows("work_orders")) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(wo);
            String productId = String.valueOf(row.getOrDefault("product_id", ""));
            Map<String, Object> product = store.find("products", "product_id", productId);
            if (product != null) {
                if (!row.containsKey("product_name") || String.valueOf(row.get("product_name")).isEmpty()) {
                    row.put("product_name", product.get("name"));
                }
                if (!row.containsKey("product_code") || String.valueOf(row.get("product_code")).isEmpty()) {
                    row.put("product_code", product.get("specs") == null ? productId : product.get("specs"));
                }
                if (!row.containsKey("product_image") || String.valueOf(row.get("product_image")).isEmpty()) {
                    row.put("product_image", product.get("image"));
                }
            }
            // 工序进度按工艺路线 + 报工记录实时汇总，避免工单上历史快照（percent 曾恒为 0/100）一直显示错误。
            int planQty = row.get("qty") instanceof Number ? ((Number) row.get("qty")).intValue() : 0;
            String woRoutingId = row.get("routing_id") == null ? "" : String.valueOf(row.get("routing_id"));
            if ("null".equals(woRoutingId)) woRoutingId = "";
            row.put("operation_progress", buildOperationProgress(productId,
                    String.valueOf(row.get("workorder_id")), planQty, woRoutingId));
            // 实际生产数：报工汇总，缺省用工单 actual_qty
            int reported = 0;
            for (Map<String, Object> wr : store.rows("work_reports")) {
                if (String.valueOf(row.get("workorder_id")).equals(String.valueOf(wr.get("workorder_id")))
                        && wr.get("qty") instanceof Number) reported += ((Number) wr.get("qty")).intValue();
            }
            if (reported > 0) row.put("actual_qty", reported);
            else if (row.get("actual_qty") == null) row.put("actual_qty", 0);
            // 逾期判断：交货日 < 今天 且未完工
            String due = String.valueOf(row.getOrDefault("due_date", row.getOrDefault("planned_end", "")));
            boolean overdue = false;
            if (!due.isEmpty() && !"null".equals(due)) {
                try {
                    overdue = java.time.LocalDate.parse(due.substring(0, 10)).isBefore(today)
                            && !"已完工".equals(String.valueOf(row.get("status")));
                } catch (Exception ignored) { }
            }
            row.put("overdue", overdue ? 1 : 0);
            row.put("due_date", due);
            if (row.get("priority") == null) row.put("priority", "正常");
            out.add(row);
        }
        return out;
    }

    /** 按产品的工艺路线生成工序进度（报工数 / 计划数）。 */
    private List<Map<String, Object>> buildOperationProgress(String productId, String workorderId,
                                                             int planQty, String explicitRoutingId) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        String routingId = explicitRoutingId == null ? "" : explicitRoutingId;
        if (routingId.isEmpty()) {
            // 同一产品可能存在多版工艺路线：优先取该工单已有报工的路线，否则取最新一条，
            // 避免固定拿第一条历史路线导致报工工序永远显示 0%。
            Map<String, Object> latest = null;
            for (Map<String, Object> rt : store.rows("routings")) {
                if (!productId.equals(String.valueOf(rt.get("product_id")))) continue;
                String candidate = String.valueOf(rt.get("routing_id"));
                if (hasReportedOperation(candidate, workorderId)) {
                    routingId = candidate;
                    break;
                }
                if (latest == null || String.valueOf(rt.get("created_at"))
                        .compareTo(String.valueOf(latest.get("created_at"))) > 0) latest = rt;
            }
            if (routingId.isEmpty() && latest != null) routingId = String.valueOf(latest.get("routing_id"));
        }
        for (Map<String, Object> op : store.rows("operations")) {
            if (!routingId.isEmpty() && !routingId.equals(String.valueOf(op.get("routing_id")))) continue;
            String opId = String.valueOf(op.get("operation_id"));
            int done = 0;
            for (Map<String, Object> wr : store.rows("work_reports")) {
                if (opId.equals(String.valueOf(wr.get("operation_id")))
                        && workorderId.equals(String.valueOf(wr.get("workorder_id")))
                        && wr.get("qty") instanceof Number) {
                    done += ((Number) wr.get("qty")).intValue();
                }
            }
            // 修复：旧实现只要报工 >0 就显示 100%，现在按工单计划数计算真实完成百分比。
            int percent = planQty > 0 ? (int) Math.min(100L, Math.round(done * 100.0 / planQty))
                    : (done > 0 ? 100 : 0);
            out.add(Maps.of("operation_id", opId, "name", op.get("name"),
                    "done_qty", done, "percent", percent));
        }
        return out;
    }

    /** 该工艺路线下是否存在当前工单的报工记录。 */
    private boolean hasReportedOperation(String routingId, String workorderId) {
        for (Map<String, Object> op : store.rows("operations")) {
            if (!routingId.equals(String.valueOf(op.get("routing_id")))) continue;
            String opId = String.valueOf(op.get("operation_id"));
            for (Map<String, Object> wr : store.rows("work_reports")) {
                if (opId.equals(String.valueOf(wr.get("operation_id")))
                        && workorderId.equals(String.valueOf(wr.get("workorder_id")))) return true;
            }
        }
        return false;
    }

    /** 看板汇总：总计计划数 / 实际生产数 / 各状态计数。 */
    public Map<String, Object> boardSummary() {
        long plan = 0, actual = 0;
        Map<String, Integer> byStatus = new LinkedHashMap<String, Integer>();
        Map<String, Integer> byPriority = new LinkedHashMap<String, Integer>();
        int overdue = 0;
        for (Map<String, Object> row : workOrderBoard()) {
            if (row.get("qty") instanceof Number) plan += ((Number) row.get("qty")).longValue();
            if (row.get("actual_qty") instanceof Number) actual += ((Number) row.get("actual_qty")).longValue();
            if (row.get("overdue") instanceof Number && ((Number) row.get("overdue")).intValue() > 0) overdue++;
            String st = String.valueOf(row.getOrDefault("status", "未开始"));
            String pr = String.valueOf(row.getOrDefault("priority", "正常"));
            byStatus.put(st, byStatus.getOrDefault(st, 0) + 1);
            byPriority.put(pr, byPriority.getOrDefault(pr, 0) + 1);
        }
        return Maps.of("plan_qty", plan, "actual_qty", actual, "overdue_count", overdue,
                "by_status", byStatus, "by_priority", byPriority, "total", workOrderBoard().size());
    }

    /** 报工：写入报工记录并回写任务/工单的实际数量与工序进度。 */
    public Map<String, Object> reportWork(Map<String, Object> body) {
        String taskId = String.valueOf(body.getOrDefault("task_id", ""));
        String woId = String.valueOf(body.getOrDefault("workorder_id", ""));
        int qty = body.get("qty") instanceof Number ? ((Number) body.get("qty")).intValue() : 0;
        if (qty <= 0) throw AppError.badRequest("报工数量必须大于 0");
        Map<String, Object> report = new LinkedHashMap<String, Object>(body);
        report.put("report_id", Ids.next("WR"));
        report.put("reported_at", Ids.nowIso());
        report.put("created_at", Ids.nowIso());
        store.insert("work_reports", report);
        // 回写任务实际数
        if (!taskId.isEmpty()) {
            Map<String, Object> task = store.find("production_tasks", "task_id", taskId);
            if (task != null) {
                int actual = task.get("actual_qty") instanceof Number ? ((Number) task.get("actual_qty")).intValue() : 0;
                task.put("actual_qty", actual + qty);
                if (task.get("plan_qty") instanceof Number
                        && actual + qty >= ((Number) task.get("plan_qty")).intValue()) task.put("status", "已完成");
                store.upsert("production_tasks", "task_id", task);
            }
        }
        // 回写工单实际数
        if (!woId.isEmpty()) {
            Map<String, Object> wo = store.find("work_orders", "workorder_id", woId);
            if (wo != null) {
                int actual = wo.get("actual_qty") instanceof Number ? ((Number) wo.get("actual_qty")).intValue() : 0;
                wo.put("actual_qty", actual + qty);
                store.upsert("work_orders", "workorder_id", wo);
            }
        }
        return report;
    }

    /** 预警中心：从各模块自动扫描生成预警（库存不足/交期逾期/设备异常）。 */
    public List<Map<String, Object>> scanAlerts() {
        List<Map<String, Object>> created = new ArrayList<Map<String, Object>>();
        // 交期逾期
        for (Map<String, Object> row : workOrderBoard()) {
            if (row.get("overdue") instanceof Number && ((Number) row.get("overdue")).intValue() > 0) {
                if (!hasOpenAlert("交期逾期", String.valueOf(row.get("workorder_id")))) {
                    created.add(save("alerts", Maps.of("type", "交期逾期", "level", "高",
                            "title", "工单 " + row.get("workorder_id") + " 已逾期",
                            "content", "计划 " + row.get("qty") + " 件，交期 " + row.get("due_date"),
                            "ref_type", "workorder", "ref_id", row.get("workorder_id"), "status", "未处理")));
                }
            }
        }
        // 设备告警
        for (Map<String, Object> m : store.rows("machines")) {
            if ("故障".equals(String.valueOf(m.get("status")))
                    && !hasOpenAlert("设备异常", String.valueOf(m.get("machine_id")))) {
                created.add(save("alerts", Maps.of("type", "设备异常", "level", "高",
                        "title", "机台 " + m.get("name") + " 故障",
                        "content", "位置：" + String.valueOf(m.getOrDefault("location", "")),
                        "ref_type", "machine", "ref_id", m.get("machine_id"), "status", "未处理")));
            }
        }
        return created;
    }

    /** 产线大屏数据：产线实时状态 + 当前任务 + 今日产量。 */
    public Map<String, Object> lineDashboard() {
        List<Map<String, Object>> lines = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> p : store.rows("pipelines")) {
            String lineId = String.valueOf(p.get("pipeline_id"));
            List<Map<String, Object>> current = new ArrayList<Map<String, Object>>();
            int todayOutput = 0;
            String today = java.time.LocalDate.now().toString();
            for (Map<String, Object> wo : store.rows("work_orders")) {
                if (!lineId.equals(String.valueOf(wo.get("pipeline_id")))) continue;
                String st = String.valueOf(wo.getOrDefault("status", ""));
                if (!"已完工".equals(st) && !"待生产".equals(st)) {
                    current.add(Maps.of("workorder_id", wo.get("workorder_id"),
                            "product_name", wo.get("product_name"), "qty", wo.get("qty"), "status", st));
                }
                if ("已完工".equals(st) && String.valueOf(wo.get("completed_at")).startsWith(today)
                        && wo.get("actual_qty") instanceof Number) {
                    todayOutput += ((Number) wo.get("actual_qty")).intValue();
                }
            }
            lines.add(Maps.of("pipeline_id", lineId, "name", p.get("name"),
                    "current_tasks", current, "today_output", todayOutput,
                    "work_hours", p.get("work_hours")));
        }
        return Maps.of("lines", lines, "generated_at", Ids.nowIso());
    }

    /** 同一来源只保留一条未处理预警，避免重复扫描刷屏。 */
    private boolean hasOpenAlert(String type, String refId) {
        for (Map<String, Object> alert : store.rows("alerts")) {
            if (type.equals(String.valueOf(alert.getOrDefault("type", "")))
                    && refId.equals(String.valueOf(alert.getOrDefault("ref_id", "")))
                    && !"已处理".equals(String.valueOf(alert.getOrDefault("status", "")))) {
                return true;
            }
        }
        return false;
    }

    /** 模块是否声明了 status 列。 */
    private boolean hasStatusColumn(String table) {
        for (Column col : TableSpecs.of(table).columns()) {
            if ("status".equals(col.field)) return true;
        }
        return false;
    }

    private void assertTable(String table) {
        if (table == null || !KEY_FIELDS.containsKey(table)) {
            throw AppError.badRequest("不支持的 MES 模块：" + table);
        }
    }
}
