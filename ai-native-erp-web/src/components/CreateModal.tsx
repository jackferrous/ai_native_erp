import { useEffect, useState } from 'react';
import { Button, Form, Input, InputNumber, Modal, Select, Space, message } from 'antd';
import { api } from '../api/client';

export interface FormField {
  name: string;
  label: string;
  type?: 'text' | 'number' | 'textarea' | 'select' | 'switch';
  required?: boolean;
  placeholder?: string;
  options?: Array<{ label: string; value: any }>;
  /** 从接口动态加载下拉选项：返回 data 数组或 data.items 数组 */
  optionEndpoint?: string;
  /** 动态选项的 label / value 字段名；支持函数自定义 */
  optionLabel?: string | ((row: any) => string);
  optionValue?: string | ((row: any) => any);
  /** 选项附加说明字段（如库存数量） */
  optionExtra?: string;
  initialValue?: any;
  /** 数字字段最小值；必填数字默认 1，避免创建数量为 0 的无效单据 */
  min?: number;
  span?: number;
  disabled?: boolean;
  hidden?: boolean;
}

interface Props {
  title: string;
  buttonText?: string;
  fields: FormField[];
  endpoint: string;
  method?: 'post' | 'patch' | 'put';
  /** 受控模式：外部传入 open/onOpenChange 时由外部控制弹窗开关。 */
  open?: boolean;
  onOpenChange?: (open: boolean) => void;
  transform?: (values: Record<string, any>) => Record<string, any>;
  onSuccess?: (result: any) => void;
  /** 编辑模式初始值（如产品编辑） */
  initialValues?: Record<string, any>;
  /** 自定义触发按钮 */
  trigger?: React.ReactNode;
  width?: number;
}

/** 通用创建/编辑弹窗：按字段声明生成表单；支持从接口动态加载下拉选项。 */
export default function CreateModal({
  title,
  buttonText = '新建',
  fields,
  endpoint,
  method = 'post',
  open: controlledOpen,
  onOpenChange,
  transform,
  onSuccess,
  initialValues,
  trigger,
  width = 620
}: Props) {
  const [innerOpen, setInnerOpen] = useState(false);
  const open = controlledOpen === undefined ? innerOpen : controlledOpen;
  const setOpen = (value: boolean) => {
    if (controlledOpen === undefined) setInnerOpen(value);
    if (onOpenChange) onOpenChange(value);
  };
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm();
  const [dynamicOptions, setDynamicOptions] = useState<Record<string, Array<{ label: string; value: any }>>>({});

  // 从接口加载动态下拉选项
  useEffect(() => {
    if (!open) return;
    fields.filter((f) => f.optionEndpoint).forEach((f) => {
      api.get(f.optionEndpoint!).then((r: any) => {
        const list: any[] = Array.isArray(r.data) ? r.data : (r.data?.items || []);
        const mapped = list.map((row) => {
          const labelKey = typeof f.optionLabel === 'function' ? 'name' : (f.optionLabel || 'name');
          const label = typeof f.optionLabel === 'function'
            ? f.optionLabel(row)
            : String(row[labelKey] ?? row['value'] ?? row['id'] ?? '');
          const valueKey = typeof f.optionValue === 'function' ? 'value' : (f.optionValue || 'value');
          const value = typeof f.optionValue === 'function'
            ? f.optionValue(row)
            : (row[valueKey] !== undefined ? row[valueKey] : row['id']);
          const extra = f.optionExtra ? ` · ${row[f.optionExtra]}` : '';
          return { label: `${label}${extra}`, value };
        });
        setDynamicOptions((prev) => ({ ...prev, [f.name]: mapped }));
      }).catch(() => undefined);
    });
  }, [open, JSON.stringify(fields.map((f) => f.optionEndpoint))]);

  // 受控编辑模式下 initialValues 会随所选行变化，打开时同步一次，避免沿用上一条记录
  useEffect(() => {
    if (!open) return;
    form.resetFields();
    if (initialValues) form.setFieldsValue(initialValues);
  }, [open, JSON.stringify(initialValues)]);

  const openModal = () => {
    form.resetFields();
    if (initialValues) form.setFieldsValue(initialValues);
    setOpen(true);
  };

  const submit = async () => {
    // 校验失败时静默返回，由 Form.Item 自身展示错误，避免未捕获的 Promise rejection。
    let values: Record<string, any>;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    const payload = transform ? transform(values) : values;
    setSubmitting(true);
    try {
      const res = method === 'patch'
        ? await api.patch(endpoint, payload)
        : method === 'put'
          ? await api.put(endpoint, payload)
          : await api.post(endpoint, payload);
      message.success('保存成功');
      setOpen(false);
      form.resetFields();
      if (onSuccess) onSuccess(res.data);
    } catch (e: any) {
      message.error(e.message || '保存失败');
    } finally {
      setSubmitting(false);
    }
  };

  const defaults: Record<string, any> = { ...(initialValues || {}) };
  fields.forEach((f) => {
    if (f.initialValue !== undefined && defaults[f.name] === undefined) defaults[f.name] = f.initialValue;
  });

  return (
    <>
      {trigger || <Button type="primary" onClick={openModal}>{buttonText}</Button>}
      <Modal
        title={title}
        open={open}
        onCancel={() => { setOpen(false); form.resetFields(); }}
        onOk={submit}
        okText="保存"
        cancelText="取消"
        confirmLoading={submitting}
        width={width}
        destroyOnHidden
      >
        <Form form={form} layout="vertical" preserve={false} initialValues={defaults}>
          {fields.map((f) => (
            <Form.Item key={f.name} name={f.name} label={f.label}
                       hidden={f.hidden}
                       rules={f.required ? [{ required: true, message: `请填写${f.label}` }] : []}>
              {f.type === 'number' ? (
                <InputNumber style={{ width: '100%' }} placeholder={f.placeholder}
                             min={f.min !== undefined ? f.min : (f.required ? 1 : 0)} disabled={f.disabled} />
              ) : f.type === 'textarea' ? (
                <Input.TextArea rows={3} placeholder={f.placeholder} disabled={f.disabled} />
              ) : f.type === 'select' ? (
                <Select
                  placeholder={f.placeholder}
                  options={dynamicOptions[f.name] || f.options || []}
                  allowClear
                  showSearch
                  optionFilterProp="label"
                  disabled={f.disabled}
                />
              ) : f.type === 'switch' ? (
                <Select options={[{ label: '启用', value: 1 }, { label: '停用', value: 0 }]} />
              ) : (
                <Input placeholder={f.placeholder} disabled={f.disabled} />
              )}
            </Form.Item>
          ))}
        </Form>
      </Modal>
    </>
  );
}
