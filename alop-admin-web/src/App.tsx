import React, { Suspense, useCallback, useEffect, useMemo, useState } from 'react';
import { App as AntApp, ConfigProvider, Spin, Watermark, theme } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import {
  Bell,
  Buildings,
  ChartBar,
  CheckCircle,
  CreditCard,
  FileText,
  Graph,
  Handshake,
  HouseLine,
  Invoice,
  Moon,
  PlugsConnected,
  Receipt,
  ShieldCheck,
  SignOut,
  Sun,
  TreeStructure,
  UsersThree,
  Wrench,
} from '@phosphor-icons/react';
import { logout, switchTenant, type CurrentUserView, type LoginResponse, type MembershipView } from '@/api/auth';
import { organizationApi } from '@/api/operations';
import { UNAUTHORIZED_EVENT, getAuthToken, getSelectedTenantId, setSession } from '@/api/client';
import { LazyChunkErrorBoundary } from '@/components/LazyChunkErrorBoundary';
import { LifecycleProgressBar, type LifecycleStepItem } from '@/components/LifecycleProgressBar';
import { NAV_CONFIG, type TabKey } from '@/config/navigation';
import { LoginPage } from '@/features/iam/LoginPage';
import { PermissionProvider, usePermissions } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

const AgreementConsole = React.lazy(() =>
  import('@/features/agreement/AgreementConsole').then((m) => ({ default: m.AgreementConsole })),
);
const ApprovalCenterConsole = React.lazy(() =>
  import('@/features/approval/ApprovalCenterConsole').then((m) => ({ default: m.ApprovalCenterConsole })),
);
const ApOwnerConsole = React.lazy(() =>
  import('@/features/ap/ApOwnerConsole').then((m) => ({ default: m.ApOwnerConsole })),
);
const AssetDashboard = React.lazy(() =>
  import('@/features/asset/AssetDashboard').then((m) => ({ default: m.AssetDashboard })),
);
const CrmReservationConsole = React.lazy(() =>
  import('@/features/crm/CrmReservationConsole').then((m) => ({ default: m.CrmReservationConsole })),
);
const ListingDataDashboard = React.lazy(() =>
  import('@/features/dashboard/ListingDataDashboard').then((m) => ({ default: m.ListingDataDashboard })),
);
const FinanceConsole = React.lazy(() =>
  import('@/features/finance/FinanceConsole').then((m) => ({ default: m.FinanceConsole })),
);
const RbacConsole = React.lazy(() =>
  import('@/features/iam/RbacConsole').then((m) => ({ default: m.RbacConsole })),
);
const InvoiceTaxConsole = React.lazy(() =>
  import('@/features/invoice/InvoiceTaxConsole').then((m) => ({ default: m.InvoiceTaxConsole })),
);
const IntegrationFileConsole = React.lazy(() =>
  import('@/features/integration/IntegrationFileConsole').then((m) => ({
    default: m.IntegrationFileConsole,
  })),
);
const GovernanceConsole = React.lazy(() =>
  import('@/features/governance/GovernanceConsole').then((m) => ({
    default: m.GovernanceConsole,
  })),
);
const NotificationTenantConsole = React.lazy(() =>
  import('@/features/notification/NotificationTenantConsole').then((m) => ({ default: m.NotificationTenantConsole })),
);
const OperationsConsole = React.lazy(() =>
  import('@/features/operations/OperationsConsole').then((m) => ({ default: m.OperationsConsole })),
);
const OrganizationConsole = React.lazy(() =>
  import('@/features/organization/OrganizationConsole').then((m) => ({ default: m.OrganizationConsole })),
);
const PaymentRefundConsole = React.lazy(() =>
  import('@/features/payment/PaymentRefundConsole').then((m) => ({ default: m.PaymentRefundConsole })),
);
const SalesPresaleConsole = React.lazy(() =>
  import('@/features/sales/SalesPresaleConsole').then((m) => ({ default: m.SalesPresaleConsole })),
);

const TAB_ICONS: Record<TabKey, React.ReactNode> = {
  dashboard: <ChartBar size={16} />,
  approval: <CheckCircle size={16} />,
  asset: <Buildings size={16} />,
  crm: <UsersThree size={16} />,
  agreement: <FileText size={16} />,
  sales: <HouseLine size={16} />,
  finance: <Receipt size={16} />,
  payment: <CreditCard size={16} />,
  invoice: <Invoice size={16} />,
  ap: <Handshake size={16} />,
  notification: <Bell size={16} />,
  org: <TreeStructure size={16} />,
  rbac: <ShieldCheck size={16} />,
  ops: <Wrench size={16} />,
  'integration-file': <PlugsConnected size={16} />,
  governance: <Graph size={16} />,
};

