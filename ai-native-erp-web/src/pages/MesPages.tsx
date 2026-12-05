import { useCallback, useEffect, useMemo, useState } from 'react';
import type { Key } from 'react';
import dayjs from 'dayjs';
import {
  Avatar, Button, Card, Col, Dropdown, Empty, Form, Input, InputNumber, Modal, Popconfirm,
  Progress, Row, Select, Space, Statistic, Table, Tabs, Tag, Tooltip, Typography, message
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { api, query } from '../api/client';
import { fieldLabel } from '../i18n/fields';
import { formatCellValue, translateEnum } from '../i18n/enums';
import CreateModal from '../components/CreateModal';
import type { FormField } from '../components/CreateModal';
import { DetailView } from '../components/DataTablePage';
import WorkOrderModal from '../components/WorkOrderModal';

const { Text, Paragraph } = Typography;

// ============================================================
// 通用配置与工具
// ============================================================

const STATUS_OPTIONS = [
  { label: '正常', value: '正常' }, { label: '启用', value: '启用' }, { label: '停用', value: '停用' },
  { label: '进行中', value: '进行中' }, { label: '待生产', value: '待生产' }, { label: '生产中', value: '生产中' },
  { label: '已完成', value: '已完成' }, { label: '已完工', value: '已完工' },
  { label: '待处理', value: '待处理' }, { label: '已处理', value: '已处理' },
  { label: '待发出', value: '待发出' }, { label: '已安排', value: '已安排' },
  { label: '故障', value: '故障' }, { label: '停机', value: '停机' }, { label: '未处理', value: '未处理' }
];
const PRIORITY_OPTIONS = [
  { label: '紧急', value: '紧急' }, { label: '高', value: '高' },
  { label: '正常', value: '正常' }, { label: '低', value: '低' }
];
const QUALITY_OPTIONS = [
  { label: '合格', value: '合格' }, { label: '返工', value: '返工' }, { label: '报废', value: '报废' }
];
const LEVEL_OPTIONS = [
  { label: '高', value: '高' }, { label: '中', value: '中' }, { label: '低', value: '低' }
];

const statusField = (): FormField => ({
  name: 'status', label: '状态', type: 'select', options: STATUS_OPTIONS, initialValue: '正常'
});
const priorityField = (): FormField => ({
  name: 'priority', label: '优先级', type: 'select', options: PRIORITY_OPTIONS, initialValue: '正常'
});

/**
 * 由字段名生成中文列；formatCellValue 统一处理枚举、金额（元）、数量单位与单据编码。
 */
const cols = (...fields: string[]): ColumnsType<any> =>
  fields.map((f) => ({
    title: fieldLabel(f), dataIndex: f, key: f, width: f.length > 14 ? 180 : 140,
    render: (v: any, row: any) => formatCellValue(f, v, row)
  }));

interface MesModuleConfig {
  module: string;
  title: string;
  description: string;
  rowKey: string;
  columns: ColumnsType<any>;
  fields: FormField[];
  batchStatuses?: Array<{ label: string; value: string }>;
  /** 表单值（元）→ 后端存储值（分） */
  transform?: (values: Record<string, any>) => Record<string, any>;
  /** 后端存储值（分）→ 表单值（元） */
  toForm?: (row: Record<string, any>) => Record<string, any>;
}

const MES_MODULES: Record<string, MesModuleConfig> = {
  projects: {
    module: 'projects', title: '项目管理', rowKey: 'project_id',
    description: '项目主数据：关联客户、负责人、起止日期与项目状态。加工单可通过项目编号关联项目。',
    columns: cols('project_id', 'project_no', 'name', 'customer_id', 'manager', 'status', 'start_date', 'end_date', 'created_by', 'created_at'),
    fields: [
      { name: 'project_no', label: '项目编号', placeholder: '如 PRJ2026-001' },
      { name: 'name', label: '项目名称', required: true },
      { name: 'customer_id', label: '客户', type: 'select', optionEndpoint: '/customers?page=1&page_size=200', optionLabel: 'company', optionValue: 'customer_id' },
      { name: 'manager', label: '项目负责人', type: 'select', optionEndpoint: '/system/users?page=1&page_size=200', optionLabel: 'real_name', optionValue: 'user_id' },
      { name: 'start_date', label: '开始日期', placeholder: 'YYYY-MM-DD' },
      { name: 'end_date', label: '结束日期', placeholder: 'YYYY-MM-DD' },
      { ...statusField(), initialValue: '进行中' },
      { name: 'description', label: '项目说明', type: 'textarea' }
    ],
    batchStatuses: [{ label: '进行中', value: '进行中' }, { label: '已完成', value: '已完成' }, { label: '已暂停', value: '已暂停' }]
  },
  production_tasks: {
    module: 'production_tasks', title: '生产任务', rowKey: 'task_id',
    description: '加工单拆分的工序级任务：指派负责人、计划数/实际数与交期；报工会自动回写实际完成数。',
    columns: cols('task_id', 'task_no', 'workorder_id', 'project_id', 'product_id', 'operation_id', 'plan_qty', 'actual_qty', 'assignee', 'status', 'priority', 'due_date'),
    fields: [
      { name: 'task_no', label: '任务编号' },
      { name: 'workorder_id', label: '加工单', type: 'select', optionEndpoint: '/production/work-orders?page=1&page_size=200', optionLabel: (r) => `${r.workorder_id} · ${r.product_name || ''}`, optionValue: 'workorder_id' },
      { name: 'project_id', label: '项目', type: 'select', optionEndpoint: '/mes/projects?page=1&page_size=200', optionLabel: (r) => `${r.project_no || ''} ${r.name || ''}`, optionValue: 'project_id' },
      { name: 'product_id', label: '产品', type: 'select', optionEndpoint: '/products?page=1&page_size=200', optionLabel: 'name', optionValue: 'product_id' },
      { name: 'operation_id', label: '工序', type: 'select', optionEndpoint: '/mes/operations?page=1&page_size=200', optionLabel: (r) => `${r.code || ''} ${r.name || ''}`, optionValue: 'operation_id' },
      { name: 'plan_qty', label: '计划数量', type: 'number' },
      { name: 'assignee', label: '负责人', type: 'select', optionEndpoint: '/system/users?page=1&page_size=200', optionLabel: 'real_name', optionValue: 'user_id' },
      { ...statusField(), initialValue: '待生产' },
      priorityField(),
      { name: 'due_date', label: '交期', placeholder: 'YYYY-MM-DD' }
    ],
    batchStatuses: [{ label: '待生产', value: '待生产' }, { label: '生产中', value: '生产中' }, { label: '已完成', value: '已完成' }]
  },
  work_reports: {
    module: 'work_reports', title: '报工记录', rowKey: 'report_id',
    description: '工人/设备上报的工序产出。报工后自动回写生产任务与加工单的实际生产数量。',
    columns: cols('report_id', 'task_id', 'workorder_id', 'operation_id', 'operator', 'qty', 'hours', 'quality_status', 'device_id', 'reported_at'),
    fields: [
      { name: 'task_id', label: '生产任务', type: 'select', optionEndpoint: '/mes/production_tasks?page=1&page_size=200', optionLabel: (r) => `${r.task_no || r.task_id} · ${r.product_id || ''}`, optionValue: 'task_id' },
      { name: 'workorder_id', label: '加工单', type: 'select', optionEndpoint: '/production/work-orders?page=1&page_size=200', optionLabel: 'workorder_id', optionValue: 'workorder_id' },
      { name: 'operation_id', label: '工序', type: 'select', optionEndpoint: '/mes/operations?page=1&page_size=200', optionLabel: (r) => `${r.code || ''} ${r.name || ''}`, optionValue: 'operation_id' },
      { name: 'operator', label: '报工人' },
      { name: 'qty', label: '报工数量', type: 'number', required: true },
      { name: 'hours', label: '工时(分钟)', type: 'number' },
      { name: 'quality_status', label: '质量状态', type: 'select', options: QUALITY_OPTIONS, initialValue: '合格' },
      { name: 'device_id', label: '采集设备', type: 'select', optionEndpoint: '/hardware/devices?page=1&page_size=200', optionLabel: (r) => `${r.name || r.device_id}`, optionValue: 'device_id' },
      { name: 'remark', label: '备注', type: 'textarea' }
    ]
  },
  routings: {
    module: 'routings', title: '工艺路线', rowKey: 'routing_id',
    description: '按产品定义工艺路线，路线下的工序用于看板工序进度汇总与报工归属。',
    columns: cols('routing_id', 'code', 'name', 'product_id', 'status', 'description', 'created_at'),
    fields: [
      { name: 'code', label: '路线编码' },
      { name: 'name', label: '路线名称', required: true },
      { name: 'product_id', label: '适用产品', type: 'select', optionEndpoint: '/products?page=1&page_size=200', optionLabel: 'name', optionValue: 'product_id' },
      { ...statusField(), initialValue: '启用' },
      { name: 'description', label: '路线说明', type: 'textarea' }
    ],
    batchStatuses: [{ label: '启用', value: '启用' }, { label: '停用', value: '停用' }]
  },
  operations: {
    module: 'operations', title: '工序管理', rowKey: 'operation_id',
    description: '工序定义：工序编码、所属工艺路线、工作中心、顺序与标准工时。',
    columns: cols('operation_id', 'code', 'name', 'routing_id', 'work_center', 'seq', 'standard_min', 'status'),
    fields: [
      { name: 'code', label: '工序编码' },
      { name: 'name', label: '工序名称', required: true },
      { name: 'routing_id', label: '工艺路线', type: 'select', optionEndpoint: '/mes/routings?page=1&page_size=200', optionLabel: (r) => `${r.code || ''} ${r.name || ''}`, optionValue: 'routing_id' },
      { name: 'work_center', label: '工作中心' },
      { name: 'seq', label: '顺序', type: 'number' },
      { name: 'standard_min', label: '标准工时(分钟)', type: 'number' },
      { ...statusField(), initialValue: '启用' }
    ],
    batchStatuses: [{ label: '启用', value: '启用' }, { label: '停用', value: '停用' }]
  },
  outsourcing: {
    module: 'outsourcing', title: '外协加工', rowKey: 'outsourcing_id',
    description: '外协工序发出与回收登记，关联加工单、供应商、数量、单价与状态。',
    columns: cols('outsourcing_id', 'code', 'workorder_id', 'supplier', 'process', 'qty', 'price', 'status', 'send_date', 'return_date'),
    fields: [
      { name: 'code', label: '外协单号' },
      { name: 'workorder_id', label: '加工单', type: 'select', optionEndpoint: '/production/work-orders?page=1&page_size=200', optionLabel: 'workorder_id', optionValue: 'workorder_id' },
      { name: 'supplier', label: '供应商' },
      { name: 'process', label: '外协工序' },
      { name: 'qty', label: '外协数量', type: 'number' },
      { name: 'price', label: '单价（元）', type: 'number' },
      { name: 'send_date', label: '发出日期', placeholder: 'YYYY-MM-DD' },
      { name: 'return_date', label: '返回日期', placeholder: 'YYYY-MM-DD' },
      { ...statusField(), initialValue: '待发出' }
    ],
    batchStatuses: [{ label: '待发出', value: '待发出' }, { label: '加工中', value: '加工中' }, { label: '已返回', value: '已返回' }],
    transform: (v) => ({ ...v, price: Math.round((Number(v.price) || 0) * 100) }),
    toForm: (r) => ({ ...r, price: Number(r.price || 0) / 100 })
  },
  cost_allocations: {
    module: 'cost_allocations', title: '成本分摊', rowKey: 'cost_id',
    description: '按加工单/项目归集人工、材料、制造费用，记录分摊规则与金额（展示为元）。',
    columns: cols('cost_id', 'workorder_id', 'project_id', 'cost_type', 'amount', 'allocation_rule', 'remark', 'created_at'),
    fields: [
      { name: 'workorder_id', label: '加工单', type: 'select', optionEndpoint: '/production/work-orders?page=1&page_size=200', optionLabel: 'workorder_id', optionValue: 'workorder_id' },
      { name: 'project_id', label: '项目', type: 'select', optionEndpoint: '/mes/projects?page=1&page_size=200', optionLabel: (r) => `${r.project_no || ''} ${r.name || ''}`, optionValue: 'project_id' },
      { name: 'cost_type', label: '成本类型', type: 'select', options: [
        { label: '材料', value: '材料' }, { label: '人工', value: '人工' },
        { label: '制造费用', value: '制造费用' }, { label: '外协', value: '外协' }
      ] },
      { name: 'amount', label: '金额(元)', type: 'number' },
      { name: 'allocation_rule', label: '分摊规则', placeholder: '如 按工时分摊' },
      { name: 'remark', label: '备注', type: 'textarea' }
    ]
  },
  machines: {
    module: 'machines', title: '机台管理', rowKey: 'machine_id',
    description: '机台台账：关联采集设备、工作中心与小时产能。故障机台会自动进入预警中心。',
    columns: cols('machine_id', 'code', 'name', 'type', 'work_center', 'status', 'device_id', 'capacity', 'location'),
    fields: [
      { name: 'code', label: '机台编码' },
      { name: 'name', label: '机台名称', required: true },
      { name: 'type', label: '机台类型' },
      { name: 'work_center', label: '工作中心' },
      { name: 'device_id', label: '关联设备', type: 'select', optionEndpoint: '/hardware/devices?page=1&page_size=200', optionLabel: (r) => `${r.name || r.device_id}`, optionValue: 'device_id' },
      { name: 'capacity', label: '小时产能', type: 'number' },
      { name: 'location', label: '安装位置' },
      { ...statusField(), initialValue: '正常' }
    ],
    batchStatuses: [{ label: '正常', value: '正常' }, { label: '故障', value: '故障' }, { label: '停机', value: '停机' }]
  },
  shift_assignments: {
    module: 'shift_assignments', title: '岗位安排', rowKey: 'assignment_id',
    description: '按日期安排班次、机台、员工与岗位角色，用于生产任务派工与人力核算。',
    columns: cols('assignment_id', 'shift', 'date', 'machine_id', 'employee_id', 'role', 'status'),
    fields: [
      { name: 'shift', label: '班次', type: 'select', options: [
        { label: '早班', value: '早班' }, { label: '中班', value: '中班' }, { label: '晚班', value: '晚班' }
      ] },
      { name: 'date', label: '日期', placeholder: 'YYYY-MM-DD' },
      { name: 'machine_id', label: '机台', type: 'select', optionEndpoint: '/mes/machines?page=1&page_size=200', optionLabel: (r) => `${r.code || ''} ${r.name || ''}`, optionValue: 'machine_id' },
      { name: 'employee_id', label: '员工', type: 'select', optionEndpoint: '/hr/employees?page=1&page_size=200', optionLabel: 'name', optionValue: 'employee_id' },
      { name: 'role', label: '岗位角色' },
      { ...statusField(), initialValue: '已安排' }
    ],
    batchStatuses: [{ label: '已安排', value: '已安排' }, { label: '已到岗', value: '已到岗' }, { label: '已离岗', value: '已离岗' }]
  },
  defects: {
    module: 'defects', title: '不良品', rowKey: 'defect_id',
    description: '记录不良数量、类型、严重度与处理人，联动质量状态与日报不良数。',
    columns: cols('defect_id', 'code', 'workorder_id', 'operation_id', 'product_id', 'qty', 'defect_type', 'severity', 'handler', 'status'),
    fields: [
      { name: 'code', label: '不良品单号' },
      { name: 'workorder_id', label: '加工单', type: 'select', optionEndpoint: '/production/work-orders?page=1&page_size=200', optionLabel: 'workorder_id', optionValue: 'workorder_id' },
      { name: 'operation_id', label: '工序', type: 'select', optionEndpoint: '/mes/operations?page=1&page_size=200', optionLabel: (r) => `${r.code || ''} ${r.name || ''}`, optionValue: 'operation_id' },
      { name: 'product_id', label: '产品', type: 'select', optionEndpoint: '/products?page=1&page_size=200', optionLabel: 'name', optionValue: 'product_id' },
      { name: 'qty', label: '不良数量', type: 'number', required: true },
      { name: 'defect_type', label: '不良类型' },
      { name: 'severity', label: '严重程度', type: 'select', options: [
        { label: '轻微', value: '轻微' }, { label: '一般', value: '一般' }, { label: '严重', value: '严重' }
      ] },
      { name: 'handler', label: '处理人' },
      { ...statusField(), initialValue: '待处理' },
      { name: 'remark', label: '备注', type: 'textarea' }
    ],
    batchStatuses: [{ label: '待处理', value: '待处理' }, { label: '返工中', value: '返工中' }, { label: '已关闭', value: '已关闭' }]
  },
  daily_reports: {
    module: 'daily_reports', title: '工作日报', rowKey: 'report_id',
    description: '车间每日计划/实际/合格/不良数量汇总，记录异常问题与次日计划。',
    columns: cols('report_id', 'report_date', 'workshop', 'reporter', 'plan_qty', 'actual_qty', 'qualified_qty', 'defect_qty', 'issues', 'tomorrow_plan'),
    fields: [
      { name: 'report_date', label: '报告日期', placeholder: 'YYYY-MM-DD' },
      { name: 'workshop', label: '车间' },
      { name: 'reporter', label: '填报人' },
      { name: 'plan_qty', label: '计划数量', type: 'number' },
      { name: 'actual_qty', label: '实际数量', type: 'number' },
      { name: 'qualified_qty', label: '合格数量', type: 'number' },
      { name: 'defect_qty', label: '不良数量', type: 'number' },
      { name: 'issues', label: '异常问题', type: 'textarea' },
      { name: 'tomorrow_plan', label: '明日计划', type: 'textarea' }
    ]
  },
  operation_attachments: {
    module: 'operation_attachments', title: '工序附件', rowKey: 'attachment_id',
    description: '挂接工艺/工序的图纸、作业指导书与检验规范，便于现场扫码查阅。',
    columns: cols('attachment_id', 'operation_id', 'file_name', 'file_type', 'file_size', 'file_url', 'created_at'),
    fields: [
      { name: 'operation_id', label: '工序', type: 'select', optionEndpoint: '/mes/operations?page=1&page_size=200', optionLabel: (r) => `${r.code || ''} ${r.name || ''}`, optionValue: 'operation_id' },
      { name: 'file_name', label: '文件名', required: true },
      { name: 'file_url', label: '文件地址', placeholder: 'https:// 或内部路径' },
      { name: 'file_type', label: '文件类型', placeholder: 'PDF / PNG / DOCX' },
      { name: 'file_size', label: '文件大小(字节)', type: 'number' }
    ]
  },
  alerts: {
    module: 'alerts', title: '预警记录', rowKey: 'alert_id',
    description: '交期逾期、设备故障等预警。扫描时按「来源+类型」去重，避免重复刷屏。',
    columns: cols('alert_id', 'type', 'level', 'title', 'content', 'ref_type', 'ref_id', 'status', 'handler', 'handled_at'),
    fields: [
      { name: 'type', label: '预警类型' },
      { name: 'level', label: '级别', type: 'select', options: LEVEL_OPTIONS, initialValue: '中' },
      { name: 'title', label: '预警标题', required: true },
      { name: 'content', label: '预警内容', type: 'textarea' },
      { name: 'ref_type', label: '来源类型' },
      { name: 'ref_id', label: '来源单据' },
      { ...statusField(), initialValue: '未处理' },
      { name: 'handler', label: '处理人' }
    ],
    batchStatuses: [{ label: '未处理', value: '未处理' }, { label: '处理中', value: '处理中' }, { label: '已处理', value: '已处理' }]
  }
};

/** MES 通用表格页：分页 / 搜索 / 排序 / 新建 / 编辑 / 删除 / 批量状态 / 行明细。 */
function MesGenericPage({ config }: { config: MesModuleConfig }) {
  const [rows, setRows] = useState<any[]>([]);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [total, setTotal] = useState(0);
  const [keyword, setKeyword] = useState('');
  const [searchText, setSearchText] = useState('');
  const [loading, setLoading] = useState(false);
  const [selected, setSelected] = useState<any[]>([]);
  const [batchStatus, setBatchStatus] = useState<string | undefined>();
  const [editing, setEditing] = useState<any | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res: any = await api.get(`/mes/${config.module}${query({ page, page_size: size, keyword })}`);
      setRows(res.data?.items || []);
      setTotal(res.meta?.total || 0);
      setSelected([]);
    } catch (e: any) {
      message.error(e?.message || '加载失败');
    } finally {
      setLoading(false);
    }
  }, [config.module, page, size, keyword, refreshKey]);

  useEffect(() => { load(); }, [load]);

  useEffect(() => {
    if (config.module !== 'alerts') return;
    const refreshAlerts = () => setRefreshKey((k) => k + 1);
    window.addEventListener('mes-alerts-refresh', refreshAlerts);
    return () => window.removeEventListener('mes-alerts-refresh', refreshAlerts);
  }, [config.module]);

  const refresh = () => setRefreshKey((k) => k + 1);
  const remove = async (row: any) => {
    try {
      await api.del(`/mes/${config.module}/${row[config.rowKey]}`);
      message.success('已删除');
      refresh();
    } catch (e: any) { message.error(e?.message || '删除失败'); }
  };
  const batchUpdate = async () => {
    if (!selected.length) { message.warning('请先勾选记录'); return; }
    if (!batchStatus) { message.warning('请选择目标状态'); return; }
    try {
      const res: any = await api.post(`/mes/${config.module}/batch-status`, {
        ids: selected.map((r) => r[config.rowKey]), status: batchStatus
      });
      message.success(`已更新 ${res.data?.updated || selected.length} 条`);
      refresh();
    } catch (e: any) { message.error(e?.message || '批量更新失败'); }
  };

  const columns = useMemo(() => [
    ...config.columns,
    {
      title: '操作', key: 'op', width: 150, fixed: 'right' as const,
      render: (_v: any, row: any) => (
        <Space size={4} onClick={(e) => e.stopPropagation()}>
          <Button size="small" type="link" onClick={() => setEditing(row)}>编辑</Button>
          <Popconfirm title="确认删除该记录？" onConfirm={() => remove(row)}>
            <Button size="small" type="link" danger>删除</Button>
          </Popconfirm>
        </Space>
      )
    }
  ], [config.columns]);

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="工具栏">
        <Space wrap>
          <CreateModal
            key={`${config.module}-create`}
            title={`新建${config.title}`}
          endpoint={`/mes/${config.module}`}
          fields={config.fields}
          transform={config.transform}
          onSuccess={refresh}
          />
          {config.batchStatuses && (
            <>
              <Select allowClear style={{ width: 150 }} placeholder="批量目标状态"
                value={batchStatus} onChange={setBatchStatus} options={config.batchStatuses} />
              <Button disabled={!selected.length || !batchStatus} onClick={batchUpdate}>批量更新状态</Button>
            </>
          )}
          <Text type="secondary">已选 {selected.length} 条 · 点击行展开完整明细</Text>
        </Space>
      </Card>
      <Card
        title={config.title}
        extra={
          <Space wrap size="small">
            <Input.Search allowClear size="small" style={{ width: 200 }} placeholder="搜索编号 / 名称 / 状态"
              value={searchText} onChange={(e) => setSearchText(e.target.value)}
              onSearch={(v) => { setKeyword(v); setPage(1); }} />
            <Button size="small" onClick={load}>刷新</Button>
          </Space>
        }
      >
        <Paragraph type="secondary">{config.description}</Paragraph>
        <Table
          rowKey={config.rowKey}
          size="small"
          loading={loading}
          dataSource={rows}
          columns={columns}
          scroll={{ x: 'max-content' }}
          rowSelection={{ selectedRowKeys: selected.map((r) => r[config.rowKey] as Key), onChange: (_keys, picked) => setSelected(picked) }}
          expandable={{ expandedRowRender: (row) => <DetailView data={row} /> }}
          pagination={{
            current: page, pageSize: size, total, showSizeChanger: true,
            showTotal: (t) => `共 ${t} 条`,
            onChange: (p, s) => { setPage(p); setSize(s); }
          }}
        />
      </Card>
      {editing && (
        <CreateModal
          key={`${config.module}-edit-${editing[config.rowKey]}`}
          title={`编辑${config.title} · ${editing[config.rowKey]}`}
          endpoint={`/mes/${config.module}/${editing[config.rowKey]}`}
          method="put"
          fields={config.fields}
          transform={config.transform}
          initialValues={config.toForm ? config.toForm(editing) : editing}
          open={!!editing}
          onOpenChange={(v) => { if (!v) setEditing(null); }}
          trigger={<span style={{ display: 'none' }} />}
          onSuccess={refresh}
        />
      )}
    </Space>
  );
}

