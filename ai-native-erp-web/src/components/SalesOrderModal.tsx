import { useEffect, useState } from 'react';
import {
  Button, DatePicker, Form, Input, InputNumber, Modal, Select, Space, Table, Tag, Typography, message
} from 'antd';
import dayjs from 'dayjs';
import { api } from '../api/client';

const { Text, Paragraph } = Typography;

interface Product { product_id: string; name: string; list_price: number; unit: string; spec: string; }
interface Line { key: string; product_id?: string; qty: number; unit_price: number; }

interface Props {
  onSuccess: () => void;
  trigger?: React.ReactNode;
}

/** 销售订单创建：多产品、单价3位小数可改、总价自动算、交期按产线产能自动预估。 */
export default function SalesOrderModal({ onSuccess, trigger }: Props) {
  const [open, setOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm();
  const [customers, setCustomers] = useState<any[]>([]);
  const [products, setProducts] = useState<Product[]>([]);
  const [lines, setLines] = useState<Line[]>([{ key: '1', qty: 1, unit_price: 0 }]);
  const [delivery, setDelivery] = useState<string>('');
  const [estimateDetail, setEstimateDetail] = useState<any[]>([]);
  const [estimating, setEstimating] = useState(false);

  useEffect(() => {
    if (!open) return;
    api.get('/customers?page=1&page_size=200').then((r: any) => setCustomers(r.data?.items || [])).catch(() => undefined);
    api.get('/products?page=1&page_size=200').then((r: any) => setProducts(r.data?.items || [])).catch(() => undefined);
  }, [open]);

  const productOf = (id?: string) => products.find((p) => p.product_id === id);

  /** 选产品时带入单价（目录价/分 → 元）。 */
  const setProduct = (idx: number, pid: string) => {
    setLines((prev) => prev.map((l, i) => {
      if (i !== idx) return l;
      const p = productOf(pid);
      return { ...l, product_id: pid, unit_price: p ? Number((p.list_price / 100).toFixed(3)) : 0 };
    }));
  };

  const patchLine = (idx: number, key: keyof Line, value: any) => {
    setLines((prev) => prev.map((l, i) => i === idx ? { ...l, [key]: value } : l));
  };

  const validItems = () => lines.filter((l) => l.product_id && Number(l.qty) > 0)
    .map((l) => ({ product_id: l.product_id, qty: Number(l.qty), unit_price: Number(l.unit_price) }));

  const total = lines.reduce((sum, l) => sum + (Number(l.unit_price) || 0) * (Number(l.qty) || 0), 0);

  /** 交期预估：按产线排产+待排产+本次数量与日产量计算。 */
  const estimate = async () => {
    const items = validItems();
    if (!items.length) { message.warning('请先选择产品并填写数量'); return; }
    setEstimating(true);
    try {
      const r = await api.post('/sales/orders/estimate-delivery', { items });
      setDelivery(r.data.delivery_date);
      setEstimateDetail(r.data.details || []);
      form.setFieldsValue({ delivery_date: dayjs(r.data.delivery_date) });
      message.success(`兜底交期：${r.data.delivery_date}`);
    } catch (e: any) {
      message.error(e.message || '交期计算失败');
    } finally {
      setEstimating(false);
    }
  };

  const submit = async () => {
    const values = await form.validateFields();
    const items = validItems();
    if (!items.length) { message.warning('请至少填写一行有效的产品与数量'); return; }
    for (const l of lines) {
      if (!l.product_id) { message.warning('每行都必须选择产品'); return; }
      if (!(Number(l.qty) > 0)) { message.warning(`产品 ${productOf(l.product_id)?.name || ''} 的销售数量必须大于 0`); return; }
    }
    setSubmitting(true);
    try {
      await api.post('/sales/orders', {
        customer_id: values.customer_id,
        items,
        delivery_date: values.delivery_date ? dayjs(values.delivery_date).format('YYYY-MM-DD') : '',
        confirmed: true
      });
      message.success('销售订单创建成功');
      setOpen(false);
      form.resetFields();
      setLines([{ key: '1', qty: 1, unit_price: 0 }]);
      setDelivery('');
      onSuccess();
    } catch (e: any) {
      message.error(e.message || '创建失败');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <>
      {trigger || <Button type="primary" onClick={() => setOpen(true)}>创建销售订单</Button>}
      <Modal title="创建销售订单（多产品 / 单价3位小数 / 交期自动计算）"
        open={open} width={960} onOk={submit} onCancel={() => setOpen(false)}
        okText="保存" cancelText="取消" confirmLoading={submitting} destroyOnHidden>
        <Form form={form} layout="vertical" initialValues={{ qty: 1 }}>
          <Form.Item name="customer_id" label="客户" rules={[{ required: true, message: '请选择客户' }]}>
            <Select showSearch optionFilterProp="label" placeholder="选择客户"
              options={customers.map((c) => ({ label: `${c.company}`, value: c.customer_id }))} />
          </Form.Item>

          <div style={{ marginBottom: 8, display: 'flex', alignItems: 'center', gap: 12 }}>
            <Text strong>订单明细（每个产品必须填写销售数量）</Text>
            <Button size="small" onClick={() => setLines((prev) => [...prev, {
              key: String(Date.now()), qty: 1, unit_price: 0
            }])}>+ 添加产品</Button>
          </div>
          <Table size="small" rowKey="key" pagination={false} dataSource={lines}
            columns={[
              { title: '产品', width: 240, render: (_v, _r, i) => (
                <Select showSearch optionFilterProp="label" style={{ width: '100%' }}
                  value={lines[i].product_id || undefined} placeholder="选择产品"
                  onChange={(v) => setProduct(i, v)}
                  options={products.map((p) => ({ label: `${p.name}${p.spec ? ' · ' + p.spec : ''}`, value: p.product_id }))} />
              ) },
              { title: '单位', width: 70, render: (_v, _r, i) => productOf(lines[i].product_id)?.unit || '—' },
              { title: '销售数量', width: 120, render: (_v, _r, i) => (
                <InputNumber min={1} precision={0} style={{ width: '100%' }}
                  value={lines[i].qty} onChange={(v) => patchLine(i, 'qty', v || 0)} />
              ) },
              { title: '单价（元，3位小数）', width: 160, render: (_v, _r, i) => (
                <InputNumber min={0} precision={3} step={0.001} style={{ width: '100%' }}
                  value={lines[i].unit_price} onChange={(v) => patchLine(i, 'unit_price', v || 0)} />
              ) },
              { title: '金额（元）', width: 120, render: (_v, _r, i) =>
                `${((Number(lines[i].unit_price) || 0) * (Number(lines[i].qty) || 0)).toFixed(3)} 元` },
              { title: '操作', width: 70, render: (_v, _r, i) => (
                <Button size="small" danger disabled={lines.length <= 1}
                  onClick={() => setLines((prev) => prev.filter((_, idx) => idx !== i))}>删除</Button>
              ) }
            ]} />
          <div style={{ textAlign: 'right', margin: '10px 0' }}>
            <Text>总价合计：</Text><Text strong style={{ fontSize: 18, color: '#cf1322' }}>{total.toFixed(3)} 元</Text>
          </div>

          <Space align="end" wrap>
            <Form.Item name="delivery_date" label="交期（可先自动计算再调整）" style={{ marginBottom: 8 }}>
              <DatePicker style={{ width: 200 }} />
            </Form.Item>
            <Button onClick={estimate} loading={estimating} style={{ marginBottom: 8 }}>计算最晚交期</Button>
            {delivery && <Tag color="green" style={{ marginBottom: 8 }}>兜底交期：{delivery}</Tag>}
          </Space>
          {estimateDetail.length > 0 && (
            <Paragraph type="secondary" style={{ fontSize: 12 }}>
              {estimateDetail.map((d, i) => (
                <div key={i}>{d.product_name}：产线 {d.pipeline_id}，日产量 {d.daily_capacity}，待排 {d.pending_qty} + 本次 {d.qty} = {d.total_qty} 件，需 {d.need_days} 天 → {d.delivery_date}</div>
              ))}
            </Paragraph>
          )}
        </Form>
      </Modal>
    </>
  );
}
