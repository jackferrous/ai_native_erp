import { useEffect, useState } from 'react';
import React from 'react';
import dayjs from 'dayjs';
import {
  Alert, Button, Card, Col, DatePicker, Descriptions, Form, Input, InputNumber, Modal, Popconfirm, Row, Select, Space, Table, Tag, Typography, message
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import DataTablePage, { safeCellText, DetailView } from '../components/DataTablePage';
import CreateModal from '../components/CreateModal';
import type { FormField } from '../components/CreateModal';
import { api } from '../api/client';
import { fieldLabel } from '../i18n/fields';
import { formatCellValue } from '../i18n/enums';
import { isTerminalDocStatus, canMutateDocStatus } from '../utils/docStatus';
import { openFactory } from '../utils/factory';
import SalesOrderModal from '../components/SalesOrderModal';
import CustomerModal from '../components/CustomerModal';
import WorkOrderModal from '../components/WorkOrderModal';

const { Text, Paragraph } = Typography;

const cols = (...fields: string[]): ColumnsType<any> =>
  fields.map((f) => ({ title: fieldLabel(f), dataIndex: f, key: f, width: 150,
    render: (v: any, row: any) => formatCellValue(f, v, row) }));

const parseJson = (s: any, fallback: any) => {
  if (s === undefined || s === null || s === '') return fallback;
  if (typeof s === 'object') return s;
  try { return JSON.parse(s); } catch { message.warning('JSON 格式有误，已按空处理'); return fallback; }
};

/** 单据状态取值：质检单用 result，其余用 status。 */
const docState = (row: any): string => String(
  row?.status ?? row?.result ?? row?.inspection?.status ?? row?.inspection?.result ?? '');
/** 非终态且按状态机允许更新 */
const canUpdateDoc = (row: any): boolean => canMutateDocStatus(docState(row));

// ============================================================
// 销售模块
// ============================================================

export function SalesOrdersPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const [paymentRow, setPaymentRow] = useState<any>(null);
  const [paymentAmount, setPaymentAmount] = useState<number | null>(null);
  const [paymentSubmitting, setPaymentSubmitting] = useState(false);
  const ticketFields: FormField[] = [
    { name: 'order_id', label: '来源订单', type: 'select', placeholder: '选择销售订单（可留空）',
      optionEndpoint: '/sales/orders?page=1&page_size=100', optionLabel: (r) => `${r.order_id} · ${r.company || ''}`, optionValue: 'order_id' },
    { name: 'type_code', label: '工单类型', type: 'select', required: true, placeholder: '投诉/退款/质量问题',
      optionEndpoint: '/service/ticket-types?page=1&page_size=100', optionLabel: 'name', optionValue: 'code',
      options: [{ label: '投诉', value: 'complaint' }, { label: '退款', value: 'refund' },
                { label: '质量问题', value: 'quality' }, { label: '咨询', value: 'consult' }] },
    { name: 'title', label: '标题', required: true, placeholder: '如 灯罩破损申请退款' },
    { name: 'customer_id', label: '客户', type: 'select', placeholder: '留空则从订单带出',
      optionEndpoint: '/customers?page=1&page_size=100', optionLabel: 'company', optionValue: 'customer_id' },
    { name: 'priority', label: '优先级', type: 'select', initialValue: 'normal',
      options: [{ label: '低', value: 'low' }, { label: '普通', value: 'normal' }, { label: '高', value: 'high' }] },
    { name: 'description', label: '描述', type: 'textarea', placeholder: '问题描述' },
  ];

  /** 收款改为弹窗登记：默认带出剩余应收（元），避免一键按全额重复收款。 */
  const openPayment = async (row: any) => {
    try {
      const res: any = await api.get(`/finance/receivables?page=1&page_size=100&keyword=${encodeURIComponent(row.order_id)}`);
      const ars: any[] = res.data?.items || [];
      const paidFen = ars
        .filter((a) => a.status === '已收款')
        .reduce((sum, a) => sum + (Number(a.amount) || 0), 0);
      const totalFen = Number(row.total_amount) || 0;
      const remainingFen = Math.max(0, totalFen - paidFen);
      if (remainingFen <= 0) {
        message.info('该订单应收已收齐');
        return;
      }
      setPaymentRow(row);
      setPaymentAmount(remainingFen / 100);
    } catch (e: any) {
      message.error(e?.message || '应收明细加载失败');
    }
  };

  const submitPayment = async () => {
    if (!paymentRow || !paymentAmount || paymentAmount <= 0) {
      message.warning('请输入大于 0 的收款金额');
      return;
    }
    setPaymentSubmitting(true);
    try {
      await api.post(`/sales/orders/${paymentRow.order_id}/payment`, {
        amount: Math.round(paymentAmount * 100)
      });
      message.success('收款已登记');
      setPaymentRow(null);
      setRefreshKey((k) => k + 1);
    } catch (e: any) {
      message.error(e?.message || '收款登记失败');
    } finally {
      setPaymentSubmitting(false);
    }
  };

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <Space wrap>
          <SalesOrderModal onSuccess={() => setRefreshKey((k) => k + 1)} />
          <CreateModal key={'ticket' + refreshKey} title="从订单创建客服工单" buttonText="创建客服工单"
            fields={ticketFields} endpoint="/service/tickets"
            transform={(v) => ({ ...v, order_id: v.order_id || undefined, customer_id: v.customer_id || undefined })}
            onSuccess={() => setRefreshKey((k) => k + 1)} />
        </Space>
      </Card>
      <DataTablePage key={'so' + refreshKey}
        title="销售订单"
        description="支持多产品下单、单价3位小数修改、总价自动计算、交期按产线产能自动预估。下单联动库存预留、生产工单、财务借贷分录与人事业绩。点击行查看完整明细并在详情内操作。"
        endpoint="/sales/orders" rowKey="order_id"
        columns={cols('order_id', 'customer_id', 'company', 'product_names', 'total_amount', 'created_by_name', 'status', 'delivery_date', 'logistics_id', 'created_at')}
        detailActions={[
          { label: '确认订单', endpoint: '/mfg/sales-orders/{id}/confirm', method: 'POST', body: { force: false },
            visibleWhen: (row) => ['待确认', '预览', 'pending'].includes(docState(row)) },
          { label: '登记收款', onClick: openPayment,
            visibleWhen: (row) => !isTerminalDocStatus(docState(row))
              && !['待确认', '预览', 'pending'].includes(docState(row)) }
        ]} />
      <Modal title={`登记收款 · ${paymentRow?.order_id || ''}`} open={!!paymentRow}
        onCancel={() => setPaymentRow(null)} onOk={submitPayment}
        okText="确认收款" cancelText="取消" confirmLoading={paymentSubmitting} destroyOnHidden>
        <Paragraph type="secondary">
          订单应收：{formatCellValue('total_amount', paymentRow?.total_amount, paymentRow)}。默认填入剩余未收金额，可修改为本次实际收款。
        </Paragraph>
        <InputNumber min={0.01} precision={2} step={0.01} style={{ width: '100%' }}
          addonBefore="¥" value={paymentAmount} onChange={setPaymentAmount} />
      </Modal>
    </Space>
  );
}

