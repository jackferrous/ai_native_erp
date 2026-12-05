package com.ainative.erp.opt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 50轮优化能力目录（生成脚本维护，勿手工修改）。 */
public final class OptimizationCatalog {
    private OptimizationCatalog() {}
    private static final List<Map<String, Object>> MODULES = new ArrayList<Map<String, Object>>();
    static {
        MODULES.add(row(1, "org_companies", "公司主数据", "org_companie_id", "COM"));
        MODULES.add(row(1, "org_plants", "工厂主数据", "org_plant_id", "PLT"));
        MODULES.add(row(1, "storage_locations", "库存地点", "storage_location_id", "LOC"));
        MODULES.add(row(2, "material_groups", "物料组", "material_group_id", "MGR"));
        MODULES.add(row(2, "item_masters", "物料主数据", "item_master_id", "ITM"));
        MODULES.add(row(3, "uoms", "计量单位", "uom_id", "UOM"));
        MODULES.add(row(3, "item_uom_conversions", "单位换算", "item_uom_conversion_id", "UCV"));
        MODULES.add(row(4, "work_calendars", "工厂日历", "work_calendar_id", "CAL"));
        MODULES.add(row(4, "shift_definitions", "班次定义", "shift_definition_id", "SFT"));
        MODULES.add(row(5, "work_centers", "工作中心", "work_center_id", "WKC"));
        MODULES.add(row(5, "routing_headers", "工艺路线", "routing_header_id", "RTH"));
        MODULES.add(row(5, "routing_operations", "工艺工序", "routing_operation_id", "RTO"));
        MODULES.add(row(6, "bom_versions", "BOM版本", "bom_version_id", "BMV"));
        MODULES.add(row(6, "bom_substitutes", "BOM替代料", "bom_substitute_id", "BMS"));
        MODULES.add(row(7, "price_lists", "价目表", "price_list_id", "PLH"));
        MODULES.add(row(7, "price_list_items", "价目表行", "price_list_item_id", "PLI"));
        MODULES.add(row(7, "customer_price_groups", "客户价格组", "customer_price_group_id", "CPG"));
        MODULES.add(row(8, "atp_results", "ATP可承诺结果", "atp_result_id", "ATP"));
        MODULES.add(row(8, "reservations", "库存预留", "reservation_id", "RSV"));
        MODULES.add(row(9, "credit_checks", "信用检查记录", "credit_check_id", "CRD"));
        MODULES.add(row(10, "sales_order_revisions", "销售订单版本", "sales_order_revision_id", "SOR"));
        MODULES.add(row(11, "mrp_runs", "MRP运行", "mrp_run_id", "MRP"));
        MODULES.add(row(11, "mrp_results", "MRP净需求结果", "mrp_result_id", "MRR"));
        MODULES.add(row(12, "demand_forecasts", "需求预测", "demand_forecast_id", "FCST"));
        MODULES.add(row(13, "planning_strategies", "计划策略", "planning_strategie_id", "PS"));
        MODULES.add(row(14, "capacity_reservations", "产能占用", "capacity_reservation_id", "CAP"));
        MODULES.add(row(15, "kit_check_results", "齐套检查结果", "kit_check_result_id", "KIT"));
        MODULES.add(row(16, "work_order_status_transitions", "工单状态流转", "work_order_status_transition_id", "WOT"));
        MODULES.add(row(17, "operation_dispatches", "工序派工", "operation_dispatche_id", "DSP"));
        MODULES.add(row(17, "operation_time_tickets", "工序报工", "operation_time_ticket_id", "TKT"));
        MODULES.add(row(18, "work_order_issues", "工单领料", "work_order_issue_id", "ISS"));
        MODULES.add(row(18, "work_order_returns", "工单退料", "work_order_return_id", "RET"));
        MODULES.add(row(19, "wip_balances", "在制品余额", "wip_balance_id", "WIP"));
        MODULES.add(row(20, "batch_genealogies", "批次谱系", "batch_genealogie_id", "GEN"));
        MODULES.add(row(21, "inspection_gates", "检验放行钩子", "inspection_gate_id", "GATE"));
        MODULES.add(row(22, "rework_orders", "返工单", "rework_order_id", "RWK"));
        MODULES.add(row(23, "equipment", "设备台账", "equipment_id", "EQP"));
        MODULES.add(row(23, "maintenance_plans", "保养计划", "maintenance_plan_id", "MTP"));
        MODULES.add(row(23, "maintenance_orders", "保养工单", "maintenance_order_id", "MTO"));
        MODULES.add(row(24, "oee_records", "OEE记录", "oee_record_id", "OEE"));
        MODULES.add(row(24, "oee_loss_reasons", "OEE损失原因", "oee_loss_reason_id", "OEL"));
        MODULES.add(row(25, "putaway_rules", "上架规则", "putaway_rule_id", "PUT"));
        MODULES.add(row(26, "pick_waves", "拣货波次", "pick_wave_id", "WAVE"));
        MODULES.add(row(26, "pick_tasks", "拣货任务", "pick_task_id", "PICK"));
        MODULES.add(row(27, "replenishment_tasks", "补货任务", "replenishment_task_id", "RPL"));
        MODULES.add(row(28, "stock_status_changes", "库存状态变更", "stock_status_change_id", "STC"));
        MODULES.add(row(29, "cycle_count_plans", "循环盘点计划", "cycle_count_plan_id", "CCP"));
        MODULES.add(row(30, "inventory_age_snapshots", "库龄快照", "inventory_age_snapshot_id", "IAS"));
        MODULES.add(row(31, "accounting_documents", "会计凭证", "accounting_document_id", "ACD"));
        MODULES.add(row(31, "inventory_account_mappings", "库存科目映射", "inventory_account_mapping_id", "IAM"));
        MODULES.add(row(32, "inspection_plans", "检验计划", "inspection_plan_id", "IPL"));
        MODULES.add(row(32, "inspection_characteristics", "检验特性", "inspection_characteristic_id", "ICH"));
        MODULES.add(row(32, "sampling_schemes", "抽样方案", "sampling_scheme_id", "SMP"));
        MODULES.add(row(33, "inspection_lots", "检验批", "inspection_lot_id", "ILT"));
        MODULES.add(row(34, "inspection_results", "检验结果", "inspection_result_id", "IRS"));
        MODULES.add(row(35, "oqc_releases", "成品放行", "oqc_release_id", "OQC"));
        MODULES.add(row(36, "ncr_reports", "不合格品报告", "ncr_report_id", "NCR"));
        MODULES.add(row(36, "capa_actions", "CAPA措施", "capa_action_id", "CAPA"));
        MODULES.add(row(37, "spc_control_charts", "SPC控制图", "spc_control_chart_id", "SPC"));
        MODULES.add(row(38, "suppliers", "供应商主数据", "supplier_id", "SUP"));
        MODULES.add(row(38, "supplier_items", "供应商可供物料", "supplier_item_id", "SIT"));
        MODULES.add(row(39, "purchase_requisitions", "采购申请", "purchase_requisition_id", "PR"));
        // purchase_orders 复用领域表（purchase_id 主键），不作为优化骨架重复注册
        MODULES.add(row(39, "goods_receipts", "收货单", "goods_receipt_id", "GR"));
        MODULES.add(row(39, "invoice_receipts", "发票校验", "invoice_receipt_id", "IR"));
        MODULES.add(row(40, "purchase_advance_notices", "到货预警", "purchase_advance_notice_id", "PAN"));
        MODULES.add(row(41, "supplier_scorecards", "供应商绩效", "supplier_scorecard_id", "SSC"));
        MODULES.add(row(42, "item_costs", "物料成本", "item_cost_id", "ICST"));
        MODULES.add(row(42, "costing_methods", "成本核算方法", "costing_method_id", "CM"));
        MODULES.add(row(43, "cost_centers", "成本中心", "cost_center_id", "CC"));
        MODULES.add(row(43, "activity_types", "作业类型", "activity_type_id", "ACT"));
        MODULES.add(row(43, "overhead_allocations", "制造费用分摊", "overhead_allocation_id", "OHA"));
        MODULES.add(row(44, "profitability_analyses", "毛利分析", "profitability_analyse_id", "PA"));
        MODULES.add(row(45, "ai_tool_permissions", "AI工具权限", "ai_tool_permission_id", "AIP"));
        MODULES.add(row(45, "ai_tool_audit", "AI调用审计", "ai_tool_audit_id", "AIA"));
        MODULES.add(row(46, "ai_usage_quotas", "AI使用配额", "ai_usage_quota_id", "AIQ"));
        MODULES.add(row(46, "knowledge_access_policies", "知识库访问策略", "knowledge_access_policie_id", "KAP"));
        MODULES.add(row(47, "notifications", "通知中心", "notification_id", "NTF"));
        MODULES.add(row(48, "import_jobs", "导入任务", "import_job_id", "IMP"));
        MODULES.add(row(48, "audit_log_views", "审计日志", "audit_log_view_id", "AUD"));
        MODULES.add(row(48, "i18n_resources", "多语言资源", "i18n_resource_id", "I18"));
        MODULES.add(row(49, "webhook_subscriptions", "Webhook订阅", "webhook_subscription_id", "WBH"));
        MODULES.add(row(49, "event_outboxes", "事件外发", "event_outboxe_id", "EVO"));
        MODULES.add(row(50, "sso_configs", "单点登录配置", "sso_config_id", "SSO"));
        MODULES.add(row(50, "api_keys", "开放平台密钥", "api_key_id", "AK"));
        MODULES.add(row(50, "barcode_inputs", "条码采集", "barcode_input_id", "BCI"));
    }
    public static List<Map<String, Object>> modules() { return MODULES; }
    public static Map<String, Object> find(String key) {
        for (Map<String, Object> m : MODULES) if (key.equals(m.get("key"))) return m;
        return null;
    }
    private static Map<String, Object> row(int round, String key, String label, String pk, String prefix) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("round", round); m.put("key", key); m.put("label", label);
        m.put("id_field", pk); m.put("prefix", prefix);
        m.put("table", "erp_" + key);
        return m;
    }
}
