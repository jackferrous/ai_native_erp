package com.ainative.erp.agent;

import com.ainative.erp.common.Maps;
import com.ainative.erp.security.AuthContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 大模型调用客户端（三协议）。
 *
 * <p>支持三种协议，由模型配置自动识别：</p>
 * <ul>
 *   <li><b>Dify API</b>（Chatflow / Workflow）：端点 {base_url}/chat-messages 或 /workflows/run，
 *       Authorization: Bearer app-xxx。识别条件：provider=dify 或 protocol=dify/dify-chat/dify-workflow。
 *       支持 blocking（JSON）与 streaming（SSE）两种响应模式；会话通过 conversation_id 延续。</li>
 *   <li><b>Responses API</b>（火山方舟 ARK）：端点 /api/v3/responses，
 *       input 为 [{type:message,role,content:[{type:input_text,text}]}]，
 *       tools 扁平 {type:function,name,description,parameters}，还支持内置工具如 web_search。
 *       响应 output[] 中 function_call / output_text；第二轮用 previous_response_id + function_call_output。
 *       识别条件：protocol=responses 或 provider=ark/volces/doubao 或 base_url 含 volces/responses。</li>
 *   <li><b>Chat Completions</b>（OpenAI/DeepSeek/Qwen/自定义兼容）：端点 /chat/completions，
 *       messages + 嵌套 function，响应 choices[0].message。</li>
 * </ul>
 * <p>mock provider 或调用失败时由上层 AgentOrchestrator 降级到规则引擎，不抛异常到前端。</p>
 */
@Component
public class LlmClient {

    private final ObjectMapper mapper = new ObjectMapper();

    /** 配置是否可用于真实调用。 */
    public boolean isReal(Map<String, Object> config) {
        if (config == null) return false;
        String provider = str(config.get("provider"));
        if (provider.isEmpty() || "mock".equalsIgnoreCase(provider)) return false;
        return !str(config.get("base_url")).isEmpty();
    }

    /** 是否使用 Dify API（Chatflow / Workflow）。 */
    public boolean isDify(Map<String, Object> config) {
        if (config == null) return false;
        String protocol = str(config.get("protocol")).toLowerCase();
        if ("dify".equals(protocol) || "dify-chat".equals(protocol) || "dify-workflow".equals(protocol)) return true;
        return "dify".equalsIgnoreCase(str(config.get("provider")));
    }

    /** 是否使用 Responses API 协议（火山方舟）。 */
    public boolean isResponses(Map<String, Object> config) {
        if (config == null) return false;
        if (isDify(config)) return false;
        String protocol = str(config.get("protocol")).toLowerCase();
        if ("responses".equals(protocol)) return true;
        if ("chat".equals(protocol)) return false;
        String provider = str(config.get("provider")).toLowerCase();
        if (provider.contains("ark") || provider.contains("volces") || provider.contains("doubao")) return true;
        String base = str(config.get("base_url")).toLowerCase();
        return base.contains("volces") || base.contains("/responses");
    }

    /**
     * 统一对话入口：按协议分流。
     *
     * @param config   模型配置
     * @param messages 对话消息 [{role, content}, ...]
     * @param tools    Chat 格式的 function 定义（Responses 模式会自动转成扁平格式）
     */
    public Map<String, Object> chat(Map<String, Object> config, List<Map<String, Object>> messages,
                                    List<Map<String, Object>> tools) {
        if (!isReal(config)) throw new IllegalStateException("模型未配置真实 base_url");
        if (isDify(config)) return difyChat(config, messages);
        return isResponses(config) ? responses(config, messages, tools, null, null)
                                   : chatCompletions(config, messages, tools);
    }

    // ==================================================================
    // Dify API（Chatflow / Workflow）
    // ==================================================================

    /** 会话 → Dify conversation_id，用于多轮对话上下文延续（进程内缓存）。 */
    private static final Map<String, String> DIFY_CONVERSATIONS = new ConcurrentHashMap<String, String>();

