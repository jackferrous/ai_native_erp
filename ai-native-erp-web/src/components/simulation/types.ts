/** 流水线 3D 仿真组件库 · 数据契约 */

/** 设备实时状态：none 无设备 / offline 离线 / online 在线 / running 运行中 / alert 告警 */
export type DeviceStatus = 'none' | 'offline' | 'online' | 'running' | 'alert';

/** 传感器实时读数 */
export interface SimMetric {
  metric?: string;
  value?: number;
  unit?: string;
  threshold?: number;
  at?: string;
}

/** 工位下钻用的设备视图 */
export interface SimDeviceView {
  device_id?: string;
  name?: string;
  type?: string;
  status?: string;
  alert?: boolean;
  metric?: SimMetric;
  latest_event?: { action?: string; at?: string; reading?: { value?: number; unit?: string; alert?: boolean } };
}

export interface SimStation {
  id: string;
  name: string;
  /** 工位设备类型（对应后端 /pipelines/components 的 key） */
  type: string;
  /** 兼容旧数据：component 字段有时存设备类型 */
  component?: string;
  duration_sec: number;
  /** ---- 数字孪生实时字段 ---- */
  device_id?: string | null;
  /** 由关联设备/告警聚合成的工位状态 */
  device_status?: DeviceStatus;
  has_collector?: boolean;
  metric?: SimMetric | null;
  devices?: SimDeviceView[];
  alerts?: Array<{ device_id?: string; metric?: string; value?: number; unit?: string; at?: string; message?: string }>;
}

export interface SimTask {
  workorder_id?: string;
  product_id?: string;
  product_name?: string;
  qty?: number;
  actual_qty?: number;
  status?: string;
  planned_start?: string;
  planned_end?: string;
}

export interface SimPipeline {
  pipeline_id: string;
  name: string;
  stations: SimStation[];
  status?: string;
  work_hours?: number;
  /** 当前工单（可选，用于仿真展示任务信息） */
  current_tasks?: SimTask[];
  /** ---- 数字孪生实时字段 ---- */
  output_today?: number;
  plan_today?: number;
  has_collector?: boolean;
  device_total?: number;
  device_online?: number;
  device_alert?: number;
  oee?: number;
  oee_detail?: { availability?: number; performance?: number; quality?: number };
}

/** /factory/twin 全厂快照 */
export interface TwinSnapshot {
  generated_at: string;
  summary: {
    lines: number; stations: number; devices: number; online_devices: number;
    alert_devices: number; output_today: number; active_tasks: number; open_alerts: number; oee: number;
  };
  lines: SimPipeline[];
  alerts: Array<{
    alert_id?: string; type?: string; level?: string; title?: string; content?: string;
    ref_type?: string; ref_id?: string; status?: string; created_at?: string; source?: string;
  }>;
}

/** 设备状态 → 主题色（数字孪生着色统一入口） */
export const STATUS_COLOR: Record<DeviceStatus, string> = {
  none: '#9fb0c6',
  offline: '#6b7685',
  online: '#37d67a',
  running: '#4aa8ff',
  alert: '#ff4d4f'
};

/** 设备状态 → 中文名 */
export const STATUS_LABEL: Record<DeviceStatus, string> = {
  none: '无采集设备',
  offline: '离线',
  online: '在线',
  running: '运行中',
  alert: '告警'
};

export type ViewMode = 'iso' | 'top' | 'front';

/** 组件库条目（与后端 /pipelines/components 对齐） */
export interface ComponentDef {
  key: string;
  name: string;
  type: string;
  color: string;
  size: { w: number; h: number; d: number };
}

/** 内置组件定义，后端不可用时作为兜底 */
export const COMPONENT_LIBRARY: ComponentDef[] = [
  { key: 'conveyor', name: '传送带', type: 'conveyor', color: '#5b8def', size: { w: 3.0, h: 1.0, d: 1.0 } },
  { key: 'robot_arm', name: '机械臂', type: 'robot_arm', color: '#f5a623', size: { w: 1.0, h: 2.0, d: 1.0 } },
  { key: 'feeder', name: '上料机', type: 'feeder', color: '#7ed321', size: { w: 2.0, h: 1.5, d: 2.0 } },
  { key: 'injection', name: '注塑机', type: 'injection', color: '#bd10e0', size: { w: 2.0, h: 2.0, d: 2.0 } },
  { key: 'vision', name: '视觉质检', type: 'vision', color: '#50e3c2', size: { w: 1.0, h: 1.5, d: 1.0 } },
  { key: 'packer', name: '包装机', type: 'packer', color: '#f8e71c', size: { w: 2.0, h: 1.5, d: 1.5 } },
  { key: 'warehouse', name: '仓储货架', type: 'warehouse', color: '#4a90d9', size: { w: 2.0, h: 3.0, d: 1.0 } },
  { key: 'sensor', name: '传感器', type: 'sensor', color: '#ff5a5f', size: { w: 0.5, h: 1.0, d: 0.5 } },
  { key: 'worker', name: '工人', type: 'worker', color: '#9b9b9b', size: { w: 0.6, h: 1.7, d: 0.6 } },
  { key: 'agv', name: 'AGV小车', type: 'agv', color: '#00b8d9', size: { w: 1.0, h: 0.5, d: 1.0 } }
];

export function resolveComponent(type: string, library?: ComponentDef[]): ComponentDef {
  const list = library && library.length ? library : COMPONENT_LIBRARY;
  const key = (type || '').trim();
  return list.find((c) => c.key === key || c.type === key)
    || list.find((c) => c.key === 'conveyor')
    || COMPONENT_LIBRARY[0];
}

/** 工位排布常量：每个工位占据的 X 间距、传送带长度 */
export const STATION_GAP = 4.2;
export const LINE_GAP_Z = 9;
