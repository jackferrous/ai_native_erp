import { useEffect, useState } from 'react';
import { Button, Card, Col, Row, Select, Statistic, Tag, Typography, message } from 'antd';
import {
  AppstoreOutlined,
  ArrowRightOutlined,
  BarChartOutlined,
  DatabaseOutlined,
  PlayCircleOutlined,
  RobotOutlined,
  ShoppingCartOutlined,
  ToolOutlined
} from '@ant-design/icons';
import { api } from '../api/client';
import DataTablePage from '../components/DataTablePage';
import { fieldLabel } from '../i18n/fields';
import { openFactory } from '../utils/factory';

const { Paragraph, Text } = Typography;

const goTo = (key: string) => {
  window.location.hash = `/${key}`;
};

export default function OverviewPage() {
  const [state, setState] = useState<any>(null);
  const [modules, setModules] = useState<any[]>([]);
  const [running, setRunning] = useState(false);
  const [pipelines, setPipelines] = useState<any[]>([]);
  const [pickedLines, setPickedLines] = useState<string[]>([]);

  const load = () => {
    api.get('/state').then((r) => setState(r.data)).catch((e: any) => message.error(e.message));
    api.get('/modules').then((r) => setModules(r.data || [])).catch(() => undefined);
    api.get('/pipelines?page=1&page_size=100').then((r) => setPipelines(r.data?.items || [])).catch(() => undefined);
  };

  useEffect(load, []);

  const runScenario = async () => {
    setRunning(true);
    try {
      const res = await api.post('/scenarios/run', {});
      const checks = res.data?.checks || {};
      const passed = Object.values(checks).filter((v) => v === true).length;
      const total = Object.keys(checks).length;
      if (res.data?.ok) message.success(`联动校验通过：${passed}/${total}`);
      else message.warning(`联动校验未完全通过：${passed}/${total}`);
      load();
    } catch (e: any) {
      message.error(e?.message || '联动校验失败');
    } finally {
      setRunning(false);
    }
  };

  const openFactoryPage = () => openFactory(pickedLines);

  const metrics = [
    { title: '客户', value: state?.customers?.length ?? 0, icon: <ShoppingCartOutlined />, color: '#0071e3', bg: '#eaf3ff' },
    { title: '销售订单', value: state?.sales_orders?.length ?? 0, icon: <AppstoreOutlined />, color: '#7c3aed', bg: '#f3e8ff' },
    { title: '生产工单', value: state?.work_orders?.length ?? 0, icon: <ToolOutlined />, color: '#ea580c', bg: '#fff2e8' },
    { title: '领域事件', value: state?.events?.length ?? 0, icon: <BarChartOutlined />, color: '#059669', bg: '#e8f8f1' },
    { title: '设备', value: state?.devices?.length ?? 0, icon: <DatabaseOutlined />, color: '#0891b2', bg: '#e6f7fa' },
    { title: '飞轮记录', value: state?.flywheel?.length ?? 0, icon: <RobotOutlined />, color: '#db2777', bg: '#fdeaf4' }
  ];

  const capabilities = [
    {
      title: 'AI 助理',
      desc: '用自然语言查询业务、调用受控工具，并通过确认门控执行高风险动作。',
      icon: <RobotOutlined />,
      color: '#0071e3',
      bg: '#eaf3ff',
      onClick: () => goTo('copilot')
    },
    {
      title: '业务闭环',
      desc: '销售、采购、生产、质量、库存与财务通过状态机和事件联动。',
      icon: <AppstoreOutlined />,
      color: '#7c3aed',
      bg: '#f3e8ff',
      onClick: () => goTo('sales-orders')
    },
    {
      title: '移动扫码',
      desc: '二维码与小程序贯穿收货、判定、报工和单据状态更新。',
      icon: <DatabaseOutlined />,
      color: '#059669',
      bg: '#e8f8f1',
      onClick: () => goTo('inventory-inspections')
    },
    {
      title: '数字孪生工厂',
      desc: '实时查看设备状态、传感器读数、告警、工单与 OEE。',
      icon: <ToolOutlined />,
      color: '#ea580c',
      bg: '#fff2e8',
      onClick: () => openFactory()
    }
  ];

  return (
    <div>
      <section className="hero-card">
        <div className="hero-layout">
          <div>
            <p className="hero-kicker">制造业 AI Native 运营控制台</p>
            <Typography.Title className="hero-title">
              让业务、AI 与工厂<br />在同一处发生
            </Typography.Title>
            <Paragraph className="hero-subtitle">
              从销售订单到生产执行，从质量放行到库存追溯，从飞书消息到现场扫码，
              用一个可运行、可验证、可扩展的系统，把制造业的关键链路连成闭环。
            </Paragraph>
            <div className="hero-actions">
              <Button
                type="primary"
                size="large"
                className="hero-primary-btn"
                icon={<PlayCircleOutlined />}
                loading={running}
                onClick={runScenario}
              >
                执行业务联动
              </Button>
              <Button size="large" className="hero-secondary-btn" onClick={() => goTo('copilot')}>
                进入 AI 助理
              </Button>
              <Select
                mode="multiple"
                allowClear
                className="hero-select"
                placeholder="指定产线（不选=默认）"
                value={pickedLines}
                onChange={(value) => setPickedLines(value as string[])}
                options={pipelines.map((p: any) => ({
                  label: `${p.name || p.pipeline_id}（${(p.stations || []).length}工位）`,
                  value: p.pipeline_id
                }))}
              />
              <Button size="large" className="hero-secondary-btn" onClick={openFactoryPage}>打开数字孪生工厂</Button>
            </div>
          </div>
          <div className="hero-visual">
            <div className="hero-visual-title">
              <span>实时业务链路</span>
              <Tag color="blue">LIVE</Tag>
            </div>
            <div className="hero-flow-row"><span className="hero-flow-index">01</span><strong>销售订单</strong><span>需求入口</span></div>
            <div className="hero-flow-line" />
            <div className="hero-flow-row"><span className="hero-flow-index">02</span><strong>排产与领用</strong><span>执行计划</span></div>
            <div className="hero-flow-line" />
            <div className="hero-flow-row"><span className="hero-flow-index">03</span><strong>质检与入库</strong><span>质量门控</span></div>
            <div className="hero-flow-line" />
            <div className="hero-flow-row"><span className="hero-flow-index">04</span><strong>物流与发货</strong><span>库存扣减</span></div>
            <div className="hero-visual-footer">
              <span>状态机 / 事件总线 / 审计字段</span>
              <span>全部可追溯</span>
            </div>
          </div>
        </div>
      </section>

      <div className="section-heading" style={{ marginTop: 28 }}>
        <div>
          <p className="section-kicker">SYSTEM PULSE</p>
          <h3 className="section-title">系统脉搏</h3>
        </div>
        <p className="section-note">数据来自当前 ERP / MES / WMS / QMS 运行态</p>
      </div>
      <Row gutter={[16, 16]} className="metric-grid">
        {metrics.map((m) => (
          <Col xs={12} sm={8} lg={4} key={m.title}>
            <Card size="small" className="metric-card">
              <span className="metric-icon" style={{ color: m.color, background: m.bg }}>{m.icon}</span>
              <Statistic title={m.title} value={m.value} />
            </Card>
          </Col>
        ))}
      </Row>

      <div className="section-heading" style={{ marginTop: 28 }}>
        <div>
          <p className="section-kicker">EXPLORE</p>
          <h3 className="section-title">从这里开始</h3>
        </div>
        <p className="section-note">四个入口，看到系统的完整能力</p>
      </div>
      <div className="capability-grid">
        {capabilities.map((c) => (
          <div className="capability-card" key={c.title} onClick={c.onClick} role="button" tabIndex={0}>
            <span className="capability-icon" style={{ color: c.color, background: c.bg }}>{c.icon}</span>
            <h4 className="capability-title">{c.title}</h4>
            <p className="capability-desc">{c.desc}</p>
            <ArrowRightOutlined className="capability-arrow" />
          </div>
        ))}
      </div>

      <div className="section-heading" style={{ marginTop: 30 }}>
        <div>
          <p className="section-kicker">CAPABILITY MAP</p>
          <h3 className="section-title">模块清单</h3>
        </div>
        <Text type="secondary">前端独立部署，后端统一提供 /api/v1 接口</Text>
      </div>
      <Card size="small">
        <div className="module-cloud">
          {modules.map((m) => <Tag className="module-chip" key={m.id}>{m.name}</Tag>)}
        </div>
        <Paragraph type="secondary" style={{ fontSize: 12, margin: '14px 0 0' }}>
          模块间通过领域事件联动；AI 助理负责意图编排、工具调用和人在回路确认。
        </Paragraph>
      </Card>

      <div style={{ marginTop: 24 }}>
        <DataTablePage
          title="最近领域事件"
          endpoint="/events"
          rowKey="event_id"
          columns={[
            { title: fieldLabel('event_id'), dataIndex: 'event_id', width: 170 },
            { title: fieldLabel('event_type'), dataIndex: 'event_type', width: 260 },
            { title: fieldLabel('status'), dataIndex: 'status', width: 120 },
            { title: fieldLabel('occurred_at'), dataIndex: 'occurred_at', width: 200 },
            { title: fieldLabel('payload'), dataIndex: 'payload', width: 360, render: (v: any) => JSON.stringify(v) }
          ]}
        />
      </div>
    </div>
  );
}