    /**
     * Dify 调用：取 ERP 对话中最后一条 user 消息作为本次 query，投递到用户配置的 Dify 应用。
     *
     * <p>Chatflow 走 /chat-messages（可用 conversation_id 延续多轮）；Workflow 走 /workflows/run。
     * Dify 应用内部已编排意图识别/知识库/HTTP 工具，因此此处不再传 ERP function tools。</p>
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> difyChat(Map<String, Object> config, List<Map<String, Object>> messages) {
        String base = str(config.get("base_url"));
        String key = str(config.get("api_key"));
        String appType = str(config.get("dify_app_type"));
        if (appType.isEmpty()) appType = "chat";
        String mode = str(config.get("dify_response_mode"));
        if (mode.isEmpty()) mode = "blocking";
        String queryVar = str(config.get("dify_query_var"));
        if (queryVar.isEmpty()) queryVar = "query";
        String sessionKey = str(config.get("_session_id"));
        // Dify user/conversation 必须按 ERP 用户隔离：旧实现只用 sessionId 做 key，
        // 两个用户复用同一 sessionId 会串到同一个 Dify conversation。
        String erpUser = AuthContext.userId();
        if (erpUser.isEmpty()) erpUser = "U_SYSTEM";
        String user = str(config.get("dify_user"));
        if (user.isEmpty()) user = erpUser;
        String cacheKey = erpUser + "::" + (sessionKey.isEmpty() ? user : sessionKey);

        // 最后一条 user 消息作为本次 query（历史上下文由 Dify conversation 自行维护）
        String query = "";
        if (messages != null) {
            for (int i = messages.size() - 1; i >= 0; i--) {
                Map<String, Object> m = messages.get(i);
                if ("user".equals(str(m.get("role")))) { query = str(m.get("content")); break; }
            }
        }
        Map<String, Object> inputs = parseJsonObject(str(config.get("dify_inputs")));
        inputs.put(queryVar, query);

        boolean workflow = "workflow".equalsIgnoreCase(appType) || "workflows".equalsIgnoreCase(appType);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        if (workflow) {
            body.put("inputs", inputs);
            body.put("user", user);
            body.put("response_mode", mode);
        } else {
            body.put("query", query);
            body.put("user", user);
            body.put("response_mode", mode);
            String convId = str(config.get("dify_conversation_id"));
            if (convId.isEmpty()) convId = str(DIFY_CONVERSATIONS.get(cacheKey));
            body.put("conversation_id", convId);
            body.put("inputs", inputs);
        }
        String url = difyUrl(base, workflow);
        Map<String, Object> response = "streaming".equalsIgnoreCase(mode)
                ? difyPostStream(url, key, body, workflow)
                : post(url, key, body);
        String conv = str(response.get("conversation_id"));
        if (!conv.isEmpty()) DIFY_CONVERSATIONS.put(cacheKey, conv);
        return response;
    }

    /** Dify base_url 补全端点；base_url 示例：http://127.0.0.1:8765/v1。 */
    private static String difyUrl(String base, boolean workflow) {
        String u = base.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (workflow) return u.endsWith("/workflows/run") ? u : u + "/workflows/run";
        return u.endsWith("/chat-messages") ? u : u + "/chat-messages";
    }

