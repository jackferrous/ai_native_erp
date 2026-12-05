import { useEffect, useState } from 'react';
import { Button, Card, Input, Space, Typography, message, Tabs, Select, Tag, Table, Modal, Form, Descriptions } from 'antd';
import { BookOutlined, ApiOutlined, HeartOutlined, SendOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { api } from '../api/client';
import { translateEnum } from '../i18n/enums';
import DataTablePage from '../components/DataTablePage';

const { Text, Paragraph } = Typography;
const BACKEND_ORIGIN = (import.meta as any).env?.VITE_BACKEND_ORIGIN || 'http://127.0.0.1:8766';

type Capability = { type: string; name: string; category: string; protocols: string[]; capabilities: string[] };

export default function HardwarePage() {
  const [deviceId, setDeviceId] = useState('SCAN-01');
  const [code, setCode] = useState('RM01|200|in');
  const [sensorId, setSensorId] = useState('SENS-01');
  const [catalog, setCatalog] = useState<Record<string, Capability>>({});
  const [protocols, setProtocols] = useState<string[]>([]);
  const [devices, setDevices] = useState<any[]>([]);
  const [cmdDevice, setCmdDevice] = useState('AGV-01');
  const [cmdName, setCmdName] = useState('moveTo');
  const [cmdParams, setCmdParams] = useState('{"target":"A01","x":10,"y":20}');
  const [regOpen, setRegOpen] = useState(false);
  const [form] = Form.useForm();
  const [result, setResult] = useState<any>(null);

  const loadCatalog = async () => {
    try {
      const r: any = await api.get('/hardware/catalog');
      setCatalog(r.data?.device_types || {});
      setProtocols(r.data?.protocols || []);
    } catch (e: any) { message.error(e?.message || '加载能力目录失败'); }
  };
  const loadDevices = async () => {
    try {
      const r: any = await api.get('/hardware/devices?page=1&page_size=100');
      setDevices(Array.isArray(r.data) ? r.data : (r.data?.items || []));
    } catch (e: any) { message.error(e?.message || '加载设备失败'); }
  };
  useEffect(() => { loadCatalog(); loadDevices(); }, []);

  const run = async (endpoint: string, body: unknown, label: string, showResult = false) => {
    try {
      const r: any = await api.post(endpoint, body);
      message.success(`${label} 成功`);
      if (showResult) setResult(r.data);
      return r.data;
    } catch (e: any) {
      message.error(e?.message || `${label} 失败`);
      return null;
    }
  };

  const doRegister = async () => {
    try {
      const values = await form.validateFields();
      let config = {};
      if (values.config) { try { config = JSON.parse(values.config); } catch { message.error('配置 JSON 格式错误'); return; } }
      await run('/hardware/devices/register', { ...values, config }, '设备注册');
      setRegOpen(false); form.resetFields(); loadDevices();
    } catch (e: any) { if (e?.message) message.error(e.message); }
  };

  const cmdOptions = cmdDevice.startsWith('AGV')
    ? ['moveTo', 'pickUp', 'dropOff', 'charge', 'stop', 'status']
    : cmdDevice.startsWith('PLC')
      ? ['readRegister', 'writeRegister', 'startLine', 'stopLine', 'setSpeed']
      : cmdDevice.startsWith('RFID')
        ? ['readTag', 'writeTag', 'inventory']
        : ['status'];

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="硬件接入文档">
        <Space wrap>
          <Button type="primary" icon={<BookOutlined />}
            onClick={() => window.open(`${BACKEND_ORIGIN}/hardware-guide.html`, '_blank')}>
            查看硬件接入文档
          </Button>
          <Paragraph type="secondary" style={{ margin: 0 }}>
            v4.1 高可用架构：传感器 / AGV 运输车 / 扫码设备 / PLC / RFID 实操接入，TCP 真实协议可用，含心跳、重连、命令下发与幂等。
          </Paragraph>
        </Space>
      </Card>

      <Tabs defaultActiveKey="ops" items={[
        {
          key: 'ops', label: '实时操作', children: (
            <Card title="扫码 / 传感器 / 命令">
              <Space direction="vertical" style={{ width: '100%' }} size="large">
                <Space wrap>
                  <Input style={{ width: 140 }} value={deviceId} onChange={(e) => setDeviceId(e.target.value)} placeholder="扫码设备 ID" />
                  <Input style={{ width: 240 }} value={code} onChange={(e) => setCode(e.target.value)} placeholder="PRODUCT|QTY|in|out" />
                  <Button type="primary" onClick={() => run('/hardware/scans', { device_id: deviceId, code }, '扫码')}>扫码出入库</Button>
                  <Text type="secondary">格式：产品ID|数量|方向[|批次]，如 RM01|200|in</Text>
                </Space>
                <Space wrap>
                  <Input style={{ width: 140 }} value={sensorId} onChange={(e) => setSensorId(e.target.value)} placeholder="传感器 ID" />
                  <Button onClick={() => run('/hardware/sensors/sample', { device_id: sensorId }, '采样', true)}>单次采样</Button>
                  <Button onClick={() => run('/hardware/sensors/tick', {}, '批量采样', true)}>采样全部传感器</Button>
                </Space>
                <div style={{ borderTop: '1px solid #eee', paddingTop: 16 }}>
                  <Space wrap>
                    <Text strong>命令下发：</Text>
                    <Select style={{ width: 140 }} value={cmdDevice} onChange={setCmdDevice}
                      options={devices.map((d) => ({ label: d.device_id, value: d.device_id }))} />
                    <Select style={{ width: 150 }} value={cmdName} onChange={setCmdName}
                      options={cmdOptions.map((c) => ({ label: translateEnum(c) || c, value: c }))} />
                    <Input.TextArea style={{ width: 260 }} rows={1} value={cmdParams}
                      onChange={(e) => setCmdParams(e.target.value)} placeholder='{"target":"A01"}' />
                    <Button icon={<SendOutlined />} type="primary"
                      onClick={() => {
                        let params = {};
                        try { params = JSON.parse(cmdParams); } catch { message.error('参数 JSON 格式错误'); return; }
                        run(`/hardware/devices/${cmdDevice}/commands`, { command: cmdName, params }, '命令下发', true);
                      }}>下发</Button>
                    <Button icon={<HeartOutlined />} onClick={() => run(`/hardware/devices/${cmdDevice}/heartbeat`, {}, '心跳', true)}>心跳</Button>
                    <Button icon={<ReloadOutlined />} onClick={() => run('/hardware/heartbeat-all', {}, '全量巡检', true)}>全量巡检</Button>
                    <Button icon={<ApiOutlined />} onClick={() => run(`/hardware/devices/${cmdDevice}/read`, {}, '读取', true)}>读取状态</Button>
                  </Space>
                </div>
                {result && (
                  <Card size="small" title="最近一次返回">
                    <pre style={{ maxHeight: 220, overflow: 'auto', fontSize: 12, background: '#f6f8fa', padding: 12 }}>
                      {JSON.stringify(result, null, 2)}
                    </pre>
                  </Card>
                )}
              </Space>
            </Card>
          )
        },
        {
          key: 'catalog', label: '设备能力目录', children: (
            <Card title="支持的设备类型 / 协议 / 能力" extra={<Button size="small" icon={<ReloadOutlined />} onClick={loadCatalog}>刷新</Button>}>
              <Table size="small" rowKey="type" pagination={false}
                dataSource={Object.values(catalog).map((c) => ({ ...c }))}
                columns={[
                  { title: '类型', dataIndex: 'type', width: 100, render: (v: string) => translateEnum(v) },
                  { title: '名称', dataIndex: 'name', width: 120 },
                  { title: '类别', dataIndex: 'category', width: 100, render: (v: string) => translateEnum(v) },
                  { title: '支持协议', dataIndex: 'protocols', render: (v: string[]) => (v || []).map((p) => <Tag key={p}>{translateEnum(p)}</Tag>) },
                  { title: '能力', dataIndex: 'capabilities', render: (v: string[]) => (v || []).map((c) => <Tag key={c} color="blue">{translateEnum(c)}</Tag>) }
                ]} />
              <Paragraph type="secondary" style={{ marginTop: 12 }}>
                已注册协议：<Tag color="green">{protocols.map((p) => translateEnum(p)).join(' / ')}</Tag>
              </Paragraph>
            </Card>
          )
        },
        {
          key: 'devices', label: '设备台账', children: (
            <Space direction="vertical" style={{ width: '100%' }}>
              <Button icon={<PlusOutlined />} type="primary" onClick={() => setRegOpen(true)}>注册设备</Button>
              <DataTablePage title="设备台账" endpoint="/hardware/devices" rowKey="device_id" arrayData pageSize={50}
                columns={[
                  { title: '设备ID', dataIndex: 'device_id', width: 130 },
                  { title: '名称', dataIndex: 'name', width: 180 },
                  { title: '设备类型', dataIndex: 'type', width: 100, render: (v: string) => translateEnum(v) },
                  { title: '协议', dataIndex: 'protocol', width: 100, render: (v: string) => translateEnum(v) },
                  { title: '位置', dataIndex: 'location', width: 180 },
                  { title: '状态', dataIndex: 'status', width: 100, render: (v: string) => <Tag color={v === 'online' ? 'green' : 'default'}>{translateEnum(v)}</Tag> },
                  { title: '健康度', dataIndex: 'health', width: 100 }
                ]} />
            </Space>
          )
        },
        {
          key: 'events', label: '事件流水', children: (
            <DataTablePage title="硬件事件流水" endpoint="/hardware/events" rowKey="event_id"
              columns={[
                { title: '事件ID', dataIndex: 'event_id', width: 160 },
                { title: '设备ID', dataIndex: 'device_id', width: 120 },
                { title: '设备类型', dataIndex: 'device_type', width: 120, render: (v: string) => translateEnum(v) },
                { title: '动作', dataIndex: 'action', width: 110, render: (v: string) => translateEnum(v) },
                { title: '编码', dataIndex: 'code', width: 180 },
                { title: '时间', dataIndex: 'at', width: 200 }
              ]} />
          )
        }
      ]} />

      <Modal title="注册设备" open={regOpen} onOk={doRegister} onCancel={() => { setRegOpen(false); form.resetFields(); }} okText="注册">
        <Form form={form} layout="vertical">
          <Form.Item name="device_id" label="设备 ID"><Input placeholder="留空自动生成" /></Form.Item>
          <Form.Item name="name" label="设备名称" rules={[{ required: true, message: '请输入名称' }]}><Input /></Form.Item>
          <Form.Item name="type" label="设备类型" rules={[{ required: true }]}>
            <Select options={Object.keys(catalog).map((t) => ({ label: `${catalog[t].name} (${t})`, value: t }))} />
          </Form.Item>
          <Form.Item name="protocol" label="协议" initialValue="mock">
            <Select options={protocols.map((p) => ({ label: translateEnum(p), value: p }))} />
          </Form.Item>
          <Form.Item name="location" label="安装位置"><Input /></Form.Item>
          <Form.Item name="station" label="关联工位"><Input placeholder="如 S2" /></Form.Item>
          <Form.Item name="config" label="配置 JSON" extra='如 {"host":"192.168.1.50","port":9000} 或 {"metric":"temperature","threshold":85}'>
            <Input.TextArea rows={3} placeholder='{}' />
          </Form.Item>
        </Form>
      </Modal>
    </Space>
  );
}