export function SalesCustomersPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const [transferRow, setTransferRow] = useState<any>(null);
  const [users, setUsers] = useState<any[]>([]);
  useEffect(() => {
    api.get('/system/users?page=1&page_size=100').then((r: any) => setUsers(r.data?.items || [])).catch(() => undefined);
  }, []);
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <Space wrap>
          <CustomerModal onSuccess={() => setRefreshKey((k) => k + 1)} />
          <Text type="secondary">同手机号由不同人创建时会提示确认，可选择是否创建；客户可在明细中转移给其他负责人。</Text>
        </Space>
      </Card>
      <DataTablePage key={'c' + refreshKey} title="客户主数据"
        description="销售订单与客服工单的客户下拉实时取自该接口。点击行查看完整客户信息，可转移负责人。"
        endpoint="/customers" rowKey="customer_id"
        columns={cols('customer_id', 'company', 'phone', 'contact', 'industry', 'region', 'level', 'created_by', 'created_at')}
        rowButtons={[{ label: '转移客户', onClick: (row) => setTransferRow(row) }]} />
      <Modal title={`转移客户 · ${transferRow?.company || ''}`} open={!!transferRow}
        onCancel={() => setTransferRow(null)} footer={null} destroyOnHidden>
        <Paragraph type="secondary">选择新的负责人，转移后该客户数据将出现在新负责人的数据权限范围内。</Paragraph>
        <Select placeholder="选择接收人" style={{ width: '100%' }}
          options={users.map((u) => ({ label: `${u.real_name}（${u.username}）`, value: u.user_id }))}
          onChange={async (v) => {
            try {
              await api.post(`/customers/${transferRow.customer_id}/transfer`, { to_user_id: v });
              message.success('客户已转移'); setTransferRow(null); setRefreshKey((k) => k + 1);
            } catch (e: any) { message.error(e.message || '转移失败'); }
          }} />
      </Modal>
    </Space>
  );
}

export function SalesProductsPage() {
  // 销售模块只负责查看成品/半成品，不创建产品、不显示生产资料
  return <ProductTable title="产品目录（销售成品 / 半成品）"
    description="产品由生产主数据维护；此处仅供销售下单参考，仅显示成品与半成品。"
    categoryIn="销售成品,半成品" showPrice={false} zhTiers />;
}

// ============================================================
// 产品编辑弹窗（新建 / 修改）：动态产线 + 库存物料 BOM 选择器
// ============================================================

interface BomLine { material_id: string; qty_per_unit: number; }
interface LineCapacity { pipeline_id: string; daily_capacity: number; }

const SALES_CATEGORIES = [
  { label: '销售成品', value: '销售成品' },
  { label: '半成品', value: '半成品' }
];
// 生产性质的原料分类：原料为主，补充辅料/包材/外购件等常见生产资料分类
const MATERIAL_CATEGORIES = [
  { label: '原料', value: '原料' },
  { label: '辅料', value: '辅料' },
  { label: '包材', value: '包材' },
  { label: '外购件', value: '外购件' },
  { label: '生产资料', value: '生产资料' }
];