    /** 解析 dify_inputs（JSON 对象字符串），非法 JSON 时按空对象处理。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonObject(String json) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            Object parsed = mapper.readValue(json, Object.class);
            if (parsed instanceof Map) out.putAll((Map<String, Object>) parsed);
        } catch (Exception ignored) { }
        return out;
    }

    /** Dify streaming（SSE）响应：逐行解析 data 事件，拼成与 blocking 等价的结果对象。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> difyPostStream(String url, String key, Map<String, Object> body, boolean workflow) {
        String payload;
        try {
            payload = mapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException("请求序列化失败：" + e.getMessage());
        }
        HttpURLConnection conn = null;
        long start = System.currentTimeMillis();
        StringBuilder answer = new StringBuilder();
        StringBuilder raw = new StringBuilder();
        String convId = "", messageId = "", workflowRunId = "";
        Map<String, Object> lastOutputs = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "text/event-stream");
            if (!key.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + key);
            OutputStream os = conn.getOutputStream();
            os.write(payload.getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    in == null ? new java.io.ByteArrayInputStream(new byte[0]) : in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                if (raw.length() < 4000) raw.append(line).append('\n');
                String trimmed = line.trim();
                if (!trimmed.startsWith("data:")) continue;
                String data = trimmed.substring(5).trim();
                if (data.isEmpty() || "[DONE]".equals(data)) continue;
                Map<String, Object> event;
                try {
                    event = mapper.readValue(data, Map.class);
                } catch (Exception ignore) { continue; }
                if (convId.isEmpty() && event.get("conversation_id") != null) convId = str(event.get("conversation_id"));
                if (event.get("message_id") != null) messageId = str(event.get("message_id"));
                if (event.get("workflow_run_id") != null) workflowRunId = str(event.get("workflow_run_id"));
                String ev = str(event.get("event"));
                if ("message".equals(ev) || "agent_message".equals(ev)) {
                    answer.append(str(event.get("answer")));
                } else if ("workflow_finished".equals(ev)) {
                    Object dataObj = event.get("data");
                    if (dataObj instanceof Map) {
                        Map<String, Object> dm = (Map<String, Object>) dataObj;
                        if (dm.get("outputs") instanceof Map) lastOutputs = (Map<String, Object>) dm.get("outputs");
                        if (answer.length() == 0 && dm.get("answer") != null) answer.append(str(dm.get("answer")));
                    }
                }
            }
            r.close();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("Dify HTTP " + code + "：" + abbreviate(raw.toString(), 400));
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Dify 流式调用失败：" + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("answer", answer.toString());
        res.put("conversation_id", convId);
        res.put("message_id", messageId);
        res.put("workflow_run_id", workflowRunId);
        if (lastOutputs != null) res.put("outputs", lastOutputs);
        res.put("_elapsed_ms", System.currentTimeMillis() - start);
        res.put("_url", url);
        res.put("_raw", abbreviate(raw.toString(), 4000));
        return res;
    }

    /** Dify outputs 转文本：优先常见答案字段，否则拼接为「键：值」多行。 */
    @SuppressWarnings("unchecked")
    private String difyOutputsText(Map<String, Object> outputs) {
        if (outputs == null) return "";
        for (String k : new String[]{"answer", "text", "result", "output", "content", "response"}) {
            Object v = outputs.get(k);
            if (v == null) continue;
            if (v instanceof Map || v instanceof List) {
                try { return mapper.writeValueAsString(v); } catch (Exception ignore) { }
            }
            String s = str(v);
            if (!s.isEmpty()) return s;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : outputs.entrySet()) {
            Object v = e.getValue();
            String text;
            if (v instanceof Map || v instanceof List) {
                try { text = mapper.writeValueAsString(v); } catch (Exception ex) { text = str(v); }
            } else text = str(v);
            if (text.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getKey()).append("：").append(text);
        }
        return sb.toString();
    }

    // ==================================================================
    // Responses API（火山方舟）
    // ==================================================================

