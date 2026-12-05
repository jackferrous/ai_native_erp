import { useEffect, useState } from 'react';
import { Avatar, Button, Dropdown, Layout, Menu, Result, Typography, message } from 'antd';
import {
  AppstoreOutlined, RobotOutlined, ShoppingCartOutlined, ToolOutlined, DatabaseOutlined,
  ShoppingOutlined, WalletOutlined, TeamOutlined, CustomerServiceOutlined, ApiOutlined,
  PartitionOutlined, BarChartOutlined, NotificationOutlined,
  CalendarOutlined, SafetyCertificateOutlined, LogoutOutlined, UserOutlined
} from '@ant-design/icons';
import type { MenuProps } from 'antd';
import LoginPage from './pages/LoginPage';
import { api, clearToken, getToken } from './api/client';
import { setAuth, canAny, type AuthState } from './utils/auth';
import AgentChat from './components/AgentChat';
import OverviewPage from './pages/OverviewPage';
import EventsPage from './pages/EventsPage';
import HardwarePage from './pages/HardwarePage';
import PipelinePage from './pages/PipelinePage';
import AnalyticsPage from './pages/AnalyticsPage';
import {
  SalesOrdersPage, SalesCustomersPage, SalesProductsPage,
  ProductionWorkordersPage, ProductionSalesProductsPage, ProductionMaterialProductsPage, ProductionLinesPage, ProductionIssuesPage,
  InventoryStockPage, InventoryInspectionsPage, InventoryInboundsPage, InventoryOutboundsPage, InventoryLogisticsPage,
  ProcurementOrdersPage, ProcurementCategoriesPage, ProcurementMaterialsPage,
  FinanceLedgerPage, FinanceArApPage,
  HrEmployeesPage, HrRolesPage,
  ServiceTicketsPage, ServiceTypesPage, ServiceReturnsPage
} from './pages/BusinessPages';
import InventoryLedgerPage from './pages/InventoryLedgerPage';
import ProductionPlanPage from './pages/ProductionPlanPage';
import CostAnalysisPage from './pages/CostAnalysisPage';
import {
  MesWorkorderBoardPage, MesProjectsPage, MesProductionTasksPage, MesWorkReportsPage,
  MesRoutingsPage, MesOperationsPage, MesOutsourcingPage, MesCostAllocationsPage,
  MesMachinesPage, MesShiftAssignmentsPage, MesDefectsPage, MesDailyReportsPage,
  MesOperationAttachmentsPage, MesAlertsPage, MesLineDashboardPage
} from './pages/MesPages';
import PermissionAdminPage from './pages/PermissionAdminPage';
import OptimizationPage from './pages/OptimizationPage';
import ScanLandingPage from './pages/ScanLandingPage';
import { openFactory } from './utils/factory';
import './styles.css';

const { Header, Sider, Content } = Layout;
const { Title } = Typography;

