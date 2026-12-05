import { useEffect, useState } from 'react';
import {
  Button, Card, Form, Input, InputNumber, Modal, Select, Space, Table, Tag, Typography, message
} from 'antd';
import { api, query } from '../api/client';
import { formatCellValue, translateEnum } from '../i18n/enums';

const { Text, Paragraph } = Typography;

const CALC_LABELS: Record<string, string> = {
  atp: '可承诺量', mrp: '物料需求', mrp_advanced: '高级物料需求', kit: '齐套检查',
  oee: '设备综合效率', spc: '统计过程控制', spc_detect: '过程判异', profitability: '毛利分析',
  iqc: '来料检验门控', ipqc: '过程检验门控', oqc: '成品放行门控'
};

type OptModule = {
  round: number;
  key: string;
  label: string;
  id_field: string;
  prefix: string;
  table: string;
};

/** 优化能力中心：统一维护制造优化能力表，并提供关键业务计算入口。 */
export default function OptimizationPage() {
  const [modules, setModules] = useState<OptModule[]>([]);
  const [selected, setSelected] = useState('');
  const [rows, setRows] = useState<any[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [keyword, setKeyword] = useState('');
  const [loading, setLoading] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editing, setEditing] = useState<any>(null);
  const [form] = Form.useForm();
  const [calcResult, setCalcResult] = useState<any>(null);
  const [calcKind, setCalcKind] = useState('');

  const current = modules.find((m) => m.key === selected);

  const loadModules = async () => {
    const res = await api.get<any>('/opt/modules');
    const items: OptModule[] = res.data.items || [];
    setModules(items);
    if (items.length && !selected) setSelected(items[0].key);
  };

  const loadRows = async () => {
    if (!selected) return;
    setLoading(true);
    try {
      const res = await api.get<any>(`/opt/${selected}${query({
        page, page_size: 20, keyword: keyword || undefined
      })}`);
      setRows(res.data.items || []);
      setTotal(res.data.meta?.total || 0);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => { loadModules(); }, []);
  useEffect(() => { setPage(1); loadRows(); }, [selected]);
  useEffect(() => { loadRows(); }, [page, keyword]);

  const openCreate = () => {
    setEditing(null);
    form.resetFields();
    form.setFieldsValue({ status: '正常', qty: 0, amount: 0 });
    setModalOpen(true);
  };

  const openEdit = (row: any) => {
    setEditing(row);
    form.setFieldsValue(row);
    setModalOpen(true);
  };

  const submit = async () => {
    const values = await form.validateFields();
    if (editing && current) {
      await api.put(`/opt/${selected}/${editing[current.id_field]}`, values);
      message.success('已更新');
    } else {
      await api.post(`/opt/${selected}`, values);
      message.success('已创建');
    }
    setModalOpen(false);
    loadRows();
  };

  const remove = async (row: any) => {
    if (!current) return;
    Modal.confirm({
      title: '确认删除',
      content: `删除 ${row.name || row.code}？`,
      onOk: async () => {
        await api.del(`/opt/${selected}/${row[current.id_field]}`);
        message.success('已删除');
        loadRows();
      }
    });
  };

  const runCalc = async (kind: string) => {
    const samples: Record<string, any> = {
      atp: { product_id: 'P202611291026180043', qty: 10, demand_date: '2026-12-05' },
      mrp: { product_id: 'P202611291026180043', qty: 100, demand_date: '2026-12-10', lead_days: 7 },
      kit: { work_order_id: 'WO-CHECK', qty: 100 },
      oee: { planned_minutes: 480, downtime_minutes: 30, ideal_cycle_sec: 30, output_qty: 800, good_qty: 780 },
      spc: { characteristic: '灯罩透光率', values: [91, 92, 90, 93, 92, 91, 94, 90, 92, 91] },
      profitability: { revenue: 100000, material_cost: 55000, labor_cost: 12000, overhead_cost: 8000 }
    };
    if (kind === 'spc_detect') {
      samples.spc_detect = { characteristic: '透光率-判异校验',
        values: [90, 91, 90, 92, 91, 90, 91, 92, 90, 91, 300], usl: 100, lsl: 80, target: 90 };
    }
    if (kind === 'mrp_advanced') {
      samples.mrp_advanced = { product_id: 'P001', qty: 55, demand_date: '2026-12-20',
        lead_days: 5, lot_rule: 'FOQ', lot_size: 50, use_substitutes: true };
    }
    try {
      const endpoint = kind === 'spc_detect' ? 'spc' : (kind === 'mrp_advanced' ? 'mrp' : kind);
      const res = await api.post<any>(`/opt/calc/${endpoint}`, samples[kind]);
      message.success(`${CALC_LABELS[kind] || kind} 计算完成`);
      setCalcKind(kind);
      setCalcResult(res.data);
    } catch (e: any) {
      message.error(e.message || '计算失败');
    }
  };

  const runGate = async (kind: string) => {
    try {
      let res: any;
      if (kind === 'iqc') {
        res = await api.post<any>('/mfg/quality/gate-receive/PO-CHK-' + Date.now(), { force: false });
      } else if (kind === 'ipqc') {
        res = await api.post<any>('/mfg/quality/gate-report', { workorder_id: 'WO-CHK', operation_id: 'OP10', force: false });
      } else if (kind === 'oqc') {
        res = await api.post<any>('/mfg/quality/gate-ship/WO-CHK', { force: false });
      }
      setCalcKind(kind);
      setCalcResult(res.data);
      message.success('门控已执行');
    } catch (e: any) {
      message.info(e.message || '门控拒绝（符合预期）');
      setCalcKind(kind);
      setCalcResult({ 门控结果: '拒绝', 原因: e.message || '未满足放行条件' });
    }
  };

  const groupedOptions = Array.from(new Set(modules.map((m) => m.round))).map((round) => ({
    label: `分组 ${round}`,
    options: modules.filter((m) => m.round === round).map((m) => ({
      label: `${m.label}（${m.key}）`, value: m.key
    }))
  }));

  const columns = [
    { title: '分组', dataIndex: 'round_no', width: 80 },
    { title: '编码', dataIndex: 'code', width: 150 },
    { title: '名称', dataIndex: 'name' },
    { title: '状态', dataIndex: 'status', render: (v: any) => <Tag color="blue">{translateEnum(v)}</Tag> },
    { title: '数量', dataIndex: 'qty', width: 100, render: (v: any, row: any) => formatCellValue('qty', v, row) },
    { title: '金额', dataIndex: 'amount', width: 110, render: (v: any) => formatCellValue('amount', v) },
    { title: '关联ID', dataIndex: 'ref_id', width: 140 },
    { title: '负责人', dataIndex: 'owner', width: 110 },
    { title: '创建时间', dataIndex: 'created_at', width: 170 },
    {
      title: '操作', width: 130,
      render: (_: any, row: any) => (
        <Space size="small">
          <Button size="small" onClick={() => openEdit(row)}>编辑</Button>
          <Button size="small" danger onClick={() => remove(row)}>删除</Button>
        </Space>
      )
    }
  ];

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="优化能力中心">
        <Paragraph type="secondary" style={{ marginBottom: 8 }}>
          参考 SAP S/4HANA、Oracle NetSuite、Siemens Opcenter、DELMIA Apriso 等制造业软件沉淀的能力。
          共 {modules.length} 张能力表，覆盖 {new Set(modules.map((m) => m.round)).size} 个能力分组。
        </Paragraph>
        <Space wrap>
          <Text>能力模块：</Text>
          <Select
            showSearch
            style={{ width: 360 }}
            value={selected || undefined}
            options={groupedOptions}
            optionFilterProp="label"
            onChange={(v) => setSelected(v)}
            placeholder="选择优化能力模块"
          />
          <Input.Search
            allowClear
            style={{ width: 240 }}
            placeholder="搜索编码/名称/状态"
            onSearch={setKeyword}
            onChange={(e) => !e.target.value && setKeyword('')}
          />
          <Button type="primary" onClick={openCreate}>新建记录</Button>
          <Button onClick={loadRows}>刷新</Button>
        </Space>
      </Card>

      <Card size="small" title="关键业务计算">
        <Space wrap>
          <Button onClick={() => runCalc('atp')}>ATP 可承诺</Button>
          <Button onClick={() => runCalc('mrp')}>MRP 净需求</Button>
          <Button onClick={() => runCalc('mrp_advanced')}>MRP 高级(批量+替代料)</Button>
          <Button onClick={() => runCalc('kit')}>齐套检查</Button>
          <Button onClick={() => runCalc('oee')}>OEE 计算</Button>
          <Button onClick={() => runCalc('spc')}>SPC 控制限</Button>
          <Button onClick={() => runCalc('spc_detect')}>SPC 判异(含超限点)</Button>
          <Button onClick={() => runCalc('profitability')}>毛利分析</Button>
        </Space>
      </Card>

      <Card size="small" title="质量强制门控">
        <Paragraph type="secondary" style={{ marginBottom: 8 }}>
          齐套/ATP/QMS 强制门控：未满足条件时拒绝执行，查看下方结果中的拒绝原因。
        </Paragraph>
        <Space wrap>
          <Button danger onClick={() => runGate('iqc')}>IQC 收货放行门控</Button>
          <Button danger onClick={() => runGate('ipqc')}>IPQC/FAI 报工门控</Button>
          <Button danger onClick={() => runGate('oqc')}>OQC 成品放行门控</Button>
        </Space>
      </Card>

      <Table
        rowKey={current ? current.id_field : 'code'}
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={{
          current: page, pageSize: 20, total,
          onChange: (p) => setPage(p), showSizeChanger: false, showTotal: (t) => `共 ${t} 条`
        }}
      />

      <Modal
        title={editing ? '编辑记录' : '新建记录'}
        open={modalOpen}
        onCancel={() => setModalOpen(false)}
        onOk={submit}
        okText="保存"
        cancelText="取消"
      >
        <Form form={form} layout="vertical">
          <Form.Item name="code" label="编码"><Input /></Form.Item>
          <Form.Item name="name" label="名称"><Input /></Form.Item>
          <Form.Item name="status" label="状态"><Input /></Form.Item>
          <Form.Item name="qty" label="数量/值"><InputNumber style={{ width: '100%' }} /></Form.Item>
          <Form.Item name="amount" label="金额(分)"><InputNumber style={{ width: '100%' }} /></Form.Item>
          <Form.Item name="ref_id" label="关联ID"><Input /></Form.Item>
          <Form.Item name="ref_type" label="关联类型"><Input /></Form.Item>
          <Form.Item name="plan_date" label="计划日期"><Input placeholder="YYYY-MM-DD" /></Form.Item>
          <Form.Item name="owner" label="负责人"><Input /></Form.Item>
        </Form>
      </Modal>

      <Modal
        title={`计算结果 · ${CALC_LABELS[calcKind] || calcKind}`}
        open={!!calcResult}
        onCancel={() => setCalcResult(null)}
        footer={<Button type="primary" onClick={() => setCalcResult(null)}>关闭</Button>}
        width={720}
      >
        <pre style={{ background: '#f5f5f5', padding: 12, maxHeight: 480, overflow: 'auto' }}>
          {JSON.stringify(calcResult, null, 2)}
        </pre>
      </Modal>
    </Space>
  );
}
