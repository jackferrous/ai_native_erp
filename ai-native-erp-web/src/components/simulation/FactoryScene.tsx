import { useEffect, useMemo, useRef } from 'react';
import { Grid, OrbitControls, RoundedBox } from '@react-three/drei';
import { useThree } from '@react-three/fiber';
import type { OrbitControls as OrbitControlsImpl } from 'three-stdlib';
import { LineSimulation } from './LineSimulation';
import { LINE_GAP_Z, type ComponentDef, type SimPipeline, type ViewMode } from './types';

/** 数字孪生工厂底座：浅色托盘 + 边框 + 厂区地面。 */
function FactoryBase({ width, depth, centerZ, compact }: {
  width: number; depth: number; centerZ: number; compact?: boolean;
}) {
  const rail = compact ? '#a9c0d8' : '#a8bdd4';
  return (
    <group position={[0, -0.62, centerZ]}>
      <RoundedBox args={[width, 0.72, depth]} radius={0.28} smoothness={4} receiveShadow castShadow>
        <meshStandardMaterial color={compact ? '#dce8f5' : '#d7e3f1'} roughness={0.95} />
      </RoundedBox>
      <mesh position={[0, 0.38, 0]} rotation={[-Math.PI / 2, 0, 0]} receiveShadow>
        <planeGeometry args={[width - 0.5, depth - 0.5]} />
        <meshStandardMaterial color={compact ? '#f8fbff' : '#f3f7fc'} roughness={1} />
      </mesh>
      {[-1, 1].map((side) => (
        <mesh key={`x-${side}`} position={[side * (width / 2 - 0.18), 0.42, 0]} castShadow>
          <boxGeometry args={[0.28, 0.12, depth - 0.7]} />
          <meshStandardMaterial color={rail} roughness={0.6} />
        </mesh>
      ))}
      {[-1, 1].map((side) => (
        <mesh key={`z-${side}`} position={[0, 0.42, side * (depth / 2 - 0.18)]} castShadow>
          <boxGeometry args={[width - 0.7, 0.12, 0.28]} />
          <meshStandardMaterial color={rail} roughness={0.6} />
        </mesh>
      ))}
    </group>
  );
}

/** 厂区装饰：小办公楼、立罐、绿化，强化数字孪生场景观感。 */
function FactoryProps({ span, depth, centerZ }: { span: number; depth: number; centerZ: number }) {
  const backZ = centerZ - depth / 2 + 2.3;
  const tree = (x: number, z: number, key: string) => (
    <group key={key} position={[x, 0, z]}>
      <mesh position={[0, 0.35, 0]} castShadow>
        <cylinderGeometry args={[0.1, 0.12, 0.7, 10]} />
        <meshStandardMaterial color="#9a7048" />
      </mesh>
      <mesh position={[0, 1.0, 0]} castShadow>
        <coneGeometry args={[0.55, 1.2, 10]} />
        <meshStandardMaterial color="#6fbf8a" roughness={0.9} />
      </mesh>
    </group>
  );
  return (
    <group>
      <group position={[-span / 2 + 2.2, 0, backZ]}>
        <mesh position={[0, 0.85, 0]} castShadow receiveShadow>
          <boxGeometry args={[3.2, 1.7, 2.2]} />
          <meshStandardMaterial color="#dbe6f2" roughness={0.85} />
        </mesh>
        <mesh position={[0, 1.83, 0]} castShadow>
          <boxGeometry args={[3.5, 0.18, 2.5]} />
          <meshStandardMaterial color="#7f9ab6" />
        </mesh>
        {[-0.9, 0, 0.9].map((x) => (
          <mesh key={x} position={[x, 0.95, 1.12]}>
            <boxGeometry args={[0.5, 0.6, 0.06]} />
            <meshStandardMaterial color="#8ec5ff" emissive="#8ec5ff" emissiveIntensity={0.25} />
          </mesh>
        ))}
      </group>
      {[0, 1].map((i) => (
        <group key={`silo-${i}`} position={[span / 2 - 2.4 - i * 1.6, 0, backZ]}>
          <mesh position={[0, 1.0, 0]} castShadow>
            <cylinderGeometry args={[0.7, 0.7, 2.0, 20]} />
            <meshStandardMaterial color="#e7edf5" metalness={0.2} roughness={0.6} />
          </mesh>
          <mesh position={[0, 2.05, 0]} castShadow>
            <coneGeometry args={[0.72, 0.4, 20]} />
            <meshStandardMaterial color="#9fb3c8" />
          </mesh>
        </group>
      ))}
      {tree(-span / 2 + 0.9, backZ + 2.6, 'tree-1')}
      {tree(span / 2 - 0.8, backZ + 2.6, 'tree-2')}
    </group>
  );
}

