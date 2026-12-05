import { useCallback, useEffect, useRef, useState } from 'react';
import { Button, Card, Descriptions, Drawer, Input, InputNumber, Modal, Select, Space, Table, Tag, Tooltip, Typography, message } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { api, query } from '../api/client';
import { fieldLabel } from '../i18n/fields';
import { formatCellValue, translateEnum } from '../i18n/enums';
import { isTerminalDocStatus } from '../utils/docStatus';

const { Text, Paragraph } = Typography;

/** 单元格安全渲染：对象/数组序列化为文本，避免 React 报 "Objects are not valid as a React child"。 */
export function safeCellText(value: any): string {
  if (value === null || value === undefined) return '';
  if (typeof value === 'string') return value;
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  try {
    return JSON.stringify(value);
  } catch {
    return String(value);
  }
}

export interface PageAction {
  label: string;
  endpoint: string;
  method?: 'POST' | 'PUT' | 'PATCH' | 'DELETE' | 'post' | 'patch' | 'del';
  body?: Record<string, any>;
  rowBody?: (row: any) => Record<string, any>;
  danger?: boolean;
}

/** 详情抽屉内的单据操作：按当前单据状态显示，调用成功后刷新列表与详情。 */
export interface DetailAction {
  label: string;
  endpoint?: string;
  method?: 'POST' | 'PUT' | 'PATCH' | 'DELETE' | 'post' | 'patch' | 'del';
  body?: Record<string, any>;
  rowBody?: (row: any) => Record<string, any>;
  danger?: boolean;
  visibleWhen?: (row: any) => boolean;
  confirmText?: string;
  /** 需要弹窗交互的动作（如排产预览），用回调替代直接请求 */
  onClick?: (row: any) => void;
}

interface Props {
  title: string;
  description?: string;
  endpoint: string;
  columns: ColumnsType<any>;
  rowKey?: string;
  actions?: PageAction[];
  rowButtons?: Array<{ label: string; onClick: (row: any) => void; danger?: boolean }>;
  /** 单据操作统一放详情抽屉，按状态显示 */
  detailActions?: DetailAction[];
  /** 端点直接返回数组（非分页 envelope）时开启 */
  arrayData?: boolean;
  pageSize?: number;
  /** 基础搜索：传入后端 keyword 参数；默认开启 */
  searchable?: boolean;
  searchPlaceholder?: string;
  /** 行点击明细：传 detailEndpoint 时先从接口取详情（支持 {id} 占位符），否则展示当前行 */
  detailEndpoint?: string;
  detailTitle?: string;
  /** 关闭行点击明细 */
  disableDetail?: boolean;
  /** 额外固定查询参数（如 customer_id、product_id） */
  fixedParams?: Record<string, string | number | undefined>;
  /**
   * 详情抽屉内展示单据二维码并支持扫码状态更新。
   * type 为二维码业务类型（INS/INB/LOG/MISS），idField 为行内单据ID字段名（默认 rowKey）。
   */
  detailQrcode?: {
    type: 'INS' | 'INB' | 'LOG' | 'MISS';
    idField?: string;
    /** 扫码状态更新可选值；不传则用默认（INS=pass/fail，LOG=推进，INB/MISS=完成） */
    statuses?: Array<{ label: string; value: string }>;
  };
  /**
   * 二维码跳转落地：自动读取 URL hash 的 open 参数，加载后定位并打开对应单据详情。
   * 二维码链接形如 #/inventory-inspections?open=INS001&code=EAI:INS:INS001
   */
  autoOpenFromUrl?: boolean;
}

/** 详情状态：兼容质检单详情接口返回的 { inspection: {...} } 包裹结构。 */
function detailDocStatus(data: any): any {
  if (!data || typeof data !== 'object') return '';
  return data.status || data.result || data.inspection?.status || data.inspection?.result || '';
}

