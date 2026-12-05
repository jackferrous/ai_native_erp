import { useEffect, useState } from 'react';
import { Button, Card, Col, Empty, Input, InputNumber, Modal, Row, Select, Space, Tag, Typography, message } from 'antd';
import { api } from '../api/client';
import { translateEnum } from '../i18n/enums';
import DataTablePage from '../components/DataTablePage';
import { openFactory } from '../utils/factory';
import { SimulationCanvas, type SimPipeline } from '../components/simulation';

const { Text, Paragraph } = Typography;

interface Station {
  id: string;
  name: string;
  component: string;
  type: string;
  duration_sec: number;
}

const DEFAULT_STATIONS: Station[] = [
  { id: 'S1', name: '上料', component: 'feeder', type: 'feeder', duration_sec: 30 },
  { id: 'S2', name: '注塑', component: 'robot_arm', type: 'robot_arm', duration_sec: 30 },
  { id: 'S3', name: '质检', component: 'vision', type: 'vision', duration_sec: 30 },
  { id: 'S4', name: '包装', component: 'packer', type: 'packer', duration_sec: 30 }
];

const COMPONENT_OPTIONS = [
  { label: '传送带', value: 'conveyor' }, { label: '机械臂', value: 'robot_arm' },
  { label: '上料机', value: 'feeder' }, { label: '注塑机', value: 'injection' },
  { label: '视觉质检', value: 'vision' }, { label: '包装机', value: 'packer' },
  { label: '仓储', value: 'warehouse' }, { label: '传感器', value: 'sensor' },
  { label: '工人', value: 'worker' }, { label: 'AGV小车', value: 'agv' }
];