/** 工厂数字孪生主场景：厂区底座 + 灯光 + 多产线 + 视角控制。 */
export function FactoryScene(props: {
  pipelines: SimPipeline[];
  playing: boolean;
  speed: number;
  view: ViewMode;
  library?: ComponentDef[];
  selectedStation?: { lineId: string; stationId: string } | null;
  onSelect?: (line: SimPipeline, station: SimStationRef) => void;
  compact?: boolean;
}) {
  const { pipelines, playing, speed, view, library, selectedStation, onSelect, compact } = props;
  const lines = pipelines.filter((p) => p && Array.isArray(p.stations) && p.stations.length > 0);

  const span = useMemo(
    () => lines.reduce((m, p) => Math.max(m, p.stations.length * 4.2 + 6), 14),
    [lines]
  );
  const depth = useMemo(() => Math.max(lines.length * LINE_GAP_Z + 8, 14), [lines]);
  const centerZ = ((lines.length - 1) * LINE_GAP_Z) / 2;
  const cameraPos = useMemo((): [number, number, number] => {
    const extent = Math.max(span, depth);
    if (view === 'top') return [0, extent * 1.02, centerZ + 0.01];
    if (view === 'front') return [0, extent * 0.16, centerZ + extent * 1.08];
    // 等轴测视角：固定 45° 俯视，距离略远，完整呈现厂区布局
    return [extent * 0.68, extent * 0.56, centerZ + extent * 0.82];
  }, [view, span, depth, centerZ]);

  return (
    <>
      <color attach="background" args={[compact ? '#f5f8fc' : '#eaf1f8']} />
      <fog attach="fog" args={[compact ? '#f5f8fc' : '#eaf1f8', 42, 120]} />
      <ambientLight intensity={1.15} />
      <hemisphereLight args={['#ffffff', '#c6d2e0', 0.9]} />
      <directionalLight
        position={[14, 24, 12]}
        intensity={1.15}
        castShadow
        shadow-mapSize-width={2048}
        shadow-mapSize-height={2048}
        shadow-camera-left={-40}
        shadow-camera-right={40}
        shadow-camera-top={40}
        shadow-camera-bottom={-40}
      />
      <pointLight position={[-12, 10, -8]} intensity={0.35} color="#dbeafe" />

      <Grid
        position={[0, -0.23, centerZ]}
        args={[80, 80]}
        cellSize={1}
        cellThickness={0.45}
        cellColor="#c9d8e8"
        sectionSize={5}
        sectionThickness={0.9}
        sectionColor="#a8bdd4"
        fadeDistance={70}
        fadeStrength={1.4}
        infiniteGrid
      />
      <FactoryBase width={span + 8} depth={depth + 8} centerZ={centerZ} compact={compact} />
      <FactoryProps span={span} depth={depth} centerZ={centerZ} />

      {lines.map((p, i) => (
        <LineSimulation
          key={p.pipeline_id || i}
          pipeline={p}
          index={i}
          playing={playing}
          speed={speed}
          library={library}
          selectedStation={selectedStation}
          onSelect={onSelect}
        />
      ))}

      <CameraController position={cameraPos} target={[0, 0.6, centerZ]} enablePan={!compact} />
    </>
  );
}

/** 视角切换时把相机移动到预设位置，并同步 OrbitControls 焦点。 */
function CameraController(props: {
  position: [number, number, number];
  target: [number, number, number];
  enablePan: boolean;
}) {
  const controls = useRef<OrbitControlsImpl>(null);
  const { camera } = useThree();
  const signature = `${props.position.join(',')}|${props.target.join(',')}`;
  useEffect(() => {
    camera.position.set(...props.position);
    camera.lookAt(...props.target);
    if (controls.current) {
      controls.current.target.set(...props.target);
      controls.current.update();
    }
  }, [signature, camera]);
  return (
    <OrbitControls
      ref={controls}
      makeDefault
      enablePan={props.enablePan}
      minDistance={6}
      maxDistance={140}
      maxPolarAngle={Math.PI / 2.05}
    />
  );
}

type SimStationRef = { id: string; name: string; type: string; duration_sec: number };