interface WorkspaceShellProps {
  activeTenantId: number | null;
  memberships: MembershipView[];
  darkMode: boolean;
  onToggleTheme: () => void;
  onSwitchTenant: (tenantId: number) => void;
  onLogout: () => void;
}

const WorkspaceShell: React.FC<WorkspaceShellProps> = ({
  activeTenantId,
  memberships,
  darkMode,
  onToggleTheme,
  onSwitchTenant,
  onLogout,
}) => {
  const [tab, setTab] = useState<TabKey>('asset');
  const [watermarkLines, setWatermarkLines] = useState<string[]>([]);
  const flow = useLeasingFlowStore();
  const { currentUser, permissions, loaded: permsLoaded, hasAnyPermission } = usePermissions();

  useEffect(() => {
    if (!permsLoaded) return;
    let cancelled = false;
    organizationApi
      .getMyDepartments()
      .catch(() => [])
      .then((depts) => {
        if (cancelled) return;
        const displayName = currentUser?.displayName?.trim() || currentUser?.username?.trim() || '';
        const username = currentUser?.username?.trim() || '';
        const sortedDepts = Array.isArray(depts)
          ? [...depts].sort((a, b) => Number(Boolean(b.isPrimary)) - Number(Boolean(a.isPrimary)))
          : [];
        const deptLabel =
          sortedDepts.length > 0
            ? sortedDepts.map((d) => d.orgName).filter(Boolean).join(' / ')
            : activeTenantId
              ? `租户 #${activeTenantId}`
              : '未分配部门';
        const today = new Date().toISOString().slice(0, 10);
        const line1 = displayName ? `${deptLabel} · ${displayName}` : deptLabel;
        const line2 = username ? `${username} · ${today}` : today;
        setWatermarkLines([line1, line2]);
      });
    return () => {
      cancelled = true;
    };
  }, [activeTenantId, currentUser, permsLoaded]);

  const visibleGroups = useMemo(() => {
    if (!permsLoaded) {
      return [];
    }
    return NAV_CONFIG.map((g) => ({
      group: g.group,
      items: g.items.filter((item) => hasAnyPermission(item.requiredPermissions)),
    })).filter((g) => g.items.length > 0);
  }, [permsLoaded, hasAnyPermission]);

  const visibleItems = useMemo(
    () => visibleGroups.flatMap((g) => g.items.map((item) => ({ ...item, group: g.group }))),
    [visibleGroups],
  );

  const resolvedTab: TabKey | null = useMemo(() => {
    if (!permsLoaded || visibleItems.length === 0) return null;
    return visibleItems.some((n) => n.key === tab) ? tab : visibleItems[0].key;
  }, [permsLoaded, visibleItems, tab]);

  useEffect(() => {
    if (resolvedTab && resolvedTab !== tab) {
      setTab(resolvedTab);
    }
  }, [resolvedTab, tab]);

  const currentNav =
    visibleItems.find((n) => n.key === resolvedTab) ?? {
      key: resolvedTab ?? tab,
      group: '工作台',
      label: permsLoaded ? '无可用菜单' : '加载中',
      requiredPermissions: [],
      description: '',
    };

  const leasingOverviewSteps: LifecycleStepItem[] = [
    {
      key: 'asset',
      label: '资产上架',
      caption: flow.assetCode ? `${flow.assetCode} (${flow.assetStatus || '草稿'})` : '录入楼栋并激活',
      state:
        flow.assetStatus === 'ACTIVE'
          ? 'done'
          : flow.assetStatus === 'DRAFT' || tab === 'asset'
            ? 'active'
            : 'pending',
      onClick: () => setTab('asset'),
    },
    {
      key: 'listing',
      label: '挂网招租',
      caption: flow.resourceCode ? flow.resourceCode : '拆分可租房源单元',
      state: flow.resourceUnitId
        ? 'done'
        : flow.assetStatus === 'ACTIVE'
          ? 'active'
          : 'pending',
      onClick: () => setTab('asset'),
    },
    {
      key: 'crm',
      label: 'CRM 招商',
      caption: flow.customerId ? `客户 #${flow.customerId}` : flow.leadNo || '线索建档与报价',
      state: flow.customerId
        ? 'done'
        : flow.leadNo || (flow.resourceUnitId && tab === 'crm')
          ? 'active'
          : 'pending',
      onClick: () => setTab('crm'),
    },
    {
      key: 'reservation',
      label: '排期锁房',
      caption: flow.reservationNo || '防超卖档期预占',
      state:
        flow.reservationStatus === 'CANCELLED'
          ? 'error'
          : flow.reservationStatus === 'CONFIRMED' || flow.reservationStatus === 'CONVERTED'
            ? 'done'
            : flow.reservationStatus === 'HELD'
              ? 'active'
              : 'pending',
      onClick: () => setTab('crm'),
    },
    {
      key: 'agreement',
      label: '签订合同',
      caption: flow.agreementNo || '审批签署与账单履约',
      state:
        flow.agreementStatus === 'TERMINATED'
          ? 'error'
          : flow.agreementStatus === 'SIGNED' ||
              flow.agreementStatus === 'EFFECTIVE' ||
              flow.agreementStatus === 'CLOSED'
            ? 'done'
            : flow.agreementStatus === 'DRAFT' || flow.agreementStatus === 'APPROVING'
              ? 'active'
              : 'pending',
      onClick: () => setTab('agreement'),
    },
  ];

  return (
    <Watermark
      content={watermarkLines}
      zIndex={1200}
      rotate={-22}
      gap={[160, 120]}
      font={{
        color: darkMode ? 'rgba(226, 232, 240, 0.095)' : 'rgba(15, 23, 42, 0.09)',
        fontSize: 14,
        fontWeight: 500,
      }}
    >
      <div className="alop-workspace-shell">
      <aside className="alop-sidebar" aria-label="主业务导航">
        <div className="alop-sidebar-brand">
          <span className="alop-brand-mark" aria-hidden="true">
            <Buildings size={17} weight="duotone" />
          </span>
          <div>
            <div className="alop-sidebar-brand-name">ALOP 资管云</div>
            <span className="alop-sidebar-brand-sub">商业地产与租赁运营</span>
          </div>
        </div>

        <div className="alop-sidebar-scroll">
          {visibleGroups.map((group) => (
            <div key={group.group}>
              <div className="alop-nav-group-title">{group.group}</div>
              <div className="alop-nav-group-items">
                {group.items.map((item) => (
                  <button
                    key={item.key}
                    type="button"
                    onClick={() => setTab(item.key)}
                    aria-current={resolvedTab === item.key ? 'page' : undefined}
                    className={`alop-side-btn${resolvedTab === item.key ? ' is-active' : ''}`}
                  >
                    <span aria-hidden="true" style={{ display: 'inline-flex', alignItems: 'center' }}>
                      {TAB_ICONS[item.key]}
                    </span>
                    <span>{item.label}</span>
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>

        <div className="alop-sidebar-foot">
          <span>租户 #{activeTenantId ?? '-'}</span>
          <span title="当前账号已授权功能权限数">{permissions.size} 权限 · V7.0</span>
        </div>
      </aside>

      <div className="alop-content-column">
        <header className="alop-topbar">
          <div className="alop-topbar-title">
            <span className="alop-topbar-crumb">{currentNav.group} /</span>
            <span className="alop-topbar-page">{currentNav.label}</span>
          </div>

          <div className="alop-topbar-actions">
            {memberships.length > 0 && (
              <select
                className="alop-tenant-select"
                aria-label="切换租户"
                value={activeTenantId ?? ''}
                onChange={(e) => onSwitchTenant(Number(e.target.value))}
              >
                {memberships.map((m) => (
                  <option key={m.tenantId} value={m.tenantId}>
                    {m.tenantName} ({m.tenantCode})
                  </option>
                ))}
              </select>
            )}
            <button
              type="button"
              className="alop-btn-ghost"
              onClick={onToggleTheme}
              aria-label="切换明暗主题"
            >
              {darkMode ? <Sun size={15} /> : <Moon size={15} />}
            </button>
            <button type="button" className="alop-btn-ghost" onClick={onLogout}>
              <SignOut size={15} />
              <span>退出</span>
            </button>
          </div>
        </header>

        <main className="alop-main">
          {!permsLoaded ? (
            <div style={{ display: 'flex', justifyContent: 'center', padding: 80 }}>
              <Spin tip="正在加载权限与工作台..." />
            </div>
          ) : !resolvedTab ? (
            <div className="alop-panel" style={{ textAlign: 'center', padding: 48 }}>
              当前账号暂无可访问菜单，请联系租户管理员分配角色权限。
            </div>
          ) : (
            <>
              {(resolvedTab === 'asset' || resolvedTab === 'crm' || resolvedTab === 'agreement') && (
                <LifecycleProgressBar
                  title="房源招租与签约全链路推进进度"
                  steps={leasingOverviewSteps}
                />
              )}
              <LazyChunkErrorBoundary resetKey={resolvedTab}>
                <Suspense
                  fallback={
                    <div style={{ display: 'flex', justifyContent: 'center', padding: 64 }}>
                      <Spin tip="模块加载中..." />
                    </div>
                  }
                >
                  {resolvedTab === 'dashboard' && <ListingDataDashboard />}
                  {resolvedTab === 'approval' && <ApprovalCenterConsole />}
                  {resolvedTab === 'asset' && <AssetDashboard onNavigateCrm={() => setTab('crm')} />}
                  {resolvedTab === 'crm' && <CrmReservationConsole onNavigateAgreement={() => setTab('agreement')} />}
                  {resolvedTab === 'agreement' && <AgreementConsole />}
                  {resolvedTab === 'sales' && <SalesPresaleConsole />}
                  {resolvedTab === 'finance' && <FinanceConsole />}
                  {resolvedTab === 'payment' && <PaymentRefundConsole />}
                  {resolvedTab === 'invoice' && <InvoiceTaxConsole />}
                  {resolvedTab === 'ap' && <ApOwnerConsole />}
                  {resolvedTab === 'notification' && <NotificationTenantConsole />}
                  {resolvedTab === 'org' && <OrganizationConsole />}
                  {resolvedTab === 'rbac' && <RbacConsole />}
                  {resolvedTab === 'ops' && <OperationsConsole onNavigateTab={setTab} />}
                  {resolvedTab === 'integration-file' && <IntegrationFileConsole />}
                  {resolvedTab === 'governance' && <GovernanceConsole />}
                </Suspense>
              </LazyChunkErrorBoundary>
            </>
          )}
        </main>
      </div>
      </div>
    </Watermark>
  );
};

export const App: React.FC = () => {
  const [token, setToken] = useState<string | null>(getAuthToken());
  const [memberships, setMemberships] = useState<MembershipView[]>([]);
  const [activeTenantId, setActiveTenantId] = useState<number | null>(getSelectedTenantId());
  const [darkMode, setDarkMode] = useState<boolean>(() => {
    if (typeof window === 'undefined') return false;
    const saved = window.localStorage.getItem('alop_theme');
    if (saved === 'dark') return true;
    if (saved === 'light') return false;
    return window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false;
  });
  const flow = useLeasingFlowStore();

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', darkMode ? 'dark' : 'light');
    window.localStorage.setItem('alop_theme', darkMode ? 'dark' : 'light');
  }, [darkMode]);

  const handleUserLoaded = useCallback((user: CurrentUserView | null) => {
    if (user?.memberships && user.memberships.length > 0) {
      setMemberships(user.memberships);
    }
  }, []);

  const handleLoginSuccess = (res: LoginResponse) => {
    setToken(res.token);
    setMemberships(res.memberships);
    const active = res.memberships.find((m) => m.isDefault) ?? res.memberships[0];
    if (active) {
      setActiveTenantId(active.tenantId);
      setSession(res.token, active.tenantId);
    }
  };

  const handleSwitchTenant = async (tenantId: number) => {
    const res = await switchTenant(tenantId);
    setToken(res.token);
    setMemberships(res.memberships);
    setActiveTenantId(tenantId);
    flow.resetFlow();
  };

  useEffect(() => {
    const onUnauthorized = () => {
      setToken(null);
      setMemberships([]);
      setActiveTenantId(null);
      flow.resetFlow();
    };
    window.addEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
  }, [flow]);

  const handleLogout = async () => {
    try {
      await logout();
    } catch {
      // Expired token should still clear client state and return to login.
    } finally {
      setToken(null);
      setMemberships([]);
      setActiveTenantId(null);
      flow.resetFlow();
    }
  };

  const antTheme = {
    algorithm: darkMode ? theme.darkAlgorithm : theme.defaultAlgorithm,
    token: {
      colorPrimary: darkMode ? '#14b8a6' : '#0f766e',
      colorInfo: darkMode ? '#38bdf8' : '#0369a1',
      colorSuccess: darkMode ? '#14b8a6' : '#0f766e',
      colorWarning: '#d97706',
      colorError: darkMode ? '#f87171' : '#dc2626',
      borderRadius: 8,
      fontFamily:
        '"IBM Plex Sans", "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif',
    },
  };

  if (!token) {
    return (
      <ConfigProvider locale={zhCN} theme={antTheme}>
        <AntApp>
          <LoginPage
            onSuccess={handleLoginSuccess}
            darkMode={darkMode}
            onToggleTheme={() => setDarkMode((v) => !v)}
          />
        </AntApp>
      </ConfigProvider>
    );
  }

  return (
    <ConfigProvider locale={zhCN} theme={antTheme}>
      <AntApp>
        <PermissionProvider token={token} tenantId={activeTenantId} onUserLoaded={handleUserLoaded}>
          <WorkspaceShell
            activeTenantId={activeTenantId}
            memberships={memberships}
            darkMode={darkMode}
            onToggleTheme={() => setDarkMode((v) => !v)}
            onSwitchTenant={handleSwitchTenant}
            onLogout={handleLogout}
          />
        </PermissionProvider>
      </AntApp>
    </ConfigProvider>
  );
};

export default App;
