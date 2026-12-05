/** 与后端 /api/v1 契约一致的前端类型定义（参见 Java 项目 docs/openapi.yaml）。 */

export interface PageMeta {
  page: number;
  page_size: number;
  total: number;
  total_pages: number;
}

export interface ApiEnvelope<T = any> {
  code: string;
  message: string;
  request_id: string;
  data: T;
  meta?: PageMeta;
}

export interface PageData<T = any> {
  items: T[];
}

export type AgentEventName =
  | 'run_start'
  | 'intent_parsed'
  | 'plan'
  | 'gate'
  | 'tool_start'
  | 'tool_end'
  | 'done'
  | 'error'
  | 'llm_fallback'
  | 'llm_log';

export interface AgentEvent {
  event: AgentEventName;
  at: string;
  data: Record<string, any>;
}

export interface PlanStep {
  tool: string;
  domain?: string;
  args?: Record<string, any>;
  arguments?: Record<string, any>;
  risk?: string;
  status?: string;
}

export interface AgentPlan {
  plan_id: string;
  request_id?: string;
  steps: PlanStep[];
  high_risk?: boolean;
}

export interface AgentChatResult {
  ok: boolean;
  request_id: string;
  intent: string;
  confirmation_required: boolean;
  plan?: PlanStep[];
  trace?: Array<Record<string, any>>;
  results?: Array<Record<string, any>>;
  message?: string;
  model_log?: Record<string, any>;
}

export interface ThoughtItem {
  title: string;
  description: string;
  status?: 'pending' | 'success' | 'error';
}

export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  request_id?: string;
  plan?: PlanStep[];
  confirmationRequired?: boolean;
  thinking?: ThoughtItem[];
  loading?: boolean;
  results?: Array<Record<string, any>>;
  model?: { provider?: string; model?: string };
  modelLogs?: Array<{ phase?: string; log: Record<string, any> }>;
}

export interface ModuleDef {
  id: string;
  name: string;
  description?: string;
}
