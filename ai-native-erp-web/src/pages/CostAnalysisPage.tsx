import { useRef, useState, type ChangeEvent } from 'react';
import {
  Alert,
  Button,
  Card,
  Col,
  Progress,
  Row,
  Space,
  Spin,
  Statistic,
  Table,
  Tag,
  Timeline,
  Typography,
  message
} from 'antd';
import {
  CameraOutlined,
  CheckCircleOutlined,
  RobotOutlined,
  ThunderboltOutlined,
  UploadOutlined
} from '@ant-design/icons';

const { Title, Paragraph, Text } = Typography;

type SlotKey = 'front' | 'rear' | 'left' | 'right' | 'top' | 'bottom' | 'internal';

type PhotoSlot = {
  key: SlotKey;
  label: string;
  hint: string;
  defaultImage: string;
};

const PHOTO_SLOTS: PhotoSlot[] = [
  { key: 'front', label: '正面', hint: '透镜 / 投影模组 / 转向灯', defaultImage: '/demo/cost-analysis/headlamp-front.png' },
  { key: 'rear', label: '背面', hint: '壳体 / 支架 / 接插件', defaultImage: '/demo/cost-analysis/headlamp-rear.png' },
  { key: 'left', label: '左侧', hint: '侧面轮廓 / 安装深度', defaultImage: '/demo/cost-analysis/headlamp-left.png' },
  { key: 'right', label: '右侧', hint: '另一侧轮廓 / 灯罩边缘', defaultImage: '/demo/cost-analysis/headlamp-right.png' },
  { key: 'top', label: '顶部', hint: '上表面 / 安装脚', defaultImage: '/demo/cost-analysis/headlamp-top.png' },
  { key: 'bottom', label: '底部', hint: '调整机构 / 底部支架', defaultImage: '/demo/cost-analysis/headlamp-bottom.png' },
  { key: 'internal', label: '内部零件', hint: '爆炸图 / BOM 识别', defaultImage: '/demo/cost-analysis/headlamp-internal.png' }
];

const RAW_BREAKDOWN = [
  { part: '透明灯罩', material: 'PC 聚碳酸酯 + UV 硬涂', process: '注塑 → 退火 → UV 喷涂 → 防雾处理', unitPrice: 52.0, qty: 1, subtotal: 52.0 },
  { part: '灯体壳体', material: 'PP+TD 20% 滑石粉增强', process: '注塑 → 去毛刺 → 超声焊柱整形', unitPrice: 68.0, qty: 1, subtotal: 68.0 },
  { part: '反光杯', material: 'PBT + 真空镀铝', process: '注塑 → 镀铝 → 反射率检测 ≥90%', unitPrice: 18.5, qty: 2, subtotal: 37.0 },
  { part: 'LED 投影模组', material: '近光 + 远光双模组', process: 'SMT → 回流焊 → 导热硅脂 → 光斑初调', unitPrice: 96.0, qty: 1, subtotal: 96.0 },
  { part: '转向 / 位置灯', material: 'LED 灯条 + 导光条', process: '贴装 → 热压 → 亮度一致性分选', unitPrice: 22.0, qty: 1, subtotal: 22.0 },
  { part: '驱动 PCB', material: 'FR-4 + 恒流驱动 IC', process: 'SMT → AOI → 回流焊 → 功能测试', unitPrice: 34.0, qty: 1, subtotal: 34.0 },
  { part: '散热器', material: 'ADC12 压铸铝', process: '压铸 → CNC 精修 → 阳极氧化', unitPrice: 26.0, qty: 1, subtotal: 26.0 },
  { part: '线束与接插件', material: 'AVSS 线材 + 防水插头', process: '裁线 → 压接 → 导通测试', unitPrice: 14.0, qty: 1, subtotal: 14.0 },
  { part: '密封系统', material: 'EPDM 密封圈 + 透气膜', process: '点胶 → 压合 → 气密检测', unitPrice: 8.5, qty: 1, subtotal: 8.5 },
  { part: '支架与紧固件', material: 'PA66 支架 + 不锈钢螺钉', process: '注塑/装配 → 扭矩校验', unitPrice: 12.0, qty: 1, subtotal: 12.0 },
  { part: '装配与检测', material: '人工 + 设备折旧', process: '合罩 → 调光 → 老化 → 终检包装', unitPrice: 15.0, qty: 1, subtotal: 15.0 }
];

const TOTAL_COST = RAW_BREAKDOWN.reduce((sum, item) => sum + item.subtotal, 0);
const SUGGESTED_PRICE = 428;
const GROSS_MARGIN = ((SUGGESTED_PRICE - TOTAL_COST) / SUGGESTED_PRICE) * 100;

const BREAKDOWN = RAW_BREAKDOWN.map((item) => ({
  ...item,
  ratio: Number(((item.subtotal / TOTAL_COST) * 100).toFixed(1))
}));

