package com.ainative.erp.agent;

import com.ainative.erp.analytics.AnalyticsService;
import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.domain.DomainService;
import com.ainative.erp.hardware.HardwareService;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.pipeline.PipelineService;
import com.ainative.erp.security.AuthContext;
import com.ainative.erp.security.PermissionService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 助理工具注册中心（解耦层）。
 *
 * <p>核心思想：AI 助理（无论规则引擎还是真实 LLM Function Calling）只面向本注册中心暴露的
 * 统一工具协议 —— {@code {name, arguments}} 入参、{@code {ok, tool, result, error, request_id}} 出参；
 * 工具内部如何调用领域服务、REST 接口、硬件适配器，对 AI 完全透明。这样：</p>
 * <ul>
 *   <li>后端业务接口重构时，只需改本类的 invoke 映射，不改 AI 侧工具定义；</li>
 *   <li>新增工具只需在 TOOLS 目录声明 schema + 在 invoke 增加一个分支；</li>
 *   <li>真实 LLM 通过 {@link #catalog()} 得到 OpenAI 兼容的 function 定义，输出 tool_calls 即可。</li>
 * </ul>
 */
@Component
public class AgentToolRegistry {

    private final DomainService domain;
    private final HardwareService hardware;
    private final PipelineService pipeline;
    private final AnalyticsService analytics;
    private final PermissionService permissionService;
    private final RecordStore store;

    /** 工具目录条目：name / description / parameters(JSON Schema) / risk / domain / required_permission。 */
    private static final List<Map<String, Object>> TOOLS = buildCatalog();

    public AgentToolRegistry(DomainService domain, HardwareService hardware,
                             PipelineService pipeline, AnalyticsService analytics,
                             PermissionService permissionService, RecordStore store) {
        this.domain = domain;
        this.hardware = hardware;
        this.pipeline = pipeline;
        this.analytics = analytics;
        this.permissionService = permissionService;
        this.store = store;
    }

    // ------------------------------------------------------------------
    // 契约一：工具目录（供 AI 读取，等价于 OpenAI tools 参数）
    // ------------------------------------------------------------------

    /** 返回全部工具定义（AI 侧读取的"可调用能力清单"）。 */
    public List<Map<String, Object>> catalog() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> t : TOOLS) out.add(new LinkedHashMap<String, Object>(t));
        return out;
    }

    /** OpenAI / DeepSeek 兼容的 tools 数组（function calling 直接消费）。 */
    public List<Map<String, Object>> openAiTools() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> t : TOOLS) {
            out.add(Maps.of("type", "function", "function", Maps.of(
                    "name", t.get("name"),
                    "description", t.get("description"),
                    "parameters", t.get("parameters"))));
        }
        return out;
    }

    /**
     * 每个工具的「模型返回格式契约」：告诉 AI 调用某动作后，
     * 需要按什么字段结构返回（result_schema），以及 tool_calls 的输出示例。
     * 供用户在模型侧同步修改返回格式，实现 AI 执行与后端接口解耦。
     */
    public List<Map<String, Object>> actionContracts() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> t : TOOLS) {
            String name = String.valueOf(t.get("name"));
            Map<String, Object> schema = resultSchemaOf(name);
            out.add(Maps.of(
                    "name", name,
                    "domain", t.get("domain"),
                    "risk", t.get("risk"),
                    "arguments_schema", t.get("parameters"),
                    "result_schema", schema,
                    "tool_call_example", Maps.of(
                            "name", name,
                            "arguments", exampleArgsOf(name)),
                    "result_example", exampleResultOf(name),
                    "need_confirm", "high".equals(String.valueOf(t.get("risk"))),
                    "required_permission", t.get("required_permission")));
        }
        return out;
    }

    /** 完整调用契约：AI 侧据此构造 tool_calls 与回传结果。 */
    public Map<String, Object> invocationContract() {
        return Maps.of(
                "protocol", "OpenAI/火山方舟 Function Calling（tools + tool_calls）",
                "flow", new String[]{
                        "1. 首轮请求携带 tools=openai_tools，模型输出 tool_calls（name + arguments JSON）",
                        "2. 后端按 name 调 invoke 执行，高风险动作需 confirm=true（先向用户确认）",
                        "3. 将 invoke 返回的 result 作为 function_call_output 回灌模型，模型据此生成最终答复"},
                "tool_call_format", Maps.of(
                        "name", "工具名（见 action_contracts[].name）",
                        "arguments", "对象，字段严格符合 action_contracts[].arguments_schema.properties",
                        "required", "arguments_schema.required 中列出的字段必填"),
                "invoke_request", Maps.of("tool", "工具名", "arguments", "参数对象", "confirm", "高风险动作需为 true"),
                "invoke_response", Maps.of("ok", "bool 是否成功", "tool", "工具名", "result", "业务结果(见各工具 result_schema)",
                        "error", "错误信息", "request_id", "请求号", "elapsed_ms", "耗时毫秒"),
                "high_risk_tools_note", "risk=high 的工具（下单/完工/退货/采购收货/收款）必须先向用户确认，confirm=true 才会真正执行",
                "actions", actionContracts());
    }

    /** 各工具执行结果字段说明（result_schema）。 */
    private Map<String, Object> resultSchemaOf(String name) {
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        if ("query_stock".equals(name)) {
            f.put("product_id", "产品ID"); f.put("on_hand", "账面库存");
            f.put("reserved", "已预留"); f.put("available", "可用库存");
        } else if ("create_sales_order".equals(name)) {
            f.put("order_id", "销售单号"); f.put("status", "订单状态(已确认)");
            f.put("total_amount", "订单金额(分)"); f.put("items", "订单明细数组");
        } else if ("create_workorder".equals(name)) {
            f.put("workorder_id", "工单号"); f.put("product_id", "产品ID");
            f.put("qty", "数量"); f.put("status", "工单状态(待生产)");
        } else if ("complete_workorder".equals(name)) {
            f.put("workorder", "工单对象(状态已完工)"); f.put("inventory", "入库后库存");
            f.put("inbound", "入库单"); f.put("materials_deducted", "扣料条数");
        } else if ("return_order".equals(name)) {
            f.put("saga_id", "退货Saga号"); f.put("status", "completed");
            f.put("steps", "退货步骤数组"); f.put("inventory", "回补后库存");
        } else if ("purchase_receive".equals(name)) {
            f.put("purchase", "采购单(状态已收货)"); f.put("inventory", "入库后库存");
            f.put("ap_amount", "应付金额(分)");
        } else if ("receive_payment".equals(name)) {
            f.put("order_id", "订单号"); f.put("amount", "本次收款(分)");
            f.put("ar_id", "应收单号"); f.put("status", "订单最新状态");
            f.put("received_total", "累计已收(分)"); f.put("total", "应收总额(分)");
        } else if ("pipeline_list".equals(name)) {
            f.put("pipelines", "产线数组"); f.put("components", "组件库");
        } else if ("analytics_overview".equals(name)) {
            f.put("sales/production/inventory...", "各域统计数据");
        } else if ("hardware_scan".equals(name)) {
            f.put("device_id", "设备ID"); f.put("code", "条码"); f.put("result", "出入库处理结果");
        } else {
            f.put("result", "工具执行结果（数组或对象）");
        }
        return Maps.of("type", "object", "fields", f);
    }

    private Map<String, Object> exampleArgsOf(String name) {
        if ("query_stock".equals(name)) return Maps.of("product_id", "P001");
        if ("create_sales_order".equals(name)) return Maps.of("customer_id", "C001", "product_id", "P001",
                "qty", 100, "price", 26800, "delivery_date", "2026-12-31");
        if ("create_workorder".equals(name)) return Maps.of("product_id", "P001", "qty", 1000);
        if ("complete_workorder".equals(name)) return Maps.of("workorder_id", "WO001");
        if ("return_order".equals(name)) return Maps.of("order_id", "SO001", "qty", 10);
        if ("purchase_receive".equals(name)) return Maps.of("product_id", "M001", "qty", 100);
        if ("receive_payment".equals(name)) return Maps.of("order_id", "SO001", "amount", 26800);
        if ("hardware_scan".equals(name)) return Maps.of("device_id", "SCAN001", "code", "P001");
        return Maps.of();
    }

    private Map<String, Object> exampleResultOf(String name) {
        if ("query_stock".equals(name)) return Maps.of("product_id", "P001", "on_hand", 500,
                "reserved", 50, "available", 450);
        if ("create_sales_order".equals(name)) return Maps.of("order_id", "SO001", "status", "已确认",
                "total_amount", 2680000, "items", new ArrayList<Map<String, Object>>());
        if ("receive_payment".equals(name)) return Maps.of("order_id", "SO001", "amount", 26800,
                "ar_id", "AR001", "status", "部分回款", "received_total", 26800, "total", 2680000);
        return Maps.of("ok", true, "result", "（见 result_schema）");
    }

    /** 按名称查工具定义。 */
    public Map<String, Object> tool(String name) {
        for (Map<String, Object> t : TOOLS) if (name.equals(t.get("name"))) return t;
        return null;
    }

    /** 按角色白名单过滤的 OpenAI tools（角色化助理只暴露本专业工具）。 */
    public List<Map<String, Object>> openAiTools(List<String> allowedNames) {
        if (allowedNames == null || allowedNames.isEmpty()) return openAiTools();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> t : TOOLS) {
            if (!allowedNames.contains(String.valueOf(t.get("name")))) continue;
            out.add(Maps.of("type", "function", "function", Maps.of(
                    "name", t.get("name"),
                    "description", t.get("description"),
                    "parameters", t.get("parameters"))));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 契约二：统一调用入口（AI 只认这个，与后端接口解耦）
    // ------------------------------------------------------------------

    /**
     * 统一执行工具。
     *
     * @param toolName  工具名（见 catalog）
     * @param arguments 工具参数（对应 parameters schema）
     * @param confirmed 高风险动作是否已获用户确认
     * @return {ok, tool, result, error, request_id, elapsed_ms}
     */
    public Map<String, Object> invoke(String toolName, Map<String, Object> arguments, boolean confirmed) {
        return invoke(toolName, arguments, confirmed, null);
    }

    /**
     * 统一执行工具（带助理白名单门控）。
     *
     * @param allowedNames 当前助理允许的工具名；null/空表示不额外限制（兼容内部调用）
     */
    public Map<String, Object> invoke(String toolName, Map<String, Object> arguments, boolean confirmed,
                                      List<String> allowedNames) {
        String requestId = Ids.next("REQ");
        Map<String, Object> args = arguments == null ? Maps.of() : arguments;
        Map<String, Object> def = tool(toolName);
        if (def == null) {
            writeAudit(requestId, toolName, args, false, confirmed, "未知工具", false);
            return Maps.of("ok", false, "tool", toolName, "result", null,
                    "error", "未知工具：" + toolName, "request_id", requestId, "elapsed_ms", 0);
        }
        long start = System.currentTimeMillis();

        // 门控0：角色化助理工具白名单（防止直接调用接口绕过助理能力边界）
        if (allowedNames != null && !allowedNames.isEmpty() && !allowedNames.contains(toolName)) {
            String err = "当前助理不允许调用工具：" + toolName;
            writeAudit(requestId, toolName, args, false, confirmed, err, false);
            return Maps.of("ok", false, "tool", toolName, "result", null,
                    "error", err, "request_id", requestId, "elapsed_ms", 0);
        }
        // 门控1：权限硬校验（低权限用户无法调用高权限工具）
        String requiredPerm = str(def.get("required_permission"));
        if (!requiredPerm.isEmpty() && !permissionService.has(requiredPerm)) {
            String err = "无操作权限：" + requiredPerm + "（调用工具 " + toolName + " 被拒绝）";
            writeAudit(requestId, toolName, args, false, confirmed, err, false);
            return Maps.of("ok", false, "tool", toolName, "result", null,
                    "error", err, "request_id", requestId, "elapsed_ms", 0);
        }
        // 门控2：高风险写操作必须有 confirmed=true（防止 Registry 层绕过确认）
        if ("high".equals(str(def.get("risk"))) && !confirmed) {
            String err = "高风险工具 " + toolName + " 需人工确认后才能执行（confirmed=true）";
            writeAudit(requestId, toolName, args, false, false, err, false);
            return Maps.of("ok", false, "tool", toolName, "result", null,
                    "error", err, "request_id", requestId, "elapsed_ms", 0,
                    "need_confirm", true);
        }

        boolean ok = false;
        boolean executed = false;
        String error = "";
        try {
            Object result = dispatch(toolName, args, confirmed);
            executed = true;
            ok = true;
            return Maps.of("ok", true, "tool", toolName, "result", result, "error", "",
                    "request_id", requestId, "elapsed_ms", System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            executed = true;
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return Maps.of("ok", false, "tool", toolName, "result", null,
                    "error", error, "request_id", requestId, "elapsed_ms", System.currentTimeMillis() - start);
        } finally {
            writeAudit(requestId, toolName, args, ok, confirmed, error, executed);
        }
    }

    /** 写 AI 调用审计（让 ai_tool_audit 表产生真实数据）。 */
    private void writeAudit(String requestId, String tool, Map<String, Object> args,
                            boolean ok, boolean confirmed, String error, boolean executed) {
        try {
            Map<String, Object> row = Maps.of(
                    "ai_tool_audit_id", Ids.next("AIA"),
                    "name", "AI工具调用-" + tool,
                    "status", ok ? "成功" : "失败",
                    "ref_id", requestId, "ref_type", "AI_TOOL",
                    "extra", Maps.of("tool", tool, "arguments", args,
                            "operator", AuthContext.userId(), "role", AuthContext.roleCode(),
                            "confirmed", confirmed, "ok", ok, "executed", executed,
                            "error", error, "at", Ids.nowIso()));
            store.insert("ai_tool_audit", row);
        } catch (RuntimeException ignore) {
            // 审计写失败不影响主调用链
        }
    }

    /** 工具名 -> 后端领域服务/适配器的唯一映射点（解耦的关键收敛处）。 */
    @SuppressWarnings("unchecked")
    private Object dispatch(String tool, Map<String, Object> a, boolean confirmed) {
        if ("query_stock".equals(tool)) {
            Map<String, Object> stock = domain.queryStock(str(a.get("product_id")));
            return stock;
        }
        if ("create_sales_order".equals(tool)) {
            return domain.createOrder(str(a.get("customer_id")),
                    Collections.singletonList(Maps.of("product_id", str(a.get("product_id")),
                            "qty", num(a.get("qty")), "price", num(a.get("price")))),
                    str(a.get("delivery_date")), confirmed);
        }
        if ("create_workorder".equals(tool)) {
            return domain.createWorkOrder("", str(a.get("product_id")), (int) num(a.get("qty")));
        }
        if ("complete_workorder".equals(tool)) {
            return domain.completeWorkOrder(str(a.get("workorder_id")));
        }
        if ("return_order".equals(tool)) {
            return domain.returnOrder(str(a.get("order_id")), (int) num(a.get("qty")));
        }
        if ("purchase_receive".equals(tool)) {
            return domain.receivePurchase(Ids.next("PO"), str(a.get("product_id")), (int) num(a.get("qty")));
        }
        if ("receive_payment".equals(tool)) {
            return domain.receivePayment(str(a.get("order_id")), num(a.get("amount")));
        }
        if ("hardware_scan".equals(tool)) {
            return hardware.scan(str(a.get("device_id")), str(a.get("code")));
        }
        if ("sensor_tick".equals(tool)) {
            return hardware.tickAll();
        }
        if ("analytics_overview".equals(tool)) {
            return analytics.overview();
        }
        if ("pipeline_list".equals(tool)) {
            return Maps.of("pipelines", pipeline.list(), "components", pipeline.componentLibrary());
        }
        if ("list_customers".equals(tool)) {
            return permissionService.scopeRows(domain.listCustomers());
        }
        if ("list_products".equals(tool)) {
            return domain.listProducts();
        }
        if ("query_orders".equals(tool)) {
            return permissionService.scopeRows(domain.listOrders());
        }
        return Maps.of("note", "工具 " + tool + " 待实现", "args", a);
    }

    // ------------------------------------------------------------------
    // 工具目录定义（JSON Schema 草案）
    // ------------------------------------------------------------------

    private static List<Map<String, Object>> buildCatalog() {
        List<Map<String, Object>> tools = new ArrayList<Map<String, Object>>();
        tools.add(tool("query_stock", "查询指定产品的账面/预留/可用库存", "库存", "low",
                prop("product_id", "string", "产品ID，如 P001")));
        tools.add(tool("list_customers", "列出全部客户", "销售", "low"));
        tools.add(tool("list_products", "列出全部产品目录", "销售", "low"));
        tools.add(tool("query_orders", "查询销售订单列表", "销售", "low"));
        tools.add(tool("create_sales_order", "为客户下单（涉及库存与应收，需确认）", "销售", "high",
                prop("customer_id", "string", "客户ID"),
                prop("product_id", "string", "产品ID"),
                prop("qty", "integer", "销售数量"),
                prop("price", "number", "单价（分）"),
                prop("delivery_date", "string", "交期 YYYY-MM-DD")));
        tools.add(tool("create_workorder", "创建生产工单", "生产", "medium",
                prop("product_id", "string", "产品ID"),
                prop("qty", "integer", "生产数量")));
        tools.add(tool("complete_workorder", "工单完工入库（需确认）", "生产", "high",
                prop("workorder_id", "string", "工单ID")));
        tools.add(tool("return_order", "退货 Saga：库存回补+退款+订单标记（需确认）", "客服", "high",
                prop("order_id", "string", "订单ID"),
                prop("qty", "integer", "退货数量")));
        tools.add(tool("purchase_receive", "采购收货入库并生成应付（需确认）", "采购", "high",
                prop("product_id", "string", "物料ID"),
                prop("qty", "integer", "收货数量")));
        tools.add(tool("receive_payment", "登记销售回款（需确认）", "财务", "high",
                prop("order_id", "string", "订单ID"),
                prop("amount", "number", "回款金额（分）")));
        tools.add(tool("hardware_scan", "扫码枪触发出入库", "硬件", "medium",
                prop("device_id", "string", "设备ID"),
                prop("code", "string", "条码内容")));
        tools.add(tool("sensor_tick", "传感器采样并触发告警", "硬件", "low"));
        tools.add(tool("analytics_overview", "数据飞轮多维统计总览", "数据飞轮", "low"));
        tools.add(tool("pipeline_list", "查询产线与组件库", "生产", "low"));
        return tools;
    }

    private static Map<String, Object> tool(String name, String desc, String domain, String risk,
                                            Map<String, Object>... props) {
        Map<String, Object> properties = new LinkedHashMap<String, Object>();
        List<String> required = new ArrayList<String>();
        for (Map<String, Object> p : props) {
            String key = str(p.get("key"));
            Map<String, Object> schema = new LinkedHashMap<String, Object>();
            schema.put("type", p.get("type"));
            schema.put("description", p.get("description"));
            properties.put(key, schema);
            required.add(key);
        }
        return Maps.of("name", name, "description", desc, "domain", domain, "risk", risk,
                "required_permission", permissionOf(name),
                "parameters", Maps.of("type", "object", "properties", properties, "required", required));
    }

    /** 工具 -> 所需权限码：写操作按领域收紧到 :update/:create，查询类留空（登录即可调用）。 */
    private static String permissionOf(String name) {
        if ("create_sales_order".equals(name)) return "sales:order:create";
        if ("return_order".equals(name)) return "sales:order:update";
        if ("create_workorder".equals(name)) return "production:workorder:create";
        if ("complete_workorder".equals(name)) return "production:workorder:update";
        if ("purchase_receive".equals(name)) return "procurement:order:update";
        if ("receive_payment".equals(name)) return "finance:arap:create";
        if ("hardware_scan".equals(name) || "sensor_tick".equals(name)) return "hardware:device:update";
        return "";
    }

    private static Map<String, Object> prop(String key, String type, String desc) {
        return Maps.of("key", key, "type", type, "description", desc);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        try { return Long.parseLong(str(o)); } catch (NumberFormatException e) { return 0; }
    }
}
