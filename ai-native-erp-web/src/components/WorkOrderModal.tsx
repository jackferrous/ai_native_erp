import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Form, InputNumber, Modal, Select, Space, Tag, Typography, message } from 'antd';
import { api } from '../api/client';
import { quantityHint } from '../utils/numberZh';

const { Text, Paragraph } = Typography;

interface Props {
  open: boolean;
  editing?: any | null;
  onCancel: () => void;
  onSuccess: () => void;
}

interface Pipeline { pipeline_id: string; name: string; work_hours?: number; }

/** 新建/编辑生产工单弹窗（v4.5）：
 * - 必须选择流水线；选择产品后只加载「支持该产品」的流水线
 * - 数量快捷填入 100 / 1000 / 10000；中文转译参考（只读）防量级错误
 * - 数量为大于 1 的正整数
 */
export default function WorkOrderModal({ open, editing, onCancel, onSuccess }: Props) {
  const [form] = Form.useForm();
  const [submitting, setSubmitting] = useState(false);
  const [products, setProducts] = useState<any[]>([]);
  const [pipelines, setPipelines] = useState<Pipeline[]>([]);
  const [allPipelines, setAllPipelines] = useState<Pipeline[]>([]);
  const [qty, setQty] = useState<number | null>(null);
  const [productId, setProductId] = useState<string>('');
  const [orders, setOrders] = useState<any[]>([]);
  const pipelineLoadSeq = useRef(0);

  // 加载产品与全部产线（用于编辑时回填产线名称）
  useEffect(() => {
    if (!open) return;
    api.get('/products?page=1&page_size=500&category_in=' + encodeURIComponent('销售成品,半成品'))
      .then((r: any) => setProducts(r.data?.items || []))
      .catch(() => setProducts([]));
    api.get('/pipelines?page=1&page_size=200')
      .then((r: any) => setAllPipelines(r.data?.items || []))
      .catch(() => setAllPipelines([]));
    api.get('/sales/orders?page=1&page_size=100')
      .then((r: any) => setOrders(r.data?.items || []))
      .catch(() => setOrders([]));
  }, [open]);

  // 编辑模式回填 / 新建模式重置
  useEffect(() => {
    if (!open) return;
    if (editing) {
      setProductId(editing.product_id || '');
      setQty(editing.qty || null);
      form.setFieldsValue({ order_id: editing.order_id || undefined, product_id: editing.product_id,
        pipeline_id: editing.pipeline_id, qty: editing.qty });
      loadPipelines(editing.product_id);
    } else {
      form.resetFields();
      setProductId('');
      setQty(null);
      setPipelines([]);
    }
  }, [open, editing]);

  // 选择产品后加载支持该产品的流水线（产线名称/工时用产品-产线关联 + 产线库补全）
  const loadPipelines = async (pid: string) => {
    if (!pid) { pipelineLoadSeq.current += 1; setPipelines([]); return; }
    const seq = ++pipelineLoadSeq.current;
    try {
      const r: any = await api.get(`/products/${pid}/pipelines`);
      if (seq !== pipelineLoadSeq.current) return;
      const rows = r.data || [];
      // 优先用已加载的产线库补全名称，否则用产线ID兜底
      const list = rows.map((x: any) => {
        const line = allPipelines.find((p) => p.pipeline_id === x.pipeline_id);
        return { pipeline_id: x.pipeline_id, name: line?.name || x.pipeline_id,
          work_hours: line?.work_hours || (x as any).work_hours };
      });
      setPipelines(list);
    } catch {
      if (seq === pipelineLoadSeq.current) setPipelines([]);
    }
  };

  // 产线库加载完成后，若已选产品则刷新产线名称补全
  useEffect(() => {
    if (open && productId && allPipelines.length) loadPipelines(productId);
  }, [allPipelines]);

  const onProductChange = (pid: string) => {
    setProductId(pid);
    form.setFieldsValue({ pipeline_id: undefined });
    loadPipelines(pid);
  };

  const submit = async () => {
    let values: any;
    try {
      values = await form.validateFields();
    } catch { return; }
    if (!pipelines.some((p) => p.pipeline_id === values.pipeline_id)) {
      message.error('所选流水线不支持该产品，请重新选择');
      return;
    }
    const n = Number(values.qty);
    if (!Number.isInteger(n) || n <= 1) {
      message.error('生产数量必须为大于 1 的正整数'); return;
    }
    setSubmitting(true);
    try {
      const payload = { order_id: values.order_id || '', product_id: values.product_id,
        qty: n, pipeline_id: values.pipeline_id };
      if (editing) {
        await api.put(`/production/work-orders/${editing.workorder_id}`, payload);
        message.success('工单已更新');
      } else {
        await api.post('/production/work-orders', payload);
        message.success('工单已创建');
      }
      onSuccess();
    } catch (e: any) {
      message.error(e.message || '保存失败');
    } finally {
      setSubmitting(false);
    }
  };

  const currentPipelineIncompatible = !!editing?.pipeline_id && !pipelines.some((p) => p.pipeline_id === editing.pipeline_id);
  const pipelineOptions: Pipeline[] = currentPipelineIncompatible
    ? [...pipelines, { pipeline_id: editing.pipeline_id, name: editing.pipeline_name || editing.pipeline_id }]
    : pipelines;

  return (
    <Modal title={editing ? `编辑工单 · ${editing.workorder_id}` : '新建生产工单'}
      open={open} onCancel={onCancel} onOk={submit} okText={editing ? '保存' : '创建'} cancelText="取消"
      confirmLoading={submitting} width={620} destroyOnHidden>
      <Form form={form} layout="vertical">
        {!editing && (
          <Form.Item name="order_id" label="来源销售订单" extra="可留空（手工建单）">
            <Select allowClear placeholder="选择销售订单（可选）" showSearch optionFilterProp="label"
              options={orders.map((o) => ({ label: `${o.order_id} · ${o.company || ''}`, value: o.order_id }))} />
          </Form.Item>
        )}
        <Form.Item name="product_id" label="产品" rules={[{ required: true, message: '请选择产品' }]}>
          <Select showSearch optionFilterProp="label" placeholder="选择产品（销售成品 / 半成品）"
            disabled={!!editing}
            onChange={onProductChange}
            options={products.map((p) => ({ label: `${p.name}（${p.product_id}）`, value: p.product_id }))} />
        </Form.Item>
        <Form.Item name="pipeline_id" label="流水线" rules={[{ required: true, message: '必须选择流水线' }]}
          extra={currentPipelineIncompatible
            ? '当前工单产线不在该产品的支持清单中，必须改选兼容产线后才能保存'
            : (productId ? '仅显示支持该产品的流水线' : '请先选择产品')}>
          <Select showSearch optionFilterProp="label" placeholder="选择支持该产品的流水线"
            options={pipelineOptions.map((p) => {
              const incompatible = currentPipelineIncompatible && p.pipeline_id === editing?.pipeline_id;
              return {
                label: `${p.name}（${p.pipeline_id} · ${p.work_hours || 8}h/天）${incompatible ? ' · 不兼容，请更换' : ''}`,
                value: p.pipeline_id,
                disabled: incompatible
              };
            })} />
        </Form.Item>
        <Form.Item label="生产数量" required extra="必须为大于 1 的正整数；快捷填入后请核对中文转译">
          <Space direction="vertical" style={{ width: '100%' }}>
            <Space wrap>
              {[100, 1000, 10000].map((v) => (
                <Button key={v} size="small" type={qty === v ? 'primary' : 'default'}
                  onClick={() => { form.setFieldsValue({ qty: v }); setQty(v); }}>填入 {v}</Button>
              ))}
            </Space>
            <Form.Item name="qty" noStyle rules={[{ required: true, message: '请输入生产数量' }]}>
              <InputNumber min={2} precision={0} step={1} value={qty}
                onChange={(v) => setQty(v)} placeholder="如 1000" style={{ width: '100%' }} />
            </Form.Item>
            {qty != null && (
              <Alert type={Number(qty) >= 10000 ? 'warning' : 'info'} showIcon
                message={quantityHint(qty)} />
            )}
          </Space>
        </Form.Item>
        {editing && (
          <Paragraph type="secondary" style={{ fontSize: 12 }}>
            提示：工单进入「已排产」后仍可调整产线；若已完工则不可编辑。修改产线请确认新产品与产线产能匹配。
          </Paragraph>
        )}
      </Form>
    </Modal>
  );
}
