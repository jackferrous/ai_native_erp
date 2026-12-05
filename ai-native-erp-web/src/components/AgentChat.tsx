import { useEffect, useMemo, useRef, useState } from 'react';
import { Bubble, Sender, ThoughtChain } from '@ant-design/x';
import {
  Avatar, Button, Card, Collapse, Drawer, Form, Input, Modal, Popconfirm, Select, Space, Switch, Table, Tabs, Tag, Typography, message
} from 'antd';
import type { AgentChatResult, AgentEvent, ChatMessage } from '../types/api';
import {
  confirmPlan, deleteChatSession, fetchAgentToolContract, fetchAgentTools, fetchAssistants,
  fetchChatMessages, fetchChatSessions, fetchTraces, streamChat
} from '../api/agent';
import { api } from '../api/client';
import { fieldLabel } from '../i18n/fields';
import { formatCellValue, translateEnum } from '../i18n/enums';
import { safeCellText } from './DataTablePage';

const { Text, Paragraph } = Typography;

const SUGGESTIONS = [
  '给 C001 下单 300 套 L5',
  '查看库存',
  '扫码入库 P001|50|in',
  '传感器监测',
  '查看数据飞轮'
];

/** 渲染 Agent 工具返回结果：结构化数据用表格，其余用 JSON 摘要。 */
function ResultView({ results }: { results?: Array<Record<string, any>> }) {
  if (!results || !results.length) return null;
  const blocks = results.map((r, i) => {
    const result = r.result;
    let table: React.ReactNode = null;
    if (result && typeof result === 'object') {
      const rows = Array.isArray(result.rows) ? result.rows : null;
      if (rows && rows.length) {
        const columns = Object.keys(rows[0])
          .filter((k) => !['extra', 'created_at', 'updated_at'].includes(k))
          .slice(0, 7)
          .map((k) => ({ title: fieldLabel(k), dataIndex: k, key: k, width: 110,
            render: (v: any, row: any) => formatCellValue(k, v, row) }));
        const keyFields = ['inspection_id', 'logistics_id', 'order_id', 'product_id', 'movement_id',
          'entry_id', 'ticket_id', 'employee_id', 'id'];
        const keyedRows = rows.map((row: any, idx: number) => ({
          ...row,
          __row_key: keyFields.map((k) => row[k]).find((v) => v !== undefined && v !== null) || `row-${idx}`
        }));
        table = <Table size="small" rowKey="__row_key" dataSource={keyedRows} columns={columns}
                       pagination={false} scroll={{ x: 'max-content' }} style={{ marginTop: 6 }} />;
      }
      if (!table) {
        const entries = Object.entries(result).filter(([, v]) => typeof v !== 'object' || Array.isArray(v));
        table = (
          <div style={{ marginTop: 6, fontSize: 12 }}>
            {entries.map(([k, v]) => (
              <Tag key={k} color="blue" style={{ marginBottom: 4 }}>
                {fieldLabel(k)}: {formatCellValue(k, v)}
              </Tag>
            ))}
          </div>
        );
      }
    }
    return (
      <div key={i} style={{ marginBottom: 10 }}>
        <Text type="secondary" style={{ fontSize: 12 }}>
          工具 {String(r.tool)} · {r.domain || '领域服务'} · {r.elapsed_ms}ms
        </Text>
        {table}
      </div>
    );
  });
  return <div style={{ margin: '8px 0' }}>{blocks}</div>;
}