/** 菜单项附带 perm（权限资源前缀），渲染时按当前用户权限过滤。 */
type MenuItem = { key: string; label: string; icon?: React.ReactNode; perm?: string; children?: MenuItem[] };
const menuDefs: Array<{ type: string; label: string; children: MenuItem[] }> = [
  {
    type: 'group', label: '系统',
    children: [
      { key: 'overview', icon: <AppstoreOutlined />, label: '总览' },
      { key: 'copilot', icon: <RobotOutlined />, label: 'AI 助理' },
      { key: 'user-admin', icon: <TeamOutlined />, label: '用户管理', perm: 'system:user' },
      { key: 'permission-admin', icon: <SafetyCertificateOutlined />, label: '权限管理', perm: 'system' }
    ]
  },
  {
    type: 'group', label: '业务模块',
    children: [
      {
        key: 'grp-sales', icon: <ShoppingCartOutlined />, label: '销售',
        children: [
          { key: 'sales-orders', label: '销售订单', perm: 'sales:order' },
          { key: 'sales-customers', label: '客户主数据', perm: 'sales:customer' },
          { key: 'sales-products', label: '产品目录', perm: 'sales:product' }
        ]
      },
      {
        key: 'grp-production', icon: <ToolOutlined />, label: '生产',
        children: [
          { key: 'production-workorders', label: '生产工单 / 排产', perm: 'production:workorder' },
          { key: 'production-plan', label: '排产计划', perm: 'production:plan', icon: <CalendarOutlined /> },
          { key: 'production-sales-products', label: '销售产品', perm: 'production:line' },
          { key: 'production-material-products', label: '原料品', perm: 'production:line' },
          { key: 'production-lines', label: '产线 / 产品关联', perm: 'production:line' },
          { key: 'production-issues', label: '物料领用单', perm: 'production:workorder' },
          { key: 'production-cost-analysis', label: '造价分析', perm: 'production:workorder', icon: <WalletOutlined /> }
        ]
      },
      {
        key: 'grp-inventory', icon: <DatabaseOutlined />, label: '库存',
        children: [
          { key: 'inventory-ledger', label: '库存台账 (WMS)', perm: 'inventory:stock' },
          { key: 'inventory-stock', label: '库存台账（旧版）', perm: 'inventory:stock' },
          { key: 'inventory-inspections', label: '质检单', perm: 'inventory:quality' },
          { key: 'inventory-inbounds', label: '入库单', perm: 'inventory:quality' },
          { key: 'inventory-outbounds', label: '出库单', perm: 'inventory:outbound' },
          { key: 'inventory-logistics', label: '物流单', perm: 'inventory:stock' }
        ]
      },
      {
        key: 'grp-procurement', icon: <ShoppingOutlined />, label: '采购',
        children: [
          { key: 'procurement-orders', label: '采购订单', perm: 'procurement:order' },
          { key: 'procurement-categories', label: '采购分类', perm: 'procurement:category' },
          { key: 'procurement-materials', label: '生产物料', perm: 'procurement:order' }
        ]
      },
      {
        key: 'grp-finance', icon: <WalletOutlined />, label: '财务',
        children: [
          { key: 'finance-ledger', label: '借贷分录', perm: 'finance:ledger' },
          { key: 'finance-arap', label: '应收 / 应付 / 发票', perm: 'finance:arap' }
        ]
      },
      {
        key: 'grp-hr', icon: <TeamOutlined />, label: '人事',
        children: [
          { key: 'hr-employees', label: '员工绩效', perm: 'hr:employee' },
          { key: 'hr-roles', label: '角色', perm: 'system:role' }
        ]
      },
      {
        key: 'grp-service', icon: <CustomerServiceOutlined />, label: '客服',
        children: [
          { key: 'service-tickets', label: '客服工单', perm: 'service:ticket' },
          { key: 'service-types', label: '工单类型', perm: 'service:ticket' },
          { key: 'service-returns', label: '退货 Saga', perm: 'service:ticket' }
        ]
      }
    ]
  },
  {
    type: 'group', label: '生产执行 (MES)',
    children: [
      { key: 'mes-projects', icon: <AppstoreOutlined />, label: '项目管理', perm: 'mes:project' },
      { key: 'mes-daily-reports', icon: <CalendarOutlined />, label: '工作日报', perm: 'mes:shopfloor' },
      { key: 'mes-line-dashboard', icon: <BarChartOutlined />, label: '产线大屏', perm: 'mes:dashboard' },
      { key: 'mes-alerts', icon: <NotificationOutlined />, label: '预警中心', perm: 'mes:alert' },
      { key: 'data-production', icon: <DatabaseOutlined />, label: '数据生产', perm: 'analytics:view' },
      {
        key: 'grp-mes-production', icon: <ToolOutlined />, label: '生产管理',
        children: [
          { key: 'mes-workorders', label: '加工单看板', perm: 'mes:workorder' },
          { key: 'mes-production-tasks', label: '生产任务', perm: 'mes:task' },
          { key: 'mes-work-reports', label: '报工记录', perm: 'mes:report' },
          { key: 'mes-routings', label: '工艺路线', perm: 'mes:routing' },
          { key: 'mes-operations', label: '工序管理', perm: 'mes:routing' },
          { key: 'mes-outsourcing', label: '外协加工', perm: 'mes:shopfloor' },
          { key: 'mes-cost-allocations', label: '成本分摊', perm: 'mes:shopfloor' },
          { key: 'mes-machines', label: '机台管理', perm: 'mes:shopfloor' },
          { key: 'mes-shift-assignments', label: '岗位安排', perm: 'mes:shopfloor' },
          { key: 'mes-defects', label: '不良品', perm: 'mes:shopfloor' },
          { key: 'mes-operation-attachments', label: '工序附件', perm: 'mes:routing' }
        ]
      }
    ]
  },
  {
    type: 'group', label: 'AI Native',
    children: [
      { key: 'hardware', icon: <ApiOutlined />, label: '硬件接入', perm: 'hardware:device' },
      { key: 'pipeline', icon: <PartitionOutlined />, label: '流水线管理', perm: 'production:line' },
      { key: 'analytics', icon: <BarChartOutlined />, label: '数据飞轮', perm: 'analytics:view' },
      { key: 'events', icon: <NotificationOutlined />, label: '事件流', perm: 'analytics:view' },
      { key: 'optimization', icon: <SafetyCertificateOutlined />, label: '优化能力中心', perm: 'optimization:module' }
    ]
  }
];

