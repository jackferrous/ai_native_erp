package com.ainative.erp.agent;

import com.ainative.erp.common.Maps;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 角色化 AI 助理 Skill 定义（v4.5）。
 *
 * <p>按专业域区分 5 类经理助理 + 1 个通用助理。每个 skill 声明：
 * 角色名、专业定位、系统提示词（注入 LLM system message）、可用工具白名单（收紧 function calling 范围）、
 * 以及推荐问题。工具白名单来自 AgentToolRegistry 的目录，确保 AI 执行与后端接口解耦。</p>
 */
public final class AssistantSkills {

    public static final String GENERAL = "general";
    public static final String SALES = "sales_manager";
    public static final String PRODUCTION = "production_manager";
    public static final String INVENTORY = "inventory_manager";
    public static final String PROCUREMENT = "procurement_manager";
    public static final String FINANCE = "finance_manager";

    private static final Map<String, Map<String, Object>> SKILLS = build();

    private AssistantSkills() { }

    private static Map<String, Map<String, Object>> build() {
        Map<String, Map<String, Object>> m = new LinkedHashMap<String, Map<String, Object>>();

        m.put(GENERAL, skill(GENERAL, "通用助理", "全模块协调",
                "你是企业 AI Native ERP 的通用助理，熟悉销售、生产、库存、采购、财务全流程。"
                        + "根据用户请求选择工具调用；涉及库存/资金的动作必须先向用户确认。"
                        + "回答用简洁中文，先给结论再给关键数据。",
                new String[]{"query_stock", "list_customers", "list_products", "query_orders",
                        "create_sales_order", "create_workorder", "complete_workorder", "return_order",
                        "purchase_receive", "receive_payment", "analytics_overview", "pipeline_list"},
                new String[]{"帮我查一下整体经营情况", "最近有哪些销售订单", "查看数据飞轮总览"}));

        m.put(SALES, skill(SALES, "销售经理助手", "客户·报价·交期·回款",
                "你是资深销售经理助理，精通 B2B 车灯销售的客户需求挖掘、阶梯报价、交期评估与回款跟踪。"
                        + "回答要点：①报价按元展示、单价可保留 3 位小数，报价前先查产品阶梯价与库存可用量；"
                        + "②交期按产线排产+待排产+本次数量与日产量估算兜底日期，一条产线同时只产一种产品；"
                        + "③下单涉及库存预留与应收挂账，属于高风险动作必须先向用户确认；"
                        + "④客户手机号重复时要提示是否合并；⑤销售单进入已排产后禁止修改，变更走退货流程。"
                        + "始终用简洁中文回答，给出可直接执行的建议。",
                new String[]{"query_stock", "list_customers", "list_products", "query_orders",
                        "create_sales_order", "return_order", "receive_payment", "analytics_overview"},
                new String[]{"给客户报个价", "这个订单交期多久", "查一下客户列表", "登记一笔回款", "处理一笔退货"}));

        m.put(PRODUCTION, skill(PRODUCTION, "生产经理助手", "排产·工单·产能·完工",
                "你是资深生产经理助理，精通排产计划、工单管理、产线产能与完工入库。"
                        + "回答要点：①排产按小时产能计算，日产量÷每天工作小时=小时产量，一条产线一天可排多个任务；"
                        + "②一个产品可在多条产线生产时不平均分配，全部放到主产线；"
                        + "③新建工单必须选择支持该产品的流水线，数量为大于 1 的正整数；"
                        + "④工单进入排产后销售单锁定；⑤完工入库自动建成品库存并扣减 BOM 物料，缺料不阻塞但会记录缺口。"
                        + "排产甘特图色块宽度按生产小时/每天工作小时的产能占比显示。始终用简洁中文回答。",
                new String[]{"query_stock", "list_products", "create_workorder", "complete_workorder",
                        "pipeline_list", "analytics_overview"},
                new String[]{"帮我排产这批订单", "查看产线状态", "这个工单完工入库", "查一下产能情况"}));

        m.put(INVENTORY, skill(INVENTORY, "库存经理助手", "WMS·批次·预留·盘点",
                "你是资深库存/WMS 经理助理，精通库存明细账、批次 FEFO、预留冻结、安全库存与盘点。"
                        + "回答要点：①可用库存=账面-已预留-冻结；②所有出入库必须有事务流水与幂等键，可追溯；"
                        + "③低于安全库存要告警并建议补货；④成品首次入库自动建档；"
                        + "⑤产量数据仅在产线接入采集设备后可信显示，未接入时以工单任务为准。"
                        + "查询库存时用 query_stock 给出账面/预留/可用三个口径。始终用简洁中文回答。",
                new String[]{"query_stock", "list_products", "purchase_receive", "analytics_overview"},
                new String[]{"查一下产品库存", "哪些物料低于安全库存", "入库一批物料", "看看库存台账"}));

        m.put(PROCUREMENT, skill(PROCUREMENT, "采购经理助手", "供应商·采购·收货·应付",
                "你是资深采购经理助理，精通请购、采购订单、供应商管理与收货入库。"
                        + "回答要点：①生产缺料时自动生成采购单兜底；②采购收货入库必须做数量校验与幂等，"
                        + "已收货订单不可重复入库；③收货后生成应付挂账待付款；"
                        + "④采购单编码在列表按中文展示。始终用简洁中文回答，给出供应商与交期建议。",
                new String[]{"query_stock", "purchase_receive", "analytics_overview"},
                new String[]{"这批缺料需要采购吗", "采购收货入库", "查一下应付情况", "哪些物料要补货"}));

        m.put(FINANCE, skill(FINANCE, "财务经理助手", "应收·应付·回款·对账",
                "你是资深财务经理助理，精通应收应付、回款核销、复式记账与经营对账。"
                        + "回答要点：①销售额单确认时生成" + "待收款" + "应收挂账，实际收款只统计" + "已收款" + "状态，"
                        + "避免待收款挂账被误算为已收；②累计收款不得超过应收，退货退款不得超过原订单金额；"
                        + "③销售单已交割后部分回款进入部分回款、收齐进入已完成；"
                        + "④金额统一以元展示。收款属高风险动作，必须先向用户确认。始终用简洁中文回答。",
                new String[]{"query_orders", "receive_payment", "analytics_overview"},
                new String[]{"查一下应收账款", "登记一笔回款", "这个客户还欠多少", "看看经营汇总"}));

        return m;
    }

