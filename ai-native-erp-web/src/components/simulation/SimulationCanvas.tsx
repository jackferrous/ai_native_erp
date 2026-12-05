import { useMemo, useState } from 'react';
import { Canvas } from '@react-three/fiber';
import { Button, Segmented, Slider, Space, Tag, Typography } from 'antd';
import { FactoryScene } from './FactoryScene';
import { resolveComponent, STATUS_COLOR, STATUS_LABEL, type ComponentDef, type DeviceStatus, type SimPipeline, type SimStation, type ViewMode } from './types';

const { Text } = Typography;

export interface SimulationCanvasProps {
  /** 一条或多条产线；第一条为主场景 */
  pipelines: SimPipeline[];
  /** 初始播放状态 */
  defaultPlaying?: boolean;
  /** 初始速度 */
  defaultSpeed?: number;
  /** 紧凑模式：用于编排弹窗内嵌预览 */
  compact?: boolean;
  /** 外部传入组件库（来自 /pipelines/components），不传则用内置定义 */
  library?: ComponentDef[];
  /** 是否在画布内显示控制条 */
  showControls?: boolean;
  /** 画布高度 */
  height?: number | string;
  /** 选中工位回调 */
  onStationSelect?: (line: SimPipeline, station: SimStation) => void;
  /** 外部指定高亮工位（历史回放等场景覆盖内部点击选中） */
  externalSelectedStation?: { lineId: string; stationId: string } | null;
  /** 是否在画布内显示选中卡片；父页面已用抽屉展示时可关闭，避免重复面板 */
  showSelectionCard?: boolean;
  /** 重置或关闭选中卡片时通知父页面同步清理 */
  onClearSelection?: () => void;
}

/**
 * 流水线 3D 仿真画布（统一入口）。
 * 基于 @react-three/fiber，编排弹窗与独立工厂窗口共用此组件，保证一处修改两处生效。
 */
