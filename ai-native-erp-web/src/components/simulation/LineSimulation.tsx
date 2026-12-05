import { useMemo, useRef } from 'react';
import { useFrame } from '@react-three/fiber';
import { Html } from '@react-three/drei';
import type { Group } from 'three';
import { StationModel, MaterialPiece } from './StationModels';
import { resolveComponent, STATION_GAP, STATUS_COLOR, STATUS_LABEL, type ComponentDef, type SimPipeline, type SimStation } from './types';

/** 单条产线 3D 仿真：工位排布 + 传送带 + 物料流动。 */
export function LineSimulation(props: {
  pipeline: SimPipeline;
  index: number;
  playing: boolean;
  speed: number;
  library?: ComponentDef[];
  selectedStation?: { lineId: string; stationId: string } | null;
  onSelect?: (line: SimPipeline, station: SimStation) => void;
}) {
  const { pipeline, index, playing, speed, library, selectedStation, onSelect } = props;
  const stations = pipeline.stations || [];
  const z = index * 9;
  const width = Math.max(stations.length * STATION_GAP + 2, 10);
  const half = (stations.length - 1) * STATION_GAP / 2;

  const defs = useMemo(
    () => stations.map((s) => resolveComponent(s.type || s.component || '', library)),
    [stations, library]
  );

  return (
    <group position={[0, 0, z]}>
      {/* 产线地台 */}
      <mesh position={[0, -0.12, 0]} receiveShadow>
        <boxGeometry args={[width, 0.22, 5.4]} />
        <meshStandardMaterial color={index % 2 ? '#e8eef6' : '#eef3fa'} roughness={0.9} />
      </mesh>
      <mesh position={[0, 0.01, 2.75]}>
        <boxGeometry args={[width, 0.03, 0.08]} />
        <meshStandardMaterial color={index % 2 ? '#5b8def' : '#50e3c2'} emissive={index % 2 ? '#5b8def' : '#50e3c2'} emissiveIntensity={0.25} />
      </mesh>

      {/* 工位之间传送带 */}
      {stations.slice(0, -1).map((_, i) => (
        <mesh key={`belt-${i}`} position={[-half + i * STATION_GAP + STATION_GAP / 2, 0.28, 0]} receiveShadow>
          <boxGeometry args={[STATION_GAP - 1.2, 0.14, 0.9]} />
          <meshStandardMaterial color="#9fb0c6" metalness={0.5} roughness={0.4} />
        </mesh>
      ))}

      {/* 工位模型 */}
      {stations.map((s, i) => {
        const st = s.device_status || 'none';
        const metric = s.metric;
        const metricText = metric && metric.value !== undefined
          ? `${metric.value}${metric.unit || ''}` : '';
        return (
          <group key={`${s.id}-${i}`} position={[-half + i * STATION_GAP, 0, 0]}>
            <StationModel
              station={s}
              def={defs[i]}
              playing={playing}
              speed={speed}
              deviceStatus={st}
              selected={selectedStation?.lineId === pipeline.pipeline_id && selectedStation?.stationId === s.id}
              onSelect={(station) => onSelect?.(pipeline, station)}
            />
            <Html position={[0, 2.6, 0]} center distanceFactor={14} style={{ pointerEvents: 'none' }}>
              <div style={{
                background: 'rgba(24,32,48,.86)', color: '#fff', borderRadius: 6,
                padding: '3px 8px', fontSize: 11, whiteSpace: 'nowrap',
                border: '1px solid rgba(255,255,255,.18)', textAlign: 'center'
              }}>
                <div>
                  {st !== 'none' && (
                    <span style={{
                      display: 'inline-block', width: 7, height: 7, borderRadius: '50%',
                      background: STATUS_COLOR[st], marginRight: 5,
                      boxShadow: st === 'alert' ? `0 0 6px ${STATUS_COLOR.alert}` : 'none'
                    }} />
                  )}
                  {s.id} {s.name} · {s.duration_sec}s
                </div>
                {metricText && (
                  <div style={{ fontSize: 10, color: '#9fd8ff', marginTop: 2 }}>
                    {metric?.metric || '读数'} {metricText}
                  </div>
                )}
                {st !== 'none' && !metricText && (
                  <div style={{ fontSize: 10, color: STATUS_COLOR[st], marginTop: 2 }}>{STATUS_LABEL[st]}</div>
                )}
              </div>
            </Html>
          </group>
        );
      })}

      {/* 物料流动动画：有采集设备时按当前工单状态驱动，无采集设备时保持原有仿真动画 */}
      <MaterialFlow
        count={Math.max(3, Math.min(stations.length + 1, 8))}
        span={Math.max(stations.length * STATION_GAP, 8)}
        playing={playing}
        speed={speed}
        active={pipeline.has_collector ? (pipeline.current_tasks || []).length > 0 : true}
      />

      {/* 产线名称标牌 */}
      <Html position={[-half - 1.4, 0.5, 0]} center distanceFactor={18} style={{ pointerEvents: 'none' }}>
        <div style={{
          background: '#fff', color: '#1f2d3d', borderRadius: 6, padding: '4px 10px',
          fontSize: 12, fontWeight: 700, boxShadow: '0 2px 10px #0002', border: '1px solid #d6e4ff'
        }}>
          {pipeline.name || pipeline.pipeline_id}
        </div>
      </Html>
    </group>
  );
}

/** 物料沿产线从左向右循环流动，呈现在制品（WIP）流转。 */
function MaterialFlow(props: { count: number; span: number; playing: boolean; speed: number; active?: boolean }) {
  const { count, span, playing, speed, active = true } = props;
  const group = useRef<Group>(null);
  const items = useMemo(() => Array.from({ length: count }, (_, i) => i), [count]);

  useFrame(({ clock }) => {
    if (!group.current || !playing || !active) return;
    const t = clock.getElapsedTime() * speed * 0.9;
    group.current.children.forEach((child, i) => {
      // 各物料错峰，沿 X 轴循环；Y 轴轻微浮动呈现传送带震动
      const progress = ((t + i * (span / count)) % span) / span;
      child.position.x = -span / 2 + progress * span;
      child.position.y = 0.92 + Math.abs(Math.sin(t * 3 + i)) * 0.02;
      child.rotation.y = t * 0.6 + i;
    });
  });

  return (
    <group ref={group}>
      {items.map((i) => (
        <group key={i} position={[-span / 2 + i * (span / count), 0.92, 0]}>
          <MaterialPiece color={i % 3 === 0 ? '#4fc3f7' : i % 3 === 1 ? '#ffb020' : '#7ed321'} scale={0.85} />
        </group>
      ))}
    </group>
  );
}