/** 展示模型返回的原始日志：模型/协议/token/耗时/响应ID/原始返回摘要。 */
function ModelLogsView({ logs }: { logs?: Array<{ phase?: string; log: Record<string, any> }> }) {
  if (!logs || !logs.length) return null;
  const items = logs.map((entry, i) => {
    const log = entry.log || {};
    const tokens = [log.input_tokens != null && `输入 ${log.input_tokens}`,
                    log.output_tokens != null && `输出 ${log.output_tokens}`,
                    log.total_tokens != null && `合计 ${log.total_tokens}`].filter(Boolean).join(' · ');
    const calls = Array.isArray(log.tool_calls) ? log.tool_calls : [];
    return {
      key: String(i),
      label: (
        <Space size={4} wrap>
          <Text strong style={{ fontSize: 12 }}>模型返回日志 {i + 1}</Text>
          {log.phase && <Tag color="purple" style={{ fontSize: 10 }}>{entry.phase === 'followup' ? '结果回填' : '首次请求'}</Tag>}
          {log.model && <Tag color="blue" style={{ fontSize: 10 }}>{String(log.model)}</Tag>}
          <Tag style={{ fontSize: 10 }}>{String(log.protocol || '').toUpperCase()}</Tag>
          {log.elapsed_ms != null && <Text type="secondary" style={{ fontSize: 11 }}>{log.elapsed_ms}ms</Text>}
        </Space>
      ),
      children: (
        <div style={{ fontSize: 11, lineHeight: 1.7 }}>
          <div><Text type="secondary">端点：</Text><Text code>{log.endpoint || '-'}</Text></div>
          <div><Text type="secondary">响应ID：</Text><Text code>{log.response_id || '-'}</Text></div>
          {tokens && <div><Text type="secondary">Token：</Text>{tokens}</div>}
          {log.status && <div><Text type="secondary">状态：</Text>{translateEnum(log.status)}</div>}
          {calls.length > 0 && (
            <div style={{ marginTop: 4 }}>
              <Text type="secondary">模型决策的工具调用：</Text>
              {calls.map((c: any, j: number) => (
                <Tag key={j} color="cyan" style={{ fontSize: 10, marginTop: 2 }}>
                  {String(c.name || c.function?.name || 'tool')}
                </Tag>
              ))}
            </div>
          )}
          {log.output_text && (
            <div style={{ marginTop: 6 }}>
              <Text type="secondary">模型文本：</Text>
              <pre style={{ margin: '4px 0 0', padding: 8, background: '#f6f8fa', borderRadius: 4,
                            whiteSpace: 'pre-wrap', wordBreak: 'break-all', maxHeight: 160, overflow: 'auto' }}>
                {log.output_text}
              </pre>
            </div>
          )}
          {log.raw && (
            <div style={{ marginTop: 6 }}>
              <Text type="secondary">原始返回：</Text>
              <pre style={{ margin: '4px 0 0', padding: 8, background: '#1e293b', color: '#e2e8f0', borderRadius: 4,
                            whiteSpace: 'pre-wrap', wordBreak: 'break-all', maxHeight: 200, overflow: 'auto', fontSize: 10 }}>
                {log.raw}
              </pre>
            </div>
          )}
        </div>
      )
    };
  });
  return (
    <Collapse size="small" ghost style={{ margin: '8px 0' }}
      items={items} />
  );
}

function newSessionId() { return `web-${Date.now()}`; }

