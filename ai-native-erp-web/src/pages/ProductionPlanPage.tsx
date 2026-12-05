import { useEffect, useRef, useState, type MouseEvent as ReactMouseEvent } from 'react';
import {
  Alert, Button, Card, Space, Tag, Typography, Spin, Segmented, Tooltip, Modal, message
} from 'antd';
import {
  LeftOutlined, RightOutlined, ReloadOutlined, ClearOutlined
} from '@ant-design/icons';
import dayjs, { Dayjs } from 'dayjs';
import { api } from '../api/client';
import { translateEnum } from '../i18n/enums';
import { isTerminalDocStatus } from '../utils/docStatus';

const { Title, Text } = Typography;

interface Segment {
  workorder_id: string;
  pipeline_id: string;
  pipeline_name: string;
  product_id: string;
  product_name: string;
  qty: number;
  daily_capacity: number;
  need_days: number;
  start_date: string;
  end_date: string;
  status: string;
  explicit_dates: boolean;
  explicit_times?: boolean;
  start_at?: string;
  end_at?: string;
  work_hours?: number;
  hourly_capacity?: number;
  need_hours?: number;
  start_hour?: number;
  end_hour?: number;
}

type Granularity = 'day' | 'week' | 'month';

interface Bucket {
  key: string;
  label: string;
  sub: string;
  start: Dayjs;
  end: Dayjs;
  isToday: boolean;
  isWeekend: boolean;
}

/** 按产品名生成稳定色（同一产品同色）。 */
const PALETTE = ['#1677ff', '#52c41a', '#fa8c16', '#722ed1', '#13c2c2', '#eb2f96', '#faad14', '#2f54eb'];
function colorOf(name: string): string {
  let h = 0;
  for (let i = 0; i < name.length; i++) h = (h * 31 + name.charCodeAt(i)) >>> 0;
  return PALETTE[h % PALETTE.length];
}

/** 排产段小时级起止：优先用后端 start_at/end_at，兼容旧日期+小时字段。 */
function segmentStart(s: Segment): Dayjs {
  if (s.start_at) return dayjs(s.start_at);
  return dayjs(s.start_date).add(s.start_hour || 0, 'hour');
}
function segmentEnd(s: Segment): Dayjs {
  if (s.end_at) return dayjs(s.end_at);
  return dayjs(s.end_date).add(s.end_hour || 0, 'hour');
}
const hourLabel = (v: Dayjs) => v.format('YYYY-MM-DD HH:mm');

const LABEL_W = 150;
const SPANS = [7, 14, 30, 90, 180, 365]; // 最大跨度 1 年
const MIN_COL_W = 26; // 列最小宽度，超过屏幕时横向滚动

/**
 * 计算排产段在某个格子（天/周/月）内的产能占用占比（0~1）。
 * 规则：占比 = 该格子内实际生产小时数 / (格子天数 × 每天工作小时数)，向上取到百分比。
 * - 按天且单日工单：生产小时取 need_hours（若该日产量未达满产则色块不满格）
 * - 按周/月：按重叠天数累计，首日扣未开工小时、末日扣未完工小时
 */
function fillRatioOf(s: Segment, b: Bucket): number {
  const wh = s.work_hours && s.work_hours > 0 ? s.work_hours : 8;
  const sStart = dayjs(s.start_date);
  const sEnd = dayjs(s.end_date);
  const ovStart = sStart.isAfter(b.start) ? sStart : b.start;
  const ovEnd = sEnd.isBefore(b.end) ? sEnd : b.end;
  if (ovEnd.isBefore(ovStart)) return 0;
  const gridDays = b.end.diff(b.start, 'day') + 1;
  const segDays = sEnd.diff(sStart, 'day') + 1;
  const overlapDays = ovEnd.diff(ovStart, 'day') + 1;

  let usedHours = 0;
  for (let i = 0; i < overlapDays; i++) {
    const d = ovStart.add(i, 'day');
    if (segDays === 1 && s.need_hours != null) {
      // 单日工单：以实际需要小时为准（未满产则不满格）
      usedHours += Math.min(wh, s.need_hours);
    } else if (d.isSame(sStart, 'day') && segDays > 1) {
      usedHours += Math.max(0, wh - (s.start_hour || 0));
    } else if (d.isSame(sEnd, 'day') && segDays > 1) {
      usedHours += Math.min(wh, s.end_hour != null ? s.end_hour : wh);
    } else {
      usedHours += wh; // 中间整天满产
    }
  }
  const ratio = usedHours / (gridDays * wh);
  return Math.max(0.02, Math.min(1, ratio)); // 至少留 2% 保证可见
}