function ProductEditor({ product, onSuccess, trigger, categoryOptions, requirePipeline = true, requireBom }: {
  product?: any; onSuccess: () => void; trigger?: React.ReactNode;
  categoryOptions?: Array<{ label: string; value: string }>; requirePipeline?: boolean; requireBom?: boolean;
}) {
  // 原料品：requirePipeline=false 且 requireBom=false，产线与消耗物料均不展示
  const showBom = requireBom === undefined ? requirePipeline : requireBom;
  const catOptions = categoryOptions || SALES_CATEGORIES;
  const [open, setOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm();
  const [lines, setLines] = useState<any[]>([]);      // 可选产线
  const [materials, setMaterials] = useState<any[]>([]); // 可选物料
  const [lineCaps, setLineCaps] = useState<LineCapacity[]>([]); // 关联产线 + 日产量
  const [bom, setBom] = useState<BomLine[]>([]);
  const editing = !!product;

  useEffect(() => {
    if (!open) return;
    // 原料品不展示产线/BOM，无需请求下拉数据
    if (requirePipeline) api.get('/pipelines?page=1&page_size=100').then((r: any) => setLines(r.data?.items || [])).catch(() => undefined);
    if (showBom) api.get('/inventory/materials?page=1&page_size=100').then((r: any) => setMaterials(r.data?.items || [])).catch(() => undefined);
    if (product) {
      // 读取已关联产线及其日产量：优先 product.product_pipelines / product.lines，否则按 pipeline_ids
      let linked: any[] = product.product_pipelines || product.lines || [];
      if (!linked.length && product.pipeline_ids) {
        const ids = Array.isArray(product.pipeline_ids) ? product.pipeline_ids : [product.pipeline_ids];
        linked = ids.map((v: any) => typeof v === 'object' ? v : { pipeline_id: v });
      }
      setLineCaps(linked.map((l: any) => ({
        pipeline_id: String(l.pipeline_id), daily_capacity: Number(l.daily_capacity || 0)
      })));
      setBom((product.bom || []).map((b: any) => ({
        material_id: String(b.material_id || ''), qty_per_unit: Number(b.qty_per_unit || 1)
      })));
      form.setFieldsValue({
        name: product.name, category: product.category,
        unit: product.unit || '个', spec: product.spec || '',
        status: product.status, specJson: JSON.stringify(product.specs || {}, null, 2),
        tiersJson: JSON.stringify(product.price_tiers || [], null, 2), description: product.description || ''
      });
    } else {
      form.resetFields();
      setLineCaps([]);
      setBom([]);
    }
  }, [open, product, form]);

  const setLineCap = (idx: number, key: keyof LineCapacity, value: any) => {
    setLineCaps((prev) => prev.map((l, i) => i === idx ? { ...l, [key]: value } : l));
  };

  const submit = async () => {
    const values = await form.validateFields();
    if (requirePipeline && !lineCaps.length) { message.warning('请至少关联一条产线'); return; }
    if (lineCaps.some((l) => !l.pipeline_id)) { message.warning('每条关联产线都必须选择产线'); return; }
    if (new Set(lineCaps.map((l) => l.pipeline_id)).size !== lineCaps.length) {
      message.warning('同一产线不能重复关联'); return;
    }
    setSubmitting(true);
    try {
      const payload: any = {
        name: values.name, category: values.category,
        unit: values.unit || '个', spec: values.spec || '',
        pipeline_ids: requirePipeline ? lineCaps.map((l) => ({ pipeline_id: l.pipeline_id, daily_capacity: Number(l.daily_capacity || 0) })) : [],
        specs: parseJson(values.specJson, {}), price_tiers: parseJson(values.tiersJson, []),
        bom: showBom ? bom : [], description: values.description || ''
      };
      // v4.5：启用状态不支持编辑——编辑时不提交 status，仅新建时设置默认 active
      if (!editing) payload.status = values.status || 'active';
      if (editing) await api.patch(`/products/${product.product_id}`, payload);
      else await api.post('/products', payload);
      message.success(editing ? '产品已更新' : '产品已创建');
      setOpen(false);
      onSuccess();
    } catch (e: any) {
      message.error(e.message || '保存失败');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <>
      {trigger
        ? React.cloneElement(trigger as React.ReactElement<any>, {
            onClick: (e: any) => { e?.stopPropagation?.(); setOpen(true); }
          })
        : <Button type="primary" onClick={() => setOpen(true)}>{editing ? '编辑' : '新建产品'}</Button>}
      <Modal title={editing ? `编辑产品 · ${product.product_id}` : '新建产品（单位 / 规格 / 产线日产量 / BOM）'}
        open={open} width={860} onOk={submit} onCancel={() => setOpen(false)}
        okText="保存" cancelText="取消" confirmLoading={submitting} destroyOnHidden>
        <Form form={form} layout="vertical" initialValues={{ category: catOptions[0]?.value || '销售成品', status: 'active', unit: '个' }}>
          <Row gutter={12}>
            <Col span={9}><Form.Item name="name" label="产品名称" rules={[{ required: true, message: '请填写产品名称' }]}>
              <Input placeholder="如 LED前照灯 L6" /></Form.Item></Col>
            <Col span={7}><Form.Item name="spec" label="规格（与名称联合唯一）">
              <Input placeholder="如 12V/12000lm" /></Form.Item></Col>
            <Col span={4}><Form.Item name="unit" label="单位" rules={[{ required: true, message: '请填写单位' }]}>
              <Input placeholder="如 个/件/套" /></Form.Item></Col>
          </Row>
          <Form.Item name="category" label="分类">
            <Select options={catOptions} />
          </Form.Item>
          {requirePipeline && <Form.Item label="关联产线及日产量（仅填写该产线生产此产品的日产量，可多选）" required>
            <Table size="small" rowKey={(_, i) => String(i)} pagination={false} dataSource={lineCaps}
              columns={[
                { title: '产线', width: 320, render: (_v, _r, i) => (
                  <Select value={lineCaps[i].pipeline_id || undefined} showSearch optionFilterProp="label"
                    style={{ width: '100%' }} placeholder="选择产线"
                    options={lines.map((l) => ({ label: `${l.name} (${l.pipeline_id})`, value: l.pipeline_id }))}
                    onChange={(val) => setLineCap(i, 'pipeline_id', val)} />
                ) },
                { title: '日产量（件/天）', width: 180, render: (_v, _r, i) => (
                  <InputNumber min={0} style={{ width: '100%' }} value={lineCaps[i].daily_capacity}
                    placeholder="此产线生产该产品的日产量"
                    onChange={(val) => setLineCap(i, 'daily_capacity', val || 0)} />
                ) },
                { title: '操作', width: 80, render: (_v, _r, i) =>
                  <Button danger size="small" onClick={() => setLineCaps((prev) => prev.filter((_, idx) => idx !== i))}>删除</Button> }
              ]} />
            <Button size="small" style={{ marginTop: 8 }} onClick={() => setLineCaps((prev) => [...prev, { pipeline_id: '', daily_capacity: 0 }])}>
              + 添加关联产线
            </Button>
          </Form.Item>}
          {showBom && <Form.Item label="消耗物料 BOM（物料来自库存原料接口，可修改单位用量）">
            <Table size="small" rowKey={(_, i) => String(i)} pagination={false} dataSource={bom}
              columns={[
                { title: '物料', dataIndex: 'material_id', width: 320,
                  render: (v, _r, i) => (
                    <Select value={v || undefined} showSearch optionFilterProp="label" style={{ width: '100%' }}
                      placeholder="选择原料"
                      options={materials.map((m) => ({ label: `${m.product_id} · 库存 ${m.on_hand ?? 0}`, value: m.product_id }))}
                      onChange={(val) => updateBom(i, 'material_id', val)} />
                  ) },
                { title: '单位用量', dataIndex: 'qty_per_unit', width: 140,
                  render: (v, _r, i) => <InputNumber min={0} value={v} onChange={(val) => updateBom(i, 'qty_per_unit', val || 0)} /> },
                { title: '操作', width: 70, render: (_v, _r, i) =>
                  <Button danger size="small" onClick={() => setBom((prev) => prev.filter((_, idx) => idx !== i))}>删除</Button> }
              ]} />
            <Button size="small" style={{ marginTop: 8 }} onClick={() => setBom((prev) => [...prev, { material_id: '', qty_per_unit: 1 }])}>
              + 添加消耗物料
            </Button>
          </Form.Item>}
          <Row gutter={12}>
            <Col span={12}><Form.Item name="specJson" label="规格参数(JSON)">
              <Input.TextArea rows={3} placeholder='{"电压":"12V","流明":"12000lm"}' /></Form.Item></Col>
            <Col span={12}><Form.Item name="tiersJson" label="阶梯报价(JSON)">
              <Input.TextArea rows={3} placeholder='[{"min_qty":1,"price":268},{"min_qty":100,"price":255}]' /></Form.Item></Col>
          </Row>
          <Form.Item name="description" label="说明"><Input.TextArea rows={2} /></Form.Item>
        </Form>
      </Modal>
    </>
  );

  function updateBom(index: number, key: keyof BomLine, value: any) {
    setBom((prev) => prev.map((row, i) => i === index ? { ...row, [key]: value } : row));
  }
}

function ProductTable({ title, description, editable = false, deletable = false,
  categoryNot, category, categoryIn, categoryNotIn, showPrice = true, zhTiers = false,
  categoryOptions, requirePipeline = true, requireBom }: {
  title: string; description?: string; editable?: boolean; deletable?: boolean;
  categoryNot?: string; category?: string; categoryIn?: string; categoryNotIn?: string;
  showPrice?: boolean; zhTiers?: boolean;
  categoryOptions?: Array<{ label: string; value: string }>; requirePipeline?: boolean; requireBom?: boolean;
}) {
  const [refreshKey, setRefreshKey] = useState(0);
  const fixedParams: Record<string, any> = {};
  if (categoryNot) fixedParams.category_not = categoryNot;
  if (category) fixedParams.category = category;
  if (categoryIn) fixedParams.category_in = categoryIn;
  if (categoryNotIn) fixedParams.category_not_in = categoryNotIn;

  const doDelete = async (row: any, force = false) => {
    try {
      await api.del(`/products/${row.product_id}${force ? '?force=true' : ''}`);
      message.success(`产品 ${row.product_id} 已删除`);
      setRefreshKey((k) => k + 1);
    } catch (e: any) {
      // 被引用时提示是否强制删除
      if (e?.code === 'INVALID_STATE' && !force) {
        Modal.confirm({
          title: '产品已被引用', content: `${e.message}。是否仍要强制删除？`, okText: '强制删除', okButtonProps: { danger: true },
          onOk: () => doDelete(row, true)
        });
      } else {
        message.error(e?.message || '删除失败');
      }
    }
  };

  const baseCols: any[] = [
    ...cols('product_id', 'name', 'spec', 'unit', 'category', 'pipeline_names', 'bom_names'),
    ...(showPrice ? cols('list_price') : []),
    ...(zhTiers
      ? [{ title: '阶梯报价', dataIndex: 'price_tiers_zh', key: 'price_tiers_zh', width: 220 }]
      : cols('price_tiers')),
    ...cols('specs', 'status')
  ];
  // 生产模块：产线/物料显示名称后，隐藏原始结构化字段
  if (editable || deletable) {
    baseCols.splice(baseCols.findIndex((c) => c.key === 'specs'), 1);
  }

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      {editable && (
        <Card size="small" title="产品主数据维护">
          <Space wrap>
            <ProductEditor onSuccess={() => setRefreshKey((k) => k + 1)}
              categoryOptions={categoryOptions} requirePipeline={requirePipeline} requireBom={requireBom} />
            <Text type="secondary">{requirePipeline
              ? '新建产品须关联产线（来自产线接口），并可配置消耗物料 BOM（来自库存原料接口）。'
              : '新建原料无需关联产线，也无需配置消耗物料 BOM。'}</Text>
          </Space>
        </Card>
      )}
      <DataTablePage key={refreshKey} title={title} endpoint="/products" rowKey="product_id"
        fixedParams={fixedParams}
        description={description || '规格 / BOM / 阶梯报价为结构化字段，点击行查看明细。'}
        columns={[
          ...baseCols,
          ...(editable || deletable ? [{
            title: '操作', key: '_op', width: editable && deletable ? 150 : 80, sorter: false as const,
            render: (_v: any, row: any) => (
              <Space size={4}>
                {editable && (
                  <ProductEditor product={row} onSuccess={() => setRefreshKey((k) => k + 1)}
                    categoryOptions={categoryOptions} requirePipeline={requirePipeline} requireBom={requireBom}
                    trigger={<Button size="small">编辑</Button>} />
                )}
                {deletable && (
                  <Popconfirm title={`确认删除产品 ${row.product_id}？`} onConfirm={(e) => { e?.stopPropagation(); doDelete(row); }}>
                    <Button size="small" danger onClick={(e) => e.stopPropagation()}>删除</Button>
                  </Popconfirm>
                )}
              </Space>
            )
          }] : [])
        ]} />
    </Space>
  );
}

// ============================================================
// 生产模块
// ============================================================

function ScheduleModal({ workorder, onSuccess }: {
  workorder: any; onSuccess: () => void;
}) {
  const [open, setOpen] = useState(true);
  const [materials, setMaterials] = useState<any[]>([]);
  const [loading, setLoading] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [pipelineName, setPipelineName] = useState('');
  const [plannedStart, setPlannedStart] = useState<any>(null);
  const [plannedEnd, setPlannedEnd] = useState<any>(null);
  const [compat, setCompat] = useState<{ supported: boolean; hint: string; pipelines: any[] }>({
    supported: false, hint: '', pipelines: []
  });

  useEffect(() => {
    setLoading(true);
    api.post(`/production/work-orders/${workorder.workorder_id}/schedule-preview`, {})
      .then((r: any) => {
        const d = r.data || {};
        setMaterials(d.materials || []);
        setPipelineName(d.pipeline_name || d.pipeline_id || workorder.pipeline_id || '');
        setPlannedStart(d.planned_start ? dayjs(d.planned_start) : null);
        setPlannedEnd(d.planned_end ? dayjs(d.planned_end) : null);
        setCompat({
          supported: d.pipeline_supported === true,
          hint: d.hint || '',
          pipelines: Array.isArray(d.supported_pipelines) ? d.supported_pipelines : []
        });
      })
      .catch((e: any) => message.error(e.message || '排产预览失败'))
      .finally(() => setLoading(false));
  }, [open, workorder]);

  const submit = async () => {
    if (!plannedStart || !plannedEnd) { message.warning('请选择开始日期和结束日期'); return; }
    if (plannedEnd.isBefore(plannedStart, 'day')) { message.warning('结束日期不能早于开始日期'); return; }
    if (!compat.supported) {
      message.warning(compat.hint || '当前产线不支持该工单产品，无法排产');
      return;
    }
    setSubmitting(true);
    try {
      const res = await api.post(`/production/work-orders/${workorder.workorder_id}/schedule`, {
        materials,
        pipeline_id: workorder.pipeline_id || undefined,
        planned_start: plannedStart.format('YYYY-MM-DD'),
        planned_end: plannedEnd.format('YYYY-MM-DD')
      });
      const d = res.data || {};
      if (d.shortage_total > 0) {
        message.warning(`已生成 ${d.issues?.length || 0} 张领用单，缺料 ${d.shortage_total} 件（已记录缺口，生产不阻塞）`);
      } else {
        message.success(`已生成 ${d.issues?.length || 0} 张领用单并同步扣减库存`);
      }
      setOpen(false);
      onSuccess();
    } catch (e: any) {
      message.error(e.message || '排产失败');
    } finally {
      setSubmitting(false);
    }
  };

  const patch = (i: number, qty: number) => setMaterials((prev) => prev.map((m, idx) => idx === i ? { ...m, qty } : m));

  return (
      <Modal title={`排产领料 · ${workorder.workorder_id}`} open={open} width={720}
        onOk={submit} onCancel={onSuccess} okText="确认排产并生成领用单" cancelText="取消"
        okButtonProps={{ disabled: !compat.supported }} confirmLoading={submitting} destroyOnHidden>
        <Paragraph type="secondary">
          以下为系统按 BOM 预生成的领料清单，数量可修改。确认后生成物料领用单并同步至库存服务扣减；库存不足会记录缺口但不会阻塞生产。
        </Paragraph>
        {!compat.supported && (
          <Alert type="error" showIcon style={{ marginBottom: 12 }}
            message="产线与产品不兼容，无法排产"
            description={compat.hint || '请先在产品主数据中维护该产线-产品关联。'} />
        )}
        {compat.supported && compat.pipelines.length > 0 && (
          <Paragraph type="secondary" style={{ fontSize: 12, marginBottom: 8 }}>
            支持该产品的产线：{compat.pipelines.map((p: any) => p.pipeline_name || p.pipeline_id).join('、')}
          </Paragraph>
        )}
        <Descriptions size="small" bordered column={3} style={{ marginBottom: 12 }}
          items={[
            { key: 'line', label: '排产产线', children: pipelineName || '（未指定）' },
            { key: 'start', label: '开始日期', children: (
              <DatePicker value={plannedStart} onChange={setPlannedStart} style={{ width: '100%' }}
                placeholder="选择开始日期" allowClear={false} />
            ) },
            { key: 'end', label: '结束日期', children: (
              <DatePicker value={plannedEnd} onChange={setPlannedEnd} style={{ width: '100%' }}
                placeholder="选择结束日期" allowClear={false} />
            ) }
          ]} />
        <Table size="small" rowKey={(_, i) => String(i)} loading={loading} dataSource={materials} pagination={false}
          columns={[
            { title: '物料ID', dataIndex: 'material_id', width: 160 },
            { title: 'BOM 需求', dataIndex: 'need_qty', width: 100 },
            { title: '可用库存', dataIndex: 'available', width: 100,
              render: (v, r) => <span style={{ color: Number(v) < Number(r.qty) ? '#cf1322' : undefined }}>{v}</span> },
            { title: '缺口', dataIndex: 'shortage', width: 80,
              render: (v) => Number(v) > 0 ? <Tag color="red">{v}</Tag> : <Tag color="green">充足</Tag> },
            { title: '实际领用数量（可改）', dataIndex: 'qty', width: 180,
              render: (v, _r, i) => <InputNumber min={0} value={v} onChange={(val) => patch(i, val || 0)} style={{ width: 150 }} /> }
          ]} />
      </Modal>
  );
}

export function ProductionWorkordersPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const [scheduleRow, setScheduleRow] = useState<any>(null);
  const [woModalOpen, setWoModalOpen] = useState(false);
  const [editingWo, setEditingWo] = useState<any>(null);

  // 工单自定义列：产品名称 + 产线名称（非ID）+ 排产时间中文表头
  const woColumns: ColumnsType<any> = [
    { title: fieldLabel('workorder_id'), dataIndex: 'workorder_id', key: 'workorder_id', width: 150 },
    { title: fieldLabel('order_id'), dataIndex: 'order_id', key: 'order_id', width: 150 },
    { title: fieldLabel('product_name'), dataIndex: 'product_name', key: 'product_name', width: 160,
      render: (v: any, row: any) => formatCellValue('product_name', v || row.product_id, row) },
    { title: fieldLabel('qty'), dataIndex: 'qty', key: 'qty', width: 90,
      render: (v: any) => formatCellValue('qty', v) },
    { title: fieldLabel('status'), dataIndex: 'status', key: 'status', width: 100,
      render: (v: any) => formatCellValue('status', v) },
    { title: fieldLabel('pipeline_name'), dataIndex: 'pipeline_name', key: 'pipeline_name', width: 150,
      render: (v: any, row: any) => v || row.pipeline_id || '-' },
    { title: fieldLabel('scheduled_at'), dataIndex: 'scheduled_at', key: 'scheduled_at', width: 160,
      render: (v: any) => v ? String(v).replace('T', ' ').slice(0, 19) : '-' },
    { title: fieldLabel('created_at'), dataIndex: 'created_at', key: 'created_at', width: 160,
      render: (v: any) => v ? String(v).replace('T', ' ').slice(0, 19) : '-' },
  ];

  const openCreate = () => { setEditingWo(null); setWoModalOpen(true); };
  const openEdit = (row: any) => { setEditingWo(row); setWoModalOpen(true); };

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <Space wrap>
          <Button type="primary" onClick={openCreate}>新建工单</Button>
          <Button onClick={() => openFactory()}>打开数字孪生工厂（工厂内可勾选产线）</Button>
        </Space>
      </Card>
      <DataTablePage key={'wot' + refreshKey} title="生产工单 / 排产"
        description="列表显示产品名称与产线名称；点击行在详情内按状态编辑、排产、完工入库。新建需选产品支持的流水线，数量提供快捷填入与中文转译校验。"
        endpoint="/production/work-orders" rowKey="workorder_id"
        columns={woColumns}
        detailActions={[
          { label: '编辑工单', onClick: (row) => openEdit(row),
            visibleWhen: (row) => ['待生产', '未开始', 'pending'].includes(docState(row)) },
          { label: '排产领料', onClick: (row) => setScheduleRow(row),
            visibleWhen: (row) => canUpdateDoc(row)
              && ['待生产', '未开始', '已排产', 'pending', 'scheduled'].includes(docState(row)) },
          { label: '完工入库', endpoint: '/production/work-orders/{id}/complete-v2', method: 'POST', body: {},
            visibleWhen: (row) => canUpdateDoc(row)
              && ['已排产', '生产中', 'scheduled', 'producing'].includes(docState(row)) }
        ]} />
      <WorkOrderModal open={woModalOpen} editing={editingWo}
        onCancel={() => { setWoModalOpen(false); setEditingWo(null); }}
        onSuccess={() => { setWoModalOpen(false); setEditingWo(null); setRefreshKey((k) => k + 1); }} />
      {scheduleRow && (
        <ScheduleModal workorder={scheduleRow}
          onSuccess={() => { setScheduleRow(null); setRefreshKey((k) => k + 1); }} />
      )}
    </Space>
  );
}