    private static Map<String, Object> skill(String code, String name, String specialty,
                                             String systemPrompt, String[] tools, String[] suggestions) {
        List<String> toolList = new ArrayList<String>(Arrays.asList(tools));
        return Maps.of("code", code, "name", name, "specialty", specialty,
                "system_prompt", systemPrompt, "tools", toolList,
                "suggestions", new ArrayList<String>(Arrays.asList(suggestions)));
    }

    /** 全部助理类型（供前端展示类型选择器）。 */
    public static List<Map<String, Object>> catalog() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, Map<String, Object>> e : SKILLS.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>(e.getValue());
            // 目录里不暴露完整 system prompt，只给摘要；详情走 /agent/assistants/{code}
            item.put("system_prompt", "（见专业配置）");
            out.add(item);
        }
        return out;
    }

    /** 按类型取 skill；未知类型回退通用。 */
    public static Map<String, Object> get(String code) {
        Map<String, Object> s = SKILLS.get(code == null ? GENERAL : code);
        return s == null ? SKILLS.get(GENERAL) : s;
    }

    /** 取该角色的 system prompt。 */
    public static String systemPrompt(String code) {
        return String.valueOf(get(code).get("system_prompt"));
    }

    /** 取该角色允许的工具白名单。 */
    public static List<String> allowedTools(String code) {
        Object tools = get(code).get("tools");
        if (tools instanceof List) return (List<String>) tools;
        return new ArrayList<String>();
    }

    /** 校验类型是否合法。 */
    public static boolean valid(String code) {
        return SKILLS.containsKey(code);
    }
}
