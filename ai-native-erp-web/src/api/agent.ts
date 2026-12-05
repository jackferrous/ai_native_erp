import { api, getToken, handleUnauthorized } from './client';
import type { AgentChatResult, AgentEvent, ApiEnvelope } from '../types/api';

/** SSE 流式对话：逐帧解析 event/data 块并回调。 */
export async function streamChat(
  message: string,
  sessionId: string,
  onEvent: (event: AgentEvent) => void,
  signal?: AbortSignal
): Promise<void> {
  const token = getToken();
  // token 放在 JSON 请求体的 auth_token 字段（同时保留 header 兜底，兼容旧版本后端）。
  const response = await fetch('/api/v1/agent/chat/stream', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { 'X-Auth-Token': token } : {})
    },
    body: JSON.stringify({ text: message, session_id: sessionId, ...(token ? { auth_token: token } : {}) }),
    signal
  });
  // SSE 用原生 fetch，绕过了 api.request 的统一 401 处理；这里必须自行处理，
  // 否则令牌过期/后端重启后只报"SSE 连接失败：HTTP 401"，既不清理令牌也不跳登录。
  if (response.status === 401) {
    handleUnauthorized('SSE');
    throw new Error('登录已失效，请重新登录后再使用 AI 助手');
  }
  if (!response.ok || !response.body) {
    let detail = '';
    try { detail = (await response.text()).slice(0, 200); } catch { /* ignore */ }
    throw new Error(`SSE 连接失败：HTTP ${response.status}${detail ? ' · ' + detail : ''}`);
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder('utf-8');
  let buffer = '';

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const blocks = buffer.split('\n\n');
    buffer = blocks.pop() || '';
    for (const block of blocks) {
      const trimmed = block.trim();
      if (!trimmed || trimmed.startsWith(':')) continue; // 心跳注释
      let name = 'message';
      let payload = '';
      trimmed.split('\n').forEach((line) => {
        if (line.startsWith('event:')) name = line.slice(6).trim();
        if (line.startsWith('data:')) payload += line.slice(5).trim();
      });
      if (!payload) continue;
      try {
        onEvent(JSON.parse(payload) as AgentEvent);
      } catch {
        // 忽略非法帧，等待下一帧
      }
    }
  }
}

export function chatSync(message: string, sessionId: string): Promise<ApiEnvelope<AgentChatResult>> {
  return api.post<AgentChatResult>('/agent/chat', { text: message, session_id: sessionId });
}

export function confirmPlan(sessionId: string): Promise<ApiEnvelope<AgentChatResult>> {
  return api.post<AgentChatResult>('/agent/confirm', { session_id: sessionId });
}

export function fetchTraces(requestId?: string): Promise<ApiEnvelope<any>> {
  return api.get(requestId ? `/agent/traces?request_id=${encodeURIComponent(requestId)}` : '/agent/traces');
}

// --- v4.0.0：工具协议 + 聊天记录 ---

/** 工具目录（AI 可调用能力清单 + 统一调用协议）。 */
export function fetchAgentTools(): Promise<ApiEnvelope<any>> {
  return api.get('/agent/tools');
}

/** AI 动作返回格式契约：每个工具的入参/结果字段、tool_call 格式，供用户同步修改模型返回格式。 */
export function fetchAgentToolContract(): Promise<ApiEnvelope<any>> {
  return api.get('/agent/tools/contract');
}

/** 统一工具调用入口（与后端业务接口解耦）。 */
export function invokeTool(tool: string, arguments_: Record<string, any>, confirm = false): Promise<ApiEnvelope<any>> {
  return api.post('/agent/tools/invoke', { tool, arguments: arguments_, confirm });
}

/** 角色化助理类型目录（销售/生产/库存/采购/财务经理助手）。 */
export function fetchAssistants(): Promise<ApiEnvelope<any>> {
  return api.get('/agent/assistants');
}

/** 单个助理类型的完整 skill 定义。 */
export function fetchAssistantSkill(code: string): Promise<ApiEnvelope<any>> {
  return api.get(`/agent/assistants/${code}`);
}

/** 当前用户的会话列表。 */
export function fetchChatSessions(): Promise<ApiEnvelope<any>> {
  return api.get('/agent/chats?page=1&page_size=50');
}

/** 某会话的消息明细。 */
export function fetchChatMessages(sessionId: string): Promise<ApiEnvelope<any[]>> {
  return api.get(`/agent/chats/${encodeURIComponent(sessionId)}/messages`);
}

/** 删除会话。 */
export function deleteChatSession(sessionId: string): Promise<ApiEnvelope<any>> {
  return api.del(`/agent/chats/${encodeURIComponent(sessionId)}`);
}
