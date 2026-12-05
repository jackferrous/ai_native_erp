import { useState } from 'react';
import { Button, Card, Checkbox, Form, Input, Typography, message } from 'antd';
import { ArrowRightOutlined, LockOutlined, UserOutlined } from '@ant-design/icons';
import { api, setToken } from '../api/client';

const { Title, Text, Paragraph } = Typography;

interface Props {
  onSuccess: () => void;
}

/** 登录页：调用 /auth/login，成功后写入 token 并通知 App 刷新权限。 */
export default function LoginPage({ onSuccess }: Props) {
  const [loading, setLoading] = useState(false);
  const [form] = Form.useForm();

  const submit = async () => {
    const values = await form.validateFields();
    setLoading(true);
    try {
      const res = await api.post('/auth/login', { username: values.username, password: values.password });
      setToken(res.data.token);
      message.success(`欢迎回来，${res.data.user.real_name}`);
      onSuccess();
    } catch (e: any) {
      message.error(e.message || '登录失败');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="login-page">
      <section className="login-brand">
        <div className="login-brand-top">
          <span className="login-brand-kicker">AI NATIVE ERP · 制造业智能运营系统</span>
          <Title className="login-brand-title">
            让业务、AI 与工厂<br />在同一处发生
          </Title>
          <Paragraph className="login-brand-subtitle">
            连接销售、采购、生产、质量、库存和财务；接入 AI 助理、Dify 工作流、飞书、小程序与二维码；
            用数字孪生工厂看见每一条产线的真实状态。
          </Paragraph>
          <div className="login-feature-grid">
            <div className="login-feature">
              <strong>端到端业务闭环</strong>
              <span>状态机、事件总线、审计字段与上下游追溯</span>
            </div>
            <div className="login-feature">
              <strong>AI 安全调用业务</strong>
              <span>工具协议、权限门控、高风险动作二次确认</span>
            </div>
            <div className="login-feature">
              <strong>现场移动作业</strong>
              <span>二维码、微信小程序、采购质量生产扫码闭环</span>
            </div>
            <div className="login-feature">
              <strong>数字孪生视图</strong>
              <span>设备状态、传感器读数、告警、产量与 OEE</span>
            </div>
          </div>
        </div>
        <div className="login-brand-bottom login-brand-footer">
          <span>ERP / MES / WMS / QMS</span>
          <span>AI Assistant</span>
          <span>Digital Twin Factory</span>
          <span>External Channels</span>
        </div>
      </section>

      <section className="login-panel">
        <Card className="login-card" bodyStyle={{ padding: 0 }} bordered={false}>
          <div className="login-card-head">
            <Title className="login-card-title">欢迎回来</Title>
            <Text className="login-card-subtitle">登录以进入 AI Native ERP 控制台</Text>
          </div>
          <Form form={form} layout="vertical" initialValues={{ remember: true }} onFinish={submit}>
            <Form.Item name="username" label="用户名" rules={[{ required: true, message: '请输入用户名' }]}>
              <Input size="large" prefix={<UserOutlined />} placeholder="用户名" autoComplete="username" />
            </Form.Item>
            <Form.Item name="password" label="密码" rules={[{ required: true, message: '请输入密码' }]}>
              <Input.Password size="large" prefix={<LockOutlined />} placeholder="密码" autoComplete="current-password" />
            </Form.Item>
            <Form.Item name="remember" valuePropName="checked">
              <Checkbox>记住登录状态</Checkbox>
            </Form.Item>
            <Form.Item style={{ marginBottom: 0 }}>
              <Button type="primary" size="large" block htmlType="submit" loading={loading} icon={<ArrowRightOutlined />}>
                登录控制台
              </Button>
            </Form.Item>
          </Form>
          <Paragraph className="login-access-note">
            请使用企业账号登录；账号由系统管理员统一分配。
          </Paragraph>
        </Card>
      </section>
    </div>
  );
}