export default function PipelinePage() {
  const [editing, setEditing] = useState(false);
  const [json, setJson] = useState('{}');
  const [error, setError] = useState('');
  // 可视化编辑状态
  const [visualOpen, setVisualOpen] = useState(false);
  const [pipelineId, setPipelineId] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [status, setStatus] = useState('active');
  const [workHours, setWorkHours] = useState<number>(8);
  const [stations, setStations] = useState<Station[]>(DEFAULT_STATIONS);
  const [refreshKey, setRefreshKey] = useState(0);
  const [library, setLibrary] = useState<any[]>([]);
  const [pipelineOptions, setPipelineOptions] = useState<any[]>([]);
  const [pickedLines, setPickedLines] = useState<string[]>([]);
  // 编排弹窗内的 3D 仿真预览数据源（由当前编辑的工位实时生成）
  const [previewPipeline, setPreviewPipeline] = useState<SimPipeline>({
    pipeline_id: 'PREVIEW', name: name || '预览产线', stations: DEFAULT_STATIONS
  });

  useEffect(() => {
    api.get('/pipelines/components').then((r: any) => setLibrary(r.data || [])).catch(() => undefined);
    api.get('/pipelines?page=1&page_size=100').then((r: any) => setPipelineOptions(r.data?.items || [])).catch(() => undefined);
  }, []);

  // 工位/名称变化时，实时同步到 3D 仿真预览（组件挂载后立即可见）
  useEffect(() => {
    setPreviewPipeline({
      pipeline_id: pipelineId || 'PREVIEW',
      name: name || '预览产线',
      stations: stations.map((s) => ({
        id: s.id, name: s.name, type: s.component || s.type,
        component: s.component, duration_sec: s.duration_sec
      }))
    });
  }, [pipelineId, name, stations]);

  const openEditor = (row: any) => {
    setJson(JSON.stringify(row, null, 2));
    setError('');
    setEditing(true);
  };

  const openVisual = (row?: any) => {
    if (row) {
      setPipelineId(row.pipeline_id || '');
      setName(row.name || '');
      setDescription(row.description || '');
      setStatus(row.status || 'active');
      setWorkHours(Number(row.work_hours) > 0 ? Number(row.work_hours) : 8);
      setStations(Array.isArray(row.stations) ? row.stations : DEFAULT_STATIONS);
    } else {
      setPipelineId('');
      setName('');
      setDescription('');
      setStatus('active');
      setWorkHours(8);
      setStations(DEFAULT_STATIONS.map((s) => ({ ...s })));
    }
    setVisualOpen(true);
  };

  const saveJson = async () => {
    try {
      const body = JSON.parse(json);
      await api.post('/pipelines', body);
      message.success('流水线已保存');
      setEditing(false);
      setRefreshKey((k) => k + 1);
    } catch (e: any) {
      setError(e?.message || 'JSON 解析或保存失败');
    }
  };

  const saveVisual = async () => {
    if (!name.trim()) { message.warning('请填写流水线名称'); return; }
    const body: any = {
      pipeline_id: pipelineId || undefined,
      name, description, status, work_hours: workHours, stations,
      components: stations.map((s) => ({ key: s.component, station: s.id })),
      layout: { mode: 'linear', count: stations.length }
    };
    try {
      await api.post('/pipelines', body);
      message.success('流水线已保存（可视化编排）');
      setVisualOpen(false);
      setRefreshKey((k) => k + 1);
    } catch (e: any) {
      message.error(e.message || '保存失败');
    }
  };

  const updateStation = (idx: number, patch: Partial<Station>) => {
    setStations((prev) => prev.map((s, i) => (i === idx ? { ...s, ...patch } : s)));
  };
  const addStation = () => {
    const id = 'S' + (stations.length + 1);
    setStations((prev) => [...prev, { id, name: '新工位', component: 'conveyor', type: 'conveyor', duration_sec: 30 }]);
  };
  const removeStation = (idx: number) => setStations((prev) => prev.filter((_, i) => i !== idx));

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="指定产线查看数字孪生工厂" extra={
        <Space>
          <Select
            mode="multiple"
            allowClear
            size="small"
            style={{ minWidth: 260 }}
            placeholder="选择产线（可多选，第一个为主场景）"
            value={pickedLines}
            onChange={setPickedLines}
            options={pipelineOptions.map((p: any) => ({
              label: `${p.name || p.pipeline_id}（${(p.stations || []).length}工位）`,
              value: p.pipeline_id
            }))}
          />
          <Button size="small" onClick={() => openFactory(pickedLines)}>查看</Button>
        </Space>
      }>
        <Text type="secondary">选择一条或多条产线，按各自工位数据在数字孪生场景中展示；也可在下方流水线表格点击行展开 →「3D 查看此产线」。</Text>
      </Card>

      <Card size="small" title="可视化流水线编排" extra={
        <Button type="primary" size="small" onClick={() => openVisual()}>＋ 新建流水线</Button>
      }>
        <Paragraph type="secondary" style={{ marginBottom: 8 }}>
          通过工位编排 + 实时 3D 仿真预览配置产线（新增/编辑/删除工位、选组件、填工时），所见即所得；保存后在独立 3D 工厂窗口用同一套仿真组件查看多产线并行效果。高级用户可使用「编辑 JSON」直接改布局。
        </Paragraph>
        <Space wrap>
          <Tag color="blue">组件库 {library.length} 种</Tag>
          <Tag color="cyan">React Three Fiber 仿真</Tag>
          <Tag>物料流动 + 设备动画</Tag>
          <Tag>播放/速度/视角控制</Tag>
        </Space>
      </Card>

      <DataTablePage key={'pl' + refreshKey}
        title="流水线定义" endpoint="/pipelines" rowKey="pipeline_id"
        description="产量数据仅在产线接入采集设备后显示；未接设备时展示当前执行的生产任务。可生产产品来自产品主数据关联，不支持该产品的工单会以红色提示。"
        columns={[
          { title: '产线ID', dataIndex: 'pipeline_id', width: 140 },
          { title: '名称', dataIndex: 'name', width: 180 },
          { title: '描述', dataIndex: 'description', width: 220 },
          { title: '状态', dataIndex: 'status', width: 100,
            render: (v: any) => <Tag color={v === 'active' ? 'green' : 'default'}>{translateEnum(v) || '-'}</Tag> },
          { title: '每天工作小时', dataIndex: 'work_hours', width: 120,
            render: (v: any) => v == null || Number(v) <= 0 ? '8 小时' : `${Number(v)} 小时` },
          { title: '采集设备', dataIndex: 'has_collector', width: 100,
            render: (v: any) => v ? <Tag color="green">已接入</Tag> : <Tag>未接入</Tag> },
          { title: '今日产量', dataIndex: 'output_today', width: 110,
            render: (v: any, row: any) => row.has_collector ? `${v || 0} 件` : <Text type="secondary">—（无采集设备）</Text> },
          { title: '当前生产任务', dataIndex: 'current_tasks', width: 300,
            render: (v: any) => {
              const tasks = Array.isArray(v) ? v : [];
              if (!tasks.length) return <Text type="secondary">暂无在执行工单</Text>;
              return <Space direction="vertical" size={2}>
                {tasks.map((t: any) => {
                  const supported = t.product_supported !== false;
                  return (
                    <Tag key={t.workorder_id} color={supported ? 'blue' : 'red'} style={{ margin: 0 }}>
                      {t.product_name} · {t.qty}件 · {translateEnum(t.status)}
                      {t.planned_start ? `（${String(t.planned_start).slice(0, 10)}起）` : ''}
                      {!supported ? ' · 产线不支持该产品' : ''}
                    </Tag>
                  );
                })}
              </Space>;
            } },
          { title: '可生产产品', dataIndex: 'supported_products', width: 240,
            render: (v: any) => {
              const products = Array.isArray(v) ? v : [];
              if (!products.length) return <Text type="secondary">未维护关联产品</Text>;
              return <Space size={4} wrap>
                {products.map((p: any) => (
                  <Tag key={p.product_id} style={{ margin: 0 }}>{p.name || p.product_id}</Tag>
                ))}
              </Space>;
            } },
          { title: '创建时间', dataIndex: 'created_at', width: 170 }
        ]}
        rowButtons={[
          { label: '3D 查看此产线', onClick: (row) => openFactory([row.pipeline_id]) },
          { label: '可视化编辑', onClick: (row) => openVisual(row) },
          { label: '编辑 JSON', onClick: openEditor }
        ]}
      />

      <DataTablePage title="3D 组件库" endpoint="/pipelines/components" rowKey="key" arrayData pageSize={50}
        columns={[
          { title: '组件Key', dataIndex: 'key', width: 140 },
          { title: '名称', dataIndex: 'name', width: 140 },
          { title: '类型', dataIndex: 'type', width: 140, render: (v: any) => translateEnum(v) },
          { title: '颜色', dataIndex: 'color', width: 110,
            render: (v: any) => <><span style={{ display: 'inline-block', width: 12, height: 12, background: v, borderRadius: 2, marginRight: 6 }} />{v}</> },
          { title: '尺寸', dataIndex: 'size', width: 180, render: (v: any) => JSON.stringify(v) }
        ]} />

      {/* JSON 高级编辑 */}
      <Modal title="编辑流水线 JSON（高级）" open={editing} onCancel={() => setEditing(false)} width={760}
             footer={[
               <Button key="cancel" onClick={() => setEditing(false)}>取消</Button>,
               <Button key="save" type="primary" onClick={saveJson}>保存</Button>
             ]}>
        <Input.TextArea value={json} onChange={(e) => setJson(e.target.value)} rows={22}
                        style={{ fontFamily: 'monospace', fontSize: 12 }} />
        {error && <Text type="danger">{error}</Text>}
      </Modal>

      {/* 可视化编辑器 */}
      <Modal title={pipelineId ? '编辑流水线（可视化）' : '新建流水线（可视化）'} open={visualOpen}
             onCancel={() => setVisualOpen(false)} width={900}
             footer={[
               <Button key="cancel" onClick={() => setVisualOpen(false)}>取消</Button>,
               <Button key="save" type="primary" onClick={saveVisual}>保存流水线</Button>
             ]}>
        <Row gutter={[12, 12]}>
          <Col span={12}><Text>产线名称</Text><Input value={name} onChange={(e) => setName(e.target.value)} placeholder="如 车灯总装线 B" /></Col>
          <Col span={12}><Text>状态</Text>
            <Select value={status} onChange={setStatus} style={{ width: '100%' }}
                    options={[{ label: '启用', value: 'active' }, { label: '草稿', value: 'draft' }, { label: '停用', value: 'stopped' }]} />
          </Col>
          <Col span={12}><Text>每天工作时间（小时）</Text>
            <InputNumber min={0.5} max={24} step={0.5} value={workHours} onChange={(v) => setWorkHours(v || 8)}
                        style={{ width: '100%' }} placeholder="默认8小时" />
          </Col>
          <Col span={24}><Text>描述</Text><Input value={description} onChange={(e) => setDescription(e.target.value)} placeholder="产线说明" /></Col>
        </Row>
        <div style={{ margin: '16px 0 8px', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <span style={{ fontWeight: 600 }}>工位编排（{stations.length} 个）</span>
          <Text type="secondary" style={{ fontSize: 11 }}>数字孪生工厂实时预览 · 与独立工厂窗口共用组件</Text>
        </div>
        {/* 3D 仿真实时预览（替换原 emoji 静态卡片） */}
        <SimulationCanvas
          pipelines={[previewPipeline]}
          compact
          height={280}
          library={library}
          showControls
        />
        {!stations.length && <Empty description="暂无工位，请在下方添加" image={Empty.PRESENTED_IMAGE_SIMPLE} />}
        {/* 工位编辑列表 */}
        <div style={{ marginTop: 12 }}>
          {stations.map((s, i) => (
            <Row gutter={8} key={i} align="middle" style={{ marginBottom: 8 }}>
              <Col span={3}><Input size="small" value={s.id} onChange={(e) => updateStation(i, { id: e.target.value })} /></Col>
              <Col span={6}><Input size="small" value={s.name} onChange={(e) => updateStation(i, { name: e.target.value })} placeholder="工位名" /></Col>
              <Col span={8}>
                <Select size="small" value={s.component} onChange={(v) => updateStation(i, { component: v, type: v })}
                        style={{ width: '100%' }} options={COMPONENT_OPTIONS} />
              </Col>
              <Col span={4}><Input size="small" type="number" value={s.duration_sec}
                                    onChange={(e) => updateStation(i, { duration_sec: Number(e.target.value) })} /></Col>
              <Col span={3}><Button size="small" danger onClick={() => removeStation(i)}>删除</Button></Col>
            </Row>
          ))}
          <Button size="small" onClick={addStation}>＋ 添加工位</Button>
        </div>
      </Modal>
    </Space>
  );
}