/** 生产模块 · 销售产品：成品 / 半成品，可编辑可删除，产线与物料显示名称。 */
export function ProductionSalesProductsPage() {
  return <ProductTable title="销售产品（成品 / 半成品）"
    description="产品主数据由生产模块维护：可编辑、可删除；关联产线与 BOM 物料显示名称，阶梯报价按元展示。"
    categoryIn="销售成品,半成品" showPrice={false} zhTiers editable deletable
    categoryOptions={SALES_CATEGORIES} requirePipeline={true} />;
}

/** 生产模块 · 原料品：原料/辅料/包材/外购件等生产资料，可编辑可删除，无需关联产线。 */
export function ProductionMaterialProductsPage() {
  return <ProductTable title="原料品（原料 / 辅料 / 包材）"
    description="原料品主数据：可编辑、可删除；新建原料无需关联产线，也无需配置消耗物料。"
    categoryIn="原料,辅料,包材,外购件,生产资料" showPrice={false} zhTiers editable deletable
    categoryOptions={MATERIAL_CATEGORIES} requirePipeline={false} requireBom={false} />;
}

// 兼容旧菜单引用
export function ProductionProductsPage() {
  return <ProductionSalesProductsPage />;
}

export function ProductionLinesPage() {
  const [pipelines, setPipelines] = useState<any[]>([]);
  const [picked, setPicked] = useState<string[]>([]);
  useEffect(() => {
    api.get('/pipelines?page=1&page_size=100').then((r) => setPipelines(r.data?.items || [])).catch(() => undefined);
  }, []);
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="指定产线查看 3D 工厂">
        <Space wrap>
          <Select
            mode="multiple"
            allowClear
            style={{ minWidth: 300 }}
            placeholder="选择产线（可多选，第一个为主场景；不选=默认 active 产线）"
            value={picked}
            onChange={setPicked}
            options={pipelines.map((p: any) => ({
              label: `${p.name || p.pipeline_id}（${(p.stations || []).length}工位 · ${p.status || ''}）`,
              value: p.pipeline_id
            }))}
          />
          <Button type="primary" onClick={() => openFactory(picked)}>
            在 3D 工厂查看指定产线
          </Button>
          <Text type="secondary">也可在下方流水线表格点击行展开 →「3D 查看此产线」单条查看。</Text>
        </Space>
      </Card>
      <DataTablePage title="产品 ↔ 产线关联（多对多）" endpoint="/product-pipelines" rowKey="id"
        description="一个产品可关联多条产线，一条产线可生产多个产品。新建/修改产品时维护。"
        columns={cols('id', 'product_id', 'pipeline_id', 'is_primary', 'created_at')} />
      <DataTablePage title="流水线" endpoint="/pipelines" rowKey="pipeline_id"
        description="点击「3D 查看」按该产线自身的工位数据在 3D 工厂中展示；点击行查看明细。"
        columns={cols('pipeline_id', 'name', 'description', 'status', 'created_at', 'updated_at')}
        rowButtons={[
          { label: '3D 查看此产线', onClick: (row) => openFactory([row.pipeline_id]) }
        ]} />
    </Space>
  );
}

