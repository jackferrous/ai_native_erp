import { useEffect, useState } from 'react';
import { Button, Result, Spin, Typography } from 'antd';
import { api } from '../api/client';

const { Text } = Typography;

/** 类型 → 单据页面 key（与后端 QrCodeService.PAGE_ROUTE 保持一致）。 */
const TYPE_PAGE: Record<string, string> = {
  INS: 'inventory-inspections',
  INB: 'inventory-inbounds',
  LOG: 'inventory-logistics',
  MISS: 'production-issues',
  PO: 'procurement-orders',
  WO: 'production-workorders',
  SO: 'sales-orders',
  ITEM: 'inventory-stock',
  LOC: 'inventory-stock'
};

/**
 * 扫码落地页（兼容旧二维码 #/scan?code=EAI:...）。
 * 解析 code 后二次跳转到对应单据页面并带 open 参数自动打开详情。
 * 新二维码已直接指向单据页面，正常不会经过这里；此页保证历史打印的旧码不跳首页。
 */
export default function ScanLandingPage() {
  const [error, setError] = useState('');

  useEffect(() => {
    const h = window.location.hash || '';
    const q = h.indexOf('?');
    let code = '';
    if (q >= 0) code = new URLSearchParams(h.slice(q + 1)).get('code') || '';
    try { code = decodeURIComponent(code); } catch { /* ignore */ }
    if (!code) {
      setError('二维码缺少 code 参数');
      return;
    }
    api.post('/scan/resolve', { code }).then((r: any) => {
      const type = String(r.data?.parsed?.type || '').toUpperCase();
      const id = String(r.data?.parsed?.id || '');
      const page = TYPE_PAGE[type];
      if (!page) {
        setError('未知二维码类型：' + type + '（无法定位单据页面）');
        return;
      }
      window.location.hash = `#/${page}?open=${encodeURIComponent(id)}&code=${encodeURIComponent(code)}`;
    }).catch((e: any) => setError(e?.message || '二维码解析失败'));
  }, []);

  if (error) {
    return (
      <Result
        status="error"
        title="二维码跳转失败"
        subTitle={error}
        extra={<Button type="primary" onClick={() => { window.location.hash = '#/overview'; }}>返回首页</Button>}
      >
        <Text type="secondary">请确认二维码内容正确，或直接用小程序扫码作业。</Text>
      </Result>
    );
  }

  return (
    <div style={{ textAlign: 'center', paddingTop: 120 }}>
      <Spin size="large" />
      <div style={{ marginTop: 16, color: '#68758a' }}>正在定位单据页面…</div>
    </div>
  );
}
