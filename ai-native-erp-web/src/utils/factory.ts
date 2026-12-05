/**
 * 3D 工厂入口统一工具（v4.6：React Three Fiber 仿真版）。
 * - 工厂页为前端多页面入口 factory.html，与流水线编排弹窗共用 SimulationCanvas 组件
 * - openFactory(lines) 支持指定产线：?lines=ID1,ID2（第一个为主场景）
 * - 全部入口复用同一窗口名，避免重复开窗口
 * - 同源访问：前端 dev server 代理 /api 到后端；局域网机器通过前端地址访问即可
 */
export const FACTORY_URL = `${window.location.origin}/factory.html`;

/** 打开 3D 工厂；传入产线 ID 列表时按参数顺序预选（第一个为主场景）。 */
export function openFactory(lineIds?: string[]): void {
  const ids = (lineIds || []).filter(Boolean);
  const url = ids.length
    ? `${FACTORY_URL}?lines=${encodeURIComponent(ids.join(','))}`
    : FACTORY_URL;
  window.open(url, 'ai-native-factory', 'width=1440,height=900');
}