export function ProductionIssuesPage() {
  return (
    <DataTablePage title="物料领用单（排产生成，已同步库存）"
      description="点击行查看领用明细、关联出库单与二维码；缺料单据可扫码或在详情内确认领用。"
      endpoint="/production/material-issues" rowKey="issue_id"
      detailQrcode={{ type: 'MISS' }} autoOpenFromUrl
      columns={cols('issue_id', 'workorder_id', 'product_id', 'material_id', 'qty', 'available', 'warehouse', 'shortage',
        'status', 'operator', 'outbound_id', 'outbound_no', 'created_at')}
      detailActions={[
        { label: '执行领用', endpoint: '/scan/document-status', method: 'POST',
          rowBody: (row) => ({ code: `EAI:MISS:${row.issue_id}`, status: 'done' }),
          visibleWhen: (row) => canUpdateDoc(row)
            && ['shortage', '缺料', 'issued', '已领用'].includes(docState(row)) }
      ]} />
  );
}

// ============================================================
// 库存模块
// ============================================================

export function InventoryStockPage() {
  const unitRender = (v: any, row: any) => `${v ?? 0} ${row.unit || '件'}`;
  return (
    <DataTablePage title="库存台账" description="产品名称与物料ID分列展示；分类中文显示；库存数量按物料单位显示。点击行查看明细。"
      endpoint="/inventory/stock" rowKey="product_id"
      columns={[
        ...cols('product_name', 'material_id', 'warehouse', 'category_name'),
        { title: '账面库存', dataIndex: 'on_hand', key: 'on_hand', width: 140, render: unitRender },
        { title: '已预留', dataIndex: 'reserved', key: 'reserved', width: 140, render: unitRender },
        { title: '安全库存', dataIndex: 'safety', key: 'safety', width: 140, render: unitRender },
        ...cols('updated_at')
      ]} />
  );
}