/** 按权限把菜单定义转换为 antd Menu items。 */
function buildMenuItems(): MenuProps['items'] {
  const convert = (items: MenuItem[]): any[] => items
    .filter((it) => !it.perm || canAny(it.perm))
    .map((it) => {
      const node: any = { key: it.key, label: it.label, icon: it.icon };
      if (it.children) {
        const kids = convert(it.children);
        if (!kids.length) return null;
        node.children = kids;
      }
      return node;
    }).filter(Boolean);
  return menuDefs.map((g) => ({ type: g.type, label: g.label, children: convert(g.children) })) as MenuProps['items'];
}

const pageTitles: Record<string, string> = {
  overview: '系统总览', copilot: 'AI 助理',
  'sales-orders': '销售订单', 'sales-customers': '客户主数据', 'sales-products': '产品目录',
  'production-workorders': '生产工单 / 排产', 'production-sales-products': '销售产品', 'production-material-products': '原料品',
  'production-lines': '产线 / 产品关联', 'production-issues': '物料领用单', 'production-cost-analysis': '造价分析',
  'inventory-stock': '库存台账（旧版）', 'inventory-ledger': '库存台账 (WMS)', 'inventory-inspections': '质检单',
  'inventory-inbounds': '入库单', 'inventory-outbounds': '出库单', 'inventory-logistics': '物流单',
  'procurement-orders': '采购订单', 'procurement-categories': '采购分类', 'procurement-materials': '生产物料',
  'finance-ledger': '借贷分录', 'finance-arap': '应收 / 应付 / 发票',
  'hr-employees': '员工绩效', 'hr-roles': '角色',
  'service-tickets': '客服工单', 'service-types': '工单类型', 'service-returns': '退货 Saga',
  'production-plan': '排产计划', 'permission-admin': '权限管理', 'user-admin': '用户管理',
  'mes-projects': '项目管理', 'mes-daily-reports': '工作日报', 'mes-line-dashboard': '产线大屏',
  'mes-alerts': '预警中心', 'data-production': '数据生产', 'mes-workorders': '加工单看板',
  'mes-production-tasks': '生产任务', 'mes-work-reports': '报工记录',
  'mes-routings': '工艺路线', 'mes-operations': '工序管理', 'mes-outsourcing': '外协加工',
  'mes-cost-allocations': '成本分摊', 'mes-machines': '机台管理',
  'mes-shift-assignments': '岗位安排', 'mes-defects': '不良品', 'mes-operation-attachments': '工序附件',
  hardware: '硬件接入', pipeline: '流水线管理', analytics: '数据飞轮', events: '事件流',
  optimization: '优化能力中心',
  scan: '扫码跳转中',
  login: '登录'
};

/** 兼容旧 hash（如 #/sales → 销售订单） */
/** MES 生产管理二级菜单下的页面，打开时需要同时展开父级与子级。 */
const mesProductionKeys = new Set([
  'mes-workorders', 'mes-production-tasks', 'mes-work-reports', 'mes-routings', 'mes-operations',
  'mes-outsourcing', 'mes-cost-allocations', 'mes-machines', 'mes-shift-assignments',
  'mes-defects', 'mes-operation-attachments'
]);

const menuGroupPrefixes = new Set(['sales', 'production', 'inventory', 'procurement', 'finance', 'hr', 'service']);

function menuGroupsFor(key: string): string[] {
  // 生产执行 (MES) 是分组标题而非可展开菜单；只展开真实存在的「生产管理」父菜单。
  if (key.startsWith('mes-')) {
    return mesProductionKeys.has(key) ? ['grp-mes-production'] : [];
  }
  const prefix = key.split('-')[0];
  return menuGroupPrefixes.has(prefix) ? [`grp-${prefix}`] : [];
}

/** 菜单可见性与直接 URL 访问使用同一套权限口径，避免隐藏菜单但仍可打开页面。 */
function allowedPageKeys(): Set<string> {
  const out = new Set<string>(['overview', 'copilot', 'login', 'scan']);
  const walk = (items: MenuItem[]) => {
    items.forEach((it) => {
      if (it.perm && !canAny(it.perm)) return;
      out.add(it.key);
      if (it.children) walk(it.children);
    });
  };
  menuDefs.forEach((g) => walk(g.children));
  return out;
}