export function SimulationCanvas(props: SimulationCanvasProps) {
  const {
    pipelines, defaultPlaying = true, defaultSpeed = 1, compact = false,
    library, showControls = true, height = compact ? 260 : '100%', onStationSelect,
    externalSelectedStation, showSelectionCard = true, onClearSelection
  } = props;
  const [playing, setPlaying] = useState(defaultPlaying);
  const [speed, setSpeed] = useState(defaultSpeed);
  const [view, setView] = useState<ViewMode>('iso');
  const [selected, setSelected] = useState<{ line: SimPipeline; station: SimStation } | null>(null);

  const defs = useMemo(() => library || [], [library]);
  const validPipelines = useMemo(
    () => pipelines.filter((p) => p && Array.isArray(p.stations) && p.stations.length > 0),
    [pipelines]
  );

  const handleSelect = (line: SimPipeline, station: SimStation) => {
    setSelected({ line, station });
    onStationSelect?.(line, station);
  };

  const stationDef = selected ? resolveComponent(selected.station.type || selected.station.component || '', defs) : null;
  const highlightedStation = externalSelectedStation
    || (selected ? { lineId: selected.line.pipeline_id, stationId: selected.station.id } : null);

  return (
    <div style={{ height, width: '100%', position: 'relative', background: compact ? '#f5f8fc' : '#eaf1f8', borderRadius: compact ? 8 : 0, overflow: 'hidden' }}>
      <Canvas
        shadows
        dpr={compact ? [1, 1.5] : [1, 2]}
        camera={{ position: [16, 14, 18], fov: 32, near: 0.1, far: 300 }}
        gl={{ antialias: true, alpha: false }}
      >
        <FactoryScene
          pipelines={validPipelines}
          playing={playing}
          speed={speed}
          view={view}
          library={defs}
          selectedStation={highlightedStation}
          onSelect={handleSelect}
          compact={compact}
        />
      </Canvas>

      {validPipelines.length === 0 && (
        <div style={{ position: 'absolute', inset: 0, display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#8a97a8', fontSize: 13 }}>
          暂无工位数据，请先在可视化编排中添加工位
        </div>
      )}

      {showControls && (
        <div style={{
          position: 'absolute', left: 8, right: 8, bottom: 8,
          display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap',
          background: 'rgba(255,255,255,.92)', borderRadius: 8, padding: '6px 10px',
          boxShadow: '0 2px 12px rgba(0,0,0,.12)', zIndex: 5
        }}>
          <Button size="small" type={playing ? 'primary' : 'default'} onClick={() => setPlaying((p) => !p)}>
            {playing ? '暂停' : '播放'}
          </Button>
          <Space size={4}>
            <Text style={{ fontSize: 11, color: '#68758a' }}>速度</Text>
            <Slider
              min={0.3} max={2.5} step={0.1} value={speed} onChange={setSpeed}
              style={{ width: compact ? 80 : 120, margin: 0 }}
            />
            <Text style={{ fontSize: 11, minWidth: 30 }}>{speed.toFixed(1)}x</Text>
          </Space>
          <Segmented
            size="small"
            value={view}
            onChange={(v) => setView(v as ViewMode)}
            options={[
              { label: '等轴测', value: 'iso' },
              { label: '俯视', value: 'top' },
              { label: '正视', value: 'front' }
            ]}
          />
          <Button size="small" onClick={() => {
            setPlaying(true); setSpeed(1); setView('iso'); setSelected(null); onClearSelection?.();
          }}>重置</Button>
          <Text type="secondary" style={{ fontSize: 11, marginLeft: 'auto' }}>
            拖拽旋转 · 滚轮缩放 · 点击工位查看详情
          </Text>
        </div>
      )}

      {showSelectionCard && selected && (
        <div style={{
          position: 'absolute', right: 8, top: 8, width: compact ? 190 : 230,
          background: 'rgba(255,255,255,.96)', borderRadius: 8, padding: 10,
          boxShadow: '0 2px 14px rgba(0,0,0,.16)', zIndex: 5, fontSize: 12,
          border: '1px solid #d6e4ff'
        }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 6 }}>
            <Text strong>{selected.station.id} {selected.station.name}</Text>
            <Button type="text" size="small" onClick={() => { setSelected(null); onClearSelection?.(); }}>×</Button>
          </div>
          <div style={{ color: '#68758a', lineHeight: 1.8 }}>
            <div>产线：<Text code style={{ fontSize: 11 }}>{selected.line.name || selected.line.pipeline_id}</Text></div>
            <div>设备：<Tag color="blue" style={{ margin: 0 }}>{stationDef?.name || selected.station.type}</Tag></div>
            {(() => {
              const st = (selected.station.device_status || 'none') as DeviceStatus;
              return st !== 'none' ? (
                <div>实时状态：<span style={{ color: STATUS_COLOR[st], fontWeight: 700 }}>
                  ● {STATUS_LABEL[st]}
                </span>{selected.station.device_id ? ` · ${selected.station.device_id}` : ''}</div>
              ) : null;
            })()}
            {selected.station.metric && selected.station.metric.value !== undefined && (
              <div>实时读数：{selected.station.metric.metric || '数值'} <Text strong>{selected.station.metric.value}{selected.station.metric.unit || ''}</Text>
                {selected.station.metric.threshold !== undefined && `（阈值 ${selected.station.metric.threshold}）`}</div>
            )}
            {selected.station.alerts && selected.station.alerts.length > 0 && (
              <div style={{ color: STATUS_COLOR.alert }}>⚠ {selected.station.alerts[0].message || '数据超限'}</div>
            )}
            <div>节拍：{selected.station.duration_sec} 秒/件</div>
            <div>小时产能：{selected.station.duration_sec > 0 ? Math.floor(3600 / selected.station.duration_sec) : 0} 件</div>
            {selected.line.current_tasks?.[0] && (
              <div>当前任务：{selected.line.current_tasks[0].product_name} · {selected.line.current_tasks[0].qty}件</div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}

export default SimulationCanvas;