    /**
     * Responses API 调用。第一轮传 messages/tools；第二轮传 previous_response_id + toolOutputs。
     *
     * @param toolOutputs [{call_id, output}]，第二轮回填工具结果
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> responses(Map<String, Object> config, List<Map<String, Object>> messages,
                                         List<Map<String, Object>> tools,
                                         String previousResponseId, List<Map<String, Object>> toolOutputs) {
        String url = normalizeUrl(str(config.get("base_url")), true);
        String model = str(config.get("model"));
        String key = str(config.get("api_key"));

        Map<String, Object> body = new LinkedHashMap<String, Object>();
        if (!model.isEmpty()) body.put("model", model);
        if (previousResponseId != null && !previousResponseId.isEmpty()
                && toolOutputs != null && !toolOutputs.isEmpty()) {
            // 第二轮：回传工具执行结果
            body.put("previous_response_id", previousResponseId);
            List<Map<String, Object>> inputs = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> out : toolOutputs) {
                inputs.add(Maps.of("type", "function_call_output",
                        "call_id", str(out.get("call_id")),
                        "output", str(out.get("output"))));
            }
            body.put("input", inputs);
        } else {
            // 第一轮：系统/历史/当前消息 + 工具定义
            body.put("input", responsesInput(messages));
            List<Map<String, Object>> rTools = responsesTools(config, tools);
            if (!rTools.isEmpty()) body.put("tools", rTools);
            body.put("store", true);
        }
        try {
            return post(url, key, body);
        } catch (RuntimeException e) {
            // 内置工具未开通（如 ToolNotOpen / web search 未激活）时，自动去掉内置工具重试，
            // 保证对话不中断；业务函数工具仍保留。
            String msg = e.getMessage() == null ? "" : e.getMessage();
            boolean toolNotOpen = msg.contains("ToolNotOpen") || msg.contains("not activated")
                    || (msg.contains("404") && msg.contains("tool"));
            if (toolNotOpen && toolOutputs == null) {
                List<Map<String, Object>> plainTools = responsesTools(config, tools);
                List<Map<String, Object>> businessOnly = new ArrayList<Map<String, Object>>();
                for (Map<String, Object> t : plainTools) {
                    if ("function".equals(str(t.get("type")))) businessOnly.add(t);
                }
                Map<String, Object> retry = new LinkedHashMap<String, Object>(body);
                if (businessOnly.isEmpty()) retry.remove("tools");
                else retry.put("tools", businessOnly);
                return post(url, key, retry);
            }
            throw e;
        }
    }

    /** 把 [{role,content}] 转成 Responses 的 input 数组。 */
    private List<Map<String, Object>> responsesInput(List<Map<String, Object>> messages) {
        List<Map<String, Object>> input = new ArrayList<Map<String, Object>>();
        if (messages == null) return input;
        for (Map<String, Object> m : messages) {
            String role = str(m.get("role"));
            if (role.isEmpty()) role = "user";
            String text = str(m.get("content"));
            String type = "assistant".equals(role) ? "output_text" : "input_text";
            input.add(Maps.of("type", "message", "role", role,
                    "content", java.util.Arrays.asList(Maps.of("type", type, "text", text))));
        }
        return input;
    }

