package com.ainative.erp.agent;

import com.ainative.erp.analytics.AnalyticsService;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.domain.DomainService;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.hardware.HardwareService;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.pipeline.PipelineService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 主协调 Agent（AI Native 一等公民）：
 * 意图识别 → 计划生成 → 工具调用 → 确认门控 → trace 记录 → 事件发布。
 *
 * 四原则落地：
 * - 意图驱动：自然语言 → AgentPlan，而非固定菜单
 * - 事件即事实：每步执行发布 ai.* 事件进入事件存储
 * - 人在回路：高风险工具（钱/库存）强制二次确认
 * - 可观测可回放：request_id 贯穿，完整 trace 可查可回放
 */
@Service
public class AgentOrchestrator {
    private final IntentParser parser;
    private final DomainService domain;
    private final HardwareService hardware;
    private final PipelineService pipeline;
    private final AnalyticsService analytics;
    private final EventBus bus;
    private final RecordStore store;
    private final LlmClient llm;
    private final AgentToolRegistry registry;
    private final ObjectMapper mapper = new ObjectMapper();

    /** 会话级待确认计划（Confirmation Gate） */
    private final Map<String, Map<String, Object>> pendingPlans = new ConcurrentHashMap<String, Map<String, Object>>();

    /** SSE 推送使用守护线程池，避免异步写事件阻塞主请求线程。 */
    private static final ExecutorService SSE_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "agent-sse");
        t.setDaemon(true);
        return t;
    });

    public AgentOrchestrator(IntentParser parser, DomainService domain, HardwareService hardware,
                             PipelineService pipeline, AnalyticsService analytics, EventBus bus, RecordStore store,
                             LlmClient llm, AgentToolRegistry registry) {
        this.parser = parser;
        this.domain = domain;
        this.hardware = hardware;
        this.pipeline = pipeline;
        this.analytics = analytics;
        this.bus = bus;
        this.store = store;
        this.llm = llm;
        this.registry = registry;
    }

    /** 同步入口（兼容旧调用与 /api/v1/agent/chat）。 */
    public Map<String, Object> handle(String message, String sessionId) {
        return handle(message, sessionId, null);
    }

    /**
     * 带事件发射的主入口。emitter 为 null 时退化为同步调用；
     * SSE 接口传入 Consumer，逐步推送意图、计划、确认门控与工具执行过程。
     *
     * <p>v4.0.0：根据当前用户模型配置自动分流——真实配置走 LLM Function Calling，
     * 否则降级到规则引擎；无论哪条路径都持久化聊天记录。</p>
     */
    public Map<String, Object> handle(String message, String sessionId,
                                      Consumer<Map<String, Object>> emitter) {
        // 1. 持久化用户消息
        saveMessageQuietly(sessionId, "user", message, null, null);
        Map<String, Object> config = domain.activeModelConfig();
        Map<String, Object> result;
        boolean usedLlm = llm.isReal(config);
        try {
            result = usedLlm
                    ? handleWithLlm(message, sessionId, emitter, config)
                    : handleCore(message, sessionId, emitter);
        } catch (RuntimeException e) {
            // LLM 调用异常时降级到规则引擎，保证演示不中断；记录告警便于运维排查
            if (usedLlm) {
                org.slf4j.LoggerFactory.getLogger(AgentOrchestrator.class)
                        .warn("LLM 调用失败已降级到规则引擎: {}", e.getMessage());
                emit(emitter, "llm_fallback", Maps.of("reason", e.getMessage()));
                usedLlm = false;
                result = handleCore(message, sessionId, emitter);
            } else {
                throw e;
            }
        }
        // 2. 持久化助手回复
        saveMessageQuietly(sessionId, "assistant", str(result.get("message")),
                str(result.get("request_id")), str(result.get("intent")),
                Maps.of("used_llm", usedLlm, "confirmation_required", result.get("confirmation_required")));
        return result;
    }

    /** 保存聊天消息（不影响主流程，异常仅记录事件）。 */
    private void saveMessageQuietly(String sessionId, String role, String content,
                                    String requestId, String intent) {
        saveMessageQuietly(sessionId, role, content, requestId, intent, Maps.of());
    }

    private void saveMessageQuietly(String sessionId, String role, String content,
                                    String requestId, String intent, Map<String, Object> meta) {
        try {
            domain.saveChatMessage(sessionId, role, content, requestId, intent, meta);
        } catch (RuntimeException e) {
            // 聊天记录保存失败不影响对话主流程，但记录日志便于排查
            org.slf4j.LoggerFactory.getLogger(AgentOrchestrator.class)
                    .warn("保存聊天消息失败: role={}, err={}", role, e.getMessage());
        }
    }

    /** LLM Function Calling 路径：真实模型决定调用哪些工具，后端 registry 统一执行。 */
    private Map<String, Object> handleWithLlm(String message, String sessionId,
                                              Consumer<Map<String, Object>> emitter,
                                              Map<String, Object> config) {
        String requestId = Ids.next("REQ");
        String sid = sessionId == null ? "default" : sessionId;
        // v4.5 角色化助理：按配置里的 assistant_type 取专业 skill（system prompt + 工具白名单）
        String assistantType = String.valueOf(config.getOrDefault("assistant_type", AssistantSkills.GENERAL));
        Map<String, Object> skill = AssistantSkills.get(assistantType);
        String skillName = String.valueOf(skill.get("name"));
        emit(emitter, "run_start", Maps.of("request_id", requestId, "session_id", sid,
                "message", message, "assistant_type", assistantType, "assistant_name", skillName,
                "model", Maps.of("provider", config.get("provider"),
                        "model", config.get("model"), "mode", "llm_function_calling")));

        // 组装对话上下文：角色专业系统提示 + 最近历史 + 当前消息
        List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>();
        messages.add(Maps.of("role", "system", "content", AssistantSkills.systemPrompt(assistantType)));
        // 当前用户消息已在 handle 入口落库，history 已包含它；取最近 10 条作为上下文
        List<Map<String, Object>> history = domain.listChatMessages(sid);
        int from = Math.max(0, history.size() - 10);
        for (int i = from; i < history.size(); i++) {
            Map<String, Object> h = history.get(i);
            String role = str(h.get("role"));
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            messages.add(Maps.of("role", role, "content", str(h.get("content"))));
        }
        if (history.isEmpty()) {
            // 落库失败等异常情况：兜底补上当前消息
            messages.add(Maps.of("role", "user", "content", message));
        }

        List<Map<String, Object>> roleTools = registry.openAiTools(AssistantSkills.allowedTools(assistantType));
        // Dify 模式：注入会话 ID 供 conversation_id 延续；复制配置避免污染 store  tracked 行
        Map<String, Object> callConfig = config;
        if (llm.isDify(config)) {
            callConfig = new LinkedHashMap<String, Object>(config);
            callConfig.put("_session_id", sid);
        }
        Map<String, Object> response = llm.chat(callConfig, messages, roleTools);
        // v4.2：把模型返回的原始日志（模型/token/耗时/响应摘要）推送到前端展示
        Map<String, Object> modelLog = llm.responseLog(response, config);
        emit(emitter, "llm_log", Maps.of("phase", "request", "log", modelLog));
        List<Map<String, Object>> calls = llm.toolCalls(response);
        emit(emitter, "intent_parsed", Maps.of("intent", calls.isEmpty() ? "llm_answer" : "llm_tool_call",
                "tool_calls", calls));

        // 无 tool_calls：直接返回模型文本回复
        if (calls.isEmpty()) {
            String text = llm.assistantText(response);
            Map<String, Object> done = Maps.of("ok", true, "request_id", requestId, "intent", "llm_answer",
                    "confirmation_required", false, "plan", new ArrayList<Map<String, Object>>(),
                    "trace", new ArrayList<Map<String, Object>>(), "results", new ArrayList<Map<String, Object>>(),
                    "message", text.isEmpty() ? "（模型未返回内容）" : text, "used_llm", true,
                    "model_log", modelLog);
            emit(emitter, "done", done);
            store.upsert("agent_traces", "request_id", Maps.of("request_id", requestId,
                    "intent", "llm_answer", "status", "done", "steps",
                    java.util.Arrays.asList(traceStep(requestId, "llm_answer", str(config.get("provider")),
                            Maps.of("content", text)))));
            return done;
        }

        // 有 tool_calls：检查是否含高风险工具，需要确认门控
        boolean highRisk = false;
        for (Map<String, Object> call : calls) {
            Map<String, Object> def = registry.tool(str(call.get("name")));
            if (def != null && "high".equals(str(def.get("risk")))) highRisk = true;
        }
        String responseId = llm.responseId(response);
        if (highRisk) {
            // 存下 LLM 上下文（config / response_id / calls），确认后回填结果拿最终答复
            Map<String, Object> planRecord = Maps.of("request_id", requestId, "intent", "llm_tool_call",
                    "slots", Maps.of("tool_calls", calls), "steps", calls, "status", "created",
                    "llm_config", config, "response_id", responseId);
            pendingPlans.put(pendingKey(sid), planRecord);
            emit(emitter, "gate", Maps.of("request_id", requestId, "status", "waiting",
                    "reason", "高风险动作需确认", "tool_calls", calls));
            Map<String, Object> waiting = Maps.of("ok", true, "request_id", requestId,
                    "intent", "llm_tool_call", "confirmation_required", true,
                    "plan", calls, "trace", new ArrayList<Map<String, Object>>(),
                    "message", "已生成工具调用计划，涉及库存/资金，请确认后执行（回复“确认”）",
                    "tool_calls", calls, "used_llm", true, "model_log", modelLog);
            emit(emitter, "done", waiting);
            return waiting;
        }

        // 低风险：直接执行工具调用，再把结果回填给模型生成最终答复
        List<Map<String, Object>> results = executeLlmCalls(requestId, calls, true, emitter);
        String finalText = followUp(config, responseId, calls, results, emitter);
        Map<String, Object> done = Maps.of("ok", true, "request_id", requestId, "intent", "llm_tool_call",
                "confirmation_required", false, "plan", calls, "trace", new ArrayList<Map<String, Object>>(),
                "results", results, "message", finalText, "used_llm", true,
                "protocol", String.valueOf(modelLog.get("protocol")), "model_log", modelLog);
        emit(emitter, "done", done);
        return done;
    }

    /**
     * 工具执行后回填给模型生成最终答复（Responses API 两轮流程）。
     * Chat 协议保持兼容：不回填，用"已执行 N 个工具调用"作为结果。
     */
    private String followUp(Map<String, Object> config, String responseId, List<Map<String, Object>> calls,
                            List<Map<String, Object>> results, Consumer<Map<String, Object>> emitter) {
        if (!llm.isResponses(config) || responseId == null || responseId.isEmpty()) {
            return "已执行 " + results.size() + " 个工具调用";
        }
        try {
            List<Map<String, Object>> toolOutputs = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < calls.size() && i < results.size(); i++) {
                Map<String, Object> call = calls.get(i);
                Map<String, Object> res = results.get(i);
                toolOutputs.add(Maps.of("call_id", call.get("call_id") == null ? call.get("id") : call.get("call_id"),
                        "output", toJson(res.get("result"))));
            }
            Map<String, Object> second = llm.responses(config, null, null, responseId, toolOutputs);
            String text = llm.assistantText(second);
            emit(emitter, "llm_log", Maps.of("phase", "followup", "log", llm.responseLog(second, config)));
            emit(emitter, "llm_followup", Maps.of("response_id", llm.responseId(second),
                    "text", text.isEmpty() ? "（无总结）" : text));
            return text.isEmpty() ? "已执行 " + results.size() + " 个工具调用" : text;
        } catch (RuntimeException e) {
            emit(emitter, "llm_followup", Maps.of("error", e.getMessage()));
            return "已执行 " + results.size() + " 个工具调用（结果回填失败：" + e.getMessage() + "）";
        }
    }

    /** 执行 LLM 返回的一组 tool_calls（统一走 registry，解耦业务接口）。 */
    private List<Map<String, Object>> executeLlmCalls(String requestId, List<Map<String, Object>> calls,
                                                      boolean confirmed, Consumer<Map<String, Object>> emitter) {
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> call : calls) {
            String name = str(call.get("name"));
            @SuppressWarnings("unchecked")
            Map<String, Object> args = call.get("arguments") instanceof Map
                    ? (Map<String, Object>) call.get("arguments") : Maps.of();
            emit(emitter, "tool_start", Maps.of("request_id", requestId, "tool", name, "args", args));
            Map<String, Object> r = registry.invoke(name, args, confirmed);
            results.add(Maps.of("tool", name, "result", r.get("result"), "ok", r.get("ok"),
                    "error", r.get("error"), "elapsed_ms", r.get("elapsed_ms")));
            emit(emitter, "tool_end", Maps.of("request_id", requestId, "tool", name,
                    "status", Boolean.TRUE.equals(r.get("ok")) ? "done" : "failed", "result", r.get("result"),
                    "elapsed_ms", r.get("elapsed_ms")));
        }
        bus.publish("ai.llm.tools.executed", Maps.of("request_id", requestId, "count", calls.size()));
        bus.dispatchAll();
        return results;
    }

    /** 原规则引擎主流程（作为降级路径保留）。 */
    private Map<String, Object> handleCore(String message, String sessionId,
                                           Consumer<Map<String, Object>> emitter) {
        String requestId = Ids.next("REQ");
        String sid = sessionId == null ? "default" : sessionId;
        // 规则引擎模式：随 run_start 带出当前用户模型配置摘要（真实调用走 handleWithLlm）
        Map<String, Object> modelInfo = activeModelInfo();
        emit(emitter, "run_start", Maps.of("request_id", requestId, "session_id", sid,
                "message", message, "model", modelInfo));
        IntentParser.Intent intent = parser.parse(message);
        emit(emitter, "intent_parsed", Maps.of("intent", intent.name, "slots", intent.slots));

        // 确认门控：用户确认待执行计划
        if ("confirm".equals(intent.name)) {
            return confirmPending(sid, requestId, emitter);
        }

        // 生成计划
        List<Map<String, Object>> plan = parser.plan(intent);
        String planId = Ids.next("PLAN");
        Map<String, Object> planRecord = Maps.of("plan_id", planId, "request_id", requestId,
                "intent", intent.name, "slots", intent.slots, "steps", plan, "status", "created");

        // 判断是否高风险（下单/退货/采购/完工涉及钱和库存）
        boolean highRisk = containsAny(intent.name, "create_order", "return_order", "purchase", "complete_workorder");
        emit(emitter, "plan", Maps.of("request_id", requestId, "plan_id", planId,
                "steps", plan, "high_risk", highRisk));

        // trace：意图解析 + 计划生成
        List<Map<String, Object>> trace = new ArrayList<Map<String, Object>>();
        trace.add(traceStep(requestId, "intent_parsed", "AI 助理", Maps.of("intent", intent.name, "slots", intent.slots)));
        trace.add(traceStep(requestId, "plan_created", "AI 助理", Maps.of("plan_id", planId, "steps", plan.size())));

        // 发布 ai.plan.created 事件（事件即事实）
        bus.publish("ai.plan.created", Maps.of("request_id", requestId, "plan_id", planId,
                "intent", intent.name, "session_id", sid));

        if (highRisk) {
            pendingPlans.put(pendingKey(sid), planRecord);
            trace.add(traceStep(requestId, "confirmation_gate", "AI 助理", Maps.of("status", "waiting", "reason", "高风险动作需确认")));
            bus.publish("ai.confirmation.required", Maps.of("request_id", requestId, "plan_id", planId, "intent", intent.name));
            bus.dispatchAll();
            // 待确认计划也写入 trace（status=waiting），保证可观测可回放
            store.upsert("agent_traces", "request_id", Maps.of("request_id", requestId, "plan_id", planId,
                    "intent", intent.name, "slots", intent.slots, "steps", trace, "status", "waiting"));
            emit(emitter, "gate", Maps.of("request_id", requestId, "status", "waiting",
                    "reason", "高风险动作需确认", "plan_id", planId));
            Map<String, Object> waiting = Maps.of("ok", true, "request_id", requestId, "intent", intent.name,
                    "confirmation_required", true, "plan", plan, "trace", trace,
                    "message", "已生成计划，涉及库存/资金，请确认后执行（回复“确认”）");
            emit(emitter, "done", waiting);
            return waiting;
        }

        // 低风险：直接执行（非确认态）
        List<Map<String, Object>> results = executePlan(plan, intent, requestId, trace, false, emitter);
        bus.dispatchAll();
        Map<String, Object> agentTrace = Maps.of("request_id", requestId, "plan_id", planId,
                "intent", intent.name, "slots", intent.slots, "steps", trace, "status", "done");
        store.upsert("agent_traces", "request_id", agentTrace);

        Map<String, Object> finished = Maps.of("ok", true, "request_id", requestId, "intent", intent.name,
                "confirmation_required", false, "plan", plan, "trace", trace,
                "results", results, "message", "已执行 " + results.size() + " 个步骤");
        emit(emitter, "done", finished);
        return finished;
    }

    /** 确认并执行待定计划。 */
    private Map<String, Object> confirmPending(String sid, String requestId,
                                               Consumer<Map<String, Object>> emitter) {
        Map<String, Object> planRecord = pendingPlans.remove(pendingKey(sid));
        if (planRecord == null) {
            Map<String, Object> missing = Maps.of("ok", false, "request_id", requestId,
                    "message", "没有待确认的计划");
            emit(emitter, "error", Maps.of("message", "没有待确认的计划"));
            return missing;
        }
        String intentName = String.valueOf(planRecord.get("intent"));
        @SuppressWarnings("unchecked")
        Map<String, Object> slots = (Map<String, Object>) planRecord.get("slots");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> plan = (List<Map<String, Object>>) planRecord.get("steps");
        String rid = String.valueOf(planRecord.get("request_id"));

        List<Map<String, Object>> trace = new ArrayList<Map<String, Object>>();
        trace.add(traceStep(rid, "confirmation_gate", "AI 助理", Maps.of("status", "approved", "by", "user")));
        trace.add(traceStep(rid, "plan_executing", "AI 助理", Maps.of("plan_id", planRecord.get("plan_id"))));
        emit(emitter, "gate", Maps.of("request_id", rid, "status", "approved", "by", "user"));

        List<Map<String, Object>> results;
        String confirmMessage;
        if ("llm_tool_call".equals(intentName)) {
            // LLM 路径：tool_calls 格式，统一走 registry 执行
            results = executeLlmCalls(rid, plan, true, emitter);
            @SuppressWarnings("unchecked")
            Map<String, Object> llmConfig = planRecord.get("llm_config") instanceof Map
                    ? (Map<String, Object>) planRecord.get("llm_config") : null;
            String respId = str(planRecord.get("response_id"));
            confirmMessage = llmConfig == null
                    ? "已确认并执行 " + results.size() + " 个工具调用"
                    : followUp(llmConfig, respId, plan, results, emitter);
        } else {
            // 规则引擎路径：Intent plan 格式
            IntentParser.Intent intent = new IntentParser.Intent(intentName, slots);
            results = executePlan(plan, intent, rid, trace, true, emitter);
            confirmMessage = "已确认并执行 " + results.size() + " 个步骤";
        }

        bus.publish("ai.action.confirmed", Maps.of("request_id", rid, "plan_id", planRecord.get("plan_id"),
                "intent", intentName, "steps", results.size()));
        bus.dispatchAll();
        store.upsert("agent_traces", "request_id", Maps.of("request_id", rid, "plan_id", planRecord.get("plan_id"),
                "intent", intentName, "slots", slots, "steps", trace, "status", "done"));

        Map<String, Object> confirmed = Maps.of("ok", true, "request_id", rid, "intent", intentName,
                "confirmation_required", false, "plan", plan, "trace", trace, "results", results,
                "message", confirmMessage);
        emit(emitter, "done", confirmed);
        return confirmed;
    }

    /** 按计划逐步执行工具调用。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> executePlan(List<Map<String, Object>> plan, IntentParser.Intent intent,
                                                  String requestId, List<Map<String, Object>> trace,
                                                  boolean confirmed, Consumer<Map<String, Object>> emitter) {
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> step : plan) {
            String tool = String.valueOf(step.get("tool"));
            Map<String, Object> args = step.get("args") instanceof Map
                    ? (Map<String, Object>) step.get("args") : Maps.of();
            emit(emitter, "tool_start", Maps.of("request_id", requestId, "tool", tool,
                    "domain", step.get("domain"), "args", args));
            long start = System.currentTimeMillis();
            Object result;
            try {
                result = executeTool(tool, args, confirmed);
                step.put("status", "done");
            } catch (RuntimeException e) {
                result = Maps.of("error", e.getMessage());
                step.put("status", "failed");
            }
            long elapsed = System.currentTimeMillis() - start;
            results.add(Maps.of("tool", tool, "domain", step.get("domain"), "result", result, "elapsed_ms", elapsed));
            trace.add(traceStep(requestId, "tool_called", String.valueOf(step.get("domain")),
                    Maps.of("tool", tool, "args", args, "status", step.get("status"), "elapsed_ms", elapsed)));
            emit(emitter, "tool_end", Maps.of("request_id", requestId, "tool", tool,
                    "status", step.get("status"), "result", result, "elapsed_ms", elapsed));
        }
        return results;
    }

    /**
     * 待确认计划键必须带当前用户：旧实现只按 sessionId 存储，
     * 同一飞书群里任何成员回复“确认”都可能执行他人生成的高风险计划。
     */
    private static String pendingKey(String sessionId) {
        String uid = com.ainative.erp.security.AuthContext.userId();
        if (uid == null || uid.isEmpty()) uid = "U_SYSTEM";
        return uid + "::" + (sessionId == null ? "default" : sessionId);
    }

    /** 工具分发器：把 Agent 工具名映射到具体领域服务。 */
    @SuppressWarnings("unchecked")
    private Object executeTool(String tool, Map<String, Object> args, boolean confirmed) {
        switch (tool) {
            case "query_stock": {
                String pid = str(args.get("product_id"));
                Map<String, Object> stock = domain.queryStock(pid);
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> rows = (List<Map<String, Object>>) stock.get("rows");
                StringBuilder sb = new StringBuilder(pid == null || pid.isEmpty() ? "全量库存：" : "库存：");
                if (rows != null) {
                    for (Map<String, Object> r : rows) {
                        sb.append(r.get("product_id")).append("/").append(r.get("warehouse"))
                          .append("(").append(r.getOrDefault("category", "成品")).append(")")
                          .append(" 账面").append(r.get("on_hand"))
                          .append(" 预留").append(r.get("reserved")).append("；");
                    }
                }
                stock.put("summary", sb.toString());
                stock.put("available", stock.get("available"));
                return stock;
            }
            case "create_sales_order":
                return domain.createOrder(str(args.get("customer_id")),
                        Collections.singletonList(Maps.of("product_id", str(args.get("product_id")),
                                "qty", num(args.get("qty")), "price", num(args.get("price")))),
                        str(args.get("delivery_date")), confirmed);
            case "event_cascade":
                // createOrder(confirmed=true) 内部已发布并投递级联事件
                return Maps.of("note", confirmed ? "事件级联已触发" : "确认后触发", "done", confirmed);
            case "return_saga":
                return domain.returnOrder(str(args.get("order_id")), (int) num(args.get("qty")));
            case "purchase_receive":
                return domain.receivePurchase(Ids.next("PO"), str(args.get("product_id")), (int) num(args.get("qty")));
            case "create_workorder":
                return domain.createWorkOrder("", str(args.get("product_id")), (int) num(args.get("qty")));
            case "complete_workorder":
                return domain.completeWorkOrder(str(args.get("workorder_id")));
            case "hardware_scan":
                return hardware.scan(str(args.get("device_id")), str(args.get("code")));
            case "sensor_tick":
                return hardware.tickAll();
            case "analytics_overview":
                return analytics.overview();
            case "plan_visit":
                return Maps.of("customer", domain.customer(str(args.get("customer_id"))),
                        "suggest_date", "2026-11-27", "agenda", java.util.Arrays.asList("技术方案", "认证资料", "商务条款"));
            case "payment":
                return domain.receivePayment(str(args.get("order_id")), num(args.get("amount")));
            case "logistics":
                return Maps.of("orders", domain.listOrders(), "note", "物流跟踪数据");
            case "pipeline":
                return Maps.of("pipelines", pipeline.list(), "components", pipeline.componentLibrary());
            default:
                return Maps.of("note", "工具 " + tool + " 待实现", "args", args);
        }
    }

    /**
     * SSE 流式对话：异步执行完整 Agent 流程，逐步推送
     * run_start / intent_parsed / plan / gate / tool_start / tool_end / done / error。
     */
    public SseEmitter stream(String message, String sessionId) {
        SseEmitter emitter = new SseEmitter(300000L);
        // AuthContext 是 ThreadLocal：SSE 在异步线程执行，必须把当前请求用户快照带过去，
        // 否则 activeModelConfig() 按 SYSTEM 用户查不到配置，会错误地降级到规则引擎。
        final Map<String, Object> authSnapshot = com.ainative.erp.security.AuthContext.get();
        SSE_EXECUTOR.execute(() -> {
            try {
                com.ainative.erp.security.AuthContext.set(authSnapshot);
                emitter.send(SseEmitter.event().comment("connected"));
                handle(message, sessionId, event -> sendEvent(emitter, event));
                emitter.complete();
            } catch (Exception e) {
                Map<String, Object> error = Maps.of("event", "error", "at", Ids.nowIso(),
                        "data", Maps.of("message", e.getMessage() == null ? "内部错误" : e.getMessage()));
                try {
                    sendEvent(emitter, error);
                } catch (Exception ignored) { }
                emitter.completeWithError(e);
            } finally {
                com.ainative.erp.security.AuthContext.clear();
            }
        });
        return emitter;
    }

    /** 当前用户生效的模型配置摘要（不含 api_key 明文）。 */
    private Map<String, Object> activeModelInfo() {
        try {
            Map<String, Object> c = domain.activeModelConfig();
            if (c != null) {
                return Maps.of("provider", c.get("provider"), "model", c.get("model"),
                        "config_id", c.get("config_id"), "mode", llm.isReal(c) ? "llm" : "rules");
            }
        } catch (Exception ignored) { }
        return Maps.of("provider", "mock", "model", "mock-agent", "config_id", "", "mode", "rules");
    }

    private static void sendEvent(SseEmitter emitter, Map<String, Object> event) {
        try {
            String name = String.valueOf(event.get("event"));
            emitter.send(SseEmitter.event().name(name).data(event, MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            throw new IllegalStateException("SSE 推送失败", e);
        }
    }

    private static void emit(Consumer<Map<String, Object>> emitter, String type, Map<String, Object> data) {
        if (emitter == null) return;
        Map<String, Object> event = new LinkedHashMap<String, Object>();
        event.put("event", type);
        event.put("at", Ids.nowIso());
        event.put("data", data);
        try {
            emitter.accept(event);
        } catch (RuntimeException ignored) {
            // 客户端断开时不影响业务执行
        }
    }

    /** 高风险下单：确认后真正落单（覆盖预览步骤）。 */
    public Map<String, Object> confirmAndExecute(String sessionId) {
        // 兼容旧的 /copilot/confirm 调用：转发到 handle("确认")
        return handle("确认", sessionId);
    }

    /** 回放 trace：按 request_id 查询完整决策链。 */
    public Map<String, Object> trace(String requestId) {
        Map<String, Object> t = store.find("agent_traces", "request_id", requestId);
        if (t == null) {
            // 从事件存储里找
            List<Map<String, Object>> related = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> e : bus.listEvents()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> p = e.get("payload") instanceof Map ? (Map<String, Object>) e.get("payload") : Maps.of();
                if (requestId.equals(p.get("request_id"))) related.add(e);
            }
            return Maps.of("request_id", requestId, "found", false, "events", related);
        }
        return Maps.of("request_id", requestId, "found", true, "trace", t);
    }

    /** 列出所有 trace。 */
    public List<Map<String, Object>> listTraces() {
        return new ArrayList<Map<String, Object>>(store.rows("agent_traces"));
    }

    private Map<String, Object> traceStep(String requestId, String phase, String actor, Map<String, Object> detail) {
        return Maps.of("request_id", requestId, "phase", phase, "actor", actor,
                "detail", detail, "at", Ids.nowIso());
    }

    private static boolean containsAny(String s, String... keys) {
        for (String k : keys) if (s.equals(k)) return true;
        return false;
    }

    /** 对象转 JSON 字符串（失败时退化为 String.valueOf）。 */
    private String toJson(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        return 0;
    }
}
