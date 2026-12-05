import { useEffect, useState } from 'react';
import { Button, Card, Space, Typography, Tabs, Tag, Table, Modal, Form, Input, InputNumber, message, Descriptions, Statistic, Row, Col, Select } from 'antd';
import { PlusOutlined, ReloadOutlined, SwapOutlined, ContainerOutlined, ClusterOutlined, AuditOutlined } from '@ant-design/icons';
import { api } from '../api/client';
import { translateEnum } from '../i18n/enums';

const { Paragraph, Text } = Typography;

const unit = (v: any, row: any) => `${v ?? 0} ${row.unit || '件'}`;

export default function InventoryLedgerPage() {
  const [summary, setSummary] = useState<any>({});
  const [warehouses, setWarehouses] = useState<any[]>([]);
  const [locations, setLocations] = useState<any[]>([]);
  const [postOpen, setPostOpen] = useState(false);
  const [countOpen, setCountOpen] = useState(false);
  const [form] = Form.useForm();
  const [countForm] = Form.useForm();

  const loadSummary = async () => {
    try {
      const r: any = await api.get('/inventory/items');
      setSummary(r.data || {});
    } catch (e: any) { message.error(e?.message || '加载库存汇总失败'); }
  };
  const loadMaster = async () => {
    try {
      const [w, l]: any[] = await Promise.all([
        api.get('/inventory/warehouses'), api.get('/inventory/locations')
      ]);
      setWarehouses(Array.isArray(w.data) ? w.data : []);
      setLocations(Array.isArray(l.data) ? l.data : []);
    } catch (e: any) { message.error(e?.message || '加载主数据失败'); }
  };
  useEffect(() => { loadSummary(); loadMaster(); }, []);

  const doPost = async () => {
    try {
      const v = await form.validateFields();
      const body: any = {
        action: v.action, product_id: v.product_id, warehouse: v.warehouse,
        qty: v.qty, biz_type: v.biz_type || 'manual', biz_id: v.biz_id || '',
        location_code: v.location_code || '', batch_no: v.batch_no || '',
        reason: v.reason || '', allow_negative: !!v.allow_negative
      };
      if (v.action === 'transfer') { body.to_warehouse = v.to_warehouse; body.to_location_code = v.to_location_code; }
      const r: any = await api.post('/inventory/transactions', body);
      message.success(`库存事务已提交（${r.data?.transaction_id || '成功'}）`);
      setPostOpen(false); form.resetFields(); loadSummary();
    } catch (e: any) { message.error(e?.message || '提交失败'); }
  };

  const doCreateCount = async () => {
    try {
      const v = await countForm.validateFields();
      await api.post('/inventory/counts', v);
      message.success('盘点单已生成');
      setCountOpen(false); countForm.resetFields();
    } catch (e: any) { message.error(e?.message || '生成盘点单失败'); }
  };

  const itemColumns = [
    { title: '产品ID', dataIndex: 'product_id', width: 90 },
    { title: '产品名称', dataIndex: 'product_name', width: 160 },
    { title: '物料ID', dataIndex: 'material_id', width: 90 },
    { title: '仓库', dataIndex: 'warehouse', width: 90 },
    { title: '库位', dataIndex: 'location_code', width: 100, render: (v: string) => v ? <Tag color="blue">{v}</Tag> : '-' },
    { title: '批次', dataIndex: 'batch_no', width: 120 },
    { title: '效期', dataIndex: 'expiry_date', width: 110 },
    { title: '账面库存', dataIndex: 'on_hand', width: 110, render: unit },
    { title: '已预留', dataIndex: 'reserved', width: 100, render: unit },
    { title: '冻结', dataIndex: 'frozen', width: 90, render: unit },
    { title: '在途', dataIndex: 'in_transit', width: 90, render: unit },
    { title: '可用', dataIndex: 'available', width: 100, render: (v: any, r: any) => <Text strong type="success">{unit(v, r)}</Text> },
    { title: '版本', dataIndex: 'version', width: 70 },
    { title: '质量状态', dataIndex: 'quality_status', width: 100, render: (v: string) => <Tag color={v === 'qualified' ? 'green' : 'orange'}>{translateEnum(v)}</Tag> }
  ];

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small">
        <Row gutter={24}>
          <Col><Statistic title="账面库存合计" value={summary.total_on_hand ?? 0} suffix="件" /></Col>
          <Col><Statistic title="已预留" value={summary.total_reserved ?? 0} suffix="件" /></Col>
          <Col><Statistic title="冻结" value={summary.total_frozen ?? 0} suffix="件" /></Col>
          <Col><Statistic title="可用库存" value={summary.total_available ?? 0} suffix="件" valueStyle={{ color: '#1677ff' }} /></Col>
          <Col><Statistic title="明细行数" value={summary.count ?? 0} suffix="行" /></Col>
        </Row>
        <Paragraph type="secondary" style={{ marginTop: 8, marginBottom: 0 }}>
          库存按 <Text code>产品 × 仓库 × 库位 × 批次</Text> 粒度建模；可用库存 = 账面 - 预留 - 冻结。支持幂等、乐观锁、FEFO 批次分配、不可变事务流水。
        </Paragraph>
      </Card>

      <Tabs defaultActiveKey="items" items={[
        {
          key: 'items', label: '库存明细账', children: (
            <Card title="库存明细" extra={<Space><Button icon={<PlusOutlined />} type="primary" onClick={() => setPostOpen(true)}>库存事务</Button><Button icon={<ReloadOutlined />} onClick={loadSummary}>刷新</Button></Space>}>
              <Table size="small" rowKey="item_id" dataSource={summary.rows || []} columns={itemColumns as any}
                pagination={{ pageSize: 20 }} scroll={{ x: 1500 }} />
            </Card>
          )
        },
        {
          key: 'transactions', label: '事务流水', children: (
            <DataTable endpoint="/inventory/transactions" rowKey="transaction_id"
              columns={[
                { title: '事务ID', dataIndex: 'transaction_id', width: 160 },
                { title: '幂等键', dataIndex: 'idempotency_key', width: 180 },
                { title: '业务类型', dataIndex: 'biz_type', width: 120, render: (v: any) => translateEnum(v) },
                { title: '单据号', dataIndex: 'biz_id', width: 120 },
                { title: '动作', dataIndex: 'action', width: 100, render: (v: any) => translateEnum(v) },
                { title: '产品ID', dataIndex: 'product_id', width: 90 },
                { title: '变动量', dataIndex: 'qty', width: 90 },
                { title: '方向', dataIndex: 'direction', width: 70, render: (v: any) => ({ in: '入库', out: '出库', increase: '增加', decrease: '减少' } as any)[v] || translateEnum(v) },
                { title: '前', dataIndex: 'qty_before', width: 70 },
                { title: '后', dataIndex: 'qty_after', width: 70 },
                { title: '操作人', dataIndex: 'operator', width: 100 },
                { title: '时间', dataIndex: 'occurred_at', width: 180 }
              ]} />
          )
        },
        {
          key: 'reservations', label: '预留单', children: (
            <DataTable endpoint="/inventory/reservations" rowKey="reservation_id"
              columns={[
                { title: '预留ID', dataIndex: 'reservation_id', width: 160 },
                { title: '产品ID', dataIndex: 'product_id', width: 90 },
                { title: '仓/库位', dataIndex: 'location_code', width: 120 },
                { title: '批次', dataIndex: 'batch_no', width: 110 },
                { title: '数量', dataIndex: 'qty', width: 90 },
                { title: '业务', dataIndex: 'biz_type', width: 120, render: (v: any) => translateEnum(v) },
                { title: '单据号', dataIndex: 'biz_id', width: 120 },
                { title: '状态', dataIndex: 'status', width: 100, render: (v: string) => <Tag color={v === 'active' ? 'processing' : 'default'}>{translateEnum(v)}</Tag> }
              ]} />
          )
        },
        {
          key: 'counts', label: '盘点', children: (
            <Card title="盘点单" extra={<Button icon={<PlusOutlined />} type="primary" onClick={() => setCountOpen(true)}>生成盘点单</Button>}>
              <DataTable endpoint="/inventory/counts" rowKey="count_id"
                columns={[
                  { title: '盘点单ID', dataIndex: 'count_id', width: 160 },
                  { title: '仓库', dataIndex: 'warehouse', width: 100 },
                  { title: '库位', dataIndex: 'location_code', width: 100 },
                  { title: '盘点日期', dataIndex: 'count_date', width: 120 },
                  { title: '盘点人', dataIndex: 'operator', width: 100 },
                  { title: '状态', dataIndex: 'status', width: 100, render: (v: string) => <Tag color={v === 'done' ? 'green' : 'orange'}>{translateEnum(v)}</Tag> }
                ]} />
            </Card>
          )
        },
        {
          key: 'master', label: '仓库 / 库位 / 批次', children: (
            <Space direction="vertical" style={{ width: '100%' }}>
              <Card size="small" title="仓库"><Table size="small" rowKey="warehouse_id" pagination={false}
                dataSource={warehouses} columns={[
                  { title: '编码', dataIndex: 'code', width: 120 },
                  { title: '名称', dataIndex: 'name', width: 160 },
                  { title: '类型', dataIndex: 'type', width: 100, render: (v: string) => translateEnum(v) },
                  { title: '负责人', dataIndex: 'manager', width: 100 }
                ]} /></Card>
              <Card size="small" title="库位"><Table size="small" rowKey="location_id" pagination={false}
                dataSource={locations} columns={[
                  { title: '库位编码', dataIndex: 'code', width: 120 },
                  { title: '仓库', dataIndex: 'warehouse', width: 100 },
                  { title: '库区', dataIndex: 'zone', width: 80 },
                  { title: '巷道', dataIndex: 'aisle', width: 80 },
                  { title: '货架', dataIndex: 'rack', width: 80 },
                  { title: '层', dataIndex: 'level', width: 60 },
                  { title: '位', dataIndex: 'bin', width: 60 },
                  { title: '容量', dataIndex: 'capacity', width: 90 },
                  { title: '状态', dataIndex: 'status', width: 90, render: (v: string) => translateEnum(v) }
                ]} /></Card>
              <DataTable endpoint="/inventory/batches" rowKey="batch_id"
                columns={[
                  { title: '批次ID', dataIndex: 'batch_id', width: 140 },
                  { title: '批次号', dataIndex: 'batch_no', width: 130 },
                  { title: '产品ID', dataIndex: 'product_id', width: 90 },
                  { title: '仓库', dataIndex: 'warehouse', width: 90 },
                  { title: '生产日期', dataIndex: 'production_date', width: 120 },
                  { title: '效期', dataIndex: 'expiry_date', width: 120 },
                  { title: '供应商', dataIndex: 'supplier', width: 120 },
                  { title: '质量状态', dataIndex: 'quality_status', width: 100, render: (v: string) => translateEnum(v) }
                ]} />
            </Space>
          )
        }
      ]} />

      <Modal title="库存事务（入库/出库/预留/调拨/调整）" open={postOpen} onOk={doPost} onCancel={() => { setPostOpen(false); form.resetFields(); }} okText="提交">
        <Form form={form} layout="vertical" initialValues={{ action: 'inbound', warehouse: '上海仓', qty: 1 }}>
          <Form.Item name="action" label="动作" rules={[{ required: true }]}>
            <Select options={[
              { label: '入库 inbound', value: 'inbound' }, { label: '出库扣减 deduct', value: 'deduct' },
              { label: '预留 reserve', value: 'reserve' }, { label: '释放预留 release', value: 'release' },
              { label: '调拨 transfer', value: 'transfer' }, { label: '调整 adjust', value: 'adjust' },
              { label: '冻结 freeze', value: 'freeze' }, { label: '解冻 unfreeze', value: 'unfreeze' }
            ]} />
          </Form.Item>
          <Form.Item name="product_id" label="产品/物料 ID" rules={[{ required: true, message: '请输入产品ID' }]}><Input /></Form.Item>
          <Space style={{ width: '100%' }}>
            <Form.Item name="warehouse" label="仓库" style={{ width: '47%' }}><Input /></Form.Item>
            <Form.Item name="location_code" label="库位编码" style={{ width: '47%' }}><Input placeholder="如 A-01-01（可空）" /></Form.Item>
          </Space>
          <Space style={{ width: '100%' }}>
            <Form.Item name="batch_no" label="批次号" style={{ width: '47%' }}><Input placeholder="可空=FEFO自动分配" /></Form.Item>
            <Form.Item name="qty" label="数量" style={{ width: '47%' }}><InputNumber min={0} style={{ width: '100%' }} /></Form.Item>
          </Space>
          <Form.Item name="to_warehouse" label="调拨目标仓库（仅 transfer）"><Input /></Form.Item>
          <Form.Item name="to_location_code" label="调拨目标库位（仅 transfer）"><Input /></Form.Item>
          <Space style={{ width: '100%' }}>
            <Form.Item name="biz_type" label="业务类型" style={{ width: '47%' }}><Input placeholder="manual/sales_out/..." /></Form.Item>
            <Form.Item name="biz_id" label="业务单据号" style={{ width: '47%' }}><Input /></Form.Item>
          </Space>
          <Form.Item name="reason" label="原因备注"><Input /></Form.Item>
        </Form>
      </Modal>

      <Modal title="生成盘点单" open={countOpen} onOk={doCreateCount} onCancel={() => { setCountOpen(false); countForm.resetFields(); }} okText="生成">
        <Form form={countForm} layout="vertical" initialValues={{ warehouse: '上海仓' }}>
          <Form.Item name="warehouse" label="仓库"><Input /></Form.Item>
          <Form.Item name="location_code" label="库位编码（可空=全仓）"><Input /></Form.Item>
          <Form.Item name="count_date" label="盘点日期"><Input placeholder="YYYY-MM-DD（可空=今天）" /></Form.Item>
          <Form.Item name="remark" label="备注"><Input /></Form.Item>
        </Form>
      </Modal>
    </Space>
  );
}

/** 轻量数据表格：分页数据来自 ApiEnvelope.data.items 或数组。 */
function DataTable({ endpoint, rowKey, columns }: { endpoint: string; rowKey: string; columns: any[] }) {
  const [rows, setRows] = useState<any[]>([]);
  const [loading, setLoading] = useState(false);
  const load = async () => {
    setLoading(true);
    try {
      const r: any = await api.get(`${endpoint}${endpoint.includes('?') ? '&' : '?'}page=1&page_size=100`);
      setRows(Array.isArray(r.data) ? r.data : (r.data?.items || []));
    } catch (e: any) { message.error(e?.message || '加载失败'); }
    finally { setLoading(false); }
  };
  useEffect(() => { load(); }, [endpoint]);
  return (
    <Card size="small" extra={<Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>}>
      <Table size="small" loading={loading} rowKey={rowKey} dataSource={rows} columns={columns} pagination={{ pageSize: 20 }} scroll={{ x: 1100 }} />
    </Card>
  );
}