/** 从 URL hash 中读取查询参数（兼容 #/path?a=b&c=d）。 */
function hashParam(name: string): string {
  const h = window.location.hash || '';
  const q = h.indexOf('?');
  if (q < 0) return '';
  const params = new URLSearchParams(h.slice(q + 1));
  return params.get(name) || '';
}

/**
 * 通用业务表格：服务端分页 + 关键词搜索 + 后端排序 + 行点击明细弹窗。
 * 分页/排序/搜索参数统一带入 GET 查询串，后端 meta 回传排序条件。
 */
export default function DataTablePage({
  title,
  description,
  endpoint,
  columns,
  rowKey = 'id',
  actions = [],
  rowButtons = [],
  detailActions = [],
  arrayData = false,
  pageSize = 20,
  searchable = true,
  searchPlaceholder,
  detailEndpoint,
  detailTitle,
  disableDetail = false,
  fixedParams = {},
  detailQrcode,
  autoOpenFromUrl = false
}: Props) {
  const [rows, setRows] = useState<any[]>([]);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(pageSize);
  const [total, setTotal] = useState(0);
  const [keyword, setKeyword] = useState('');
  const [searchText, setSearchText] = useState('');
  const [sortBy, setSortBy] = useState<string | undefined>(undefined);
  const [sortOrder, setSortOrder] = useState<'asc' | 'desc' | undefined>(undefined);
  const [loading, setLoading] = useState(false);
  const [lastRequestId, setLastRequestId] = useState('');
  const [detailOpen, setDetailOpen] = useState(false);
  const [detailData, setDetailData] = useState<any>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [qrcode, setQrcode] = useState<{ image: string; text: string; url: string } | null>(null);
  const [qrStatus, setQrStatus] = useState<string>('');
  const [qrQty, setQrQty] = useState<number | null>(null);
  const [qrUpdating, setQrUpdating] = useState(false);
  // 快速切换单据时，旧二维码请求不应覆盖当前单据的二维码。
  const qrRequestSeq = useRef(0);

  const load = useCallback(async (): Promise<any[]> => {
    setLoading(true);
    let loadedRows: any[] = [];
    try {
      const params = query({
        page, page_size: size, keyword, sort_by: sortBy, sort_order: sortOrder, ...fixedParams
      });
      const res = await api.get(`${endpoint}${params}`);
      if (arrayData) {
        loadedRows = Array.isArray(res.data) ? res.data : (res.data?.items || []);
        setRows(loadedRows);
        setTotal(res.meta?.total || loadedRows.length);
      } else {
        loadedRows = res.data?.items || [];
        setRows(loadedRows);
        setTotal(res.meta?.total || 0);
      }
      setLastRequestId(res.request_id || '');
    } catch (e: any) {
      message.error(e?.message || '加载失败');
    } finally {
      setLoading(false);
    }
    return loadedRows;
  }, [endpoint, page, size, keyword, sortBy, sortOrder, arrayData, JSON.stringify(fixedParams)]);

  useEffect(() => {
    load();
  }, [load]);

  /** 数量默认填充当前单据的剩余可处理量，避免重复判定/重复入库。 */
  const applyDefaultDocQty = (data: any) => {
    const positive = (v: any) => {
      const n = Number(v);
      return Number.isFinite(n) && n > 0 ? n : null;
    };
    const total = positive(data?.qty) ?? positive(data?.quantity);
    const done = positive(data?.passed_qty) ?? positive(data?.inbound_qty) ?? positive(data?.actual_qty);
    const remaining = total != null && done != null ? Math.max(0, total - done) : (total ?? done);
    setQrQty(remaining && remaining > 0 ? remaining : null);
  };

  /** 获取详情数据；操作成功后复用该函数刷新抽屉内容。 */
  const fetchDetail = async (row: any) => {
    if (!detailEndpoint) {
      setDetailData(row);
      applyDefaultDocQty(row);
      return;
    }
    setDetailLoading(true);
    try {
      const url = detailEndpoint.includes('{id}')
        ? detailEndpoint.replace('{id}', String(row[rowKey]))
        : detailEndpoint;
      const res = await api.get(url);
      const data = res.data || row;
      setDetailData(data);
      applyDefaultDocQty(data);
    } catch (e: any) {
      message.error(e?.message || '详情加载失败');
      setDetailData(row);
      applyDefaultDocQty(row);
    } finally {
      setDetailLoading(false);
    }
  };

  const openDetail = async (row: any) => {
    if (disableDetail) return;
    setDetailOpen(true);
    setQrcode(null);
    setQrStatus('');
    const seq = ++qrRequestSeq.current;
    await fetchDetail(row);
    // 单据二维码：按配置的类型与行内ID字段生成（内容为局域网可扫码链接）
    if (detailQrcode) {
      const docId = String(row[detailQrcode.idField || rowKey] || '');
      if (docId) {
        api.get(`/scan/document-qrcode?type=${detailQrcode.type}&id=${encodeURIComponent(docId)}&size=220`)
          .then((r: any) => {
            if (seq !== qrRequestSeq.current) return;
            setQrcode({ image: r.data?.image, text: r.data?.text, url: r.data?.url });
          })
          .catch((e: any) => {
            if (seq !== qrRequestSeq.current) return;
            message.error(e?.message || '单据二维码生成失败');
          });
      }
    }
  };

  // 二维码跳转落地：URL 带 open=<单据ID> 时，加载后自动定位并打开该单据详情。
  const autoOpenHandled = useRef('');
  const openDetailRef = useRef(openDetail);
  openDetailRef.current = openDetail;
  useEffect(() => {
    if (!autoOpenFromUrl) return;
    const openId = hashParam('open');
    if (!openId || autoOpenHandled.current === openId || loading || rows.length === 0) return;
    const match = rows.find((r) => String(r[rowKey]) === openId);
    if (match) {
      autoOpenHandled.current = openId;
      openDetailRef.current(match);
      clearOpenParam();
    } else if (detailEndpoint) {
      // 单据不在当前页：有详情接口时直接用 ID 拉取详情
      autoOpenHandled.current = openId;
      openDetailRef.current({ [rowKey]: openId });
      clearOpenParam();
    } else if (!keyword) {
      // 无详情接口：用单据 ID 作为关键词搜索后再定位
      setSearchText(openId);
      setKeyword(openId);
      setPage(1);
    }
  }, [rows, loading, autoOpenFromUrl, rowKey, detailEndpoint, keyword]);

  function clearOpenParam() {
    try {
      const h = window.location.hash;
      const q = h.indexOf('?');
      if (q >= 0) {
        const params = new URLSearchParams(h.slice(q + 1));
        params.delete('open');
        const rest = params.toString();
        window.location.hash = h.slice(0, q) + (rest ? '?' + rest : '');
      }
    } catch { /* ignore */ }
  }

  /** 单据状态更新：用当前单据二维码的 EAI 码调用统一状态更新端点。 */
  const updateDocStatus = async () => {
    if (!detailQrcode || !qrcode) return;
    if (!qrStatus) {
      message.warning('请选择目标状态');
      return;
    }
    const needQty = ['INS', 'INB', 'MISS'].includes(detailQrcode.type);
    if (needQty && (!qrQty || qrQty <= 0)) {
      message.warning('请输入大于 0 的数量');
      return;
    }
    setQrUpdating(true);
    try {
      const body: Record<string, any> = { code: qrcode.text, status: qrStatus, qty: qrQty || undefined };
      if (detailQrcode.type === 'INB') body.post_stock = true;
      const res: any = await api.post('/scan/document-status', body);
      message.success(`${translateEnum(res.data?.action) || '单据'}状态更新成功`);
      const freshRows = await load();
      if (detailEndpoint) {
        await fetchDetail(detailData);
      } else {
        const fresh = freshRows.find((r: any) => String(r[rowKey]) === String(detailData?.[rowKey]));
        if (fresh) {
          setDetailData(fresh);
          applyDefaultDocQty(fresh);
        }
      }
      setQrStatus('');
    } catch (e: any) {
      message.error(e?.message || '单据状态更新失败');
    } finally {
      setQrUpdating(false);
    }
  };

  const callAction = async (action: PageAction, row?: any) => {
    const body = row && action.rowBody ? action.rowBody(row) : action.body || {};
    const ep = row && action.endpoint.includes('{id}')
      ? action.endpoint.replace('{id}', String(row[rowKey]))
      : action.endpoint;
    const method = String(action.method || 'POST').toUpperCase();
    if (method === 'PATCH') await api.patch(ep, body);
    else if (method === 'PUT') await api.put(ep, body);
    else if (method === 'DELETE' || method === 'DEL') await api.del(ep);
    else await api.post(ep, body);
  };

  const runAction = async (action: PageAction, row?: any) => {
    try {
      await callAction(action, row);
      message.success(`${action.label} 成功`);
      load();
    } catch (e: any) {
      message.error(e?.message || `${action.label} 失败`);
    }
  };

  /** 详情动作：成功后列表与详情同时刷新。 */
  const runDetailAction = async (action: DetailAction) => {
    if (action.onClick) {
      action.onClick(detailData);
      return;
    }
    if (!action.endpoint) return;
    const doRequest = async () => {
      try {
        await callAction({ ...action, endpoint: action.endpoint as string }, detailData);
        message.success(`${action.label} 成功`);
        const freshRows = await load();
        if (detailEndpoint) {
          await fetchDetail(detailData);
        } else {
          const fresh = freshRows.find((r: any) => String(r[rowKey]) === String(detailData?.[rowKey]));
          if (fresh) setDetailData(fresh);
        }
      } catch (e: any) {
        message.error(e?.message || `${action.label} 失败`);
      }
    };
    if (action.confirmText) {
      Modal.confirm({ title: action.confirmText, okText: '确认', cancelText: '取消', onOk: doRequest });
    } else {
      await doRequest();
    }
  };

  // 为每列补充安全渲染 + 服务端排序开关；title 统一中文化、值统一格式化（枚举/金额/单位）
  const mergedColumns = columns.map((c: any) => {
    const field = String(c.dataIndex || c.key || '');
    return {
      ...c,
      title: fieldLabel(c.title),
      ellipsis: true,
      sorter: c.sorter === false ? false : true,
      sortOrder: sortBy === c.dataIndex
        ? (sortOrder === 'asc' ? 'ascend' : 'descend')
        : null,
      render: (value: any, row: any, index: number) =>
        c.render ? c.render(value, row, index) : formatCellValue(field, value, row)
    };
  }) as ColumnsType<any>;

  return (
    <Card
      title={title}
      extra={
        <Space wrap size="small">
          {searchable && (
            <Input.Search
              allowClear
              size="small"
              placeholder={searchPlaceholder || '搜索（后端查询）'}
              style={{ width: 190 }}
              value={searchText}
              onChange={(e) => setSearchText(e.target.value)}
              onSearch={(v) => { setKeyword(v); setPage(1); }}
            />
          )}
          {actions
            .filter((a) => !a.rowBody)
            .map((a) => (
              <Button key={a.label} size="small" danger={a.danger} onClick={() => runAction(a)}>
                {a.label}
              </Button>
            ))}
          <Button size="small" onClick={load}>刷新</Button>
        </Space>
      }
    >
      {description && <Paragraph type="secondary">{description}</Paragraph>}
      <Table
        rowKey={rowKey}
        size="small"
        loading={loading}
        dataSource={rows}
        columns={mergedColumns}
        scroll={{ x: 'max-content' }}
        onRow={(record) => ({
          onClick: () => openDetail(record),
          style: disableDetail ? undefined : { cursor: 'pointer' }
        })}
        onChange={(pagination, _filters, sorter: any) => {
          // 分页切换由 pagination.onChange 处理，这里只处理排序。
          // 之前无条件 setPage(1) 会导致翻到第2页时被 onChange 立刻拉回第1页（翻页看似失效）。
          const nextSortBy = sorter && sorter.field && sorter.order ? String(sorter.field) : undefined;
          const nextSortOrder = sorter && sorter.field && sorter.order
            ? (sorter.order === 'ascend' ? 'asc' : 'desc') : undefined;
          const sortChanged = nextSortBy !== sortBy || nextSortOrder !== sortOrder;
          if (sortChanged) {
            setSortBy(nextSortBy);
            setSortOrder(nextSortOrder);
            // 仅在排序条件真正变化时回到第1页；分页翻页不重置
            if (pagination?.current && pagination.current !== 1) setPage(pagination.current);
            else setPage(1);
          }
        }}
        pagination={
          arrayData
            ? false
            : {
                current: page,
                pageSize: size,
                total,
                showSizeChanger: true,
                showTotal: (t) => `共 ${t} 条`,
                onChange: (p, s) => { setPage(p); setSize(s); }
              }
        }
        expandable={
          actions.some((a) => !!a.rowBody) || rowButtons.length
            ? {
                expandedRowRender: (row) => (
                  <Space wrap onClick={(e) => e.stopPropagation()}>
                    {actions.filter((a) => !!a.rowBody).map((a) => (
                      <Button key={a.label} size="small" danger={a.danger} onClick={() => runAction(a, row)}>
                        {a.label}
                      </Button>
                    ))}
                    {rowButtons.map((b) => (
                      <Button key={b.label} size="small" danger={b.danger} onClick={() => b.onClick(row)}>
                        {b.label}
                      </Button>
                    ))}
                  </Space>
                )
              }
            : undefined
        }
      />
      {lastRequestId && (
        <Text type="secondary" style={{ fontSize: 12 }}>
          request_id: {lastRequestId}
          {sortBy && ` · 排序：${fieldLabel(sortBy)} ${sortOrder === 'asc' ? '升序' : '降序'}`}
          {keyword && ` · 搜索：${keyword}`}
        </Text>
      )}
      <Drawer
        title={detailTitle || `${title} · 明细`}
        open={detailOpen}
        width={620}
        loading={detailLoading}
        onClose={() => {
          qrRequestSeq.current += 1;
          setDetailOpen(false); setDetailData(null); setQrcode(null); setQrStatus('');
        }}
      >
        {detailQrcode && qrcode && (
          <Card size="small" title="单据二维码" style={{ marginBottom: 16, background: '#fafafa' }}>
            <Space direction="vertical" align="center" style={{ width: '100%' }}>
              <img src={qrcode.image} alt="单据二维码" style={{ width: 180, height: 180, imageRendering: 'pixelated' }} />
              <Text type="secondary" style={{ fontSize: 11, wordBreak: 'break-all', textAlign: 'center' }}>
                打开链接：{qrcode.url}
              </Text>
              <Text code style={{ fontSize: 11 }}>{qrcode.text}</Text>
              <Text type="secondary" style={{ fontSize: 11 }}>手机打开链接可直达单据详情并完成状态更新（局域网地址）</Text>
              {isTerminalDocStatus(detailDocStatus(detailData)) ? (
                <Tag color="default">当前单据已完成，无需更新状态</Tag>
              ) : (
                <Space wrap>
                  <Select
                    size="small" style={{ width: 160 }}
                    placeholder="请选择目标状态"
                    value={qrStatus || undefined}
                    onChange={setQrStatus}
                    options={(detailQrcode.statuses || defaultQrStatuses(detailQrcode.type)).map((o) => ({ label: translateEnum(o.label), value: o.value }))}
                  />
                  {['INS', 'INB', 'MISS'].includes(detailQrcode.type) && (
                    <InputNumber size="small" style={{ width: 120 }} min={1} placeholder="本次数量" value={qrQty} onChange={setQrQty} />
                  )}
                  <Tooltip title={qrStatus ? '提交后将更新单据状态' : '请先选择目标状态'}>
                    <span>
                      <Button size="small" type="primary" disabled={!qrStatus} loading={qrUpdating} onClick={updateDocStatus}>完成状态更新</Button>
                    </span>
                  </Tooltip>
                </Space>
              )}
            </Space>
          </Card>
        )}
        {detailData && <DetailView data={detailData} />}
        {detailData && detailActions.length > 0 && !isTerminalDocStatus(detailDocStatus(detailData)) && (
          <Card size="small" title="单据操作" style={{ marginTop: 16 }}>
            <Space wrap>
              {detailActions
                .filter((a) => !a.visibleWhen || a.visibleWhen(detailData))
                .map((a) => (
                  <Button key={a.label} size="small" type={a.danger ? 'primary' : 'default'}
                    danger={a.danger} onClick={() => runDetailAction(a)}>
                    {a.label}
                  </Button>
                ))}
            </Space>
          </Card>
        )}
      </Drawer>
    </Card>
  );
}

