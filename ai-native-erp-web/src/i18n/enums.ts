/** 全局枚举值中文映射：状态 / 质量状态 / 结果 / 分类 / 来源 / 单据编码前缀。 */

const DICT: Record<string, string> = {
  // 通用状态
  active: '启用', inactive: '停用', enabled: '启用', disabled: '停用',
  pending: '待处理', processing: '处理中', done: '已完成', completed: '已完成',
  cancelled: '已取消', canceled: '已取消', cancel: '取消', closed: '已关闭', failed: '失败',
  success: '成功', ok: '正常', error: '异常', wait: '等待中', draft: '草稿', stopped: '停用',
  // 质量状态 / 结果
  pass: '合格', passed: '合格', fail: '不合格', failed_qc: '不合格',
  qualified: '合格', unqualified: '不合格', inspected: '已检验',
  accepted: '已接收', rejected: '已拒收', scrap: '报废', rework: '返工',
  // 采购 / 销售 / 库存 / 单据状态
  ordered: '已下单', received: '已收货', shipped: '已出库', delivered: '已交割', paid: '已收款',
  returned: '已退货', reserved: '已预留', released: '已释放',
  shortage: '缺料', issued: '已领用', inbound: '入库', outbound: '出库',
  transfer: '调拨', adjust: '调整', freeze: '冻结', unfreeze: '解冻',
  scheduled: '已排产', producing: '生产中', running: '运行中', idle: '空闲', none: '无设备',
  confirmed: '已确认', partial: '部分完成', hold: '暂停', unissued: '未领用',
  unhandled: '未处理', processed: '已处理',
  expired: '已过期', adjusted: '已调整', pending_inbound: '待入库',
  // 设备 / 硬件
  online: '在线', offline: '离线',
  scanner: '扫码设备', sensor: '传感器', agv: 'AGV运输车', plc: 'PLC控制器', rfid: 'RFID读写器',
  tcp: 'TCP协议', serial: '串口协议', mqtt: 'MQTT协议', 'modbus-tcp': 'Modbus TCP协议',
  'opc-ua': 'OPC UA协议', mock: '内置协议', read: '读取', heartbeat: '心跳', command: '命令下发',
  moveTo: '移动到', pickUp: '取货', dropOff: '放货', charge: '充电', stop: '停止',
  readRegister: '读寄存器', writeRegister: '写寄存器', startLine: '启动产线', stopLine: '停止产线',
  setSpeed: '设置速度', readTag: '读取标签', writeTag: '写入标签',
  increase: '增加', decrease: '减少', sales_out: '销售出库', purchase_in: '采购入库',
  // 分类（英文 → 中文）
  finished: '销售成品', semi: '半成品', semi_finished: '半成品',
  material: '生产资料', raw: '原料', auxiliary: '辅料', packaging: '包材',
  purchased: '外购件',
  // 来源类型
  sales: '销售', purchase: '采购', production: '生产', inventory: '库存',
  logistics: '物流', manual: '手工', system: '系统', return: '退货',
  inspection: '质检', finance: '财务', hardware: '硬件',
  // 动作
  deduct: '扣减', deduct_force: '领料扣减', reserve: '预留', alert: '预警',
  // 优先级 / 等级
  high: '高', medium: '中', low: '低', urgent: '紧急',
  A: 'A级', B: 'B级', C: 'C级',
  // 财务
  debit: '借方', credit: '贷方', ar: '应收', ap: '应付',
  // 角色 / 数据范围（sales/production 已在"来源"定义，此处不重复）
  admin: '系统管理员', sales_manager: '销售经理',
  self: '仅本人', dept: '本部门', all: '全部',
};

/** 把单个枚举值翻译成中文；未命中或已是中文则原样返回。 */
export function translateEnum(value: any): string {
  if (value === null || value === undefined) return '';
  const s = String(value);
  if (s === '' || /[\u4e00-\u9fa5]/.test(s)) return s;
  return DICT[s] || s;
}

