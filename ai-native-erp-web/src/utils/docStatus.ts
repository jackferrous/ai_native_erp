/**
 * 单据状态判定：同时支持后端英文状态与中文状态。
 * 终态单据不再显示任何更新类操作入口。
 */

const TERMINAL_STATUSES = new Set([
  'done', 'completed', 'complete', 'finished', 'close', 'closed',
  'cancelled', 'canceled', 'returned', 'refunded', 'paid', 'delivered', 'shipped_done',
  'fail', 'failed', 'failed_qc', 'rejected', 'unqualified', 'pass', 'passed', 'qualified',
  'received', 'inbound_done',
  '已完成', '已完工', '已收货', '已入库', '已交割', '已送达', '已完成入库',
  '已取消', '已退货', '已退款', '已收款', '已关闭', '不合格', '已拒收', '合格', '已发出'
]);

/** 允许继续更新的状态（保守名单）：未列入的视为不可更新。 */
const MUTABLE_STATUSES = new Set([
  'pending', 'preview', 'processing', 'wait', 'draft', 'shortage', 'scheduled', 'producing',
  '待确认', '预览', '待处理', '处理中', '待质检', '待检验', '待入库', '待生产', '未开始',
  '已排产', '生产中', '已确认', '已下单', '已下单(待入库)', '部分收货', '待收货',
  '待收款', '待付款', '缺料', '正常', '启用', 'issued', '已领用'
]);

function normalize(status: any): string {
  if (status === null || status === undefined) return '';
  return String(status).trim();
}

/** 是否单据终态（不可再更新）。 */
export function isTerminalDocStatus(status: any): boolean {
  const s = normalize(status);
  return !!s && TERMINAL_STATUSES.has(s);
}

/**
 * 是否允许显示更新类操作。
 * 终态一律禁止；已出库/已交割等推进态也不允许回退修改（物流单只允许继续前进）。
 */
export function canMutateDocStatus(status: any): boolean {
  const s = normalize(status);
  if (!s) return false;
  if (isTerminalDocStatus(s)) return false;
  if (s === 'shipped' || s === '已出库' || s === 'delivered' || s === '已交割') return false;
  return MUTABLE_STATUSES.has(s);
}