/** 各单据扫码状态更新的默认选项。 */
function defaultQrStatuses(type: 'INS' | 'INB' | 'LOG' | 'MISS'): Array<{ label: string; value: string }> {
  if (type === 'INS') return [{ label: '合格', value: 'pass' }, { label: '不合格', value: 'fail' }];
  if (type === 'LOG') return [
    { label: '已出库', value: 'shipped' },
    { label: '已交割', value: 'delivered' }
  ];
  if (type === 'INB') return [{ label: '已入库', value: 'done' }];
  return [{ label: '已完成', value: 'done' }, { label: '已领用', value: 'issued' }];
}

/** 详情渲染：对象拆成多组 Descriptions，数组/对象字段安全序列化。 */
export function DetailView({ data }: { data: any }) {
  if (!data || typeof data !== 'object') return <pre>{String(data)}</pre>;
  const groups: Array<{ title: string; data: any }> = [];
  const objectKeys = Object.keys(data).filter((k) => {
    const v = data[k];
    return v && typeof v === 'object' && !Array.isArray(v);
  });
  const arrayKeys = Object.keys(data).filter((k) => Array.isArray(data[k]));
  const scalars: Record<string, any> = {};
  Object.keys(data).forEach((k) => {
    const v = data[k];
    if (!v || typeof v !== 'object') scalars[k] = v;
  });
  groups.push({ title: '基本信息', data: scalars });
  objectKeys.forEach((k) => groups.push({ title: fieldLabel(k), data: data[k] }));
  // 数组字段（如质检详情的 inbounds / stock）不能丢：转成带序号的安全文本分组
  arrayKeys.forEach((k) => {
    const arr = data[k] as any[];
    const asRows: Record<string, any> = {};
    if (arr.length === 0) {
      asRows['(空)'] = '[]';
    } else {
      arr.forEach((item, idx) => {
        asRows[`第 ${idx + 1} 项`] = item && typeof item === 'object' ? safeCellText(item) : String(item);
      });
    }
    groups.push({ title: `${fieldLabel(k)}（${arr.length} 项）`, data: asRows });
  });
  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      {groups.map((g, i) => (
        <div key={i}>
          <Text strong>{g.title}</Text>
          <Descriptions size="small" column={1} bordered style={{ marginTop: 8 }}>
            {Object.keys(g.data || {}).map((k) => (
              <Descriptions.Item key={k} label={fieldLabel(k)}>
                <span style={{ whiteSpace: 'pre-wrap', wordBreak: 'break-all' }}>
                  {formatCellValue(k, g.data[k], data)}
                </span>
              </Descriptions.Item>
            ))}
          </Descriptions>
        </div>
      ))}
      {Array.isArray(data) && (
        <pre style={{ fontSize: 12, whiteSpace: 'pre-wrap' }}>{JSON.stringify(data, null, 2)}</pre>
      )}
    </Space>
  );
}