// ============================================================
// 加工单看板
// ============================================================

const BOARD_VIEWS = [
  '全部视图', '七天内到期单', '急单', '本月订单', 'A区设备订单', 'B区设备报价', '待生产', '研发'
];
const WO_STATUS_OPTIONS = [
  { label: '全部', value: '' }, { label: '待生产', value: '待生产' }, { label: '未开始', value: '未开始' },
  { label: '已排产', value: '已排产' }, { label: '生产中', value: '生产中' },
  { label: '已入库', value: '已入库' }, { label: '已完工', value: '已完工' }
];
const OVERDUE_OPTIONS = [
  { label: '全部', value: '' }, { label: '已逾期', value: '1' }, { label: '未逾期', value: '0' }
];

function parseProgress(value: any): any[] {
  if (Array.isArray(value)) return value;
  if (typeof value === 'string' && value) {
    try { const v = JSON.parse(value); return Array.isArray(v) ? v : []; } catch { return []; }
  }
  return [];
}

function statusColor(status: string): string {
  if (/完工|完成|入库/.test(status)) return 'green';
  if (/生产|排产/.test(status)) return 'blue';
  if (/逾期|异常/.test(status)) return 'red';
  return 'orange';
}
function priorityColor(priority: string): string {
  if (priority === '紧急') return 'red';
  if (priority === '高') return 'orange';
  if (priority === '低') return 'default';
  return 'blue';
}

