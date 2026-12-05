import { useRef } from 'react';
import { useFrame } from '@react-three/fiber';
import type { ThreeElements } from '@react-three/fiber';
import type { Group, Mesh } from 'three';
import type { ComponentDef, DeviceStatus, SimStation } from './types';
import { STATUS_COLOR } from './types';

type MeshProps = ThreeElements['mesh'];

/** 数字孪生告警脉冲光环：告警设备脚下持续扩散的红色光环。 */
function AlertPulse({ color }: { color: string }) {
  const ring = useRef<Mesh>(null);
  useFrame(({ clock }) => {
    if (!ring.current) return;
    const t = (clock.getElapsedTime() * 0.9) % 1;
    const s = 1 + t * 1.4;
    ring.current.scale.set(s, s, s);
    const mat = ring.current.material as any;
    if (mat) mat.opacity = 0.75 * (1 - t);
  });
  return (
    <mesh ref={ring} position={[0, 0.05, 0]} rotation={[-Math.PI / 2, 0, 0]}>
      <ringGeometry args={[1.0, 1.35, 32]} />
      <meshBasicMaterial color={color} side={2} transparent opacity={0.75} depthWrite={false} />
    </mesh>
  );
}

/** 工位 3D 模型统一入口：按设备类型渲染专业几何体，按实时状态着色，并按播放状态驱动动画。 */
export function StationModel(props: {
  station: SimStation;
  def: ComponentDef;
  playing: boolean;
  speed: number;
  selected?: boolean;
  /** 数字孪生：由关联设备/告警聚合的工位状态 */
  deviceStatus?: DeviceStatus;
  onSelect?: (station: SimStation) => void;
}) {
  const { station, def, playing, speed, selected, deviceStatus = 'none', onSelect } = props;
  const kind = (station.type || station.component || 'conveyor').trim();
  // 数字孪生核心：设备主体色随实时状态变化；无设备时保留组件库原始配色
  const color = deviceStatus === 'none' ? def.color : STATUS_COLOR[deviceStatus];
  // 离线/无设备不做动画；告警仍保留动画以提示异常
  const active = playing && deviceStatus !== 'offline' && deviceStatus !== 'none';
  const shared = { onClick: (e: any) => { e.stopPropagation(); onSelect?.(station); } };

  return (
    <group {...shared}>
      {/* 实时状态基座光环：在线/运行/告警常亮 */}
      {deviceStatus !== 'none' && (
        <mesh position={[0, 0.02, 0]} rotation={[-Math.PI / 2, 0, 0]}>
          <ringGeometry args={[1.42, 1.6, 32]} />
          <meshBasicMaterial color={color} side={2} transparent opacity={0.85} />
        </mesh>
      )}
      {/* 告警脉冲扩散环 */}
      {deviceStatus === 'alert' && <AlertPulse color={STATUS_COLOR.alert} />}
      {/* 选中高亮底座 */}
      {selected && (
        <mesh position={[0, 0.03, 0]} rotation={[-Math.PI / 2, 0, 0]}>
          <ringGeometry args={[1.7, 1.95, 32]} />
          <meshBasicMaterial color="#ff7a45" side={2} transparent opacity={0.9} />
        </mesh>
      )}
      {kind === 'robot_arm' && <RobotArm color={color} playing={active} speed={speed} />}
      {kind === 'conveyor' && <Conveyor color={color} playing={active} speed={speed} />}
      {kind === 'feeder' && <Feeder color={color} playing={active} speed={speed} />}
      {kind === 'injection' && <Injection color={color} playing={active} speed={speed} />}
      {kind === 'vision' && <Vision color={color} playing={active} speed={speed} />}
      {kind === 'packer' && <Packer color={color} playing={active} speed={speed} />}
      {kind === 'warehouse' && <Warehouse color={color} />}
      {kind === 'sensor' && <Sensor color={color} playing={active} speed={speed} />}
      {kind === 'worker' && <Worker color={color} playing={active} speed={speed} />}
      {kind === 'agv' && <Agv color={color} playing={active} speed={speed} />}
      {!['robot_arm', 'conveyor', 'feeder', 'injection', 'vision', 'packer', 'warehouse', 'sensor', 'worker', 'agv'].includes(kind)
        && <GenericMachine color={color} />}
    </group>
  );
}

const metal = { metalness: 0.55, roughness: 0.35 };