    /** 把 Chat 格式 tools 转成 Responses 扁平格式，并追加内置工具（如 web_search）。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> responsesTools(Map<String, Object> config, List<Map<String, Object>> tools) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (tools != null) {
            for (Map<String, Object> t : tools) {
                Object fnObj = t.get("function");
                if (fnObj instanceof Map) {
                    Map<String, Object> fn = (Map<String, Object>) fnObj;
                    out.add(Maps.of("type", "function", "name", fn.get("name"),
                            "description", fn.get("description"), "parameters", fn.get("parameters")));
                } else if ("function".equals(str(t.get("type")))) {
                    out.add(Maps.of("type", "function", "name", t.get("name"),
                            "description", t.get("description"), "parameters", t.get("parameters")));
                }
            }
        }
        // 内置工具：配置 builtin_tools（如 [{"type":"web_search","max_keyword":3}]）或 web_search=true
        Object builtin = config.get("builtin_tools");
        if (builtin instanceof List) {
            for (Object o : (List<Object>) builtin) if (o instanceof Map) out.add((Map<String, Object>) o);
        } else if (Boolean.TRUE.equals(config.get("web_search")) || "1".equals(str(config.get("web_search")))) {
            out.add(Maps.of("type", "web_search", "max_keyword", 3));
        }
        return out;
    }

    // ==================================================================
    // Chat Completions（OpenAI 兼容）
    // ==================================================================

    private Map<String, Object> chatCompletions(Map<String, Object> config, List<Map<String, Object>> messages,
                                                List<Map<String, Object>> tools) {
        String url = normalizeUrl(str(config.get("base_url")), false);
        String model = str(config.get("model"));
        String key = str(config.get("api_key"));
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("model", model.isEmpty() ? "gpt-4o-mini" : model);
        body.put("messages", messages);
        body.put("temperature", 0);
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }
        return post(url, key, body);
    }

    // ==================================================================
    // 统一响应解析（兼容两种协议）
    // ==================================================================

    /** 提取 assistant 文本：Dify=answer/data.outputs；Chat=choices[0].message.content；Responses=output[].content[].text。 */
    @SuppressWarnings("unchecked")
    public String assistantText(Map<String, Object> response) {
        if (response == null) return "";
        if (response.containsKey("answer")) return str(response.get("answer"));
        if (response.get("outputs") instanceof Map) {
            return difyOutputsText((Map<String, Object>) response.get("outputs"));
        }
        if (response.get("data") instanceof Map) {
            Map<String, Object> difyData = (Map<String, Object>) response.get("data");
            if (difyData.get("outputs") instanceof Map) {
                return difyOutputsText((Map<String, Object>) difyData.get("outputs"));
            }
            if (difyData.get("answer") != null) return str(difyData.get("answer"));
        }
        try {
            if (response.get("output") instanceof List) {
                StringBuilder sb = new StringBuilder();
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> output = (List<Map<String, Object>>) response.get("output");
                for (Map<String, Object> item : output) {
                    if (!"message".equals(str(item.get("type")))) continue;
                    Object contentObj = item.get("content");
                    if (!(contentObj instanceof List)) continue;
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> contents = (List<Map<String, Object>>) contentObj;
                    for (Map<String, Object> c : contents) {
                        String type = str(c.get("type"));
                        Object text = c.get("text");
                        if (text == null) text = c.get("content");
                        if (text != null && ("output_text".equals(type) || type.isEmpty())) sb.append(str(text));
                    }
                }
                return sb.toString();
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> choices = (List<Map<String, Object>>) response.get("choices");
            if (choices == null || choices.isEmpty()) return "";
            @SuppressWarnings("unchecked")
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            if (message == null) return "";
            Object content = message.get("content");
            return content == null ? "" : String.valueOf(content);
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 提取工具调用，统一为 [{id(call_id), name, arguments(Map)}]。
     * Responses=output[] 中 type=function_call；Chat=choices[0].message.tool_calls[]。
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> toolCalls(Map<String, Object> response) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (response == null) return out;
        try {
            if (response.get("output") instanceof List) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> items = (List<Map<String, Object>>) response.get("output");
                for (Map<String, Object> item : items) {
                    if (!"function_call".equals(str(item.get("type")))) continue;
                    String name = str(item.get("name"));
                    Map<String, Object> args = parseArgs(str(item.get("arguments")));
                    out.add(Maps.of("id", item.get("call_id") == null ? item.get("id") : item.get("call_id"),
                            "call_id", item.get("call_id"), "name", name, "arguments", args));
                }
                return out;
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> choices = (List<Map<String, Object>>) response.get("choices");
            if (choices == null || choices.isEmpty()) return out;
            @SuppressWarnings("unchecked")
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            if (message == null) return out;
            Object callsObj = message.get("tool_calls");
            if (!(callsObj instanceof List)) return out;
            for (Object o : (List<Object>) callsObj) {
                if (!(o instanceof Map)) continue;
                Map<String, Object> call = (Map<String, Object>) o;
                Map<String, Object> fn = call.get("function") instanceof Map
                        ? (Map<String, Object>) call.get("function") : Maps.of();
                out.add(Maps.of("id", call.get("id"), "name", str(fn.get("name")),
                        "arguments", parseArgs(str(fn.get("arguments")))));
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Responses 模式的 response id（用于第二轮 previous_response_id）。 */
    public String responseId(Map<String, Object> response) {
        return response == null ? "" : str(response.get("id"));
    }

    private Map<String, Object> parseArgs(String json) {
        if (json == null || json.isEmpty()) return Maps.of();
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = mapper.readValue(json, Map.class);
            return parsed;
        } catch (Exception ignored) { return Maps.of(); }
    }

    // ==================================================================
    // HTTP 底层
    // ==================================================================

    private Map<String, Object> post(String url, String key, Map<String, Object> body) {
        String payload;
        try {
            payload = mapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException("请求序列化失败：" + e.getMessage());
        }
        HttpURLConnection conn = null;
        long start = System.currentTimeMillis();
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (!key.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + key);
            OutputStream os = conn.getOutputStream();
            os.write(payload.getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String resp = readAll(in);
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("大模型 HTTP " + code + "：" + abbreviate(resp, 400));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> result = mapper.readValue(resp, Map.class);
            // 注入可展示的调用元数据（下划线前缀，供 responseLog 提取；不含密钥）
            result.put("_elapsed_ms", System.currentTimeMillis() - start);
            result.put("_url", url);
            result.put("_raw", abbreviate(resp, 4000));
            return result;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("大模型调用失败：" + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 从模型原始响应提取可展示的调用日志（不含 api_key）。
     * 供 AgentOrchestrator 通过 SSE 事件 llm_log 推送到前端展示。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> responseLog(Map<String, Object> response, Map<String, Object> config) {
        Map<String, Object> log = Maps.of();
        if (response == null || config == null) return log;
        boolean dify = isDify(config);
        String appType = str(config.get("dify_app_type"));
        if (appType.isEmpty()) appType = "chat";
        log.put("provider", str(config.get("provider")));
        String model = str(response.get("model")).isEmpty() ? str(config.get("model")) : str(response.get("model"));
        if (dify && model.isEmpty()) model = "dify-" + appType;
        log.put("model", model);
        log.put("protocol", dify ? "dify-" + appType : (isResponses(config) ? "responses" : "chat"));
        String responseId = str(response.get("id"));
        if (dify && responseId.isEmpty()) {
            responseId = str(response.get("message_id"));
            if (responseId.isEmpty()) responseId = str(response.get("workflow_run_id"));
        }
        log.put("response_id", responseId);
        Object statusObj = response.get("status");
        if (statusObj == null && response.get("data") instanceof Map) {
            statusObj = ((Map<String, Object>) response.get("data")).get("status");
        }
        log.put("status", str(statusObj));
        log.put("elapsed_ms", response.get("_elapsed_ms") == null ? 0 : response.get("_elapsed_ms"));
        log.put("endpoint", str(response.get("_url")));
        // token 用量：Responses=input_tokens/output_tokens；Chat=prompt_tokens/completion_tokens
        Object usageObj = response.get("usage");
        if (usageObj == null && response.get("data") instanceof Map) {
            usageObj = ((Map<String, Object>) response.get("data")).get("usage");
        }
        if (usageObj instanceof Map) {
            Map<String, Object> u = (Map<String, Object>) usageObj;
            log.put("input_tokens", u.get("input_tokens") == null ? u.get("prompt_tokens") : u.get("input_tokens"));
            log.put("output_tokens", u.get("output_tokens") == null ? u.get("completion_tokens") : u.get("output_tokens"));
            log.put("total_tokens", u.get("total_tokens"));
        }
        // 原始返回摘要与解析结果
        log.put("raw", str(response.get("_raw")));
        log.put("output_text", abbreviate(assistantText(response), 1200));
        log.put("tool_calls", toolCalls(response));
        return log;
    }

    private static String normalizeUrl(String base, boolean responses) {
        String u = base.trim();
        if (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (responses) {
            if (u.endsWith("/responses")) return u;
            return u + "/responses";
        }
        if (u.endsWith("/chat/completions")) return u;
        return u + "/chat/completions";
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    private static String abbreviate(String s, int max) {
        return s == null ? "" : (s.length() > max ? s.substring(0, max) + "…" : s);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