/** 视图标签的客户端筛选（后端负责状态/逾期/优先级/关键词筛选）。 */
function matchView(view: string, row: any): boolean {
  const due = String(row.due_date || row.planned_end || '');
  const status = String(row.status || '');
  const workshop = String(row.workshop || '').toUpperCase();
  const priority = String(row.priority || '');
  switch (view) {
    case '七天内到期单': {
      if (!due) return false;
      const d = dayjs(due.slice(0, 10));
      const diff = d.diff(dayjs().startOf('day'), 'day');
      return diff >= 0 && diff <= 7 && !/完工|完成/.test(status);
    }
    case '急单': return ['紧急', '高', 'urgent', 'high'].includes(priority);
    case '本月订单': return due.slice(0, 7) === dayjs().format('YYYY-MM');
    case 'A区设备订单': return workshop.includes('A');
    case 'B区设备报价': return workshop.includes('B');
    case '待生产': return /待生产|未开始|已排产/.test(status);
    case '研发': return /RD|研发/.test(String(row.project_no || '') + String(row.product_name || ''));
    default: return true;
  }
}

export function MesWorkorderBoardPage() {
  const [view, setView] = useState('全部视图');
  const [status, setStatus] = useState<string | undefined>();
  const [overdue, setOverdue] = useState<string | undefined>();
  const [priority, setPriority] = useState<string | undefined>();
  const [keyword, setKeyword] = useState('');
  const [search, setSearch] = useState('');
  const [rows, setRows] = useState<any[]>([]);
  const [summary, setSummary] = useState<any>({});
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);
  const [selected, setSelected] = useState<any[]>([]);
  const [batchStatus, setBatchStatus] = useState<string | undefined>();
  const [detail, setDetail] = useState<any>(null);
  const [reportRow, setReportRow] = useState<any>(null);
  const [woOpen, setWoOpen] = useState(false);
  const [editingWo, setEditingWo] = useState<any>(null);
  const [columnModal, setColumnModal] = useState(false);
  const [hiddenCols, setHiddenCols] = useState<string[]>([]);
  const [expanded, setExpanded] = useState<Key[]>([]);
  const [reportForm] = Form.useForm();
  const [taskOptions, setTaskOptions] = useState<any[]>([]);
  const [operationOptions, setOperationOptions] = useState<any[]>([]);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res: any = await api.get('/mes/workorder-board' + query({
        status, overdue, priority, keyword: search, page: 1, page_size: 1000
      }));
      setSummary(res.data?.summary || {});
      const all = (res.data?.items || []).filter((r: any) => matchView(view, r));
      setTotal(all.length);
      setRows(all.slice((page - 1) * size, page * size));
      setSelected([]);
    } catch (e: any) {
      message.error(e?.message || '看板加载失败');
    } finally { setLoading(false); }
  }, [view, status, overdue, priority, search, page, size]);

  useEffect(() => { load(); }, [load]);

  useEffect(() => {
    if (!reportRow) return;
    api.get('/mes/production_tasks?page=1&page_size=200').then((r: any) =>
      setTaskOptions(r.data?.items || [])).catch(() => setTaskOptions([]));
    api.get('/mes/operations?page=1&page_size=200').then((r: any) =>
      setOperationOptions(r.data?.items || [])).catch(() => setOperationOptions([]));
    reportForm.resetFields();
  }, [reportRow]);

  const batchUpdate = async () => {
    if (!selected.length) { message.warning('请先勾选加工单'); return; }
    if (!batchStatus) { message.warning('请选择目标状态'); return; }
    try {
      const res: any = await api.post('/mes/workorder-board/batch-status', {
        ids: selected.map((r) => r.workorder_id), status: batchStatus
      });
      message.success(`已更新 ${res.data?.updated || selected.length} 条`);
      load();
    } catch (e: any) { message.error(e?.message || '批量更新失败'); }
  };

  const submitReport = async () => {
    try {
      const values = await reportForm.validateFields();
      await api.post('/mes/work-report', {
        ...values,
        workorder_id: reportRow.workorder_id,
        task_id: values.task_id || undefined,
        operation_id: values.operation_id || undefined
      });
      message.success('报工成功，已回写实际生产数');
      setReportRow(null);
      load();
    } catch (e: any) { message.error(e?.message || '报工失败'); }
  };

  const allColumns: ColumnsType<any> = [
    {
      title: '加工单号', dataIndex: 'workorder_id', key: 'workorder_id', width: 160,
      render: (v: any, row: any) => <Button type="link" size="small" onClick={() => setDetail(row)}>{v}</Button>
    },
    {
      title: '优先级', dataIndex: 'priority', key: 'priority', width: 100,
      render: (v: any) => <Tag color={priorityColor(String(v || '正常'))}>{translateEnum(v) || '正常'}</Tag>
    },
    {
      title: '状态', dataIndex: 'status', key: 'status', width: 110,
      render: (v: any, row: any) => (
        <Tag color={Number(row.overdue) > 0 ? 'red' : statusColor(String(v || ''))}>
          {Number(row.overdue) > 0 ? `${translateEnum(v)}·逾期` : (translateEnum(v) || '待生产')}
        </Tag>
      )
    },
    { title: '商品', dataIndex: 'product_name', key: 'product_name', width: 130 },
    { title: '商品编号', dataIndex: 'product_code', key: 'product_code', width: 140 },
    {
      title: '商品图片', dataIndex: 'product_image', key: 'product_image', width: 90,
      render: (v: any, row: any) => v
        ? <Avatar shape="square" src={v} alt={row.product_name || '商品'} />
        : <Text type="secondary">—</Text>
    },
    {
      title: '计划数', dataIndex: 'qty', key: 'qty', width: 100,
      render: (v: any, row: any) => formatCellValue('qty', v, row)
    },
    {
      title: '实际生产数', dataIndex: 'actual_qty', key: 'actual_qty', width: 110,
      render: (v: any, row: any) => formatCellValue('actual_qty', v, row)
    },
    {
      title: '工序进度详情', dataIndex: 'operation_progress', key: 'operation_progress', width: 360,
      render: (v: any, row: any) => {
        const list = parseProgress(v);
        if (!list.length) {
          return <Text type="secondary">未配置工艺路线</Text>;
        }
        return (
          <Space size={8} wrap>
            {list.slice(0, 6).map((p: any, i: number) => {
              const percent = Number(p.percent || 0);
              return (
                <Tooltip key={p.operation_id || i} title={`${p.name || '工序'} · ${percent}%`}>
                  <div style={{ textAlign: 'center', width: 46 }}>
                    <Progress type="circle" percent={percent} size={38}
                      format={() => `${percent}%`}
                      strokeColor={percent >= 100 ? '#52c41a' : percent > 0 ? '#1677ff' : '#d9d9d9'} />
                    <Text style={{ fontSize: 11 }} ellipsis>{p.name || '工序'}</Text>
                  </div>
                </Tooltip>
              );
            })}
            {list.length > 6 && <Text type="secondary">+{list.length - 6}</Text>}
          </Space>
        );
      }
    },
    { title: '交货日期', dataIndex: 'due_date', key: 'due_date', width: 120 },
    {
      title: '操作', key: 'op', width: 200, fixed: 'right' as const,
      render: (_v: any, row: any) => (
        <Space size={2} wrap onClick={(e) => e.stopPropagation()}>
          <Button size="small" type="link" onClick={() => setDetail(row)}>工单详情</Button>
          <Button size="small" type="link" onClick={() => setReportRow(row)}>报工</Button>
          <Button size="small" type="link" onClick={() => window.print()}>打印</Button>
          <Dropdown menu={{ items: [
            { key: 'edit', label: '编辑工单', onClick: () => { setEditingWo(row); setWoOpen(true); } },
            { key: 'tasks', label: '查看生产任务', onClick: () => { window.location.hash = '/mes-production-tasks'; } },
            { key: 'defect', label: '登记不良品', onClick: () => { window.location.hash = '/mes-defects'; } }
          ] }}>
            <Button size="small" type="link">更多</Button>
          </Dropdown>
        </Space>
      )
    }
  ];
  const columns = allColumns.filter((c: any) => !hiddenCols.includes(String(c.key)));

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="看板工具栏">
        <Space wrap>
          <Button type="primary" onClick={() => { setEditingWo(null); setWoOpen(true); }}>新增加工单</Button>
          <Select allowClear style={{ width: 140 }} placeholder="批量目标状态"
            value={batchStatus} onChange={setBatchStatus} options={WO_STATUS_OPTIONS.filter((o) => o.value)} />
          <Button disabled={!selected.length || !batchStatus} onClick={batchUpdate}>批量操作</Button>
          <Button onClick={() => setExpanded(expanded.length ? [] : rows.map((r) => r.workorder_id))}>
            {expanded.length ? '收起子级' : '展开子级'}
          </Button>
          <Button onClick={() => window.print()}>导出打印模板</Button>
          <Button onClick={() => setColumnModal(true)}>列配置</Button>
          <Tooltip title="规划中：将支持自定义扩展字段渲染">
            <Button disabled>扩展字段</Button>
          </Tooltip>
          <Tooltip title="规划中：将支持移动端卡片布局配置">
            <Button disabled>移动端卡片配置</Button>
          </Tooltip>
        </Space>
      </Card>

      <Card size="small" title="视图">
        <Tabs activeKey={view} onChange={setView} items={BOARD_VIEWS.map((v) => ({ key: v, label: v }))} />
        <Space wrap align="center">
          <Text>工单状态</Text>
          <Select style={{ width: 130 }} value={status} onChange={setStatus} options={WO_STATUS_OPTIONS} />
          <Text>是否逾期</Text>
          <Select style={{ width: 120 }} value={overdue} onChange={setOverdue} options={OVERDUE_OPTIONS} />
          <Text>优先级</Text>
          <Select style={{ width: 120 }} value={priority} onChange={setPriority}
            options={[{ label: '全部', value: '' }, ...PRIORITY_OPTIONS]} />
          <Input.Group compact>
            <Input style={{ width: 260 }} placeholder="加工单号 / 生产计划 / 项目编号 / 商品编号"
              value={keyword} onChange={(e) => setKeyword(e.target.value)}
              onPressEnter={() => { setSearch(keyword); setPage(1); }} />
            <Button onClick={() => { setSearch(keyword); setPage(1); }}>查询</Button>
          </Input.Group>
        </Space>
      </Card>

      <Row gutter={[12, 12]}>
        <Col xs={24} sm={12} md={6}>
          <Card size="small"><Statistic title="合计计划数" value={Number(summary.plan_qty || 0)} suffix="件" /></Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card size="small"><Statistic title="实际生产数" value={Number(summary.actual_qty || 0)} suffix="件" /></Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card size="small"><Statistic title="逾期单数" value={Number(summary.overdue_count || 0)} suffix="单"
            valueStyle={{ color: '#cf1322' }} /></Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card size="small"><Statistic title="加工单数" value={Number(summary.total || 0)} suffix="单" /></Card>
        </Col>
      </Row>

      <Card title="加工单" extra={<Button size="small" onClick={load}>刷新</Button>}>
        <Table
          rowKey="workorder_id"
          size="small"
          loading={loading}
          dataSource={rows}
          columns={columns}
          scroll={{ x: 'max-content' }}
          rowSelection={{ selectedRowKeys: selected.map((r) => r.workorder_id as Key), onChange: (_keys, picked) => setSelected(picked) }}
          expandable={{
            expandedRowKeys: expanded,
            onExpandedRowsChange: (keys) => setExpanded(keys as Key[]),
            expandedRowRender: (row) => (
              <div style={{ maxWidth: 720 }}>
                <DetailView data={{
                  加工单号: row.workorder_id,
                  来源销售单: row.order_id,
                  产品名称: row.product_name,
                  商品编号: row.product_code,
                  计划数: row.qty,
                  实际生产数: row.actual_qty,
                  产线ID: row.pipeline_id,
                  计划开始: row.planned_start,
                  预计入库: row.planned_end,
                  交货日期: row.due_date,
                  状态: row.status,
                  优先级: row.priority,
                  工序进度: parseProgress(row.operation_progress)
                }} />
              </div>
            )
          }}
          pagination={{
            current: page, pageSize: size, total, showSizeChanger: true,
            showTotal: (t) => `共 ${t} 张加工单`,
            onChange: (p, s) => { setPage(p); setSize(s); }
          }}
        />
      </Card>

      <Modal title="列配置" open={columnModal} onCancel={() => setColumnModal(false)}
        onOk={() => setColumnModal(false)} okText="完成" cancelText="取消">
        <Paragraph type="secondary">勾选需要隐藏的列（加工单号与操作列建议保留）。</Paragraph>
        <Space wrap>
          {allColumns.filter((c: any) => c.key !== 'workorder_id' && c.key !== 'op').map((c: any) => (
            <Button key={String(c.key)} size="small"
              type={hiddenCols.includes(String(c.key)) ? 'default' : 'primary'}
              onClick={() => setHiddenCols((prev) => prev.includes(String(c.key))
                ? prev.filter((k) => k !== String(c.key)) : [...prev, String(c.key)])}>
              {fieldLabel(String(c.title))}
            </Button>
          ))}
        </Space>
      </Modal>

      <Modal title={`工单详情 · ${detail?.workorder_id || ''}`} open={!!detail}
        onCancel={() => setDetail(null)} footer={null} width={720} destroyOnHidden>
        {detail && <DetailView data={detail} />}
      </Modal>

      <Modal title={`报工 · ${reportRow?.workorder_id || ''}`} open={!!reportRow}
        onCancel={() => setReportRow(null)} onOk={submitReport} okText="提交报工" cancelText="取消" destroyOnHidden>
        <Form form={reportForm} layout="vertical" preserve={false} initialValues={{ quality_status: '合格' }}>
          <Form.Item name="task_id" label="生产任务">
            <Select allowClear showSearch optionFilterProp="label" placeholder="可选，报工后自动回写任务实际数"
              options={taskOptions.map((t) => ({
                label: `${t.task_no || t.task_id} · 计划 ${t.plan_qty || 0}`, value: t.task_id
              }))} />
          </Form.Item>
          <Form.Item name="operation_id" label="工序">
            <Select allowClear showSearch optionFilterProp="label" placeholder="可选"
              options={operationOptions.map((o) => ({
                label: `${o.code || ''} ${o.name || ''}`, value: o.operation_id
              }))} />
          </Form.Item>
          <Form.Item name="operator" label="报工人"><Input placeholder="姓名或工号" /></Form.Item>
          <Form.Item name="qty" label="报工数量" rules={[{ required: true, message: '请输入报工数量' }]}>
            <InputNumber style={{ width: '100%' }} min={1} precision={0} />
          </Form.Item>
          <Form.Item name="hours" label="工时(分钟)"><InputNumber style={{ width: '100%' }} min={0} /></Form.Item>
          <Form.Item name="quality_status" label="质量状态">
            <Select options={QUALITY_OPTIONS} />
          </Form.Item>
          <Form.Item name="device_id" label="采集设备ID"><Input placeholder="如已接入采集设备，可填写设备ID" /></Form.Item>
          <Form.Item name="remark" label="备注"><Input.TextArea rows={2} /></Form.Item>
        </Form>
      </Modal>

      <WorkOrderModal open={woOpen} editing={editingWo} onCancel={() => setWoOpen(false)}
        onSuccess={() => { setWoOpen(false); load(); }} />
    </Space>
  );
}