export function InventoryInspectionsPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const inspFields: FormField[] = [
    { name: 'purchase_id', label: '来源采购单', placeholder: '如 PO-TEST（可空）',
      optionEndpoint: '/procurement/purchase-orders?page=1&page_size=100', optionLabel: 'purchase_id', optionValue: 'purchase_id' },
    { name: 'product_id', label: '物料', type: 'select', required: true, placeholder: '从库存原料选择',
      optionEndpoint: '/inventory/materials?page=1&page_size=100', optionLabel: (r) => `${r.product_id} (库存 ${r.on_hand ?? 0})`, optionValue: 'product_id' },
    { name: 'qty', label: '送检数量', type: 'number', required: true, initialValue: 10 },
    { name: 'inspector', label: '检验员', placeholder: '如 张质检' },
  ];
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <CreateModal key={refreshKey} title="生成质检单" buttonText="生成质检单" fields={inspFields}
          endpoint="/inventory/inspections" onSuccess={() => setRefreshKey((k) => k + 1)} />
      </Card>
      <DataTablePage key={'insp' + refreshKey} title="质检单"
        description="点击行弹出质检单详情（含二维码、关联采购单、入库单与库存快照）；在详情内按质检结果判定。"
        endpoint="/inventory/inspections" rowKey="inspection_id"
        detailEndpoint="/inventory/inspections/{id}" detailTitle="质检单详情"
        detailQrcode={{ type: 'INS' }} autoOpenFromUrl
        columns={cols('inspection_id', 'purchase_id', 'product_id', 'qty', 'passed_qty', 'result', 'inspector', 'created_at')}
        detailActions={[
          { label: '质检通过并入库', endpoint: '/inventory/inspections/inspect', method: 'POST',
            rowBody: (row) => ({
              inspection_id: row.inspection?.inspection_id || row.inspection_id,
              result: 'pass', passed_qty: row.inspection?.qty || row.qty,
              warehouse: '上海仓', category: 'material'
            }),
            visibleWhen: (row) => canUpdateDoc(row)
              && ['pending', '待质检', '待检验'].includes(docState(row)) }
        ]} />
    </Space>
  );
}