const legacyMap: Record<string, string> = {
  sales: 'sales-orders', production: 'production-workorders', inventory: 'inventory-stock',
  procurement: 'procurement-orders', finance: 'finance-ledger', hr: 'hr-employees',
  service: 'service-tickets'
};

function Page({ current }: { current: string }) {
  switch (current) {
    case 'copilot': return <AgentChat />;
    case 'sales-orders': return <SalesOrdersPage />;
    case 'sales-customers': return <SalesCustomersPage />;
    case 'sales-products': return <SalesProductsPage />;
    case 'production-workorders': return <ProductionWorkordersPage />;
    case 'production-sales-products': return <ProductionSalesProductsPage />;
    case 'production-material-products': return <ProductionMaterialProductsPage />;
    case 'production-lines': return <ProductionLinesPage />;
    case 'production-issues': return <ProductionIssuesPage />;
    case 'production-cost-analysis': return <CostAnalysisPage />;
    case 'inventory-stock': return <InventoryStockPage />;
    case 'inventory-ledger': return <InventoryLedgerPage />;
    case 'inventory-inspections': return <InventoryInspectionsPage />;
    case 'inventory-inbounds': return <InventoryInboundsPage />;
    case 'inventory-outbounds': return <InventoryOutboundsPage />;
    case 'inventory-logistics': return <InventoryLogisticsPage />;
    case 'procurement-orders': return <ProcurementOrdersPage />;
    case 'procurement-categories': return <ProcurementCategoriesPage />;
    case 'procurement-materials': return <ProcurementMaterialsPage />;
    case 'finance-ledger': return <FinanceLedgerPage />;
    case 'finance-arap': return <FinanceArApPage />;
    case 'production-plan': return <ProductionPlanPage />;
    case 'permission-admin': return <PermissionAdminPage />;
    case 'user-admin': return <PermissionAdminPage />;
    case 'mes-projects': return <MesProjectsPage />;
    case 'mes-daily-reports': return <MesDailyReportsPage />;
    case 'mes-line-dashboard': return <MesLineDashboardPage />;
    case 'mes-alerts': return <MesAlertsPage />;
    case 'data-production': return <AnalyticsPage />;
    case 'mes-workorders': return <MesWorkorderBoardPage />;
    case 'mes-production-tasks': return <MesProductionTasksPage />;
    case 'mes-work-reports': return <MesWorkReportsPage />;
    case 'mes-routings': return <MesRoutingsPage />;
    case 'mes-operations': return <MesOperationsPage />;
    case 'mes-outsourcing': return <MesOutsourcingPage />;
    case 'mes-cost-allocations': return <MesCostAllocationsPage />;
    case 'mes-machines': return <MesMachinesPage />;
    case 'mes-shift-assignments': return <MesShiftAssignmentsPage />;
    case 'mes-defects': return <MesDefectsPage />;
    case 'mes-operation-attachments': return <MesOperationAttachmentsPage />;
    case 'hr-employees': return <HrEmployeesPage />;
    case 'hr-roles': return <HrRolesPage />;
    case 'service-tickets': return <ServiceTicketsPage />;
    case 'service-types': return <ServiceTypesPage />;
    case 'service-returns': return <ServiceReturnsPage />;
    case 'hardware': return <HardwarePage />;
    case 'pipeline': return <PipelinePage />;
    case 'analytics': return <AnalyticsPage />;
    case 'events': return <EventsPage />;
    case 'optimization': return <OptimizationPage />;
    case 'scan': return <ScanLandingPage />;
    default: return <OverviewPage />;
  }
}