// ============================================================
// 产线大屏 / 预警中心
// ============================================================

export function MesLineDashboardPage() {
  const [data, setData] = useState<any>({ lines: [] });
  const [loading, setLoading] = useState(false);
  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res: any = await api.get('/mes/line-dashboard');
      setData(res.data || { lines: [] });
    } catch (e: any) { message.error(e?.message || '大屏加载失败'); }
    finally { setLoading(false); }
  }, []);
  useEffect(() => { load(); }, [load]);

  const lines: any[] = data.lines || [];
  const running = lines.filter((l) => (l.current_tasks || []).length > 0).length;
  const todayOutput = lines.reduce((sum, l) => sum + Number(l.today_output || 0), 0);

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="产线大屏" extra={<Button size="small" onClick={load}>刷新</Button>}>
        <Paragraph type="secondary">实时展示每条产线的当前生产任务与今日完工产量；产量口径来自已完工工单的实际生产数。</Paragraph>
        <Row gutter={[12, 12]}>
          <Col xs={24} sm={8}><Card size="small"><Statistic title="产线数量" value={lines.length} suffix="条" /></Card></Col>
          <Col xs={24} sm={8}><Card size="small"><Statistic title="正在生产" value={running} suffix="条" valueStyle={{ color: '#1677ff' }} /></Card></Col>
          <Col xs={24} sm={8}><Card size="small"><Statistic title="今日产量" value={todayOutput} suffix="件" valueStyle={{ color: '#52c41a' }} /></Card></Col>
        </Row>
      </Card>
      {loading ? <Card loading={true} /> : lines.length === 0 ? <Card><Empty description="暂无产线数据" /></Card> : (
        <Row gutter={[12, 12]}>
          {lines.map((line: any) => (
            <Col key={line.pipeline_id} xs={24} md={12} xl={8}>
              <Card size="small" title={`${line.name || line.pipeline_id}`}
                extra={<Tag color={(line.current_tasks || []).length ? 'blue' : 'default'}>
                  {(line.current_tasks || []).length ? '生产中' : '空闲'}
                </Tag>}>
                <Space direction="vertical" style={{ width: '100%' }}>
                  <Text type="secondary">每日工作 {line.work_hours || 8} 小时 · 今日产量 {Number(line.today_output || 0)} 件</Text>
                  <Text strong>当前生产任务</Text>
                  {(line.current_tasks || []).length === 0
                    ? <Text type="secondary">暂无执行中的任务</Text>
                    : (line.current_tasks || []).map((t: any) => (
                      <div key={t.workorder_id}>
                        <Tag color="blue">{t.workorder_id}</Tag>
                        <Text>{t.product_name || t.product_id || '—'} · {t.qty || 0} 件 · {translateEnum(t.status)}</Text>
                      </div>
                    ))}
                </Space>
              </Card>
            </Col>
          ))}
        </Row>
      )}
    </Space>
  );
}