function RobotArm({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const arm = useRef<Group>(null);
  const claw = useRef<Group>(null);
  useFrame(({ clock }) => {
    if (!playing) return;
    const t = clock.getElapsedTime() * speed;
    if (arm.current) arm.current.rotation.y = Math.sin(t * 0.9) * 0.9;
    if (claw.current) claw.current.rotation.z = -0.5 + Math.sin(t * 1.8) * 0.35;
  });
  return (
    <group>
      <mesh position={[0, 0.2, 0]} castShadow {...metal}>
        <cylinderGeometry args={[0.75, 0.85, 0.4, 24]} />
        <meshStandardMaterial color="#3c4658" />
      </mesh>
      <group ref={arm} position={[0, 0.45, 0]}>
        <mesh position={[0, 0.35, 0]} castShadow {...metal}>
          <cylinderGeometry args={[0.4, 0.5, 0.7, 20]} />
          <meshStandardMaterial color={color} />
        </mesh>
        <mesh position={[0, 1.05, 0]} rotation={[0, 0, -0.35]} castShadow {...metal}>
          <boxGeometry args={[0.36, 1.4, 0.36]} />
          <meshStandardMaterial color={color} />
        </mesh>
        <group ref={claw} position={[0.45, 1.72, 0]}>
          <mesh castShadow {...metal}>
            <boxGeometry args={[0.5, 0.3, 0.3]} />
            <meshStandardMaterial color="#2f3a4a" />
          </mesh>
          <mesh position={[0.35, -0.2, 0]} castShadow>
            <boxGeometry args={[0.09, 0.35, 0.09]} />
            <meshStandardMaterial color="#cfd6e0" />
          </mesh>
          <mesh position={[0.35, 0.2, 0]} castShadow>
            <boxGeometry args={[0.09, 0.35, 0.09]} />
            <meshStandardMaterial color="#cfd6e0" />
          </mesh>
        </group>
      </group>
    </group>
  );
}

function Conveyor({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const belt = useRef<Mesh>(null);
  useFrame((_, delta) => {
    if (playing && belt.current) {
      const mat = belt.current.material as any;
      if (mat && 'map' in mat && mat.map) mat.map.offset.x -= delta * 0.35 * speed;
    }
  });
  return (
    <group>
      <mesh position={[0, 0.55, 0]} castShadow receiveShadow>
        <boxGeometry args={[2.8, 0.28, 1.1]} />
        <meshStandardMaterial color="#26313f" {...metal} />
      </mesh>
      <mesh ref={belt} position={[0, 0.71, 0]} receiveShadow>
        <boxGeometry args={[2.7, 0.06, 1.0]} />
        <meshStandardMaterial color={color} roughness={0.7} />
      </mesh>
      {[-1.15, -0.4, 0.4, 1.15].map((x) => (
        <mesh key={x} position={[x, 0.32, 0]} rotation={[Math.PI / 2, 0, 0]} castShadow>
          <cylinderGeometry args={[0.18, 0.18, 1.15, 16]} />
          <meshStandardMaterial color="#8d99a8" {...metal} />
        </mesh>
      ))}
      {[-1.3, 1.3].map((x) => (
        <mesh key={x} position={[x, 0.3, 0]} castShadow>
          <boxGeometry args={[0.16, 0.6, 1.1]} />
          <meshStandardMaterial color="#48566a" />
        </mesh>
      ))}
    </group>
  );
}

function Feeder({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const hopper = useRef<Group>(null);
  useFrame(({ clock }) => {
    if (playing && hopper.current) hopper.current.rotation.z = Math.sin(clock.getElapsedTime() * 2.2 * speed) * 0.06;
  });
  return (
    <group>
      <mesh position={[0, 0.45, 0]} castShadow receiveShadow>
        <boxGeometry args={[1.7, 0.9, 1.7]} />
        <meshStandardMaterial color="#374356" {...metal} />
      </mesh>
      <group ref={hopper} position={[0, 1.3, 0]}>
        <mesh castShadow>
          <coneGeometry args={[0.85, 1.0, 4, 1, true]} />
          <meshStandardMaterial color={color} side={2} {...metal} />
        </mesh>
        <mesh position={[0, -0.5, 0]} castShadow>
          <cylinderGeometry args={[0.18, 0.18, 0.35, 16]} />
          <meshStandardMaterial color="#cfd6e0" {...metal} />
        </mesh>
      </group>
      <mesh position={[0, 0.95, 0.9]} castShadow>
        <boxGeometry args={[0.9, 0.25, 0.4]} />
        <meshStandardMaterial color={color} />
      </mesh>
    </group>
  );
}

function Injection({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const platen = useRef<Mesh>(null);
  useFrame(({ clock }) => {
    if (!playing || !platen.current) return;
    platen.current.position.x = 0.45 + Math.sin(clock.getElapsedTime() * 1.1 * speed) * 0.28;
  });
  return (
    <group>
      <mesh position={[0, 0.75, 0]} castShadow receiveShadow>
        <boxGeometry args={[2.4, 1.5, 1.8]} />
        <meshStandardMaterial color="#435066" {...metal} />
      </mesh>
      <mesh position={[-0.75, 1.7, 0]} castShadow>
        <boxGeometry args={[0.28, 0.9, 1.2]} />
        <meshStandardMaterial color={color} {...metal} />
      </mesh>
      <mesh ref={platen} position={[0.45, 1.7, 0]} castShadow>
        <boxGeometry args={[0.28, 0.9, 1.2]} />
        <meshStandardMaterial color={color} {...metal} />
      </mesh>
      <mesh position={[0, 1.75, 0]} castShadow>
        <cylinderGeometry args={[0.16, 0.16, 1.6, 16]} />
        <meshStandardMaterial color="#d9dee7" {...metal} />
      </mesh>
      <mesh position={[0, 0.25, 0]}>
        <boxGeometry args={[2.5, 0.18, 1.9]} />
        <meshStandardMaterial color="#222c3a" />
      </mesh>
    </group>
  );
}

function Vision({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const scan = useRef<Mesh>(null);
  useFrame(({ clock }) => {
    if (playing && scan.current) {
      scan.current.position.y = 0.95 + Math.sin(clock.getElapsedTime() * 1.6 * speed) * 0.35;
      const m = scan.current.material as any;
      if (m) m.opacity = 0.28 + Math.abs(Math.sin(clock.getElapsedTime() * 3 * speed)) * 0.35;
    }
  });
  return (
    <group>
      {[-0.85, 0.85].map((x) => (
        <mesh key={x} position={[x, 0.85, 0]} castShadow>
          <boxGeometry args={[0.16, 1.7, 0.16]} />
          <meshStandardMaterial color="#4a5768" {...metal} />
        </mesh>
      ))}
      <mesh position={[0, 1.75, 0]} castShadow>
        <boxGeometry args={[1.9, 0.18, 0.3]} />
        <meshStandardMaterial color={color} {...metal} />
      </mesh>
      <mesh position={[0, 1.55, 0]} castShadow>
        <cylinderGeometry args={[0.22, 0.3, 0.36, 20]} />
        <meshStandardMaterial color="#2b3444" {...metal} />
      </mesh>
      <mesh ref={scan} position={[0, 1.0, 0]} rotation={[-Math.PI / 2, 0, 0]}>
        <ringGeometry args={[0.1, 0.75, 32]} />
        <meshBasicMaterial color={color} transparent opacity={0.5} side={2} depthWrite={false} />
      </mesh>
      <mesh position={[0, 0.05, 0]} receiveShadow>
        <boxGeometry args={[2.0, 0.1, 1.3]} />
        <meshStandardMaterial color="#1f2733" />
      </mesh>
    </group>
  );
}

function Packer({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const flap = useRef<Group>(null);
  useFrame(({ clock }) => {
    if (playing && flap.current) flap.current.rotation.x = Math.sin(clock.getElapsedTime() * 1.5 * speed) * 0.35;
  });
  return (
    <group>
      <mesh position={[0, 0.7, 0]} castShadow receiveShadow>
        <boxGeometry args={[2.0, 1.4, 1.6]} />
        <meshStandardMaterial color="#46536a" {...metal} />
      </mesh>
      <mesh position={[0, 1.05, 0.82]} castShadow>
        <boxGeometry args={[1.3, 0.5, 0.12]} />
        <meshStandardMaterial color="#1f2733" />
      </mesh>
      <group ref={flap} position={[0, 1.45, 0.7]}>
        <mesh castShadow>
          <boxGeometry args={[1.3, 0.5, 0.08]} />
          <meshStandardMaterial color={color} {...metal} />
        </mesh>
      </group>
      <mesh position={[0, 0.18, 0.95]} castShadow>
        <boxGeometry args={[1.1, 0.32, 0.7]} />
        <meshStandardMaterial color="#d6b681" />
      </mesh>
    </group>
  );
}

function Warehouse({ color }: { color: string }) {
  const boxes: Array<[number, number, number]> = [
    [-0.55, 0.45, 0], [0.55, 0.45, 0], [0, 1.15, 0],
    [-0.55, 1.85, 0], [0.55, 1.85, 0]
  ];
  return (
    <group>
      {[-1, 1].map((x) => (
        <mesh key={x} position={[x, 1.5, 0]} castShadow>
          <boxGeometry args={[0.12, 3.0, 1.1]} />
          <meshStandardMaterial color={color} {...metal} />
        </mesh>
      ))}
      {[0.1, 1.0, 1.9, 2.8].map((y) => (
        <mesh key={y} position={[0, y, 0]} castShadow>
          <boxGeometry args={[2.1, 0.1, 1.1]} />
          <meshStandardMaterial color={color} {...metal} />
        </mesh>
      ))}
      {boxes.map(([x, y, z], i) => (
        <mesh key={i} position={[x, y, z]} castShadow>
          <boxGeometry args={[0.8, 0.6, 0.9]} />
          <meshStandardMaterial color={i % 2 ? '#c99a5b' : '#b5c3d6'} />
        </mesh>
      ))}
    </group>
  );
}

function Sensor({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const beam = useRef<Mesh>(null);
  useFrame(({ clock }) => {
    if (playing && beam.current) {
      const m = beam.current.material as any;
      if (m) m.opacity = 0.12 + Math.abs(Math.sin(clock.getElapsedTime() * 2.5 * speed)) * 0.4;
    }
  });
  return (
    <group>
      <mesh position={[0, 0.85, 0]} castShadow>
        <cylinderGeometry args={[0.08, 0.1, 1.7, 12]} />
        <meshStandardMaterial color="#5b6778" {...metal} />
      </mesh>
      <mesh position={[0, 1.75, 0]} castShadow>
        <boxGeometry args={[0.42, 0.3, 0.42]} />
        <meshStandardMaterial color={color} {...metal} />
      </mesh>
      <mesh ref={beam} position={[0, 1.75, 0.42]} rotation={[Math.PI / 2, 0, 0]}>
        <coneGeometry args={[0.3, 1.4, 20, 1, true]} />
        <meshBasicMaterial color={color} transparent opacity={0.3} side={2} depthWrite={false} />
      </mesh>
    </group>
  );
}

function Worker({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const body = useRef<Group>(null);
  useFrame(({ clock }) => {
    if (playing && body.current) body.current.rotation.z = Math.sin(clock.getElapsedTime() * 1.8 * speed) * 0.06;
  });
  return (
    <group ref={body}>
      <mesh position={[0, 1.45, 0]} castShadow>
        <sphereGeometry args={[0.26, 20, 16]} />
        <meshStandardMaterial color="#e8c39e" />
      </mesh>
      <mesh position={[0, 0.95, 0]} castShadow>
        <cylinderGeometry args={[0.28, 0.34, 0.8, 16]} />
        <meshStandardMaterial color={color} />
      </mesh>
      {[-0.34, 0.34].map((x) => (
        <mesh key={x} position={[x, 0.95, 0]} rotation={[0, 0, x < 0 ? -0.2 : 0.2]} castShadow>
          <cylinderGeometry args={[0.08, 0.08, 0.7, 12]} />
          <meshStandardMaterial color="#e8c39e" />
        </mesh>
      ))}
      {[-0.15, 0.15].map((x) => (
        <mesh key={x} position={[x, 0.32, 0]} castShadow>
          <cylinderGeometry args={[0.09, 0.09, 0.65, 12]} />
          <meshStandardMaterial color="#374356" />
        </mesh>
      ))}
    </group>
  );
}

function Agv({ color, playing, speed }: { color: string; playing: boolean; speed: number }) {
  const car = useRef<Group>(null);
  useFrame(({ clock }) => {
    if (playing && car.current) car.current.position.x = Math.sin(clock.getElapsedTime() * 0.8 * speed) * 0.8;
  });
  return (
    <group ref={car}>
      <mesh position={[0, 0.32, 0]} castShadow>
        <boxGeometry args={[1.1, 0.35, 0.85]} />
        <meshStandardMaterial color={color} {...metal} />
      </mesh>
      {[-0.4, 0.4].map((x) => ([-0.42, 0.42].map((z) => (
        <mesh key={`${x}-${z}`} position={[x, 0.14, z]} rotation={[Math.PI / 2, 0, 0]} castShadow>
          <cylinderGeometry args={[0.13, 0.13, 0.1, 14]} />
          <meshStandardMaterial color="#20262f" />
        </mesh>
      ))))}
      <mesh position={[0, 0.62, 0]} castShadow>
        <boxGeometry args={[0.7, 0.25, 0.6]} />
        <meshStandardMaterial color="#d6b681" />
      </mesh>
    </group>
  );
}

function GenericMachine({ color }: { color: string }) {
  return (
    <mesh position={[0, 0.7, 0]} castShadow receiveShadow>
      <boxGeometry args={[1.6, 1.4, 1.4]} />
      <meshStandardMaterial color={color} {...metal} />
    </mesh>
  );
}

/** 物料块：沿产线流动，由 LineSimulation 控制位置 */
export function MaterialPiece({ color = '#ffb020', scale = 1 }: { color?: string; scale?: number }) {
  return (
    <group scale={scale}>
      <mesh castShadow>
        <boxGeometry args={[0.42, 0.34, 0.42]} />
        <meshStandardMaterial color={color} {...metal} roughness={0.45} />
      </mesh>
      <mesh position={[0, 0.2, 0]}>
        <boxGeometry args={[0.28, 0.06, 0.28]} />
        <meshStandardMaterial color="#fff1c2" emissive="#ffb020" emissiveIntensity={0.25} />
      </mesh>
    </group>
  );
}

export type { MeshProps };