export default function App() {
  const readHash = () => {
    // hash 形如 #/inventory-inspections?open=INS001&code=EAI%3AINS%3AINS001
    // 只取路径部分作为页面 key，忽略 query，避免整体被当成 key 而回退到首页
    const raw = window.location.hash.replace(/^#\/?/, '');
    const key = raw.split('?')[0];
    const resolved = legacyMap[key] || key;
    return resolved && resolved in pageTitles ? resolved : 'overview';
  };
  const [current, setCurrent] = useState(readHash);
  const [authReady, setAuthReady] = useState(false);
  const [loggedIn, setLoggedIn] = useState(() => !!getToken());
  const [authState, setAuthState] = useState<AuthState | null>(null);
  const [openKeys, setOpenKeys] = useState<string[]>(() => menuGroupsFor(readHash()));
  const [siderCollapsed, setSiderCollapsed] = useState(() => typeof window !== 'undefined' && window.innerWidth < 992);

  useEffect(() => {
    const syncSider = () => setSiderCollapsed(window.innerWidth < 992);
    syncSider();
    window.addEventListener('resize', syncSider);
    return () => window.removeEventListener('resize', syncSider);
  }, []);

  /** 加载当前用户与权限，写入全局缓存。 */
  const loadAuth = () => {
    return api.get('/auth/permissions').then((r: any) => {
      const s: AuthState = {
        user: r.data.user,
        permissions: r.data.permissions || [],
        is_admin: !!r.data.is_admin
      };
      setAuth(s);
      setAuthState(s);
      setLoggedIn(true);
      setAuthReady(true);
    });
  };

  useEffect(() => {
    if (!getToken()) { setAuthReady(true); return; }
    loadAuth().catch(() => {
      clearToken();
      setLoggedIn(false);
      setAuthReady(true);
    });
  }, []);

  useEffect(() => {
    const onHashChange = () => {
      const key = readHash();
      setCurrent(key);
      const groups = menuGroupsFor(key);
      if (groups.length) {
        setOpenKeys((prev) => {
          const next = new Set(prev);
          groups.forEach((g) => next.add(g));
          return Array.from(next);
        });
      }
    };
    window.addEventListener('hashchange', onHashChange);
    return () => window.removeEventListener('hashchange', onHashChange);
  }, []);

  const select = (key: string) => {
    window.location.hash = `/${key}`;
    setCurrent(key);
  };

  if (!authReady) return <div style={{ padding: 48, textAlign: 'center' }}>加载中…</div>;

  if (!loggedIn) {
    return <LoginPage onSuccess={() => {
      loadAuth().catch(() => message.error('权限加载失败'));
    }} />;
  }

  const user = authState?.user;
  const pageAllowed = allowedPageKeys().has(current);
  const userMenu: MenuProps['items'] = [
    { key: 'profile', icon: <UserOutlined />, label: `${user?.real_name || '用户'}（${authState?.is_admin ? '管理员' : user?.role_code || ''}）`, disabled: true },
    { type: 'divider' },
    { key: 'logout', icon: <LogoutOutlined />, label: '退出登录' }
  ];

  return (
    <Layout className="app-shell">
      <Sider
        theme="light"
        width={248}
        collapsedWidth={72}
        breakpoint="lg"
        collapsed={siderCollapsed}
        onBreakpoint={setSiderCollapsed}
        className="app-sider"
      >
        <div className="app-logo">
          <div className="app-logo-mark">AI</div>
          <div className="app-logo-text">
            <div className="app-logo-title">AI Native ERP</div>
            <span className="app-logo-subtitle">Agent-first Console</span>
          </div>
        </div>
        <Menu
          mode="inline"
          items={buildMenuItems()}
          selectedKeys={[current]}
          openKeys={openKeys}
          onOpenChange={(keys) => setOpenKeys(keys as string[])}
          onClick={({ key }) => select(key)}
        />
      </Sider>
      <Layout>
        <Header className="app-header">
          <div className="header-title">
            <span className="header-eyebrow">AI NATIVE ERP</span>
            <Title level={4}>{pageTitles[current]}</Title>
          </div>
          <div className="header-actions">
            <span className="header-pill"><span className="status-dot" />系统运行正常</span>
            <Button size="small" icon={<AppstoreOutlined />} onClick={() => openFactory()}>数字孪生工厂</Button>
            <Dropdown menu={{
              items: userMenu,
              onClick: ({ key }) => {
                if (key === 'logout') {
                  api.post('/auth/logout', { token: getToken() }).catch(() => undefined);
                  clearToken();
                  setAuth(null);
                  setLoggedIn(false);
                  window.location.hash = '/overview';
                }
              }
            }}>
              <div className="header-user">
                <Avatar style={{ background: 'linear-gradient(135deg,#0a84ff,#0066cc)', cursor: 'pointer' }}>
                  {(user?.real_name || 'U').slice(0, 1)}
                </Avatar>
                <div className="header-user-meta">
                  <span className="header-user-name">{user?.real_name || '用户'}</span>
                  <span className="header-user-role">{authState?.is_admin ? '系统管理员' : user?.role_code || '当前用户'}</span>
                </div>
              </div>
            </Dropdown>
          </div>
        </Header>
        <Content className="app-content">
          <div className="page-container">
            {pageAllowed ? <Page current={current} /> : (
              <Result
                status="403"
                title="无访问权限"
                subTitle={`当前账号无法打开「${pageTitles[current] || current}」。如需访问，请联系管理员分配权限。`}
                extra={<Button type="primary" onClick={() => select('overview')}>返回总览</Button>}
              />
            )}
          </div>
        </Content>
      </Layout>
    </Layout>
  );
}