export function MesAlertsPage() {
  const [stats, setStats] = useState<any>({ total: 0, open: 0 });
  const loadStats = useCallback(async () => {
    try {
      const res: any = await api.get('/mes/alerts?page=1&page_size=500');
      const items = res.data?.items || [];
      setStats({
        total: res.meta?.total || items.length,
        open: items.filter((a: any) => a.status !== '已处理').length
      });
    } catch { /* 列表页会给出错误提示 */ }
  }, []);
  useEffect(() => { loadStats(); }, [loadStats]);

  const scan = async () => {
    try {
      const res: any = await api.post('/mes/alerts/scan', {});
      message.success(`扫描完成，新增 ${res.data?.created || 0} 条预警`);
      loadStats();
      window.dispatchEvent(new CustomEvent('mes-alerts-refresh'));
    } catch (e: any) { message.error(e?.message || '扫描失败'); }
  };

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card size="small" title="预警中心"
        extra={<Button type="primary" size="small" onClick={scan}>扫描预警</Button>}>
        <Space size="large">
          <Statistic title="预警总数" value={Number(stats.total || 0)} suffix="条" />
          <Statistic title="未处理" value={Number(stats.open || 0)} suffix="条" valueStyle={{ color: '#cf1322' }} />
          <Text type="secondary">扫描规则：交期逾期工单、故障机台；同一来源仅保留一条未处理预警。</Text>
        </Space>
      </Card>
      <MesGenericPage config={MES_MODULES.alerts} />
    </Space>
  );
}