export function InventoryInboundsPage() {
  return (
    <DataTablePage title="入库单（关联质检单 / 完工入库）" endpoint="/inventory/inbounds" rowKey="inbound_id"
      description="点击行查看入库单详情与二维码；在详情内确认入库并补记库存。"
      detailQrcode={{ type: 'INB' }} autoOpenFromUrl
      columns={cols('inbound_id', 'inspection_id', 'ref_type', 'ref_id', 'product_id', 'qty', 'category', 'status', 'created_at')}
      detailActions={[
        { label: '确认入库', endpoint: '/scan/document-status', method: 'POST',
          rowBody: (row) => ({ code: `EAI:INB:${row.inbound_id}`, status: 'done', post_stock: true }),
          visibleWhen: (row) => canUpdateDoc(row)
            && ['pending', '待入库'].includes(docState(row)) }
      ]} />
  );
}

export function InventoryOutboundsPage() {
  return (
    <DataTablePage title="出库单（领用 / 销售发货）"
      description="所有领料与销售发货均由出库单承载；库存流水关联出库单号，可追溯到领用单、工单或销售单。点击行在详情内确认出库。"
      endpoint="/inventory/outbounds" rowKey="outbound_id"
      columns={cols('outbound_id', 'outbound_no', 'source_type', 'source_id', 'product_id', 'qty',
        'warehouse', 'issue_id', 'workorder_id', 'sales_order_id', 'status', 'operator', 'created_at')}
      detailActions={[
        { label: '确认出库', endpoint: '/inventory/outbounds/{id}/confirm', method: 'POST',
          visibleWhen: (row) => ['pending', '待出库'].includes(docState(row)) }
      ]} />
  );
}

export function InventoryLogisticsPage() {
  const logiFields: FormField[] = [
    { name: 'ref_type', label: '关联类型', type: 'select', required: true, initialValue: 'sales',
      options: [{ label: '销售单', value: 'sales' }, { label: '采购单', value: 'purchase' }] },
    { name: 'ref_id', label: '关联单据ID', type: 'select', placeholder: '采购单可留空',
      optionEndpoint: '/sales/orders?page=1&page_size=100', optionLabel: 'order_id', optionValue: 'order_id' },
    { name: 'carrier', label: '承运商', placeholder: '如 顺丰' },
    { name: 'tracking_no', label: '运单号', placeholder: '如 SF123456' },
    { name: 'origin', label: '发货地', placeholder: '如 上海' },
    { name: 'destination', label: '收货地', placeholder: '如 广州' },
  ];
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <CreateModal title="创建物流单" buttonText="创建物流单" fields={logiFields} endpoint="/logistics" />
      </Card>
      <DataTablePage title="物流单" description="采购单与销售单可关联物流；点击行查看明细与二维码，在详情内按状态推进物流。"
        endpoint="/logistics" rowKey="logistics_id"
        detailQrcode={{ type: 'LOG' }} autoOpenFromUrl
        columns={cols('logistics_id', 'ref_type', 'ref_id', 'carrier', 'tracking_no', 'origin', 'destination', 'status')}
        detailActions={[
          { label: '更新物流状态', endpoint: '/logistics/{id}/status', method: 'POST',
            rowBody: (row) => ({
              status: ['shipped', '已出库'].includes(docState(row)) ? 'delivered' : 'shipped'
            }),
            visibleWhen: (row) => !isTerminalDocStatus(docState(row))
              && ['pending', '待处理', 'shipped', '已出库'].includes(docState(row)) }
        ]} />
    </Space>
  );
}

// ============================================================
// 采购模块
// ============================================================

export function ProcurementOrdersPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const poFields: FormField[] = [
    { name: 'product_id', label: '物料', type: 'select', required: true, placeholder: '从生产物料接口选择',
      optionEndpoint: '/procurement/materials?page=1&page_size=100', optionLabel: (r) => `${r.product_id} · 库存 ${r.on_hand ?? 0}`, optionValue: 'product_id' },
    { name: 'qty', label: '数量', type: 'number', required: true, initialValue: 50 },
    { name: 'category', label: '采购分类', type: 'select', required: true, placeholder: '分类来自接口',
      optionEndpoint: '/procurement/categories?page=1&page_size=100', optionLabel: 'name', optionValue: 'category_id' },
    { name: 'supplier', label: '供应商', placeholder: '如 华星光电' },
    { name: 'unit_price', label: '含税单价（元）', type: 'number', initialValue: 0.45 },
  ];
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <CreateModal key={refreshKey} title="创建采购单" buttonText="创建采购单" fields={poFields}
          endpoint="/procurement/purchase-orders" onSuccess={() => setRefreshKey((k) => k + 1)}
          transform={(v) => ({ ...v, unit_price: Math.round((Number(v.unit_price) || 0) * 100) })} />
      </Card>
      <DataTablePage key={'po' + refreshKey} title="采购订单"
        description="分类从采购分类接口下拉获取；生产资料类采购下单后联动库存（待入库+待质检）并生成财务借贷分录。点击行在详情内收货入库。"
        endpoint="/procurement/purchase-orders" rowKey="purchase_id"
        columns={cols('purchase_id', 'product_id', 'qty', 'category', 'supplier', 'unit_price', 'status', 'logistics_id', 'created_at')}
        detailActions={[
          { label: '收货入库', endpoint: '/procurement/purchase-orders/receive', method: 'POST',
            rowBody: (row) => ({ purchase_id: row.purchase_id, product_id: row.product_id, qty: row.qty }),
            visibleWhen: (row) => canUpdateDoc(row) && !isTerminalDocStatus(docState(row)) }
        ]} />
    </Space>
  );
}

export function ProcurementCategoriesPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const catFields: FormField[] = [
    { name: 'name', label: '分类名称', required: true, placeholder: '如 生产资料' },
    { name: 'code', label: '编码', required: true, placeholder: '如 material / office / service' },
    { name: 'description', label: '说明', type: 'textarea' },
  ];
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <CreateModal key={refreshKey} title="新建采购分类" buttonText="新建分类" fields={catFields}
          endpoint="/procurement/categories" onSuccess={() => setRefreshKey((k) => k + 1)} />
      </Card>
      <DataTablePage key={'pc' + refreshKey} title="采购分类" endpoint="/procurement/categories" rowKey="category_id"
        columns={cols('category_id', 'name', 'code', 'description', 'created_at')} />
    </Space>
  );
}

