import { useEffect, useState } from 'react';
import { Button, Form, Input, Modal, Select, Typography, message } from 'antd';
import { api } from '../api/client';

const { Paragraph } = Typography;

interface Props {
  onSuccess: () => void;
  trigger?: React.ReactNode;
}

/** 新建客户：手机号查重（不同创建人时提示确认），支持客户转移。 */
export default function CustomerModal({ onSuccess, trigger }: Props) {
  const [open, setOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [form] = Form.useForm();
  const [users, setUsers] = useState<any[]>([]);
  const [confirmInfo, setConfirmInfo] = useState<any>(null);

  useEffect(() => {
    if (!open) return;
    api.get('/system/users?page=1&page_size=100').then((r: any) => setUsers(r.data?.items || [])).catch(() => undefined);
  }, [open]);

  const doCreate = async (values: any, force: boolean) => {
    setSubmitting(true);
    try {
      const res = await api.post('/customers', { ...values, force });
      if (res.data?.need_confirm) {
        setConfirmInfo(res.data);
        return;
      }
      message.success('客户创建成功');
      setOpen(false);
      setConfirmInfo(null);
      form.resetFields();
      onSuccess();
    } catch (e: any) {
      message.error(e.message || '创建失败');
    } finally {
      setSubmitting(false);
    }
  };

  const submit = async () => {
    const values = await form.validateFields();
    await doCreate(values, false);
  };

  const transfer = async (customerId: string, toUserId: string) => {
    try {
      await api.post(`/customers/${customerId}/transfer`, { to_user_id: toUserId });
      message.success('客户已转移');
      setOpen(false);
      onSuccess();
    } catch (e: any) {
      message.error(e.message || '转移失败');
    }
  };

  return (
    <>
      {trigger || <Button type="primary" onClick={() => setOpen(true)}>新建客户</Button>}
      <Modal title="新建客户（手机号查重 / 客户转移）" open={open} width={640}
        onOk={submit} onCancel={() => { setOpen(false); setConfirmInfo(null); }}
        okText="保存" cancelText="取消" confirmLoading={submitting} destroyOnHidden>
        <Form form={form} layout="vertical">
          <Form.Item name="company" label="客户公司名称" rules={[{ required: true, message: '请输入公司名称' }]}>
            <Input placeholder="如 华东汽车集团" />
          </Form.Item>
          <Form.Item name="phone" label="手机号（用于查重）">
            <Input placeholder="如 13800000000" />
          </Form.Item>
          <Form.Item name="contact" label="联系人"><Input placeholder="如 王经理" /></Form.Item>
          <Form.Item name="title" label="职务"><Input placeholder="如 采购总监" /></Form.Item>
          <Form.Item name="industry" label="所属行业">
            <Select options={[{ label: '汽车制造', value: '汽车制造' }, { label: '汽配流通', value: '汽配流通' },
              { label: '电子制造', value: '电子制造' }, { label: '其他', value: '其他' }]} />
          </Form.Item>
          <Form.Item name="region" label="区域"><Input placeholder="如 华东" /></Form.Item>
          <Form.Item name="level" label="客户等级">
            <Select options={['A', 'B', 'C'].map((v) => ({ label: v, value: v }))} />
          </Form.Item>
          <Form.Item name="wecom_userid" label="企微 UserID"><Input /></Form.Item>
        </Form>

        {confirmInfo && (
          <div style={{ background: '#fff7e6', border: '1px solid #ffd591', padding: 12, borderRadius: 6 }}>
            <Paragraph style={{ marginBottom: 8 }}>{confirmInfo.message}</Paragraph>
            <Button type="primary" size="small" onClick={() => {
              const vals = form.getFieldsValue();
              doCreate(vals, true);
            }}>仍要创建</Button>
            <Button size="small" style={{ marginLeft: 8 }} onClick={() => setConfirmInfo(null)}>取消</Button>
            <Paragraph type="secondary" style={{ fontSize: 12, marginTop: 10, marginBottom: 4 }}>
              客户转移：把已有客户转给其他负责人（转移后可被新负责人看到）。
            </Paragraph>
            <Select placeholder="选择接收人" style={{ width: 240 }}
              options={users.map((u) => ({ label: `${u.real_name}（${u.username}）`, value: u.user_id }))}
              onChange={(v) => transfer(confirmInfo.existing_customer_id, v)} />
          </div>
        )}
      </Modal>
    </>
  );
}