/** 按真实小时区间计算色块在 bucket 内的位置与宽度（百分比）。 */
function blockRectOf(s: Segment, b: Bucket): { leftPct: number; widthPct: number; isFirst: boolean } | null {
  const interval = segmentInterval(s);
  const bucketStart = b.start.valueOf();
  const bucketEnd = b.end.endOf('day').add(1, 'millisecond').valueOf();
  const ovStart = Math.max(interval.start, bucketStart);
  const ovEnd = Math.min(interval.end, bucketEnd);
  if (ovEnd <= ovStart) return null;
  const span = bucketEnd - bucketStart;
  return {
    leftPct: ((ovStart - bucketStart) / span) * 100,
    widthPct: ((ovEnd - ovStart) / span) * 100,
    isFirst: interval.start >= bucketStart && interval.start <= ovStart
  };
}

/** 计算某个时间粒度下 bucket 的起止（周以周一为起点）。 */
function bucketRange(d: Dayjs, g: Granularity): { start: Dayjs; end: Dayjs } {
  if (g === 'month') return { start: d.startOf('month'), end: d.endOf('month') };
  if (g === 'week') {
    const dow = d.day(); // 0=周日
    const start = d.subtract(dow === 0 ? 6 : dow - 1, 'day');
    return { start, end: start.add(6, 'day') };
  }
  return { start: d, end: d };
}

/** 生成覆盖 [anchor, anchor+days-1] 的 bucket 列表。 */
function buildBuckets(anchor: string, days: number, g: Granularity, today: string): Bucket[] {
  const start = dayjs(anchor);
  const last = start.add(days - 1, 'day');
  const out: Bucket[] = [];
  let cur = bucketRange(start, g).start;
  let guard = 0;
  while ((cur.isBefore(last) || cur.isSame(last, 'day')) && guard++ < 400) {
    const r = bucketRange(cur, g);
    const todayD = dayjs(today);
    out.push({
      key: cur.format(g === 'month' ? 'YYYY-MM' : 'YYYY-MM-DD'),
      label: g === 'month' ? cur.format('YYYY-MM')
        : g === 'week' ? `${cur.format('MM-DD')} 起`
        : cur.format('MM-DD'),
      sub: g === 'month' ? `${r.end.date()}天`
        : g === 'week' ? `${cur.format('MM/DD')}-${r.end.format('MM/DD')}`
        : `周${['日', '一', '二', '三', '四', '五', '六'][cur.day()]}`,
      start: r.start,
      end: r.end,
      isToday: todayD.isAfter(r.start.subtract(1, 'day')) && todayD.isBefore(r.end.add(1, 'day')),
      isWeekend: g === 'day' && (cur.day() === 0 || cur.day() === 6)
    });
    cur = r.end.add(1, 'day');
  }
  return out;
}

const LANE_HEIGHT = 38;
const LANE_BLOCK_HEIGHT = 30;

/** 把排产段换算成可比较的小时级时间区间，用于判断同一时刻是否重叠。 */
function segmentInterval(s: Segment): { start: number; end: number } {
  const start = segmentStart(s).valueOf();
  let end = segmentEnd(s).valueOf();
  if (end <= start) end = start + Math.max(1, s.need_hours || 1) * 3600000;
  return { start, end };
}

/** 同一产线中，时间重叠的排产段分配到不同泳道；不重叠则复用同一泳道。 */
function assignLanes(segments: Segment[]): { lanes: Map<string, number>; laneCount: number } {
  const sorted = [...segments].sort((a, b) => segmentInterval(a).start - segmentInterval(b).start);
  const laneEnds: number[] = [];
  const lanes = new Map<string, number>();
  sorted.forEach((s) => {
    const { start, end } = segmentInterval(s);
    let lane = laneEnds.findIndex((laneEnd) => laneEnd <= start);
    if (lane < 0) {
      lane = laneEnds.length;
      laneEnds.push(end);
    } else {
      laneEnds[lane] = end;
    }
    lanes.set(s.workorder_id, lane);
  });
  return { lanes, laneCount: Math.max(1, laneEnds.length) };
}