const PROCESS_STEPS = [
  { title: 'IQC 来料检验', desc: '核对 PC 透镜透光率、壳体尺寸、LED 批次与驱动板规格，不合格批次隔离。' },
  { title: '壳体注塑', desc: 'PP+TD 注塑成型，控制模温、保压与收缩，去毛刺后检验安装柱位置。' },
  { title: '灯罩注塑与表面处理', desc: 'PC 精密注塑，退火消除内应力，UV 硬涂层提升耐候与抗划伤。' },
  { title: '反光杯镀铝', desc: 'PBT 反光杯真空镀铝，抽检反射率与外观，确保光斑均匀。' },
  { title: 'SMT 与驱动板', desc: 'PCB 贴片、回流焊、AOI 与恒流功能测试，记录批次追溯码。' },
  { title: 'LED 模组装配', desc: '涂导热硅脂，固定近远光模组，完成初步光斑与焦点调整。' },
  { title: '点胶与合罩', desc: 'EPDM 密封圈装配，PU/热熔胶点胶，压合后按工艺曲线固化。' },
  { title: '调光与标定', desc: '校验近光截止线、远光光通量与转向灯节奏，确保法规要求。' },
  { title: '气密与防水测试', desc: 'IP67 气密检测、淋雨测试与冷凝验证，记录泄漏率。' },
  { title: '老化与终检', desc: '常温点亮老化 2 小时，外观/尺寸/功能终检后贴标包装。' }
];

const initialPhotos = (): Record<SlotKey, string> => {
  const result = {} as Record<SlotKey, string>;
  PHOTO_SLOTS.forEach((slot) => { result[slot.key] = slot.defaultImage; });
  return result;
};

const initialUploaded = (): Record<SlotKey, boolean> => {
  const result = {} as Record<SlotKey, boolean>;
  PHOTO_SLOTS.forEach((slot) => { result[slot.key] = false; });
  return result;
};

