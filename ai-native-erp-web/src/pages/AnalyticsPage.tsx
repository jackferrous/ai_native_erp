import { useEffect, useState } from 'react';
import { Badge, Card, Col, Progress, Row, Space, Statistic, Tag, Typography } from 'antd';
import {
  Area, AreaChart, Bar, BarChart, CartesianGrid, Cell, Legend, Pie, PieChart,
  ResponsiveContainer, Tooltip, XAxis, YAxis
} from 'recharts';
import { api } from '../api/client';
import DataTablePage from '../components/DataTablePage';

const { Title, Text, Paragraph } = Typography;

const COLORS = ['#1677ff', '#52c41a', '#fa8c16', '#722ed1', '#13c2c2', '#eb2f96'];
const KIND_LABEL: Record<string, string> = { sales: '销售', production: '生产', logistics: '物流' };

const toChartData = (obj: any, labelKey = 'name'): any[] =>
  Object.entries(obj || {}).map(([k, v]) => ({ [labelKey]: k, value: Number(v) }));

export default function AnalyticsPage() {
  const [overview, setOverview] = useState<any>(null);
  const [trend, setTrend] = useState<any[]>([]);

  useEffect(() => {
    api.get('/analytics/overview').then((r: any) => setOverview(r.data)).catch(() => undefined);
    api.get('/analytics/trend').then((r: any) => setTrend(r.data || [])).catch(() => undefined);
  }, []);

  const byKind = toChartData(overview?.by_kind).map((d) => ({ ...d, name: KIND_LABEL[d.name] || d.name }));
  const byProduct = toChartData(overview?.by_product);
  const byCustomer = toChartData(overview?.by_customer);
  const stages = overview?.stages || [];
  const totalFen = Number(overview?.sales_amount_fen || 0);
  const totalRecords = Number(overview?.total_records || 0);

  const stageMax = Math.max(1, ...stages.map((s: any) => Number(s.value) || 0));

  return (
    <div style={{ background: 'linear-gradient(180deg,#f0f5ff 0%,#f5f7fa 220px)', minHeight: '100vh', padding: 4 }}>
      <div style={{ marginBottom: 16 }}>
        <Title level={3} style={{ marginBottom: 4 }}>
          数据飞轮 · 经营看板 <Badge status="processing" text="实时" />
        </Title>
        <Paragraph type="secondary" style={{ marginBottom: 0 }}>
          销售 → 生产 → 物流 → 反馈，数据沉淀驱动下一轮洞察。所有指标来自领域事件与飞轮记录，实时反映业务运行。
        </Paragraph>
      </div>

      {/* KPI 卡片 */}
      <Row gutter={[16, 16]}>
        <Col xs={24} sm={12} lg={6}>
          <Card className="kpi-card kpi-blue" bordered={false}>
            <Statistic title="飞轮记录" value={totalRecords} suffix="条"
                       valueStyle={{ color: '#fff', fontSize: 30, fontWeight: 700 }} />
            <div className="kpi-sub">洞察 · 决策 · 执行 · 反馈</div>
          </Card>
        </Col>
        <Col xs={24} sm={12} lg={6}>
          <Card className="kpi-card kpi-green" bordered={false}>
            <Statistic title="累计销售额" value={totalFen / 100} precision={0} suffix="元"
                       valueStyle={{ color: '#fff', fontSize: 30, fontWeight: 700 }} />
            <div className="kpi-sub">来自销售订单</div>
          </Card>
        </Col>
        <Col xs={24} sm={12} lg={6}>
          <Card className="kpi-card kpi-orange" bordered={false}>
            <Statistic title="生产总量" value={Number(overview?.production_qty || 0)} suffix="件"
                       valueStyle={{ color: '#fff', fontSize: 30, fontWeight: 700 }} />
            <div className="kpi-sub">完工入库数量</div>
          </Card>
        </Col>
        <Col xs={24} sm={12} lg={6}>
          <Card className="kpi-card kpi-purple" bordered={false}>
            <Statistic title="物流单量" value={Number(overview?.logistics_qty || 0)} suffix="单"
                       valueStyle={{ color: '#fff', fontSize: 30, fontWeight: 700 }} />
            <div className="kpi-sub">扫码 + 运单回流</div>
          </Card>
        </Col>
      </Row>

      {/* 图表区 */}
      <Row gutter={[16, 16]} style={{ marginTop: 16 }}>
        <Col xs={24} lg={8}>
          <Card title="飞轮构成" size="small">
            <ResponsiveContainer width="100%" height={260}>
              <PieChart>
                <Pie data={byKind} dataKey="value" nameKey="name" outerRadius={90} label
                     labelLine={false}>
                  {byKind.map((_, i) => <Cell key={i} fill={COLORS[i % COLORS.length]} />)}
                </Pie>
                <Tooltip /><Legend />
              </PieChart>
            </ResponsiveContainer>
          </Card>
        </Col>
        <Col xs={24} lg={8}>
          <Card title="按天趋势（销售 / 生产 / 物流）" size="small">
            <ResponsiveContainer width="100%" height={260}>
              <AreaChart data={trend} margin={{ top: 10, right: 10, left: -20, bottom: 0 }}>
                <defs>
                  <linearGradient id="gSales" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor="#1677ff" stopOpacity={0.6} />
                    <stop offset="95%" stopColor="#1677ff" stopOpacity={0} />
                  </linearGradient>
                </defs>
                <CartesianGrid strokeDasharray="3 3" />
                <XAxis dataKey="date" tick={{ fontSize: 11 }} />
                <YAxis tick={{ fontSize: 11 }} />
                <Tooltip /><Legend />
                <Area type="monotone" dataKey="sales" name="销售额" stroke="#1677ff" fill="url(#gSales)" />
                <Area type="monotone" dataKey="production" name="产量" stroke="#52c41a" fill="transparent" />
                <Area type="monotone" dataKey="logistics" name="物流量" stroke="#fa8c16" fill="transparent" />
              </AreaChart>
            </ResponsiveContainer>
          </Card>
        </Col>
        <Col xs={24} lg={8}>
          <Card title="产品产量分布" size="small">
            <ResponsiveContainer width="100%" height={260}>
              <BarChart data={byProduct} margin={{ top: 10, right: 10, left: -20, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" />
                <XAxis dataKey="name" tick={{ fontSize: 11 }} />
                <YAxis tick={{ fontSize: 11 }} />
                <Tooltip /><Legend />
                <Bar dataKey="value" name="产量" radius={[6, 6, 0, 0]}>
                  {byProduct.map((_, i) => <Cell key={i} fill={COLORS[i % COLORS.length]} />)}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          </Card>
        </Col>
      </Row>

      {/* 飞轮阶段 + 客户贡献 */}
      <Row gutter={[16, 16]} style={{ marginTop: 16 }}>
        <Col xs={24} lg={10}>
          <Card title="飞轮四阶段" size="small">
            <Space direction="vertical" style={{ width: '100%' }} size="middle">
              {stages.map((s: any, i: number) => (
                <div key={s.name}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
                    <Text strong>{['①', '②', '③', '④'][i] || '•'} {s.name}</Text>
                    <Text type="secondary">{s.desc} · {s.value}</Text>
                  </div>
                  <Progress percent={Math.round((Number(s.value) / stageMax) * 100)}
                            strokeColor={COLORS[i % COLORS.length]} showInfo={false} />
                </div>
              ))}
              {!stages.length && <Text type="secondary">暂无数据</Text>}
            </Space>
          </Card>
        </Col>
        <Col xs={24} lg={14}>
          <Card title="客户销售贡献" size="small">
            <ResponsiveContainer width="100%" height={220}>
              <BarChart data={byCustomer} layout="vertical" margin={{ top: 10, right: 20, left: 10, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" />
                <XAxis type="number" tick={{ fontSize: 11 }} />
                <YAxis type="category" dataKey="name" width={70} tick={{ fontSize: 11 }} />
                <Tooltip formatter={(v: any) => `${Number(v) / 100} 元`} />
                <Bar dataKey="value" name="销售额" fill="#1677ff" radius={[0, 6, 6, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </Card>
        </Col>
      </Row>

      {/* 明细表 */}
      <div style={{ marginTop: 16 }}>
        <DataTablePage title="飞轮明细记录" endpoint="/analytics/records" rowKey="id" arrayData
          columns={[
            { title: '记录ID', dataIndex: 'id' },
            { title: '类型', dataIndex: 'kind', render: (v: any) => <Tag color="blue">{KIND_LABEL[v] || v}</Tag> },
            { title: '来源单据', dataIndex: 'ref_id' },
            { title: '指标', dataIndex: 'metrics', render: (v: any) => <Text code style={{ fontSize: 11 }}>{JSON.stringify(v).slice(0, 90)}</Text> },
            { title: '记录时间', dataIndex: 'recorded_at' }
          ]} />
      </div>
    </div>
  );
}