export function ProcurementMaterialsPage() {
  return (
    <DataTablePage title="生产物料清单（库存原料接口）"
      description="采购与生产共用的生产资料库存，来自 /inventory/materials；可按物料ID / 仓库搜索并排序。"
      endpoint="/procurement/materials" rowKey="product_id"
      columns={cols('product_id', 'warehouse', 'category', 'on_hand', 'reserved', 'safety', 'updated_at')} />
  );
}

// ============================================================
// 财务 / 人事 / 客服
// ============================================================

export function FinanceLedgerPage() {
  return (
    <DataTablePage title="借贷分录（复式记账）"
      description="销售单/采购单创建时自动同步：销售 借应收账款/贷主营业务收入；采购 借原材料/贷应付账款。"
      endpoint="/finance/ledger" rowKey="entry_id"
      columns={cols('entry_id', 'voucher_no', 'ref_type', 'ref_id', 'summary', 'account', 'debit', 'credit', 'created_at')} />
  );
}

export function FinanceArApPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const invoiceFields: FormField[] = [
    { name: 'ref_type', label: '类型', type: 'select', required: true, initialValue: 'sales',
      options: [{ label: '销售开票', value: 'sales' }, { label: '采购收票', value: 'purchase' }] },
    { name: 'ref_id', label: '关联单据ID', placeholder: '如 SO-xxx / PO-xxx' },
    { name: 'invoice_no', label: '发票号码', required: true, placeholder: '如 INV-2026-001' },
    { name: 'title', label: '发票抬头', required: true, placeholder: '公司全称' },
    { name: 'amount', label: '价税合计（元）', type: 'number', required: true },
    { name: 'issued_at', label: '开票日期', placeholder: '如 2026-12-01' },
  ];
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <DataTablePage title="应收账款" endpoint="/finance/receivables" rowKey="ar_id"
        description="关联销售订单的产品展示在「产品名称」列；确认收款后会同步更新订单状态。"
        columns={cols('ar_id', 'order_id', 'product_names', 'amount', 'status', 'created_at', 'received_at')}
        detailActions={[
          { label: '确认收款', endpoint: '/finance/receivables/{id}/receive', method: 'POST',
            rowBody: (row) => ({ amount: row.amount }),
            visibleWhen: (row) => ['待收款', 'pending', 'draft'].includes(docState(row)) }
        ]} />
      <DataTablePage title="应付账款" endpoint="/finance/payables" rowKey="ap_id"
        columns={cols('ap_id', 'purchase_id', 'product_name', 'amount', 'status', 'created_at')} />
      <Card size="small" title="发票登记" extra={
        <CreateModal key={'inv' + refreshKey} title="登记发票" buttonText="登记发票" fields={invoiceFields}
          endpoint="/finance/invoices" onSuccess={() => setRefreshKey((k) => k + 1)}
          transform={(v) => ({ ...v, amount: Math.round((Number(v.amount) || 0) * 100) })} />
      }>
        <DataTablePage key={'invl' + refreshKey} title="发票列表" endpoint="/finance/invoices" rowKey="invoice_id"
          description="财务模块补齐发票登记；销售/采购开票记录统一在此管理。"
          columns={cols('invoice_id', 'ref_type', 'ref_id', 'invoice_no', 'title', 'amount', 'status', 'issued_at', 'created_at')} />
      </Card>
    </Space>
  );
}

export function HrEmployeesPage() {
  return (
    <DataTablePage title="员工绩效" description="展开行为员工增加 1 点绩效积分；订单确认与工单完工会自动联动。"
      endpoint="/hr/employees" rowKey="employee_id"
      columns={cols('employee_id', 'name', 'dept', 'role', 'role_id', 'performance')}
      actions={[{ label: '绩效 +1', endpoint: '/hr/employees/{id}/performance', method: 'PATCH', rowBody: () => ({ delta: 1 }) }]} />
  );
}

export function HrRolesPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const fields: FormField[] = [
    { name: 'name', label: '角色名称', required: true, placeholder: '如 销售' },
    { name: 'code', label: '编码', required: true, placeholder: '如 sales' },
    { name: 'description', label: '说明', type: 'textarea' },
  ];
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <CreateModal key={refreshKey} title="新建角色" buttonText="新建角色" fields={fields}
          endpoint="/hr/roles" onSuccess={() => setRefreshKey((k) => k + 1)} />
      </Card>
      <DataTablePage key={'r' + refreshKey} title="角色与权限" description="区分销售/采购/生产/财务/人事/客服等角色。"
        endpoint="/hr/roles" rowKey="role_id"
        columns={cols('role_id', 'name', 'code', 'permissions', 'description', 'created_at')} />
    </Space>
  );
}

export function ServiceTicketsPage() {
  return (
    <DataTablePage title="客服工单" description="可按客户ID / 标题 / 状态搜索；点击行查看工单明细。"
      endpoint="/service/tickets" rowKey="ticket_id"
      columns={cols('ticket_id', 'customer_id', 'title', 'type_code', 'order_id', 'priority', 'status', 'created_at')} />
  );
}

export function ServiceTypesPage() {
  const [refreshKey, setRefreshKey] = useState(0);
  const fields: FormField[] = [
    { name: 'name', label: '类型名称', required: true, placeholder: '如 投诉' },
    { name: 'code', label: '编码', required: true, placeholder: '如 complaint' },
    { name: 'description', label: '说明', type: 'textarea' },
  ];
  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="快捷操作">
        <CreateModal key={refreshKey} title="新建工单类型" buttonText="新建工单类型" fields={fields}
          endpoint="/service/ticket-types" onSuccess={() => setRefreshKey((k) => k + 1)} />
      </Card>
      <DataTablePage key={'tt' + refreshKey} title="工单类型管理" endpoint="/service/ticket-types" rowKey="type_id"
        columns={cols('type_id', 'name', 'code', 'description', 'created_at')} />
    </Space>
  );
}

export function ServiceReturnsPage() {
  return (
    <DataTablePage title="退货 Saga" description="库存回补 → 财务退款 → 销售标记退货，步骤与状态记录在 steps 字段。"
      endpoint="/service/returns" rowKey="saga_id"
      columns={cols('saga_id', 'kind', 'status', 'created_at')} />
  );
}