export default function CostAnalysisPage() {
  const [photos, setPhotos] = useState<Record<SlotKey, string>>(initialPhotos);
  const [uploaded, setUploaded] = useState<Record<SlotKey, boolean>>(initialUploaded);
  const [analyzing, setAnalyzing] = useState(false);
  const [analyzed, setAnalyzed] = useState(false);
  const inputRefs = useRef<Record<SlotKey, HTMLInputElement | null>>(
    {} as Record<SlotKey, HTMLInputElement | null>
  );

  const handleUpload = (slot: PhotoSlot, e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const url = URL.createObjectURL(file);
    setPhotos((prev) => {
      if (uploaded[slot.key] && prev[slot.key].startsWith('blob:')) URL.revokeObjectURL(prev[slot.key]);
      return { ...prev, [slot.key]: url };
    });
    setUploaded((prev) => ({ ...prev, [slot.key]: true }));
    setAnalyzed(false);
    message.success(`${slot.label}照片已更新`);
    e.target.value = '';
  };

  const runAnalysis = () => {
    setAnalyzing(true);
    setAnalyzed(false);
    window.setTimeout(() => {
      setAnalyzing(false);
      setAnalyzed(true);
      message.success('造价分析已生成');
    }, 900);
  };

  const columns = [
    { title: '部件', dataIndex: 'part', width: 150 },
    { title: '材料 / 规格', dataIndex: 'material', width: 220 },
    { title: '主要工艺', dataIndex: 'process', width: 280 },
    {
      title: '单价（元）', dataIndex: 'unitPrice', width: 110, align: 'right' as const,
      render: (v: number) => `¥${v.toFixed(2)}`
    },
    { title: '数量', dataIndex: 'qty', width: 70, align: 'right' as const },
    {
      title: '小计（元）', dataIndex: 'subtotal', width: 110, align: 'right' as const,
      render: (v: number) => `¥${v.toFixed(2)}`
    },
    {
      title: '成本占比', dataIndex: 'ratio', width: 130,
      render: (v: number) => <Progress percent={v} size="small" showInfo={false} strokeColor="#0071e3" />
    }
  ];

  return (
    <div className="cost-page">
      <section className="cost-hero">
        <div>
          <p className="cost-kicker">COST INTELLIGENCE · 生产 / 造价分析</p>
          <Title level={2} className="cost-title">车灯造价分析与工艺拆解</Title>
          <Paragraph className="cost-desc">
            上传车灯六视图与内部零件照片，系统自动识别尺寸、结构与 BOM，输出部件成本、生产步骤与关键工艺说明。
            已内置标准车灯视图，可按视角替换为现场照片。
          </Paragraph>
        </div>
        <Space>
          <Button type="primary" icon={<ThunderboltOutlined />} loading={analyzing} onClick={runAnalysis}>
            生成造价分析
          </Button>
        </Space>
      </section>

      <Row gutter={[16, 16]}>
        <Col xs={24} lg={10}>
          <Card className="cost-panel" title="照片输入" extra={<Tag color="blue">7 张照片</Tag>}>
            <Paragraph type="secondary" style={{ fontSize: 12, marginTop: 0 }}>
              每个视角均可替换为你的照片；带卷尺的照片有助于估算外形尺寸。
            </Paragraph>
            <div className="cost-photo-grid">
              {PHOTO_SLOTS.map((slot) => (
                <div className="cost-photo-card" key={slot.key}>
                  <img src={photos[slot.key]} alt={`车灯${slot.label}`} />
                  <div className="cost-photo-cover">
                    <div>
                      <strong>{slot.label}</strong>
                      <span>{slot.hint}</span>
                    </div>
                    <Button
                      size="small"
                      icon={<UploadOutlined />}
                      onClick={() => inputRefs.current[slot.key]?.click()}
                    >
                      替换
                    </Button>
                    <input
                      ref={(el) => { inputRefs.current[slot.key] = el; }}
                      type="file"
                      accept="image/*"
                      hidden
                      onChange={(e) => handleUpload(slot, e)}
                    />
                  </div>
                  <Tag className="cost-photo-tag" color={uploaded[slot.key] ? 'green' : 'default'}>
                    {uploaded[slot.key] ? '已上传' : '标准视图'}
                  </Tag>
                </div>
              ))}
            </div>
          </Card>
        </Col>

        <Col xs={24} lg={14}>
          <Card className="cost-panel" title="造价分析结果">
            {analyzing && (
              <Spin tip="AI 正在识别照片并拆解 BOM…">
                <div className="cost-loading" />
              </Spin>
            )}

            {!analyzing && !analyzed && (
              <div className="cost-empty">
                <div className="cost-empty-icon"><RobotOutlined /></div>
                <Title level={4}>等待生成分析</Title>
                <Paragraph type="secondary">
                  点击右上角“生成造价分析”，将基于照片输出 BOM 成本构成、生产步骤与工艺说明。
                </Paragraph>
              </div>
            )}

            {!analyzing && analyzed && (
              <Space direction="vertical" size="large" style={{ width: '100%' }}>
                <Row gutter={[12, 12]}>
                  <Col xs={12} md={6}><Card size="small" className="cost-stat-card"><Statistic title="估算总成本" value={TOTAL_COST} precision={2} prefix="¥" /></Card></Col>
                  <Col xs={12} md={6}><Card size="small" className="cost-stat-card"><Statistic title="建议售价" value={SUGGESTED_PRICE} precision={2} prefix="¥" /></Card></Col>
                  <Col xs={12} md={6}><Card size="small" className="cost-stat-card"><Statistic title="预估毛利率" value={GROSS_MARGIN} precision={1} suffix="%" /></Card></Col>
                  <Col xs={12} md={6}><Card size="small" className="cost-stat-card"><Statistic title="估算工时" value={2.6} precision={1} suffix=" h" /></Card></Col>
                </Row>

                <Alert
                  type="info"
                  showIcon
                  message="识别依据与估算边界"
                  description="从六视图测得外形约 480 × 180 × 120 mm；内部图识别到 PC 透镜、PP+TD 壳体、双 LED 投影模组、铝散热器、驱动板与线束。估算为小批量试制口径，未含模具摊销、税费、物流与包装。"
                />

                <div>
                  <div className="cost-section-title"><CameraOutlined /> BOM 成本构成</div>
                  <Table
                    rowKey="part"
                    columns={columns}
                    dataSource={BREAKDOWN}
                    pagination={false}
                    size="small"
                    scroll={{ x: 960 }}
                    summary={() => (
                      <Table.Summary.Row>
                        <Table.Summary.Cell index={0} colSpan={4}><Text strong>合计</Text></Table.Summary.Cell>
                        <Table.Summary.Cell index={1}><Text strong>¥{TOTAL_COST.toFixed(2)}</Text></Table.Summary.Cell>
                        <Table.Summary.Cell index={2}><Text strong>100%</Text></Table.Summary.Cell>
                      </Table.Summary.Row>
                    )}
                  />
                </div>

                <div>
                  <div className="cost-section-title"><CheckCircleOutlined /> 生产步骤与工艺路线</div>
                  <Timeline
                    className="cost-timeline"
                    items={PROCESS_STEPS.map((step, index) => ({
                      color: index === 0 ? '#0071e3' : undefined,
                      children: (
                        <div className="cost-step">
                          <strong>{index + 1}. {step.title}</strong>
                          <span>{step.desc}</span>
                        </div>
                      )
                    }))}
                  />
                </div>
              </Space>
            )}
          </Card>
        </Col>
      </Row>
    </div>
  );
}