// ============================================================
// 各 MES 模块页面
// ============================================================

export const MesProjectsPage = () => <MesGenericPage config={MES_MODULES.projects} />;
export const MesProductionTasksPage = () => <MesGenericPage config={MES_MODULES.production_tasks} />;
export const MesWorkReportsPage = () => <MesGenericPage config={MES_MODULES.work_reports} />;
export const MesRoutingsPage = () => <MesGenericPage config={MES_MODULES.routings} />;
export const MesOperationsPage = () => <MesGenericPage config={MES_MODULES.operations} />;
export const MesOutsourcingPage = () => <MesGenericPage config={MES_MODULES.outsourcing} />;
export const MesCostAllocationsPage = () => <MesGenericPage config={MES_MODULES.cost_allocations} />;
export const MesMachinesPage = () => <MesGenericPage config={MES_MODULES.machines} />;
export const MesShiftAssignmentsPage = () => <MesGenericPage config={MES_MODULES.shift_assignments} />;
export const MesDefectsPage = () => <MesGenericPage config={MES_MODULES.defects} />;
export const MesDailyReportsPage = () => <MesGenericPage config={MES_MODULES.daily_reports} />;
export const MesOperationAttachmentsPage = () => <MesGenericPage config={MES_MODULES.operation_attachments} />;