export default function AgentChat() {
  const [sessionId, setSessionId] = useState<string>(() => newSessionId());
  const [sessions, setSessions] = useState<any[]>([]);
  const [input, setInput] = useState('');
  const [loading, setLoading] = useState(false);
  const [messages, setMessages] = useState<ChatMessage[]>([
    {
      id: 'welcome',
      role: 'assistant',
      content: '我是 AI 助理。可下单、查库存、触发硬件、查看飞轮；涉及资金/库存的动作会先出计划并等待确认。对话已自动保存到历史会话。'
    }
  ]);
  const [traceOpen, setTraceOpen] = useState(false);
  const [traceData, setTraceData] = useState<any>(null);
  const [modelOpen, setModelOpen] = useState(false);
  const [modelForm] = Form.useForm();
  const [activeConfig, setActiveConfig] = useState<any>(null);
  // 条件显示 Dify 专用字段：表单未挂载时用已保存配置兜底
  const watchedProvider = Form.useWatch('provider', modelForm);
  const isDifyConfig = watchedProvider === 'dify'
    || (watchedProvider === undefined && activeConfig?.provider === 'dify');
  const [assistants, setAssistants] = useState<any[]>([]);
  const [assistantType, setAssistantType] = useState<string>('general');
  const [toolsOpen, setToolsOpen] = useState(false);
  const [toolsData, setToolsData] = useState<any>(null);
  const [contractData, setContractData] = useState<any>(null);
  const abortRef = useRef<AbortController | null>(null);

  /** 切换/新建/删除会话时中止旧 SSE，避免旧会话事件写入新会话消息列表。 */
  const abortCurrent = () => {
    if (abortRef.current) {
      try { abortRef.current.abort(); } catch { /* ignore */ }
      abortRef.current = null;
    }
  };

  useEffect(() => () => abortCurrent(), []);

  // 统一回填配置表单（含 Dify 字段默认值），供加载与打开弹窗复用
  const applyModelForm = (c: any) => {
    modelForm.setFieldsValue({
      config_id: c?.config_id,
      name: c?.name || '我的模型',
      provider: c?.provider || 'mock',
      model: c?.model || '',
      base_url: c?.base_url || '',
      api_key: c?.api_key || '',
      protocol: c?.protocol || 'auto',
      web_search: !!c?.web_search,
      assistant_type: c?.assistant_type || 'general',
      dify_app_type: c?.dify_app_type || 'chat',
      dify_query_var: c?.dify_query_var || 'query',
      dify_inputs: c?.dify_inputs || '',
      dify_user: c?.dify_user || '',
      dify_response_mode: c?.dify_response_mode || 'blocking',
      dify_conversation_id: c?.dify_conversation_id || ''
    });
    setAssistantType(c?.assistant_type || 'general');
  };

  // 加载当前用户模型配置（一人一条）
  const loadConfig = () => {
    api.get('/agent/models').then((r: any) => {
      const list = Array.isArray(r.data) ? r.data : (r.data?.items || []);
      setActiveConfig(list[0] || null);
      if (list[0]) applyModelForm(list[0]);
    }).catch(() => undefined);
  };

  // 加载角色化助理类型目录
  const loadAssistants = () => {
    fetchAssistants().then((r: any) => {
      setAssistants(r.data?.assistants || []);
    }).catch(() => undefined);
  };

  // 切换助理类型：保存到模型配置（角色决定专业 system prompt 与工具白名单）
  const switchAssistant = async (code: string) => {
    setAssistantType(code);
    try {
      await api.post('/agent/models', {
        config_id: activeConfig?.config_id || undefined,
        name: activeConfig?.name || '我的模型',
        provider: activeConfig?.provider || 'mock',
        model: activeConfig?.model || '',
        base_url: activeConfig?.base_url || '',
        api_key: activeConfig?.api_key || '',
        protocol: activeConfig?.protocol || 'auto',
        web_search: !!activeConfig?.web_search,
        dify_app_type: activeConfig?.dify_app_type || 'chat',
        dify_query_var: activeConfig?.dify_query_var || 'query',
        dify_inputs: activeConfig?.dify_inputs || '',
        dify_user: activeConfig?.dify_user || '',
        dify_response_mode: activeConfig?.dify_response_mode || 'blocking',
        dify_conversation_id: activeConfig?.dify_conversation_id || '',
        assistant_type: code
      });
      const sk = assistants.find((a) => a.code === code);
      message.success(`已切换为「${sk?.name || code}」，专业提示与工具集已更新`);
      loadConfig();
    } catch (e: any) {
      message.error(e.message || '切换助理类型失败');
    }
  };

  // 加载会话列表
  const loadSessions = () => {
    fetchChatSessions().then((r: any) => {
      const list = Array.isArray(r.data) ? r.data : (r.data?.items || []);
      setSessions(list);
    }).catch(() => undefined);
  };

  useEffect(() => { loadConfig(); loadSessions(); loadAssistants(); }, []);

  // 保存模型配置（覆盖式：每位用户只保留一条生效配置）
  const saveModel = async (values: any) => {
    try {
      await api.post('/agent/models', {
        config_id: values.config_id || undefined,
        name: values.name || '我的模型',
        provider: values.provider,
        model: values.model || '',
        base_url: values.base_url || '',
        api_key: values.api_key || '',
        protocol: values.protocol || 'auto',
        web_search: !!values.web_search,
        dify_app_type: values.dify_app_type || 'chat',
        dify_query_var: values.dify_query_var || 'query',
        dify_inputs: values.dify_inputs || '',
        dify_user: values.dify_user || '',
        dify_response_mode: values.dify_response_mode || 'blocking',
        dify_conversation_id: values.dify_conversation_id || '',
        assistant_type: values.assistant_type || assistantType || 'general'
      });
      message.success('模型配置已保存（旧配置已失效）');
      setModelOpen(false);
      loadConfig();
    } catch (e: any) {
      message.error(e.message || '保存失败');
    }
  };

  // 切换会话：加载历史消息
  const switchSession = async (sid: string) => {
    if (sid === sessionId) return;
    abortCurrent();
    setSessionId(sid);
    try {
      const res = await fetchChatMessages(sid);
      const history = (res.data || []).map((m: any, i: number) => ({
        id: m.message_id || `h-${i}`,
        role: m.role,
        content: m.content,
        request_id: m.request_id,
        intent: m.intent
      }));
      setMessages(history.length ? history : [{ id: 'welcome', role: 'assistant', content: '这是历史会话。' }]);
    } catch {
      setMessages([{ id: 'welcome', role: 'assistant', content: '这是历史会话。' }]);
    }
  };

  // 新建会话
  const createSession = () => {
    abortCurrent();
    const sid = newSessionId();
    setSessionId(sid);
    setMessages([{ id: 'welcome', role: 'assistant', content: '新会话已开始，请问需要什么帮助？' }]);
    loadSessions();
  };

  const removeSession = async (sid: string) => {
    try {
      await deleteChatSession(sid);
      message.success('会话已删除');
      if (sid === sessionId) { abortCurrent(); createSession(); }
      else loadSessions();
    } catch (e: any) {
      message.error(e.message || '删除失败');
    }
  };

  // 查看工具目录（含动作返回格式契约）
  const openTools = async () => {
    try {
      const [tools, contract] = await Promise.all([fetchAgentTools(), fetchAgentToolContract()]);
      setToolsData(tools.data);
      setContractData(contract.data);
      setToolsOpen(true);
    } catch (e: any) {
      message.error(e.message || '工具目录加载失败');
    }
  };

  const patchLast = (patch: (msg: ChatMessage) => ChatMessage) => {
    setMessages((prev) => {
      if (!prev.length) return prev;
      const next = prev.slice();
      next[next.length - 1] = patch(next[next.length - 1]);
      return next;
    });
  };

  const handleEvent = (frame: AgentEvent) => {
    const data = frame.data || {};
    switch (frame.event) {
      case 'run_start':
        patchLast((m) => ({ ...m, request_id: data.request_id, model: data.model }));
        break;
      case 'intent_parsed':
        patchLast((m) => ({
          ...m,
          thinking: [...(m.thinking || []), {
            title: '意图识别',
            description: `${data.intent}${data.tool_calls ? ' · ' + data.tool_calls.length + ' 个工具调用' : ''}`,
            status: 'success' as const
          }]
        }));
        break;
      case 'plan':
        patchLast((m) => ({ ...m, plan: data.steps || [] }));
        break;
      case 'gate':
        patchLast((m) => ({
          ...m,
          confirmationRequired: data.status === 'waiting',
          thinking: [...(m.thinking || []), {
            title: '确认门控',
            description: data.status === 'waiting' ? '高风险动作等待用户确认' : '用户已确认',
            status: (data.status === 'waiting' ? 'pending' : 'success') as 'pending' | 'success'
          }]
        }));
        break;
      case 'tool_start':
        patchLast((m) => ({
          ...m,
          thinking: [...(m.thinking || []), {
            title: `调用工具 · ${data.tool}`,
            description: `${data.domain || '领域服务'} · 执行中`,
            status: 'pending' as const
          }]
        }));
        break;
      case 'tool_end':
        patchLast((m) => {
          const thinking = (m.thinking || []).slice();
          for (let i = thinking.length - 1; i >= 0; i--) {
            if (thinking[i].status === 'pending' && thinking[i].title.startsWith('调用工具')) {
              thinking[i] = {
                ...thinking[i],
                status: data.status === 'failed' ? 'error' : 'success',
                description: `${translateEnum(data.status)} · ${data.elapsed_ms}ms`
              };
              break;
            }
          }
          return { ...m, thinking };
        });
        break;
      case 'llm_fallback':
        patchLast((m) => ({
          ...m,
          thinking: [...(m.thinking || []), {
            title: 'LLM 降级',
            description: `真实模型不可用，已切换规则引擎：${data.reason || ''}`,
            status: 'error' as const
          }]
        }));
        break;
      case 'llm_log':
        patchLast((m) => ({
          ...m,
          modelLogs: [...(m.modelLogs || []), { phase: data.phase, log: data.log || {} }]
        }));
        break;
      case 'done': {
        const result = data as AgentChatResult;
        patchLast((m) => ({
          ...m,
          content: result.message || '已执行完成',
          confirmationRequired: !!result.confirmation_required,
          request_id: result.request_id || m.request_id,
          results: result.results || m.results,
          modelLogs: result.model_log && !(m.modelLogs || []).length
            ? [{ phase: 'request', log: result.model_log }]
            : m.modelLogs,
          loading: false
        }));
        loadSessions(); // 刷新会话列表（标题/最后消息已更新）
        break;
      }
      case 'error':
        patchLast((m) => ({ ...m, content: `执行失败：${data.message}`, loading: false }));
        break;
      default:
        break;
    }
  };

  const handleSend = async (text: string) => {
    const messageText = (text || input).trim();
    if (!messageText || loading) return;
    setInput('');
    setLoading(true);
    setMessages((prev) => [
      ...prev,
      { id: `u-${Date.now()}`, role: 'user', content: messageText },
      { id: `a-${Date.now()}`, role: 'assistant', content: '正在思考…', loading: true, thinking: [] }
    ]);
    const controller = new AbortController();
    abortRef.current = controller;
    try {
      await streamChat(messageText, sessionId, handleEvent, controller.signal);
    } catch (e: any) {
      // 会话切换导致的主动取消不算失败，也不写回消息列表。
      if (e?.name !== 'AbortError' && !String(e?.message || '').includes('aborted')) {
        patchLast((m) => ({ ...m, content: `请求失败：${e?.message || e}`, loading: false }));
      }
    } finally {
      setLoading(false);
    }
  };

  const handleConfirm = async () => {
    setLoading(true);
    try {
      const res = await confirmPlan(sessionId);
      const result = res.data;
      setMessages((prev) => [
        ...prev,
        {
          id: `c-${Date.now()}`,
          role: 'assistant',
          content: result.message || '计划已确认执行',
          request_id: result.request_id,
          plan: result.plan,
          results: result.results
        }
      ]);
      loadSessions();
    } catch (e: any) {
      message.error(e?.message || '确认失败');
    } finally {
      setLoading(false);
    }
  };

  const openTrace = async (requestId?: string) => {
    try {
      const res = await fetchTraces(requestId);
      setTraceData(res.data);
      setTraceOpen(true);
    } catch (e: any) {
      message.error(e?.message || 'trace 查询失败');
    }
  };

  const bubbleItems = useMemo(
    () =>
      messages.map((m) => {
        // AI 回复靠左、用户发送靠右；显式 placement 避免依赖组件对 role 名称的默认值映射
        const isUser = m.role === 'user';
        return {
        role: m.role,
        placement: isUser ? 'end' : 'start',
        avatar: isUser
          ? <Avatar size="small" style={{ backgroundColor: '#1677ff' }}>我</Avatar>
          : <Avatar size="small" style={{ backgroundColor: '#52c41a' }}>AI</Avatar>,
        styles: {
          content: isUser
            ? { background: '#e6f4ff', color: '#1f1f1f' }
            : { background: '#f5f5f5', color: '#1f1f1f' }
        },
        content: (
          <div style={{ maxWidth: 720 }}>
            <Paragraph style={{ marginBottom: 8, whiteSpace: 'pre-wrap' }}>{m.content}</Paragraph>
            {!!m.plan?.length && (
              <ThoughtChain
                style={{ margin: '8px 0' }}
                items={m.plan.map((step, index) => ({
                  title: `${index + 1}. ${step.tool} · ${step.domain || '工具'}`,
                  description: `参数：${JSON.stringify(step.args || step.arguments || {})}`,
                  status: (step.status === 'failed' ? 'error' : step.status === 'done' ? 'success' : 'pending') as
                    | 'error'
                    | 'success'
                    | 'pending'
                }))}
              />
            )}
            {!!m.thinking?.length && (
              <ThoughtChain
                style={{ margin: '8px 0' }}
                items={m.thinking.map((t: any) => ({
                  title: t.title, description: t.description, status: t.status
                }))}
              />
            )}
            <ResultView results={m.results} />
            <ModelLogsView logs={m.modelLogs} />
            {m.confirmationRequired && (
              <Button type="primary" size="small" onClick={handleConfirm} loading={loading}>
                确认执行
              </Button>
            )}
            {m.request_id && (
              <>
                <Tag color="blue">{m.request_id}</Tag>
                <Button type="link" size="small" onClick={() => openTrace(m.request_id)}>
                  查看决策链
                </Button>
              </>
            )}
          </div>
        )
        };
      }),
    [messages, loading]
  );

  const isRealModel = activeConfig && activeConfig.provider && activeConfig.provider !== 'mock' && !!activeConfig.base_url;

  return (
    <div style={{ display: 'flex', gap: 12, height: 'calc(100vh - 160px)' }}>
      {/* 左侧：历史会话 + 模型配置 */}
      <div style={{ width: 220, flexShrink: 0, display: 'flex', flexDirection: 'column', gap: 8 }}>
        <Card size="small" title="历史会话" extra={<Button size="small" type="link" onClick={createSession}>新建</Button>}
              styles={{ body: { padding: 6, maxHeight: 300, overflow: 'auto' } }}>
          {sessions.map((s) => (
            <div key={s.session_id} style={{
              display: 'flex', alignItems: 'center', padding: '6px 8px', borderRadius: 4, cursor: 'pointer',
              background: s.session_id === sessionId ? '#e6f4ff' : 'transparent'
            }} onClick={() => switchSession(s.session_id)}>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontSize: 12, fontWeight: s.session_id === sessionId ? 600 : 400,
                              overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                  {s.title || s.session_id}
                </div>
                <div style={{ fontSize: 10, color: '#999', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                  {s.last_message || ''}
                </div>
              </div>
              <Popconfirm title="删除该会话？" onConfirm={(e) => { e?.stopPropagation(); removeSession(s.session_id); }}>
                <Button type="text" size="small" danger style={{ fontSize: 11 }}
                        onClick={(e) => e.stopPropagation()}>×</Button>
              </Popconfirm>
            </div>
          ))}
          {!sessions.length && <Text type="secondary" style={{ fontSize: 12, padding: 8 }}>暂无历史会话</Text>}
        </Card>
        <Card size="small" title="助理类型（角色化）" styles={{ body: { padding: 10 } }}>
          <Select
            size="small" style={{ width: '100%' }} value={assistantType}
            onChange={switchAssistant}
            options={assistants.map((a) => ({ label: a.name, value: a.code }))}
          />
          <div style={{ marginTop: 8 }}>
            <Tag color="blue" style={{ fontSize: 10 }}>
              {assistants.find((a) => a.code === assistantType)?.name || '通用助理'}
            </Tag>
            <Text type="secondary" style={{ fontSize: 10, marginLeft: 4 }}>
              {assistants.find((a) => a.code === assistantType)?.specialty || '全模块协调'}
            </Text>
          </div>
          <div style={{ marginTop: 6 }}>
            <Text type="secondary" style={{ fontSize: 10 }}>
              不同角色配置不同助理：专业提示词与可用工具集随类型切换。
            </Text>
          </div>
        </Card>
        <Card size="small" title="模型配置" styles={{ body: { padding: 10 } }}>
          <Text type="secondary" style={{ fontSize: 11 }}>
            当前模型：{activeConfig
              ? `${activeConfig.provider === 'mock' ? '本地规则引擎' : translateEnum(activeConfig.provider)}/${activeConfig.model || 'default'}`
              : '未配置（本地规则引擎）'}
          </Text>
          <div style={{ marginTop: 6 }}>
            <Tag color={isRealModel ? 'success' : 'default'} style={{ fontSize: 10 }}>
              {isRealModel ? '已接入大模型' : '本地规则引擎'}
            </Tag>
          </div>
          <div style={{ marginTop: 8, display: 'flex', flexDirection: 'column', gap: 4 }}>
            <Button size="small" onClick={() => {
              modelForm.resetFields();
              applyModelForm(activeConfig);
              setModelOpen(true);
            }}>{activeConfig ? '编辑配置' : '配置模型'}</Button>
            <Button size="small" onClick={openTools}>工具目录</Button>
          </div>
        </Card>
      </div>

      {/* 右侧：对话区 */}
      <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 12, minWidth: 0 }}>
        <div style={{ flex: 1, overflow: 'auto', paddingRight: 8 }}>
          <Bubble.List items={bubbleItems as any} />
        </div>
        <div>
          <Space size={[6, 6]} wrap style={{ marginBottom: 8 }}>
            {(assistants.find((a) => a.code === assistantType)?.suggestions || SUGGESTIONS).map((s: string) => (
              <Tag key={s} style={{ cursor: 'pointer' }} color="processing" onClick={() => handleSend(s)}>
                {s}
              </Tag>
            ))}
          </Space>
          <Sender
            value={input}
            onChange={setInput}
            onSubmit={handleSend}
            loading={loading}
            placeholder="输入指令，例如：给 C001 下单 300 套 L5"
            allowSpeech={false}
          />
          <Text type="secondary" style={{ fontSize: 12 }}>
            SSE 实时展示过程；高风险动作需确认。对话自动保存；模型配置按用户隔离，新配置自动替换旧配置。
          </Text>
        </div>
      </div>

      <Drawer title="Agent 决策链（trace）" open={traceOpen} width={640} onClose={() => setTraceOpen(false)}>
        <pre style={{ fontSize: 12, whiteSpace: 'pre-wrap' }}>{JSON.stringify(traceData, null, 2)}</pre>
      </Drawer>

      <Modal title="工具目录（AI 可调用能力 · 统一协议）" open={toolsOpen} onCancel={() => setToolsOpen(false)}
             footer={null} width={860}>
        <Tabs items={[
          {
            key: 'catalog', label: '能力清单', children: (
              <>
                <Paragraph type="secondary" style={{ fontSize: 12 }}>
                  统一调用入口：{toolsData?.protocol?.invoke || 'POST /api/v1/agent/tools/invoke'} ·
                  AI 只认工具名 + 参数，不直接依赖后端业务接口（解耦）。
                </Paragraph>
                <Table size="small" rowKey="name" pagination={false} scroll={{ y: 400 }}
                       dataSource={toolsData?.tools || []}
                       columns={[
                         { title: '工具名', dataIndex: 'name', width: 150 },
                         { title: '说明', dataIndex: 'description' },
                         { title: '领域', dataIndex: 'domain', width: 80 },
                         { title: '风险等级', dataIndex: 'risk', width: 70,
                           render: (v: string) => <Tag color={v === 'high' ? 'red' : v === 'medium' ? 'orange' : 'green'}>{translateEnum(v)}</Tag> }
                       ]} />
              </>
            )
          },
          {
            key: 'contract', label: '动作返回格式契约', children: (
              <>
                <Paragraph type="secondary" style={{ fontSize: 12 }}>
                  {contractData?.protocol || 'Function Calling'} · 模型按下方 tool_call 格式输出 name + arguments；
                  高风险动作需先确认（confirm=true）。请按 result_schema 同步修改模型返回格式。
                </Paragraph>
                <Table size="small" rowKey="name" pagination={false} scroll={{ y: 430 }}
                       dataSource={contractData?.actions || []}
                       expandable={{ expandedRowRender: (rec: any) => (
                         <div style={{ fontSize: 12, background: '#fafafa', padding: 8 }}>
                           <b>入参字段：</b>
                           {Object.keys(rec.arguments_schema?.properties || {}).map((k: string) => (
                             <div key={k}>· {k}（{rec.arguments_schema.properties[k].type}）：{rec.arguments_schema.properties[k].description}</div>
                           ))}
                           <div style={{ marginTop: 6 }}><b>返回字段（result_schema）：</b></div>
                           {Object.keys(rec.result_schema?.fields || {}).map((k: string) => (
                             <div key={k}>· {k}：{rec.result_schema.fields[k]}</div>
                           ))}
                           <div style={{ marginTop: 6 }}><b>tool_call 格式：</b> {JSON.stringify(rec.tool_call_example)}</div>
                           <div><b>结果格式：</b> {JSON.stringify(rec.result_example)}</div>
                         </div>
                       ) }}
                       columns={[
                         { title: '动作', dataIndex: 'name', width: 160 },
                         { title: '领域', dataIndex: 'domain', width: 80 },
                         { title: '需确认', dataIndex: 'need_confirm', width: 80,
                           render: (v: boolean) => v ? <Tag color="red">是</Tag> : <Tag color="green">否</Tag> },
                         { title: '返回字段', key: 'fields',
                           render: (_: any, rec: any) => Object.keys(rec.result_schema?.fields || {}).join('、') }
                       ]} />
              </>
            )
          }
        ]} />
      </Modal>

      <Modal title="我的模型配置（按用户保存，新配置自动使旧配置失效）"
             open={modelOpen} onCancel={() => setModelOpen(false)}
             onOk={() => modelForm.submit()} okText="保存" cancelText="取消" width={640} destroyOnHidden>
        <Form form={modelForm} layout="vertical" onFinish={saveModel}>
          <Form.Item name="config_id" hidden><Input /></Form.Item>
          <Form.Item name="assistant_type" label="助理类型" extra="决定专业提示词与可用工具集；也可在左侧「助理类型」卡片切换">
            <Select options={assistants.map((a) => ({ label: `${a.name}（${a.specialty}）`, value: a.code }))} />
          </Form.Item>
          <Form.Item name="name" label="配置名称"><Input placeholder="如 我的 DeepSeek / Dify 业务查询" /></Form.Item>
          <Form.Item name="provider" label="供应商" rules={[{ required: true, message: '请选择供应商' }]}>
            <Select options={[
              { label: '本地规则引擎（无需外部密钥）', value: 'mock' },
              { label: 'Dify（Chatflow / Workflow 应用）', value: 'dify' },
              { label: '火山方舟 ARK（Responses API）', value: 'ark' },
              { label: 'OpenAI', value: 'openai' },
              { label: 'DeepSeek', value: 'deepseek' },
              { label: '通义千问', value: 'qwen' },
              { label: '自定义 OpenAI 兼容', value: 'custom' }
            ]} />
          </Form.Item>
          <Form.Item name="protocol" label="调用协议" initialValue="auto" extra="Dify 选 dify；火山方舟选 responses；auto 按供应商/URL 自动识别">
            <Select options={[
              { label: '自动识别（推荐）', value: 'auto' },
              { label: 'Dify Chat Messages / Workflow Run', value: 'dify' },
              { label: 'Responses API（火山方舟 /responses）', value: 'responses' },
              { label: 'Chat Completions（OpenAI 兼容）', value: 'chat' }
            ]} />
          </Form.Item>
          <Form.Item name="model" label={isDifyConfig ? '应用显示名（可选，仅日志展示）' : '模型名'}>
            <Input placeholder={isDifyConfig ? '如 erp_business_query' : '如 deepseek-v4-1-flash-economy-261017 / gpt-4o'} />
          </Form.Item>
          <Form.Item name="base_url" label="接口根地址"
            extra={isDifyConfig
              ? 'Dify 应用 API 根地址，例如 http://127.0.0.1:8765/v1；系统自动补全 /chat-messages 或 /workflows/run'
              : '火山方舟：https://ark.cn-beijing.volces.com/api/v3；留空则使用规则引擎'}>
            <Input placeholder={isDifyConfig ? 'http://127.0.0.1:8765/v1' : 'https://ark.cn-beijing.volces.com/api/v3'} />
          </Form.Item>
          <Form.Item name="api_key" label="接口密钥"
            extra={isDifyConfig ? 'Dify 应用 API Key（app- 开头）；保存后脱敏展示' : '保存后脱敏展示；留空表示不修改密钥'}>
            <Input.Password placeholder={isDifyConfig ? 'app-...' : 'sk-...'} />
          </Form.Item>

          {isDifyConfig && (
            <>
              <Form.Item name="dify_app_type" label="Dify 应用类型" extra="Chatflow 走 /chat-messages；Workflow 走 /workflows/run">
                <Select options={[
                  { label: 'Chatflow（对话型应用，支持多轮上下文）', value: 'chat' },
                  { label: 'Workflow（工作流应用，一次输入一次输出）', value: 'workflow' }
                ]} />
              </Form.Item>
              <Form.Item name="dify_query_var" label="用户问题变量名（Workflow）" extra="Workflow 模式下把用户这句话放进哪个 inputs 变量，默认 query；Chatflow 模式可忽略">
                <Input placeholder="query" />
              </Form.Item>
              <Form.Item name="dify_inputs" label="应用输入变量 inputs（JSON）" extra="填写 Dify 应用需要的固定变量，会与上面的用户问题变量合并；留空为 {}">
                <Input.TextArea rows={2} placeholder={'{"warehouse":"成品仓"}'} />
              </Form.Item>
              <Form.Item name="dify_user" label="终端用户标识 user" extra="Dify 用于区分终端用户；留空自动使用当前 ERP 用户，避免不同用户串会话">
                <Input placeholder="留空自动使用当前 ERP 用户" />
              </Form.Item>
              <Form.Item name="dify_response_mode" label="响应模式" extra="blocking 一次返回；streaming 按 SSE 流式读取后合并。AI 助理对外仍保持 SSE 推送">
                <Select options={[
                  { label: 'blocking（推荐，稳定）', value: 'blocking' },
                  { label: 'streaming（流式读取）', value: 'streaming' }
                ]} />
              </Form.Item>
              <Form.Item name="dify_conversation_id" label="指定会话 ID（高级）" extra="一般留空；Chatflow 模式下系统按会话自动记住并回传 conversation_id">
                <Input placeholder="留空自动管理" />
              </Form.Item>
            </>
          )}

          {!isDifyConfig && (
            <Form.Item name="web_search" label="联网搜索工具" valuePropName="checked" extra="Responses API 内置 web_search（max_keyword=3），可与业务函数混合调用">
              <Switch />
            </Form.Item>
          )}
          <Text type="secondary" style={{ fontSize: 11 }}>
            提示：配置仅保存在当前用户名下；保存新配置后，旧配置自动失效。Dify 模式下由 Dify 应用内部编排意图识别、知识库与 ERP 查询工具；其他协议支持内置联网搜索 + ERP 业务函数（Function Calling）混合调用。
          </Text>
        </Form>
      </Modal>
    </div>
  );
}