/** 排产计划日历：自适应数据区间，每条产线一行；同一时刻多个排期按泳道上下分行显示。 */
export default function ProductionPlanPage() {
  const [loading, setLoading] = useState(true);
  const [segments, setSegments] = useState<Segment[]>([]);
  const [lines, setLines] = useState<any[]>([]);
  const [days, setDays] = useState(7);
  const [granularity, setGranularity] = useState<Granularity>('day');
  const [anchor, setAnchor] = useState(dayjs().format('YYYY-MM-DD'));
  const [range, setRange] = useState<{ start: string; end: string; today: string } | null>(null);
  const [archiving, setArchiving] = useState(false);
  const [updating, setUpdating] = useState(false);
  const [dragPreview, setDragPreview] = useState<{ id: string; deltaHours: number; hourWidth: number } | null>(null);
  const segmentsRef = useRef<Segment[]>([]);
  const dragCleanupRef = useRef<(() => void) | null>(null);

  const cancelDrag = () => {
    dragCleanupRef.current?.();
    dragCleanupRef.current = null;
    setDragPreview(null);
  };

  const load = () => {
    cancelDrag();
    setLoading(true);
    api.get('/production/schedule-plan').then((r: any) => {
      const d = r.data || {};
      segmentsRef.current = d.segments || [];
      setSegments(segmentsRef.current);
      setRange({ start: d.range_start, end: d.range_end, today: d.today });
      const lineMap = new Map<string, any>();
      (d.lines || []).forEach((l: any) => lineMap.set(l.pipeline_id, l));
      (d.segments || []).forEach((s: Segment) => {
        if (!lineMap.has(s.pipeline_id)) lineMap.set(s.pipeline_id, { pipeline_id: s.pipeline_id, name: s.pipeline_name });
      });
      setLines(Array.from(lineMap.values()));
      // 默认固定展示 7 天；跨度由用户手动切换，不再按数据区间自动放大
    }).catch(() => undefined).finally(() => setLoading(false));
  };

  useEffect(() => {
    load();
    return () => { dragCleanupRef.current?.(); dragCleanupRef.current = null; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const today = range?.today || dayjs().format('YYYY-MM-DD');
  const buckets = buildBuckets(anchor, days, granularity, today);
  const colCount = buckets.length;

  // 切换跨度、粒度或日期前先中止拖拽，避免旧预览按新列宽计算而跳位。
  const changeDays = (v: number) => { cancelDrag(); setDays(v); };
  const changeGranularity = (v: Granularity) => { cancelDrag(); setGranularity(v); };
  const moveAnchor = (delta: number) => {
    cancelDrag();
    setAnchor(dayjs(anchor).add(delta, 'day').format('YYYY-MM-DD'));
  };
  const goToday = () => { cancelDrag(); setAnchor(today); };

  /** 找段覆盖的 bucket 区间（有交集即纳入）。 */
  const bucketRangeOf = (s: Segment): { from: number; to: number } | null => {
    let from = -1, to = -1;
    buckets.forEach((b, i) => {
      const bStart = b.start.format('YYYY-MM-DD');
      const bEnd = b.end.format('YYYY-MM-DD');
      if (bEnd >= s.start_date && bStart <= s.end_date) {
        if (from < 0) from = i;
        to = i;
      }
    });
    return from < 0 ? null : { from, to };
  };

  /** 每个 bucket 覆盖的小时数（按天=24，按周=168，按月按实际天数）。 */
  const hoursPerBucket = () => {
    if (!buckets.length) return 24;
    return (buckets[0].end.diff(buckets[0].start, 'day') + 1) * 24;
  };

  /** 释放鼠标后按小时平移计划，保持时长不变。 */
  const rescheduleByDrag = async (s: Segment, deltaHours: number) => {
    if (!deltaHours) return;
    const start = segmentStart(s).add(deltaHours, 'hour');
    const end = segmentEnd(s).add(deltaHours, 'hour');
    setUpdating(true);
    try {
      await api.post('/production/schedule-plan/reschedule', {
        workorder_id: s.workorder_id,
        pipeline_id: s.pipeline_id,
        start_at: start.format('YYYY-MM-DDTHH:mm'),
        end_at: end.format('YYYY-MM-DDTHH:mm')
      });
      message.success(`${s.product_name} 已改期至 ${hourLabel(start).slice(5)} ~ ${hourLabel(end).slice(5)}`);
      load();
    } catch (e: any) {
      message.error(e.message || '重新排产失败');
    } finally {
      setUpdating(false);
    }
  };

  /** 鼠标按下开始拖拽；移动时按小时吸附预览，松开时按最新数据提交改期。 */
  const beginDrag = (e: ReactMouseEvent<HTMLDivElement>, s: Segment) => {
    e.preventDefault();
    e.stopPropagation();
    if (updating || isTerminalDocStatus(s.status)) return;
    cancelDrag();
    // 每行时间轴独立测量，避免多行共用一个 ref 导致按最后一行的宽度换算小时。
    const timelineEl = (e.currentTarget as HTMLElement).closest('[data-timeline]') as HTMLElement | null;
    const width = timelineEl?.clientWidth || e.currentTarget.parentElement?.clientWidth || 1;
    const hourWidth = width / Math.max(1, colCount * hoursPerBucket());
    const originX = e.clientX;
    let deltaHours = 0;
    const cleanup = () => {
      document.removeEventListener('mousemove', onMove);
      document.removeEventListener('mouseup', onUp);
      if (dragCleanupRef.current === cleanup) dragCleanupRef.current = null;
    };
    const onMove = (ev: MouseEvent) => {
      deltaHours = Math.round((ev.clientX - originX) / hourWidth);
      setDragPreview({ id: s.workorder_id, deltaHours, hourWidth });
    };
    const onUp = () => {
      cleanup();
      setDragPreview(null);
      const latest = segmentsRef.current.find((x) => x.workorder_id === s.workorder_id) || s;
      void rescheduleByDrag(latest, deltaHours);
    };
    dragCleanupRef.current = cleanup;
    document.addEventListener('mousemove', onMove);
    document.addEventListener('mouseup', onUp);
  };

  const archiveAbnormal = () => {
    Modal.confirm({
      title: '归档异常工单？',
      content: '将 qty ≥ 10000 的未完工工单标记为「已完工」（压测遗留数据）。数据不会删除，可后续手动改回。',
      okText: '确认归档', cancelText: '取消',
      onOk: async () => {
        setArchiving(true);
        try {
          const r = await api.post('/production/work-orders/archive-abnormal', { threshold: 10000 });
          message.success(`已归档 ${r.data.archived} 张异常工单`);
          load();
        } catch (e: any) { message.error(e.message || '归档失败'); }
        finally { setArchiving(false); }
      }
    });
  };

  // 列宽自适应：用 flex 均分，短跨度拉满屏幕、长跨度超出时横向滚动
  const minWidth = LABEL_W + colCount * MIN_COL_W;
  const cellStyle = { flex: '1 1 0', minWidth: MIN_COL_W, boxSizing: 'border-box' as const };

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small">
        <Space wrap style={{ justifyContent: 'space-between', width: '100%' }}>
          <div>
            <Title level={5} style={{ margin: 0 }}>排产计划日历</Title>
            <Text type="secondary">默认展示 7 天，时间精确到小时；非终态工单可按住产品区块左右拖动，按小时吸附，松开鼠标即重新排产。同一时刻多个排期自动上下分行，类似甘特图泳道。</Text>
          </div>
          <Space wrap>
            <Button size="small" icon={<ClearOutlined />} loading={archiving} onClick={archiveAbnormal}>
              归档异常工单
            </Button>
            <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
            <Text type="secondary">跨度</Text>
            <Segmented options={SPANS.map((v) => ({ label: v >= 365 ? '1年' : `${v}天`, value: v }))}
              value={days} onChange={(v) => changeDays(Number(v))} />
          </Space>
        </Space>
        <Space wrap size="small" style={{ marginTop: 10 }}>
          <Text type="secondary">粒度</Text>
          <Segmented options={[{ label: '按天', value: 'day' }, { label: '按周', value: 'week' }, { label: '按月', value: 'month' }]}
            value={granularity} onChange={(v) => changeGranularity(v as Granularity)} />
        </Space>
        {range && (
          <div style={{ marginTop: 10 }}>
            <Space wrap size="small">
              <Tag>数据区间：{range.start} ~ {range.end}</Tag>
              <Tag color="blue">今天：{range.today}</Tag>
              <Text type="secondary">当前视图：{anchor} 起 {colCount} 列</Text>
              {updating && <Tag color="processing">正在重新排产…</Tag>}
            </Space>
          </div>
        )}
      </Card>

      <Card size="small" loading={loading}>
        {!segments.length && !loading && (
          <Alert type="info" showIcon message="暂无排产中的工单"
            description="创建生产工单后，此处按产线与日期自动展示排产计划。" />
        )}
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 8 }}>
          <Button size="small" icon={<LeftOutlined />} title="向前翻页" onClick={() => moveAnchor(-days)} />
          <Button size="small" onClick={goToday}>回到今天</Button>
          <Button size="small" icon={<RightOutlined />} title="向后翻页" onClick={() => moveAnchor(days)} />
        </div>
        <div style={{ overflowX: 'auto' }}>
          <div style={{ minWidth }}>
            {/* 顶部日期轴 */}
            <div style={{ display: 'flex', borderBottom: '1px solid #f0f0f0' }}>
              <div style={{ width: LABEL_W, flexShrink: 0, padding: '8px 4px', fontWeight: 600, position: 'sticky', left: 0, background: '#fff', zIndex: 2 }}>产线 \ 时间</div>
              {buckets.map((b) => (
                <div key={b.key} style={{
                  ...cellStyle, textAlign: 'center', padding: '8px 0',
                  background: b.isToday ? '#e6f4ff' : (b.isWeekend ? '#fafafa' : '#fff')
                }}>
                  <div style={{ fontSize: 12, fontWeight: b.isToday ? 700 : 400 }}>{b.label}</div>
                  <div style={{ fontSize: 10, color: '#999' }}>{b.sub}</div>
                </div>
              ))}
            </div>
            {/* 每条产线一行 */}
            {lines.map((line) => {
              const lineId = line.pipeline_id;
              const lineSegs = segments.filter((s) => s.pipeline_id === lineId);
              const visible = lineSegs.map((s) => {
                const r = bucketRangeOf(s);
                return r ? { s, ...r } : null;
              }).filter(Boolean) as Array<{ s: Segment; from: number; to: number }>;
              const { lanes, laneCount } = assignLanes(lineSegs);
              const rowHeight = Math.max(52, 12 + laneCount * LANE_HEIGHT);

              return (
                <div key={lineId} style={{ display: 'flex', borderBottom: '1px solid #f5f5f5', minHeight: rowHeight }}>
                  <div style={{ width: LABEL_W, flexShrink: 0, padding: '8px 4px', position: 'sticky', left: 0, background: '#fff', zIndex: 2 }}>
                    <div style={{ fontWeight: 600, fontSize: 13 }}>{line.name || lineId}</div>
                    <div style={{ fontSize: 11, color: '#999' }}>
                      {lineSegs.length} 个排产段{laneCount > 1 ? ` · ${laneCount} 道并行` : ''}
                    </div>
                  </div>
                  <div data-timeline style={{ position: 'relative', flex: 1, display: 'flex', minWidth: colCount * MIN_COL_W, minHeight: rowHeight }}>
                    {buckets.map((b) => (
                      <div key={b.key} style={{
                        ...cellStyle,
                        background: b.isToday ? '#e6f4ff' : (b.isWeekend ? '#fafafa' : '#fff'),
                        borderRight: '1px dashed #f0f0f0'
                      }} />
                    ))}
                    {Array.from({ length: Math.max(0, laneCount - 1) }).map((_, i) => (
                      <div key={`lane-${i}`} style={{
                        position: 'absolute', left: 0, right: 0,
                        top: 8 + (i + 1) * LANE_HEIGHT - 4,
                        borderBottom: '1px dashed rgba(0,0,0,.05)',
                        pointerEvents: 'none'
                      }} />
                    ))}
                    {visible.flatMap(({ s, from, to }) => {
                      // 不同任务（工单）区分颜色；同一时刻重叠的任务按泳道上下分行
                      const color = colorOf(s.workorder_id);
                      const lane = lanes.get(s.workorder_id) ?? 0;
                      const blocks: React.ReactNode[] = [];
                      for (let gi = from; gi <= to; gi++) {
                        const b = buckets[gi];
                        const rect = blockRectOf(s, b);
                        if (!rect) continue;
                        const pct = Math.ceil(Math.max(1, rect.widthPct));
                        const cellW = 100 / colCount;
                        const showLabel = rect.isFirst && rect.widthPct >= 6; // 色块够宽才显示文字
                        blocks.push(
                          <Tooltip key={`${s.workorder_id}-${b.key}`} title={
                            <div style={{ fontSize: 12 }}>
                              <div><b>{s.product_name}</b>（{s.qty} 件）</div>
                              <div>工单 {s.workorder_id} · 计划 {hourLabel(segmentStart(s))} ~ {hourLabel(segmentEnd(s))}</div>
                              <div>需 {s.need_hours != null ? s.need_hours + ' 小时' : s.need_days + ' 天'} · 日产量 {s.daily_capacity} · 工作 {s.work_hours || 8}h/天 · 时产 {s.hourly_capacity != null ? s.hourly_capacity.toFixed(1) : '-'}</div>
                              <div>本格时间占比 <b>{pct}%</b> · 产能占用 {s.need_hours != null && s.work_hours ? Math.round(s.need_hours / s.work_hours * 100) + '%' : '-'} · {translateEnum(s.status)}</div>
                              <div>{s.explicit_times ? '小时级拖拽改期' : s.explicit_dates ? '计划指定（日期）' : '按时产推算（小时级串行）'}</div>
                              <div style={{ color: isTerminalDocStatus(s.status) ? '#ff7875' : '#b9c7dc' }}>
                                {isTerminalDocStatus(s.status) ? '当前状态为终态，不可拖动改期' : '按住区块左右拖动可按小时改期'}
                              </div>
                            </div>
                          }>
                            <div
                              onMouseDown={(e) => beginDrag(e, s)}
                              style={{
                                position: 'absolute', top: 8 + lane * LANE_HEIGHT, height: LANE_BLOCK_HEIGHT,
                                left: `${gi * cellW + (rect.leftPct / 100) * cellW}%`,
                                width: `${(rect.widthPct / 100) * cellW}%`,
                                minWidth: 4,
                                background: color, color: '#fff', borderRadius: 3,
                                fontSize: 11, padding: '4px 6px', overflow: 'hidden', whiteSpace: 'nowrap',
                                cursor: isTerminalDocStatus(s.status) ? 'not-allowed' : 'grab',
                                userSelect: 'none', boxSizing: 'border-box',
                                opacity: dragPreview?.id === s.workorder_id ? 1 : 0.92,
                                zIndex: dragPreview?.id === s.workorder_id ? 5 : 1,
                                transform: dragPreview?.id === s.workorder_id
                                  ? `translateX(${dragPreview.deltaHours * dragPreview.hourWidth}px)` : undefined,
                                borderLeft: gi === from ? '3px solid rgba(255,255,255,.6)' : 'none',
                                borderTopRightRadius: gi === to ? 3 : 0, borderBottomRightRadius: gi === to ? 3 : 0,
                                borderTopLeftRadius: gi === from ? 3 : 0, borderBottomLeftRadius: gi === from ? 3 : 0
                              }}>
                              {showLabel ? `${s.product_name} · ${s.qty}` : ''}
                            </div>
                          </Tooltip>
                        );
                      }
                      return blocks;
                    })}
                  </div>
                </div>
              );
            })}
          </div>
        </div>
        {loading && <Spin />}
      </Card>
    </Space>
  );
}
