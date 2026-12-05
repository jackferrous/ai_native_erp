import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert, Badge, Button, Checkbox, Drawer, Empty, Modal, Select, Slider, Space,
  Statistic, Switch, Table, Tag, Timeline, Tooltip, Typography, message
} from 'antd';
import {
  Bar, BarChart, CartesianGrid, Cell, Legend, Pie, PieChart, ResponsiveContainer,
  Tooltip as RTooltip, XAxis, YAxis
} from 'recharts';
import { api, getToken } from '../api/client';
import { translateEnum } from '../i18n/enums';
import {
  SimulationCanvas, STATUS_COLOR, STATUS_LABEL,
  type ComponentDef, type DeviceStatus, type SimPipeline, type SimStation, type TwinSnapshot
} from '../components/simulation';

const { Text, Title, Paragraph } = Typography;

const STATUS_ORDER: DeviceStatus[] = ['running', 'online', 'offline', 'alert', 'none'];
const PENDING_WORKORDER_STATUSES = ['待生产', '已排产', 'pending', 'scheduled'];

/** 独立数字孪生工厂窗口：3D 场景 + 实时数据面板 + 工位下钻 + 事件回放。 */
export default function FactoryApp() {
  const [snapshot, setSnapshot] = useState<TwinSnapshot | null>(null);
  const [picked, setPicked] = useState<string[]>([]);
  const [library, setLibrary] = useState<ComponentDef[]>([]);
  const [workorders, setWorkorders] = useState<any[]>([]);
  const [currentWo, setCurrentWo] = useState<string>('');
  const [pipelineProductIds, setPipelineProductIds] = useState<string[]>([]);
  const [compatLoading, setCompatLoading] = useState(false);
  const [logs, setLogs] = useState<string[]>([]);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [autoRefresh, setAutoRefresh] = useState(true);
  const [lastUpdated, setLastUpdated] = useState('');

  // 下钻抽屉
  const [drawer, setDrawer] = useState<{ line: SimPipeline; station: SimStation } | null>(null);
  // 回放
  const [replayEvents, setReplayEvents] = useState<any[]>([]);
  const [replayIndex, setReplayIndex] = useState(0);
  const [replayOpen, setReplayOpen] = useState(false);

  const pushLog = (msg: string) => {
    const time = new Date().toLocaleTimeString('zh-CN', { hour12: false });
    setLogs((prev) => [`${time} ${msg}`, ...prev].slice(0, 60));
  };

  /** 拉取数字孪生快照（一次请求拿全量实时数据） */
  const loadTwin = useCallback((silent = false) => {
    if (!silent) setLoading(true);
    const qs = picked.length ? `?lines=${encodeURIComponent(picked.join(','))}` : '';
    api.get(`/factory/twin${qs}`).then((r: any) => {
      const snap = r.data as TwinSnapshot;
      setSnapshot(snap);
      setLastUpdated(new Date(snap.generated_at).toLocaleTimeString('zh-CN', { hour12: false }));
      setError('');
      // 首次加载：按 URL ?lines= 预选，否则默认第一条 active 产线
      if (!picked.length) {
        const params = new URLSearchParams(window.location.search);
        const wanted = params.get('lines');
        let selected = wanted ? wanted.split(',').filter((id) => snap.lines.some((p) => p.pipeline_id === id)) : [];
        if (!selected.length) {
          const def = snap.lines.find((p) => p.status === 'active') || snap.lines[0];
          selected = def ? [def.pipeline_id] : [];
        }
        setPicked(selected);
      }
    }).catch((e: any) => setError(e.message || '数字孪生工厂数据加载失败'))
      .finally(() => setLoading(false));
  }, [picked]);

  // 首次初始化：组件库 / 工单 / 快照
  useEffect(() => {
    if (!getToken()) {
      setError('未检测到登录状态，请先在 ERP 主界面登录后重新打开本窗口。');
      return;
    }
    api.get('/pipelines/components').then((r: any) => setLibrary(r.data || [])).catch(() => undefined);
    api.get('/production/work-orders?page=1&page_size=100').then((r: any) => {
      const all = r.data?.items || [];
      const pending = all.filter((w: any) => PENDING_WORKORDER_STATUSES.includes(w.status || ''));
      setWorkorders(pending);
      if (pending.length) setCurrentWo(pending[0].workorder_id);
    }).catch(() => undefined);
    loadTwin();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // picked 变化后重新拉取对应产线
  useEffect(() => { if (picked.length) loadTwin(true); }, [picked]); // eslint-disable-next-line react-hooks/exhaustive-deps

  // 主产线：投产下发按第一条选中产线，多产线场景仅作为可视化并行展示
  const primaryPipelineId = picked[0] || '';
  const primaryLineName = snapshot?.lines?.find((p) => p.pipeline_id === primaryPipelineId)?.name || primaryPipelineId;

  // 加载主产线可生产的产品，供工单联动前置校验
  useEffect(() => {
    if (!primaryPipelineId) { setPipelineProductIds([]); return; }
    let cancelled = false;
    setCompatLoading(true);
    api.get(`/pipelines/${encodeURIComponent(primaryPipelineId)}/products`)
      .then((r: any) => {
        if (!cancelled) setPipelineProductIds((r.data || []).map((p: any) => String(p.product_id)));
      })
      .catch(() => { if (!cancelled) setPipelineProductIds([]); })
      .finally(() => { if (!cancelled) setCompatLoading(false); });
    return () => { cancelled = true; };
  }, [primaryPipelineId]);

  const selectedWo = workorders.find((w) => w.workorder_id === currentWo) || null;
  const selectedProductId = selectedWo ? String(selectedWo.product_id || '') : '';
  const supportsSelectedWo = !!selectedProductId && pipelineProductIds.includes(selectedProductId);

  // 切换产线后，若当前工单产品不被支持，自动切到第一条兼容工单
  useEffect(() => {
    if (!pipelineProductIds.length || !workorders.length) return;
    const current = workorders.find((w) => w.workorder_id === currentWo);
    if (current && pipelineProductIds.includes(String(current.product_id || ''))) return;
    const compatible = workorders.find((w) => pipelineProductIds.includes(String(w.product_id || '')));
    setCurrentWo(compatible ? compatible.workorder_id : '');
  }, [workorders, pipelineProductIds, currentWo]);

  // 自动轮询（数字孪生实时性）
  useEffect(() => {
    if (!autoRefresh) return;
    const timer = window.setInterval(() => loadTwin(true), 5000);
    return () => window.clearInterval(timer);
  }, [autoRefresh, loadTwin]);

  // 按 picked 顺序排列产线（保留孪生实时字段）
  const visiblePipelines = useMemo(() => {
    if (!snapshot) return [];
    const map = new Map(snapshot.lines.map((p) => [p.pipeline_id, p]));
    return picked.map((id) => map.get(id)).filter(Boolean) as SimPipeline[];
  }, [picked, snapshot]);

  const toggleLine = (id: string, checked: boolean) => {
    // 最新勾选的产线置顶为“主产线”，投产与兼容校验都以它为准
    setPicked((prev) => (checked ? [id, ...prev.filter((x) => x !== id)] : prev.filter((x) => x !== id)));
  };

  // 面板数据：设备状态分布 / 产线产量对比
  const statusDist = useMemo(() => {
    const counts: Record<string, number> = { running: 0, online: 0, offline: 0, alert: 0, none: 0 };
    visiblePipelines.forEach((p) => (p.stations || []).forEach((s) => {
      counts[s.device_status || 'none'] = (counts[s.device_status || 'none'] || 0) + 1;
    }));
    return STATUS_ORDER.filter((k) => counts[k] > 0).map((k) => ({
      name: STATUS_LABEL[k], value: counts[k], color: STATUS_COLOR[k]
    }));
  }, [visiblePipelines]);

  const outputByLine = useMemo(() => visiblePipelines.map((p) => ({
    name: p.name || p.pipeline_id,
    今日产量: p.output_today || 0,
    今日计划: p.plan_today || 0
  })), [visiblePipelines]);

  const openReplay = () => {
    api.get('/factory/twin/events?limit=100').then((r: any) => {
      setReplayEvents(r.data?.items || []);
      setReplayIndex(0);
      setReplayOpen(true);
      if (r.data?.items?.length) pushLog(`已载入 ${r.data.items.length} 条历史事件用于回放`);
      else message.info('暂无设备历史事件');
    }).catch((e: any) => message.error(e.message || '回放数据加载失败'));
  };

  const startWorkorder = async () => {
    if (!primaryPipelineId) { message.warning('请先选择至少一条产线'); return; }
    if (!currentWo || !selectedWo) { message.warning('请先选择待生产工单'); return; }
    if (compatLoading) { message.warning('产线产品兼容信息加载中，请稍候'); return; }
    if (!supportsSelectedWo) {
      const tip = `主产线 ${primaryLineName}（${primaryPipelineId}）不支持工单 ${currentWo} 的产品 ${selectedWo.product_name || selectedProductId}，投产已拦截`;
      pushLog(`投产已拦截：${tip}`);
      message.warning(tip);
      return;
    }
    if (picked.length > 1) {
      pushLog(`当前选中 ${picked.length} 条产线，投产指令按主产线 ${primaryPipelineId} 下发`);
    }
    pushLog(`工单 ${currentWo} 投产，数量 ${selectedWo.qty || '-'}，产线 ${primaryPipelineId}`);
    try {
      await api.post('/production/work-orders/' + encodeURIComponent(currentWo) + '/schedule', {
        pipeline_id: primaryPipelineId
      });
      pushLog('排产指令已下发，产线状态将随下次刷新更新');
      message.success(`工单 ${currentWo} 已下发至 ${primaryLineName}`);
      loadTwin(true);
    } catch (e: any) {
      const tip = e.message || '未知错误';
      pushLog(`排产下发失败：${tip}`);
      message.error(`投产失败：${tip}`);
    }
  };

  const completeWorkorder = () => {
    if (!currentWo) { message.warning('请先选择工单'); return; }
    Modal.confirm({
      title: '确认完工入库？',
      content: `工单 ${currentWo} 将触发成品入库与产量更新，完成后不可撤销。`,
      okText: '确认完工', cancelText: '取消',
      onOk: async () => {
        try {
          await api.post('/production/work-orders/' + encodeURIComponent(currentWo) + '/complete', {});
          pushLog(`工单 ${currentWo} 已完工，触发入库与产量更新`);
          message.success(`工单 ${currentWo} 已完工入库`);
          api.get('/production/work-orders?page=1&page_size=100').then((r: any) => {
            const pending = (r.data?.items || []).filter((w: any) => PENDING_WORKORDER_STATUSES.includes(w.status || ''));
            setWorkorders(pending);
            setCurrentWo(pending[0]?.workorder_id || '');
          }).catch(() => undefined);
          loadTwin(true);
        } catch (e: any) {
          const tip = e.message || '未知错误';
          pushLog(`完工失败：${tip}`);
          message.error(`完工入库失败：${tip}`);
        }
      }
    });
  };

  const s = snapshot?.summary;
  const selectedEvent = replayEvents[replayIndex];
  // 回放事件按设备 ID 定位工位，实现真正的场景高亮，而不是只在抽屉里显示文本。
  const replayTarget = useMemo(() => {
    const deviceId = selectedEvent?.device_id;
    if (!deviceId) return null;
    for (const line of visiblePipelines) {
      const station = (line.stations || []).find((st) => st.device_id === deviceId);
      if (station) return { lineId: line.pipeline_id, stationId: station.id };
    }
    return null;
  }, [selectedEvent, visiblePipelines]);
  const replayTargetLabel = useMemo(() => {
    if (!replayTarget) return '';
    const line = visiblePipelines.find((p) => p.pipeline_id === replayTarget.lineId);
    const station = (line?.stations || []).find((st) => st.id === replayTarget.stationId);
    return line ? `${line.name || line.pipeline_id} · ${station?.name || station?.id || replayTarget.stationId}` : '';
  }, [replayTarget, visiblePipelines]);

  return (
    <div style={{ height: '100vh', display: 'flex', flexDirection: 'column', background: '#0f172a', color: '#e6edf7' }}>
      {/* 顶栏 */}
      <div style={{ padding: '10px 16px', background: '#111c30', borderBottom: '1px solid #233452', display: 'flex', alignItems: 'center', gap: 16, flexWrap: 'wrap' }}>
        <div>
          <Title level={5} style={{ margin: 0, color: '#fff' }}>数字孪生智能工厂 · Digital Twin Factory</Title>
          <Text style={{ fontSize: 11, color: '#93a4bd' }}>
            实时设备状态 · 传感数据 · 产量/OEE · 工位下钻
            {lastUpdated && <span style={{ marginLeft: 10, color: '#50e3c2' }}>更新于 {lastUpdated}</span>}
          </Text>
        </div>
        <div style={{ marginLeft: 'auto', display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
          <Text style={{ fontSize: 11, color: '#93a4bd' }}>产线（可多选并行）</Text>
          <div style={{ maxHeight: 60, overflow: 'auto', background: '#1b2942', borderRadius: 6, padding: '4px 10px' }}>
            {(snapshot?.lines || []).map((p) => (
              <Checkbox key={p.pipeline_id} checked={picked.includes(p.pipeline_id)} onChange={(e) => toggleLine(p.pipeline_id, e.target.checked)} style={{ color: '#d6e0ee', marginRight: 12, whiteSpace: 'nowrap' }}>
                {p.name || p.pipeline_id}（{(p.stations || []).length}工位）
              </Checkbox>
            ))}
            {!snapshot?.lines.length && <Text style={{ fontSize: 11, color: '#7c8ba3' }}>暂无产线</Text>}
          </div>
          <Badge status={autoRefresh ? 'processing' : 'default'} text={<Text style={{ fontSize: 11, color: '#b9c7dc' }}>自动刷新</Text>} />
          <Switch size="small" checked={autoRefresh} onChange={setAutoRefresh} />
          <Button size="small" onClick={openReplay}>历史回放</Button>
          <Button size="small" type="primary" ghost loading={loading} onClick={() => loadTwin(true)}>刷新</Button>
        </div>
      </div>

      {error && <Alert type="error" message={error} showIcon style={{ margin: '12px 16px 0' }} />}

      {/* 主体：3D 场景 + 数据面板 */}
      <div style={{ flex: 1, minHeight: 0, display: 'flex', gap: 0 }}>
        <div style={{ flex: 1, minWidth: 0, position: 'relative' }}>
          <SimulationCanvas
            pipelines={visiblePipelines}
            library={library}
            height="100%"
            showSelectionCard={false}
            externalSelectedStation={replayTarget}
            onClearSelection={() => setDrawer(null)}
            onStationSelect={(line, station) => {
              setReplayOpen(false);
              setDrawer({ line, station });
            }}
          />
        </div>

        {/* 右侧数字孪生数据面板 */}
        <div style={{ width: 380, flexShrink: 0, overflowY: 'auto', background: '#111c30', borderLeft: '1px solid #233452', padding: 14 }}>
          <Title level={5} style={{ color: '#fff', marginTop: 0, marginBottom: 12 }}>实时运行看板</Title>

          {/* KPI 卡片 */}
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10, marginBottom: 16 }}>
            <KpiCard title="今日产量" value={s?.output_today ?? 0} suffix="件" color="#50e3c2" />
            <KpiCard title="综合 OEE" value={s?.oee ?? 0} suffix="%" color="#4aa8ff" />
            <KpiCard title="在线设备" value={`${s?.online_devices ?? 0}/${s?.devices ?? 0}`} color="#37d67a" />
            <KpiCard title="未处理告警" value={s?.open_alerts ?? 0} suffix="条" color={(s?.open_alerts ?? 0) > 0 ? '#ff4d4f' : '#b9c7dc'} />
          </div>

          {/* 产线产量对比 */}
          <Panel title="产线产量对比">
            <ResponsiveContainer width="100%" height={170}>
              <BarChart data={outputByLine} margin={{ top: 6, right: 6, left: -22, bottom: 0 }}>
                <CartesianGrid stroke="#233452" strokeDasharray="3 3" />
                <XAxis dataKey="name" tick={{ fill: '#93a4bd', fontSize: 10 }} />
                <YAxis tick={{ fill: '#93a4bd', fontSize: 10 }} />
                <RTooltip contentStyle={{ background: '#1b2942', border: '1px solid #35507a', color: '#e6edf7', fontSize: 11 }} />
                <Legend wrapperStyle={{ fontSize: 10, color: '#93a4bd' }} />
                <Bar dataKey="今日产量" fill="#4aa8ff" radius={[3, 3, 0, 0]} />
                <Bar dataKey="今日计划" fill="#5b6b82" radius={[3, 3, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </Panel>

          {/* 工位状态分布 */}
          <Panel title="工位状态分布">
            {statusDist.length ? (
              <ResponsiveContainer width="100%" height={170}>
                <PieChart>
                  <Pie data={statusDist} dataKey="value" nameKey="name" cx="50%" cy="50%" outerRadius={60} label={{ fill: '#b9c7dc', fontSize: 10 }}>
                    {statusDist.map((entry, i) => <Cell key={i} fill={entry.color} />)}
                  </Pie>
                  <RTooltip contentStyle={{ background: '#1b2942', border: '1px solid #35507a', color: '#e6edf7', fontSize: 11 }} />
                  <Legend wrapperStyle={{ fontSize: 10, color: '#93a4bd' }} />
                </PieChart>
              </ResponsiveContainer>
            ) : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无工位" />}
          </Panel>

          {/* OEE 拆解（第一条产线） */}
          {visiblePipelines[0]?.oee_detail && (
            <Panel title={`OEE 构成 · ${visiblePipelines[0].name || ''}`}>
              {[
                ['时间开动率', visiblePipelines[0].oee_detail.availability],
                ['性能开动率', visiblePipelines[0].oee_detail.performance],
                ['合格品率', visiblePipelines[0].oee_detail.quality]
              ].map(([label, val]) => (
                <div key={String(label)} style={{ marginBottom: 8 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 11, color: '#b9c7dc', marginBottom: 2 }}>
                    <span>{label}</span><Text style={{ color: '#4aa8ff', fontSize: 11 }}>{val ?? 0}%</Text>
                  </div>
                  <div style={{ height: 6, background: '#1b2942', borderRadius: 3, overflow: 'hidden' }}>
                    <div style={{ height: '100%', width: `${val ?? 0}%`, background: '#4aa8ff' }} />
                  </div>
                </div>
              ))}
              <Text style={{ fontSize: 10, color: '#63738c' }}>综合 OEE = 时间开动率 × 性能开动率 × 合格品率</Text>
            </Panel>
          )}

          {/* 告警列表 */}
          <Panel title={`实时告警（${snapshot?.alerts?.length || 0}）`}>
            {snapshot?.alerts?.length ? (
              <div style={{ maxHeight: 180, overflowY: 'auto' }}>
                {snapshot.alerts.slice(0, 20).map((a, i) => (
                  <div key={i} style={{ padding: '6px 0', borderBottom: '1px solid #1b2942' }}>
                    <Tag color={a.level === '严重' || a.level === 'high' ? 'red' : 'orange'} style={{ margin: 0, marginRight: 6 }}>{translateEnum(a.level) || '预警'}</Tag>
                    <Text style={{ fontSize: 11, color: '#d6e0ee' }}>{a.title || a.content}</Text>
                    <div style={{ fontSize: 10, color: '#63738c', marginTop: 2 }}>{a.created_at?.replace('T', ' ').slice(0, 19)} · {a.source === 'mes' ? 'MES预警' : '设备告警'}</div>
                  </div>
                ))}
              </div>
            ) : <Text style={{ fontSize: 11, color: '#7c8ba3' }}>当前无未处理告警</Text>}
          </Panel>
        </div>
      </div>

      {/* 底部工单联动 + 日志 */}
      <div style={{ padding: '10px 16px', background: '#111c30', borderTop: '1px solid #233452', display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
        <Text style={{ fontSize: 12, color: '#b9c7dc' }}>工单联动</Text>
        <Select
          size="small" style={{ minWidth: 300 }} placeholder="— 选择待生产工单 —"
          value={currentWo || undefined} onChange={setCurrentWo}
          options={workorders.map((w) => {
            const supported = pipelineProductIds.includes(String(w.product_id || ''));
            return {
              label: `${w.workorder_id} · ${w.product_name || w.product_id} × ${w.qty}${supported ? '' : '（当前产线不支持）'}`,
              value: w.workorder_id,
              disabled: !supported
            };
          })}
        />
        {primaryPipelineId && selectedProductId && (
          <Tag color={supportsSelectedWo ? 'green' : 'red'} style={{ margin: 0 }}>
            {supportsSelectedWo
              ? `主产线支持 · ${primaryLineName}`
              : `主产线不支持该产品 · ${primaryLineName}`}
          </Tag>
        )}
        <Space>
          <Tooltip title={
            !primaryPipelineId ? '请先选择至少一条产线'
              : !currentWo ? '请先选择待生产工单'
                : compatLoading ? '产线产品兼容信息加载中，请稍候'
                  : !supportsSelectedWo ? '主产线不支持该工单产品，已禁止投产'
                    : `投产至主产线 ${primaryLineName}`
          }>
            <span>
              <Button
                size="small" type="primary"
                disabled={!primaryPipelineId || !currentWo || compatLoading || !supportsSelectedWo}
                onClick={startWorkorder}
              >投产</Button>
            </span>
          </Tooltip>
          <Tooltip title={currentWo ? '完工后将触发成品入库，不可撤销' : '请先选择工单'}>
            <span><Button size="small" disabled={!currentWo} onClick={completeWorkorder}>完工入库</Button></span>
          </Tooltip>
        </Space>
        <div style={{ flex: 1, minWidth: 220, maxHeight: 54, overflow: 'auto', background: '#0d1626', borderRadius: 6, padding: '4px 10px', fontFamily: 'monospace', fontSize: 11 }}>
          {logs.length ? logs.map((l, i) => <div key={i} style={{ color: l.includes('失败') ? '#ff7875' : '#95de64' }}>{l}</div>) : <Text style={{ fontSize: 11, color: '#63738c' }}>等待操作…</Text>}
        </div>
        <Tag color="blue" style={{ margin: 0 }}>{visiblePipelines.length} 条产线在场景</Tag>
        <Button size="small" onClick={() => window.close()}>关闭窗口</Button>
      </div>

      {/* 工位下钻抽屉 */}
      <Drawer
        title={drawer ? `${drawer.station.id} ${drawer.station.name} · 设备详情` : ''}
        open={!!drawer} onClose={() => setDrawer(null)} width={440}
      >
        {drawer && <StationDetail line={drawer.line} station={drawer.station} />}
      </Drawer>

      {/* 历史回放抽屉 */}
      <Drawer
        title="历史事件回放" open={replayOpen} onClose={() => setReplayOpen(false)} width={480}
        extra={<Button size="small" onClick={() => setReplayIndex(0)}>回到最新</Button>}
      >
        {replayEvents.length ? (
          <>
            <Paragraph style={{ color: '#68758a', fontSize: 12 }}>
              拖动时间轴回放设备事件（共 {replayEvents.length} 条），选中事件高亮对应工位。
            </Paragraph>
            <Slider
              min={0} max={replayEvents.length - 1} value={replayIndex} onChange={setReplayIndex}
              tooltip={{ formatter: (v) => replayEvents[v || 0]?.at?.replace('T', ' ').slice(0, 19) || '' }}
            />
            {selectedEvent && (
              <div style={{ background: '#f5f7fa', borderRadius: 8, padding: 12, margin: '12px 0' }}>
                <div><Text strong>{selectedEvent.action === 'alert' ? '⚠ 传感告警' : selectedEvent.action === 'sample' ? '传感采样' : '设备事件'}</Text></div>
                <div style={{ fontSize: 12, color: '#595959', marginTop: 6 }}>
                  设备：<Text code>{selectedEvent.device_id}</Text> · {translateEnum(selectedEvent.device_type)}
                </div>
                <div style={{ fontSize: 12, color: '#595959' }}>时间：{selectedEvent.at?.replace('T', ' ').slice(0, 23)}</div>
                {selectedEvent.device_id && (
                  <div style={{ fontSize: 12, color: replayTarget ? '#0958d9' : '#8c8c8c', marginTop: 4 }}>
                    {replayTarget ? `场景高亮：${replayTargetLabel}` : '该设备不在当前选中产线，未高亮'}
                  </div>
                )}
                {selectedEvent.reading && (
                  <pre style={{ background: '#eef2f7', padding: 8, borderRadius: 6, fontSize: 11, marginTop: 8 }}>
                    {JSON.stringify(selectedEvent.reading, null, 2)}
                  </pre>
                )}
              </div>
            )}
            <Timeline
              items={replayEvents.slice(0, 30).map((e: any, i: number) => ({
                color: e.action === 'alert' ? 'red' : 'blue',
                children: (
                  <div
                    onClick={() => setReplayIndex(i)}
                    style={{ cursor: 'pointer', padding: '2px 0', background: i === replayIndex ? '#e6f4ff' : 'transparent' }}
                  >
                    <Text style={{ fontSize: 12 }}>{e.device_id} · {translateEnum(e.action)}</Text>
                    <div style={{ fontSize: 10, color: '#8c8c8c' }}>{e.at?.replace('T', ' ').slice(0, 19)}</div>
                  </div>
                )
              }))}
            />
          </>
        ) : <Empty description="暂无设备历史事件" />}
      </Drawer>
    </div>
  );
}

/** KPI 卡片 */
function KpiCard({ title, value, suffix, color }: { title: string; value: string | number; suffix?: string; color: string }) {
  return (
    <div style={{ background: '#1b2942', borderRadius: 8, padding: '10px 12px', border: '1px solid #233452' }}>
      <Statistic
        title={<span style={{ fontSize: 11, color: '#93a4bd' }}>{title}</span>}
        value={value} suffix={suffix}
        valueStyle={{ color, fontSize: 22, fontWeight: 700 }}
      />
    </div>
  );
}

/** 面板容器 */
function Panel({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div style={{ background: '#1b2942', borderRadius: 8, padding: 12, marginBottom: 14, border: '1px solid #233452' }}>
      <div style={{ fontSize: 12, color: '#d6e0ee', fontWeight: 600, marginBottom: 8 }}>{title}</div>
      {children}
    </div>
  );
}

/** 工位下钻详情 */
function StationDetail({ line, station }: { line: SimPipeline; station: SimStation }) {
  const st = station.device_status || 'none';
  const devices = station.devices || [];
  const columns = [
    { title: '设备', dataIndex: 'device_id', key: 'device_id', render: (v: any) => <Text code style={{ fontSize: 11 }}>{v}</Text> },
    { title: '状态', dataIndex: 'status', key: 'status', render: (v: any, r: any) => (
      r.alert ? <Tag color="red">告警</Tag> : <Tag color={v === 'online' ? 'green' : 'default'}>{translateEnum(v) || '-'}</Tag>
    ) },
    { title: '实时读数', key: 'metric', render: (_: any, r: any) => r.metric?.value !== undefined
      ? `${r.metric.value}${r.metric.unit || ''}` : '-' }
  ];
  return (
    <div>
      <div style={{ marginBottom: 12 }}>
        <Tag color="blue">{line.name || line.pipeline_id}</Tag>
        <Tag color={st === 'alert' ? 'red' : st === 'offline' ? 'default' : 'green'}>
          ● {STATUS_LABEL[st]}
        </Tag>
        <Text style={{ fontSize: 12, color: '#68758a' }}>节拍 {station.duration_sec} 秒/件</Text>
      </div>
      {station.metric && station.metric.value !== undefined && (
        <div style={{ background: '#e6f4ff', borderRadius: 8, padding: 12, marginBottom: 14 }}>
          <Text style={{ fontSize: 12, color: '#0958d9' }}>
            实时{station.metric.metric || '读数'}：<strong style={{ fontSize: 18 }}>{station.metric.value}{station.metric.unit || ''}</strong>
            {station.metric.threshold !== undefined && `　阈值 ${station.metric.threshold}`}
          </Text>
          <div style={{ fontSize: 11, color: '#8c8c8c', marginTop: 4 }}>采样时间 {station.metric.at?.replace('T', ' ').slice(0, 23)}</div>
        </div>
      )}
      <Title level={5}>关联设备（{devices.length}）</Title>
      {devices.length ? (
        <Table size="small" rowKey="device_id" columns={columns as any} dataSource={devices} pagination={false} />
      ) : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="该工位无采集设备" />}

      {line.current_tasks?.length ? (
        <>
          <Title level={5} style={{ marginTop: 18 }}>当前生产任务</Title>
          {line.current_tasks.map((t: any, i: number) => (
            <div key={i} style={{ border: '1px solid #f0f0f0', borderRadius: 6, padding: 10, marginBottom: 8 }}>
              <Text strong style={{ fontSize: 12 }}>{t.product_name || t.product_id}</Text>
              <div style={{ fontSize: 11, color: '#8c8c8c', marginTop: 4 }}>
                {t.workorder_id} · 计划 {t.qty} 件 · <Tag color="processing">{translateEnum(t.status)}</Tag>
              </div>
            </div>
          ))}
        </>
      ) : null}

      {station.alerts && station.alerts.length > 0 && (
        <>
          <Title level={5} style={{ marginTop: 18 }}>工位告警</Title>
          <Alert type="error" showIcon message={station.alerts[0].message || '数据超限'} />
        </>
      )}
    </div>
  );
}