// 金额字段：后端以"分"存储，列表统一换算为"元"展示（两位小数）
export const MONEY_FIELDS = new Set(['amount', 'total_amount', 'price', 'unit_price', 'list_price',
  'debit', 'credit', 'total', 'subtotal', 'tax_amount']);
// 数量字段：按行数据的 unit 显示计量单位（销售/库存/采购类物品与单据）
export const QTY_FIELDS = new Set(['qty', 'on_hand', 'reserved', 'safety', 'before', 'after',
  'passed_qty', 'need_qty', 'available', 'shortage', 'daily_capacity', 'in_qty', 'out_qty',
  'plan_qty', 'actual_qty', 'qualified_qty', 'defect_qty', 'hours']);
// 枚举字段：状态/质量状态/结果/分类/来源等
export const ENUM_FIELDS = new Set(['status', 'quality_status', 'qc_status', 'result', 'qc_result',
  'category', 'category_name', 'source', 'source_type', 'ref_type', 'action', 'type', 'device_type',
  'level', 'priority', 'data_scope', 'role_code', 'role', 'severity', 'risk', 'cost_type',
  'defect_type', 'shift', 'biz_type', 'direction', 'protocol', 'module']);
// 单据编码字段：值前加中文单据类型
export const DOC_CODE_FIELDS = new Set(['purchase_id', 'sales_order_id', 'order_id', 'workorder_id',
  'inbound_id', 'inspection_id', 'ar_id', 'ap_id', 'invoice_id', 'voucher_no',
  'project_id', 'task_id', 'alert_id', 'defect_id', 'outsourcing_id', 'machine_id']);

/** 统一单元格格式化：金额换算元、数量带单位、枚举中文化、单据编码中文化。 */
export function formatCellValue(field: string, value: any, row?: any): string {
  if (value === null || value === undefined || value === '') return '';
  if (DOC_CODE_FIELDS.has(field)) return translateDocCode(field, value);
  if (MONEY_FIELDS.has(field)) {
    const n = Number(value);
    if (!Number.isFinite(n)) return String(value);
    // 后端绝大多数金额以「分」存储；销售订单明细的 unit_price 例外，直接保存元值(3位小数)，
    // 该行同时带有分制 price 字段。其余金额统一 /100 后按元展示。
    const yuanValue = field === 'unit_price' && row && row.price !== undefined ? n : n / 100;
    return yuanValue.toFixed(2) + '元';
  }
  if (QTY_FIELDS.has(field)) {
    const unit = row && row.unit ? String(row.unit) : '';
    return String(value) + (unit ? ' ' + unit : '');
  }
  if (ENUM_FIELDS.has(field)) {
    const s = String(value);
    if ((field === 'result' || field === 'qc_result' || field === 'quality_status') && s === 'pending') return '待检验';
    return translateEnum(value);
  }
  if (typeof value === 'object') {
    try { return JSON.stringify(value); } catch { return String(value); }
  }
  return String(value);
}

/** 单据编码字段：把前缀替换成中文标签，如 PO2026... → 采购单 PO2026... */
export function translateDocCode(field: string, value: any): string {
  if (value === null || value === undefined) return '';
  const s = String(value);
  const prefixMap: Record<string, string> = {
    purchase_id: '采购单', sales_order_id: '销售单', order_id: '销售单',
    workorder_id: '工单', inbound_id: '入库单', inspection_id: '质检单',
    ar_id: '应收单', ap_id: '应付单', invoice_id: '发票', voucher_no: '凭证',
    project_id: '项目', task_id: '任务', alert_id: '预警单', defect_id: '不良品单',
    outsourcing_id: '外协单', machine_id: '机台',
  };
  const label = prefixMap[field];
  if (label && s && !/[\u4e00-\u9fa5]/.test(s)) return label + ' ' + s;
  return translateEnum(s);
}
