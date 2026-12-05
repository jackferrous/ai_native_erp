package com.ainative.erp.infra;

import com.ainative.erp.infra.TableSpec.Column;

import static com.ainative.erp.infra.TableSpec.json;
import static com.ainative.erp.infra.TableSpec.num;
import static com.ainative.erp.infra.TableSpec.str;
import static com.ainative.erp.infra.TableSpec.time;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 31 张逻辑表与 MySQL 物理表的映射注册表（含 v2 扩展业务表）。 */
public final class TableSpecs {

    private static final Map<String, TableSpec> SPECS = new LinkedHashMap<String, TableSpec>();

    static {
        reg("customers", "erp_customers", "customer_id", null,
                str("customer_id"), str("company"), str("contact"), str("title"), str("industry"),
                str("region"), str("level"), str("wecom_userid"), str("phone"),
                time("created_at"), time("updated_at"));

        reg("products", "erp_products", "product_id", null,
                str("product_id"), str("name"), num("list_price"), str("category"), str("status"),
                str("unit"), str("spec"), time("created_at"), time("updated_at"));

        reg("product_pipelines", "erp_product_pipelines", "id", null,
                str("id"), str("product_id"), str("pipeline_id"), num("is_primary"),
                num("daily_capacity"), time("created_at"));

        reg("product_bom", "erp_product_bom", "bom_id", null,
                str("bom_id"), str("product_id"), str("material_id"), num("qty_per_unit"));

        reg("stock", "erp_stock", "product_id", "stock_id",
                str("product_id"), str("warehouse"), str("category"), num("on_hand"), num("reserved"), num("safety"),
                time("created_at"), time("updated_at"));

        reg("stock_movements", "erp_stock_movements", "movement_id", null,
                str("movement_id"), str("product_id"), str("warehouse"), str("action"), num("qty"),
                num("before", "qty_before"), num("after", "qty_after"), str("order_id"),
                // 业务源头：出库/入库单据类型与单据ID，保证每笔库存变动可追溯
                str("biz_type"), str("biz_id"), str("idempotency_key"), num("reserved_after"),
                time("at", "occurred_at"));

        reg("sales_orders", "erp_sales_orders", "order_id", null,
                str("order_id"), str("customer_id"), str("company"), num("total_amount"),
                str("delivery_date"), str("status"), str("logistics_id"), time("created_at"), time("updated_at"));

        reg("work_orders", "erp_work_orders", "workorder_id", null,
                str("workorder_id"), str("order_id"), str("product_id"), num("qty"), str("status"),
                str("pipeline_id"), str("planned_start"), str("planned_end"), str("product_name"),
                // v4.6 MES 加工单看板字段
                str("priority"), str("project_id"), str("project_no"), str("product_code"),
                str("product_image"), num("actual_qty"), str("due_date"), str("overdue"),
                str("workshop"), json("operation_progress"),
                time("created_at"), time("completed_at"), time("updated_at"));

        reg("purchase_orders", "erp_purchase_orders", "purchase_id", null,
                str("purchase_id"), str("product_id"), num("qty"), str("status"),
                str("category"), str("supplier"), num("unit_price"), str("logistics_id"),
                time("created_at"), time("updated_at"));

        reg("ars", "erp_ars", "ar_id", null,
                str("ar_id"), str("order_id"), num("amount"), str("status"),
                time("created_at"), time("received_at"));

        reg("aps", "erp_aps", "ap_id", null,
                str("ap_id"), str("purchase_id"), num("amount"), str("status"), time("created_at"));

        reg("employees", "erp_employees", "employee_id", null,
                str("employee_id"), str("name"), str("dept"), str("role"), str("role_id"), num("performance"),
                time("created_at"), time("updated_at"));

        reg("tickets", "erp_tickets", "ticket_id", null,
                str("ticket_id"), str("customer_id"), str("title"), str("status"),
                str("type_id"), str("order_id"), str("priority"),
                time("created_at"), time("updated_at"));

        reg("returns", "erp_returns", "return_id", null,
                str("return_id"), str("order_id"), num("qty"), str("status"), time("created_at"));

        reg("events", "erp_events", "event_id", null,
                str("event_id"), str("event_type"), json("payload"), str("status"),
                time("occurred_at"), time("created_at"));

        reg("processed_events", "erp_processed_events", "key", null,
                str("key", "event_key"), str("consumer"), time("at", "occurred_at"));

        reg("sagas", "erp_sagas", "saga_id", null,
                str("saga_id"), str("kind"), str("status"), time("created_at"), time("updated_at"));

        reg("dead_letters", "erp_dead_letters", "event_id", "dead_id",
                str("event_id"), str("consumer"), str("event_type"), str("reason"), time("at", "occurred_at"));

        reg("tasks", "erp_tasks", "task_id", null,
                str("task_id"), str("title"), str("status"), time("due_at"),
                time("created_at"), time("updated_at"));

        reg("pipelines", "erp_pipelines", "pipeline_id", null,
                str("pipeline_id"), str("name"), str("description"), str("status"),
                num("work_hours"), time("created_at"), time("updated_at"));

        reg("devices", "erp_devices", "device_id", null,
                str("device_id"), str("type"), str("name"), str("location"), str("protocol"),
                str("status"), str("station"), time("created_at"), time("updated_at"));

        reg("device_events", "erp_device_events", "event_id", null,
                str("event_id"), str("device_id"), str("device_type"), str("action"), str("code"),
                time("at", "occurred_at"));

        reg("flywheel", "erp_flywheel", "id", null,
                str("id"), str("kind"), str("ref_id"), time("recorded_at", "occurred_at"));

        reg("agent_traces", "erp_agent_traces", "request_id", null,
                str("request_id"), str("plan_id"), str("intent"), str("status"),
                json("slots"), json("steps"), time("created_at"), time("updated_at"));

        // ---------- v2.0.0 新增业务表 ----------
        reg("purchase_categories", "erp_purchase_categories", "category_id", null,
                str("category_id"), str("name"), str("code"), str("description"), time("created_at"));

        reg("inspections", "erp_inspections", "inspection_id", null,
                str("inspection_id"), str("purchase_id"), str("product_id"), num("qty"),
                num("passed_qty"), str("result"), str("inspector"), str("remark"), time("created_at"));

        reg("inbound_orders", "erp_inbound_orders", "inbound_id", null,
                str("inbound_id"), str("inspection_id"), str("ref_type"), str("ref_id"),
                str("product_id"), num("qty"), str("warehouse"), str("category"), str("status"),
                time("created_at"), time("updated_at"));

        reg("logistics", "erp_logistics", "logistics_id", null,
                str("logistics_id"), str("ref_type"), str("ref_id"), str("carrier"), str("tracking_no"),
                str("origin"), str("destination"), str("status"), time("created_at"), time("updated_at"));

        reg("ledger_entries", "erp_ledger_entries", "entry_id", null,
                str("entry_id"), str("voucher_no"), str("ref_type"), str("ref_id"), str("summary"),
                str("account"), num("debit"), num("credit"), time("created_at"));

        reg("roles", "erp_roles", "role_id", null,
                str("role_id"), str("name"), str("code"), json("permissions"), str("description"), time("created_at"));

        reg("ticket_types", "erp_ticket_types", "type_id", null,
                str("type_id"), str("name"), str("code"), str("description"), time("created_at"));

        reg("model_configs", "erp_model_configs", "config_id", null,
                str("config_id"), str("user_id"), str("name"), str("provider"), str("model"), str("base_url"),
                str("api_key"), num("active"), time("created_at"), time("updated_at"));

        // v4.0.0 AI 助理聊天记录：会话 + 消息（按 user_id 隔离）
        reg("chat_sessions", "erp_chat_sessions", "session_id", null,
                str("session_id"), str("user_id"), str("title"), str("last_message"),
                time("created_at"), time("updated_at"));

        reg("chat_messages", "erp_chat_messages", "message_id", null,
                str("message_id"), str("session_id"), str("user_id"), str("role"), str("content"),
                str("request_id"), str("intent"), json("meta"), time("created_at"));

        // v4.7 飞书连接器：入站消息（message_id 幂等键）
        reg("feishu_messages", "erp_feishu_messages", "message_id", null,
                str("message_id"), str("root_id"), str("parent_id"), str("chat_id"), str("chat_type"),
                str("message_type"), str("sender_id"), str("sender_type"), str("sender_open_id"),
                str("tenant_key"), str("content"), str("text"), str("create_time"), str("event_id"),
                str("request_id"), str("app_id"), str("bot_name"), str("received_at"),
                str("status"), str("error"), time("created_at"), time("updated_at"));

        // v2.1.0 排产领料单（关联出库单，领用必须有过账源头）
        reg("material_issues", "erp_material_issues", "issue_id", null,
                str("issue_id"), str("workorder_id"), str("product_id"), str("material_id"),
                num("qty"), num("available"), str("warehouse"), str("status"), str("operator"),
                str("outbound_id"), str("outbound_no"),
                time("created_at"), time("updated_at"));

        // v5 出库单主数据：所有出库动作（生产领料 / 销售发货）统一挂单
        reg("outbound_orders", "erp_outbound_orders", "outbound_id", null,
                str("outbound_id"), str("outbound_no"), str("source_type"), str("source_id"),
                str("product_id"), num("qty"), str("warehouse"), str("status"),
                str("operator"), str("issue_id"), str("sales_order_id"),
                str("logistics_id"), str("workorder_id"),
                str("remark"),
                time("created_at"), time("updated_at"));

        // v5.1 集成 API Key：外部系统长期凭证，仅存哈希，绑定用户身份
        reg("integration_api_keys", "erp_integration_api_keys", "key_id", null,
                str("key_id"), str("name"), str("key_prefix"), str("key_hash"),
                str("user_id"), str("status"), time("expires_at"), time("last_used_at"),
                str("scope"), str("remark"),
                time("created_at"), time("updated_at"));

        // v5.2 登录会话：令牌持久化，后端重启不失效
        reg("user_sessions", "erp_user_sessions", "session_id", null,
                str("session_id"), str("user_id"), time("expires_at"), time("last_used_at"),
                str("status"), time("created_at"), time("updated_at"));

        // ---------- v3 权限 / 审计 / 财务 ----------
        reg("users", "erp_users", "user_id", null,
                str("user_id"), str("username"), str("password_hash"), str("real_name"),
                str("role_id"), str("role_code"), str("data_scope"), str("manager_id"),
                str("dept"), str("status"), time("created_at"), time("updated_at"));

        reg("operation_logs", "erp_operation_logs", "log_id", null,
                str("log_id"), str("module"), str("action"), str("permission_code"),
                str("target_id"), str("detail"), str("client_ip"), time("at"));

        reg("invoices", "erp_invoices", "invoice_id", null,
                str("invoice_id"), str("ref_type"), str("ref_id"), str("invoice_no"),
                str("title"), num("amount"), str("status"), str("issued_at"),
                time("created_at"), time("updated_at"));

        // ---------- v4.1.0 标准化库存(WMS 业界模型) ----------
        // 仓库主数据
        reg("warehouses", "erp_warehouses", "warehouse_id", null,
                str("warehouse_id"), str("code"), str("name"), str("type"), str("status"),
                str("address"), str("manager"), time("created_at"), time("updated_at"));

        // 库位主数据：仓库-库区-巷道-货架-层-位
        reg("locations", "erp_locations", "location_id", null,
                str("location_id"), str("warehouse_id"), str("warehouse"), str("code"),
                str("zone"), str("aisle"), str("rack"), str("level"), str("bin"),
                str("status"), num("capacity"), time("created_at"), time("updated_at"));

        // 批次台账：批次号 / 生产日期 / 效期 / 供应商 / 质量状态
        reg("inventory_batches", "erp_inventory_batches", "batch_id", null,
                str("batch_id"), str("batch_no"), str("product_id"), str("warehouse"),
                str("production_date"), str("expiry_date"), str("supplier"),
                str("quality_status"), num("qty"), time("created_at"), time("updated_at"));

        // 库存明细账：产品 × 仓库 × 库位 × 批次 粒度(唯一键见 schema.sql)
        // version 用于乐观锁；available = on_hand - reserved - frozen
        reg("inventory_items", "erp_inventory_items", "item_id", null,
                str("item_id"), str("product_id"), str("material_id"), str("product_name"),
                str("unit"), str("category"), str("warehouse"), str("location_id"),
                str("location_code"), str("batch_no"), str("expiry_date"),
                num("on_hand"), num("reserved"), num("in_transit"), num("frozen"),
                num("safety"), num("available"), num("version"), str("quality_status"),
                time("created_at"), time("updated_at"));

        // 库存事务流水：append-only 不可变账本，idempotency_key 幂等
        reg("inventory_transactions", "erp_inventory_transactions", "transaction_id", null,
                str("transaction_id"), str("idempotency_key"), str("biz_type"), str("biz_id"),
                str("action"), str("product_id"), str("warehouse"), str("location_code"),
                str("batch_no"), num("qty"), str("direction"), num("qty_before"),
                num("qty_after"), num("available_before"), num("available_after"),
                str("operator"), str("reason"), str("reversal_of"), time("occurred_at"));

        // 库存预留单：支持过期释放与部分核销
        reg("inventory_reservations", "erp_inventory_reservations", "reservation_id", null,
                str("reservation_id"), str("product_id"), str("warehouse"), str("location_code"),
                str("batch_no"), num("qty"), str("biz_type"), str("biz_id"), str("status"),
                time("expires_at"), time("created_at"), time("released_at"));

        // 盘点单 + 盘点明细
        reg("inventory_counts", "erp_inventory_counts", "count_id", null,
                str("count_id"), str("warehouse"), str("location_code"), str("status"),
                str("count_date"), str("operator"), str("remark"),
                time("created_at"), time("updated_at"));
        reg("inventory_count_lines", "erp_inventory_count_lines", "line_id", null,
                str("line_id"), str("count_id"), str("product_id"), str("location_code"),
                str("batch_no"), num("book_qty"), num("actual_qty"), num("difference"),
                str("status"), time("created_at"));

        // ---------- v4.1.0 硬件接入高可用扩展 ----------
        // 设备类型/协议能力注册表(数据驱动，替代硬编码 if-else)
        reg("device_types", "erp_device_types", "type_id", null,
                str("type_id"), str("code"), str("name"), str("category"),
                json("protocols"), json("capabilities"), str("description"), time("created_at"));

        // 命令下发：异步命令 + ACK + 结果回填
        reg("device_commands", "erp_device_commands", "command_id", null,
                str("command_id"), str("device_id"), str("command"), json("params"),
                str("priority"), str("status"), time("issued_at"), time("acked_at"),
                json("result"), str("error"), time("created_at"));

        // 心跳记录：设备在线状态与延迟指标
        reg("device_heartbeats", "erp_device_heartbeats", "heartbeat_id", null,
                str("heartbeat_id"), str("device_id"), str("status"), num("latency_ms"),
                json("metrics"), time("occurred_at"));

        // ---------- v4.6.0 MES 生产执行模块 ----------
        // 项目管理
        reg("projects", "erp_projects", "project_id", null,
                str("project_id"), str("project_no"), str("name"), str("customer_id"),
                str("manager"), str("status"), str("start_date"), str("end_date"),
                str("description"), time("created_at"), time("updated_at"));
        // 工艺路线
        reg("routings", "erp_routings", "routing_id", null,
                str("routing_id"), str("code"), str("name"), str("product_id"),
                str("status"), str("description"), time("created_at"), time("updated_at"));
        // 工序定义
        reg("operations", "erp_operations", "operation_id", null,
                str("operation_id"), str("code"), str("name"), str("routing_id"),
                str("work_center"), num("seq"), num("standard_min"), str("status"),
                time("created_at"), time("updated_at"));
        // 生产任务（加工单下的子任务）
        reg("production_tasks", "erp_production_tasks", "task_id", null,
                str("task_id"), str("task_no"), str("workorder_id"), str("project_id"),
                str("product_id"), str("operation_id"), num("plan_qty"), num("actual_qty"),
                str("assignee"), str("status"), str("priority"), str("due_date"),
                time("created_at"), time("updated_at"));
        // 报工记录
        reg("work_reports", "erp_work_reports", "report_id", null,
                str("report_id"), str("task_id"), str("workorder_id"), str("operation_id"),
                str("operator"), num("qty"), num("hours"), str("quality_status"),
                str("device_id"), str("remark"), time("reported_at"), time("created_at"));
        // 外协加工
        reg("outsourcing", "erp_outsourcing", "outsourcing_id", null,
                str("outsourcing_id"), str("code"), str("workorder_id"), str("supplier"),
                str("process"), num("qty"), num("price"), str("status"),
                str("send_date"), str("return_date"), time("created_at"), time("updated_at"));
        // 成本分摊
        reg("cost_allocations", "erp_cost_allocations", "cost_id", null,
                str("cost_id"), str("workorder_id"), str("project_id"), str("cost_type"),
                num("amount"), str("allocation_rule"), str("remark"), time("created_at"));
        // 机台管理
        reg("machines", "erp_machines", "machine_id", null,
                str("machine_id"), str("code"), str("name"), str("type"), str("work_center"),
                str("status"), str("device_id"), num("capacity"), str("location"),
                time("created_at"), time("updated_at"));
        // 岗位安排
        reg("shift_assignments", "erp_shift_assignments", "assignment_id", null,
                str("assignment_id"), str("shift"), str("date"), str("machine_id"),
                str("employee_id"), str("role"), str("status"), time("created_at"));
        // 不良品记录
        reg("defects", "erp_defects", "defect_id", null,
                str("defect_id"), str("code"), str("workorder_id"), str("operation_id"),
                str("product_id"), num("qty"), str("defect_type"), str("severity"),
                str("handler"), str("status"), str("remark"), time("created_at"), time("updated_at"));
        // 工作日报
        reg("daily_reports", "erp_daily_reports", "report_id", null,
                str("report_id"), str("report_date"), str("workshop"), str("reporter"),
                num("plan_qty"), num("actual_qty"), num("qualified_qty"), num("defect_qty"),
                str("issues"), str("tomorrow_plan"), time("created_at"));
        // 工序附件
        reg("operation_attachments", "erp_operation_attachments", "attachment_id", null,
                str("attachment_id"), str("operation_id"), str("file_name"), str("file_url"),
                str("file_type"), num("file_size"), time("created_at"));
        // 预警中心
        reg("alerts", "erp_alerts", "alert_id", null,
                str("alert_id"), str("type"), str("level"), str("title"), str("content"),
                str("ref_type"), str("ref_id"), str("status"), str("handler"),
                time("created_at"), time("handled_at"));
        // ===== 50轮优化能力表（生成脚本维护）=====
        // 轮次优化：公司主数据
        reg("org_companies", "erp_org_companies", "org_companie_id", null,
                str("org_companie_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工厂主数据
        reg("org_plants", "erp_org_plants", "org_plant_id", null,
                str("org_plant_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：库存地点
        reg("storage_locations", "erp_storage_locations", "storage_location_id", null,
                str("storage_location_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：物料组
        reg("material_groups", "erp_material_groups", "material_group_id", null,
                str("material_group_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：物料主数据
        reg("item_masters", "erp_item_masters", "item_master_id", null,
                str("item_master_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：计量单位
        reg("uoms", "erp_uoms", "uom_id", null,
                str("uom_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：单位换算
        reg("item_uom_conversions", "erp_item_uom_conversions", "item_uom_conversion_id", null,
                str("item_uom_conversion_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工厂日历
        reg("work_calendars", "erp_work_calendars", "work_calendar_id", null,
                str("work_calendar_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：班次定义
        reg("shift_definitions", "erp_shift_definitions", "shift_definition_id", null,
                str("shift_definition_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工作中心
        reg("work_centers", "erp_work_centers", "work_center_id", null,
                str("work_center_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工艺路线
        reg("routing_headers", "erp_routing_headers", "routing_header_id", null,
                str("routing_header_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工艺工序
        reg("routing_operations", "erp_routing_operations", "routing_operation_id", null,
                str("routing_operation_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：BOM版本
        reg("bom_versions", "erp_bom_versions", "bom_version_id", null,
                str("bom_version_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：BOM替代料
        reg("bom_substitutes", "erp_bom_substitutes", "bom_substitute_id", null,
                str("bom_substitute_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：价目表
        reg("price_lists", "erp_price_lists", "price_list_id", null,
                str("price_list_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：价目表行
        reg("price_list_items", "erp_price_list_items", "price_list_item_id", null,
                str("price_list_item_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：客户价格组
        reg("customer_price_groups", "erp_customer_price_groups", "customer_price_group_id", null,
                str("customer_price_group_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：ATP可承诺结果
        reg("atp_results", "erp_atp_results", "atp_result_id", null,
                str("atp_result_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：库存预留
        reg("reservations", "erp_reservations", "reservation_id", null,
                str("reservation_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：信用检查记录
        reg("credit_checks", "erp_credit_checks", "credit_check_id", null,
                str("credit_check_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：销售订单版本
        reg("sales_order_revisions", "erp_sales_order_revisions", "sales_order_revision_id", null,
                str("sales_order_revision_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：MRP运行
        reg("mrp_runs", "erp_mrp_runs", "mrp_run_id", null,
                str("mrp_run_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：MRP净需求结果
        reg("mrp_results", "erp_mrp_results", "mrp_result_id", null,
                str("mrp_result_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：需求预测
        reg("demand_forecasts", "erp_demand_forecasts", "demand_forecast_id", null,
                str("demand_forecast_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：计划策略
        reg("planning_strategies", "erp_planning_strategies", "planning_strategie_id", null,
                str("planning_strategie_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：产能占用
        reg("capacity_reservations", "erp_capacity_reservations", "capacity_reservation_id", null,
                str("capacity_reservation_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：齐套检查结果
        reg("kit_check_results", "erp_kit_check_results", "kit_check_result_id", null,
                str("kit_check_result_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工单状态流转
        reg("work_order_status_transitions", "erp_work_order_status_transitions", "work_order_status_transition_id", null,
                str("work_order_status_transition_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工序派工
        reg("operation_dispatches", "erp_operation_dispatches", "operation_dispatche_id", null,
                str("operation_dispatche_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工序报工
        reg("operation_time_tickets", "erp_operation_time_tickets", "operation_time_ticket_id", null,
                str("operation_time_ticket_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工单领料
        reg("work_order_issues", "erp_work_order_issues", "work_order_issue_id", null,
                str("work_order_issue_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：工单退料
        reg("work_order_returns", "erp_work_order_returns", "work_order_return_id", null,
                str("work_order_return_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：在制品余额
        reg("wip_balances", "erp_wip_balances", "wip_balance_id", null,
                str("wip_balance_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：批次谱系
        reg("batch_genealogies", "erp_batch_genealogies", "batch_genealogie_id", null,
                str("batch_genealogie_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：检验放行钩子
        reg("inspection_gates", "erp_inspection_gates", "inspection_gate_id", null,
                str("inspection_gate_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：返工单
        reg("rework_orders", "erp_rework_orders", "rework_order_id", null,
                str("rework_order_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：设备台账
        reg("equipment", "erp_equipment", "equipment_id", null,
                str("equipment_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：保养计划
        reg("maintenance_plans", "erp_maintenance_plans", "maintenance_plan_id", null,
                str("maintenance_plan_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：保养工单
        reg("maintenance_orders", "erp_maintenance_orders", "maintenance_order_id", null,
                str("maintenance_order_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：OEE记录
        reg("oee_records", "erp_oee_records", "oee_record_id", null,
                str("oee_record_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：OEE损失原因
        reg("oee_loss_reasons", "erp_oee_loss_reasons", "oee_loss_reason_id", null,
                str("oee_loss_reason_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：上架规则
        reg("putaway_rules", "erp_putaway_rules", "putaway_rule_id", null,
                str("putaway_rule_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：拣货波次
        reg("pick_waves", "erp_pick_waves", "pick_wave_id", null,
                str("pick_wave_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：拣货任务
        reg("pick_tasks", "erp_pick_tasks", "pick_task_id", null,
                str("pick_task_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：补货任务
        reg("replenishment_tasks", "erp_replenishment_tasks", "replenishment_task_id", null,
                str("replenishment_task_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：库存状态变更
        reg("stock_status_changes", "erp_stock_status_changes", "stock_status_change_id", null,
                str("stock_status_change_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：循环盘点计划
        reg("cycle_count_plans", "erp_cycle_count_plans", "cycle_count_plan_id", null,
                str("cycle_count_plan_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：库龄快照
        reg("inventory_age_snapshots", "erp_inventory_age_snapshots", "inventory_age_snapshot_id", null,
                str("inventory_age_snapshot_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：会计凭证
        reg("accounting_documents", "erp_accounting_documents", "accounting_document_id", null,
                str("accounting_document_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：库存科目映射
        reg("inventory_account_mappings", "erp_inventory_account_mappings", "inventory_account_mapping_id", null,
                str("inventory_account_mapping_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：检验计划
        reg("inspection_plans", "erp_inspection_plans", "inspection_plan_id", null,
                str("inspection_plan_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：检验特性
        reg("inspection_characteristics", "erp_inspection_characteristics", "inspection_characteristic_id", null,
                str("inspection_characteristic_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：抽样方案
        reg("sampling_schemes", "erp_sampling_schemes", "sampling_scheme_id", null,
                str("sampling_scheme_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：检验批
        reg("inspection_lots", "erp_inspection_lots", "inspection_lot_id", null,
                str("inspection_lot_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：检验结果
        reg("inspection_results", "erp_inspection_results", "inspection_result_id", null,
                str("inspection_result_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：成品放行
        reg("oqc_releases", "erp_oqc_releases", "oqc_release_id", null,
                str("oqc_release_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：不合格品报告
        reg("ncr_reports", "erp_ncr_reports", "ncr_report_id", null,
                str("ncr_report_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：CAPA措施
        reg("capa_actions", "erp_capa_actions", "capa_action_id", null,
                str("capa_action_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：SPC控制图
        reg("spc_control_charts", "erp_spc_control_charts", "spc_control_chart_id", null,
                str("spc_control_chart_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：供应商主数据
        reg("suppliers", "erp_suppliers", "supplier_id", null,
                str("supplier_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：供应商可供物料
        reg("supplier_items", "erp_supplier_items", "supplier_item_id", null,
                str("supplier_item_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：采购申请
        reg("purchase_requisitions", "erp_purchase_requisitions", "purchase_requisition_id", null,
                str("purchase_requisition_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：采购订单（复用上方领域表 purchase_orders/purchase_id，此处不再重复注册）
        // 轮次优化：收货单
        reg("goods_receipts", "erp_goods_receipts", "goods_receipt_id", null,
                str("goods_receipt_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：发票校验
        reg("invoice_receipts", "erp_invoice_receipts", "invoice_receipt_id", null,
                str("invoice_receipt_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：到货预警
        reg("purchase_advance_notices", "erp_purchase_advance_notices", "purchase_advance_notice_id", null,
                str("purchase_advance_notice_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：供应商绩效
        reg("supplier_scorecards", "erp_supplier_scorecards", "supplier_scorecard_id", null,
                str("supplier_scorecard_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：物料成本
        reg("item_costs", "erp_item_costs", "item_cost_id", null,
                str("item_cost_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：成本核算方法
        reg("costing_methods", "erp_costing_methods", "costing_method_id", null,
                str("costing_method_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：成本中心
        reg("cost_centers", "erp_cost_centers", "cost_center_id", null,
                str("cost_center_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：作业类型
        reg("activity_types", "erp_activity_types", "activity_type_id", null,
                str("activity_type_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：制造费用分摊
        reg("overhead_allocations", "erp_overhead_allocations", "overhead_allocation_id", null,
                str("overhead_allocation_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：毛利分析
        reg("profitability_analyses", "erp_profitability_analyses", "profitability_analyse_id", null,
                str("profitability_analyse_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：AI工具权限
        reg("ai_tool_permissions", "erp_ai_tool_permissions", "ai_tool_permission_id", null,
                str("ai_tool_permission_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：AI调用审计
        reg("ai_tool_audit", "erp_ai_tool_audit", "ai_tool_audit_id", null,
                str("ai_tool_audit_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：AI使用配额
        reg("ai_usage_quotas", "erp_ai_usage_quotas", "ai_usage_quota_id", null,
                str("ai_usage_quota_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：知识库访问策略
        reg("knowledge_access_policies", "erp_knowledge_access_policies", "knowledge_access_policie_id", null,
                str("knowledge_access_policie_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：通知中心
        reg("notifications", "erp_notifications", "notification_id", null,
                str("notification_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：导入任务
        reg("import_jobs", "erp_import_jobs", "import_job_id", null,
                str("import_job_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：审计日志
        reg("audit_log_views", "erp_audit_log_views", "audit_log_view_id", null,
                str("audit_log_view_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：多语言资源
        reg("i18n_resources", "erp_i18n_resources", "i18n_resource_id", null,
                str("i18n_resource_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：Webhook订阅
        reg("webhook_subscriptions", "erp_webhook_subscriptions", "webhook_subscription_id", null,
                str("webhook_subscription_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：事件外发
        reg("event_outboxes", "erp_event_outboxes", "event_outboxe_id", null,
                str("event_outboxe_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：单点登录配置
        reg("sso_configs", "erp_sso_configs", "sso_config_id", null,
                str("sso_config_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：开放平台密钥
        reg("api_keys", "erp_api_keys", "api_key_id", null,
                str("api_key_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
        // 轮次优化：条码采集
        reg("barcode_inputs", "erp_barcode_inputs", "barcode_input_id", null,
                str("barcode_input_id"), str("code"), str("name"), str("status"),
                num("qty"), num("amount"), str("ref_id"), str("ref_type"),
                str("plan_date"), str("owner"), num("round_no"),
                time("created_at"), time("updated_at"));
    }

    private TableSpecs() {}

    private static void reg(String logical, String physical, String keyField, String autoColumn, Column... cols) {
        List<Column> list = new ArrayList<Column>();
        Collections.addAll(list, cols);
        // 审计字段统一注入：所有业务表都记录创建人 / 修改人
        boolean hasCreator = false, hasUpdater = false;
        for (Column c : list) {
            if ("created_by".equals(c.field)) hasCreator = true;
            if ("updated_by".equals(c.field)) hasUpdater = true;
        }
        if (!hasCreator) list.add(str("created_by"));
        if (!hasUpdater) list.add(str("updated_by"));
        SPECS.put(logical, new TableSpec(logical, physical, keyField, autoColumn, list));
    }

    public static TableSpec of(String table) {
        TableSpec spec = SPECS.get(table);
        if (spec == null) throw new IllegalArgumentException("未注册的逻辑表：" + table);
        return spec;
    }

    public static boolean has(String table) {
        return SPECS.containsKey(table);
    }

    public static List<String> names() {
        return new ArrayList<String>(SPECS.keySet());
    }

    /** 供 MySQL 建表/迁移使用：确认未遗漏任何声明列。 */
    public static String describe(String table) {
        TableSpec s = of(table);
        StringBuilder sb = new StringBuilder(s.physical).append('(');
        for (Column c : s.columns()) sb.append(c.field).append("->").append(c.column).append(" ");
        return sb.append(')').toString();
    }

}
