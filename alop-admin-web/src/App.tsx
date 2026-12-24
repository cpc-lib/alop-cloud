import React, { useEffect, useState } from 'react';
import { ConfigProvider, theme } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import {
  Bell,
  Buildings,
  ChartBar,
  CreditCard,
  FileText,
  Handshake,
  HouseLine,
  Invoice,
  Moon,
  Receipt,
  ShieldCheck,
  SignOut,
  Sun,
  TreeStructure,
  UsersThree,
  Wrench,
} from '@phosphor-icons/react';
import { fetchCurrentUser, logout, switchTenant, type LoginResponse, type MembershipView } from '@/api/auth';
import { getAuthToken, getSelectedTenantId, setSession } from '@/api/client';
import { LifecycleProgressBar, type LifecycleStepItem } from '@/components/LifecycleProgressBar';
import { AgreementConsole } from '@/features/agreement/AgreementConsole';
import { ApOwnerConsole } from '@/features/ap/ApOwnerConsole';
import { AssetDashboard } from '@/features/asset/AssetDashboard';
import { CrmReservationConsole } from '@/features/crm/CrmReservationConsole';
import { ListingDataDashboard } from '@/features/dashboard/ListingDataDashboard';
import { FinanceConsole } from '@/features/finance/FinanceConsole';
import { LoginPage } from '@/features/iam/LoginPage';
import { RbacConsole } from '@/features/iam/RbacConsole';
import { InvoiceTaxConsole } from '@/features/invoice/InvoiceTaxConsole';
import { NotificationTenantConsole } from '@/features/notification/NotificationTenantConsole';
import { OperationsConsole } from '@/features/operations/OperationsConsole';
import { OrganizationConsole } from '@/features/organization/OrganizationConsole';
import { PaymentRefundConsole } from '@/features/payment/PaymentRefundConsole';
import { SalesPresaleConsole } from '@/features/sales/SalesPresaleConsole';
import { PermissionProvider } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

type TabKey =
  | 'dashboard'
  | 'asset'
  | 'crm'
  | 'agreement'
  | 'sales'
  | 'finance'
  | 'payment'
  | 'invoice'
  | 'ap'
  | 'notification'
  | 'org'
  | 'rbac'
  | 'ops';

interface NavGroup {
  group: string;
  items: Array<{ key: TabKey; label: string; icon: React.ReactNode }>;
}

const NAV_GROUPS: NavGroup[] = [
  {
    group: '资产与招商',
    items: [
      { key: 'dashboard', label: '数据大屏', icon: <ChartBar size={16} /> },
      { key: 'asset', label: '资产与房源', icon: <Buildings size={16} /> },
      { key: 'crm', label: 'CRM 与预订', icon: <UsersThree size={16} /> },
      { key: 'agreement', label: '合同与履约', icon: <FileText size={16} /> },
      { key: 'sales', label: '预售与销售', icon: <HouseLine size={16} /> },
    ],
  },
  {
    group: '财务与结算',
    items: [
      { key: 'finance', label: '账单与核销', icon: <Receipt size={16} /> },
      { key: 'payment', label: '支付与退款', icon: <CreditCard size={16} /> },
      { key: 'invoice', label: '发票与税务', icon: <Invoice size={16} /> },
      { key: 'ap', label: '应付与业主', icon: <Handshake size={16} /> },
    ],
  },
  {
    group: '组织与治理',
    items: [
      { key: 'notification', label: '通知与租户', icon: <Bell size={16} /> },
      { key: 'org', label: '组织与数据域', icon: <TreeStructure size={16} /> },
      { key: 'rbac', label: '用户与角色', icon: <ShieldCheck size={16} /> },
      { key: 'ops', label: '工单与检索', icon: <Wrench size={16} /> },
    ],
  },
];

const ALL_NAV_ITEMS = NAV_GROUPS.flatMap((g) => g.items.map((item) => ({ ...item, group: g.group })));

export const App: React.FC = () => {
  const [token, setToken] = useState<string | null>(getAuthToken());
  const [memberships, setMemberships] = useState<MembershipView[]>([]);
  const [activeTenantId, setActiveTenantId] = useState<number | null>(getSelectedTenantId());
  const [tab, setTab] = useState<TabKey>('asset');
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

  useEffect(() => {
    if (!token || memberships.length > 0) return;
    fetchCurrentUser()
      .then((u) => setMemberships(u.memberships ?? []))
      .catch(() => {});
  }, [token, memberships.length]);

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

  const handleLogout = async () => {
    await logout();
    setToken(null);
    setMemberships([]);
    setActiveTenantId(null);
    flow.resetFlow();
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

  const currentNav = ALL_NAV_ITEMS.find((n) => n.key === tab) ?? ALL_NAV_ITEMS[0];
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
        <LoginPage
          onSuccess={handleLoginSuccess}
          darkMode={darkMode}
          onToggleTheme={() => setDarkMode((v) => !v)}
        />
      </ConfigProvider>
    );
  }

  return (
    <ConfigProvider locale={zhCN} theme={antTheme}>
      <PermissionProvider token={token} tenantId={activeTenantId}>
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
              {NAV_GROUPS.map((group) => (
                <div key={group.group}>
                  <div className="alop-nav-group-title">{group.group}</div>
                  <div className="alop-nav-group-items">
                    {group.items.map((item) => (
                      <button
                        key={item.key}
                        type="button"
                        onClick={() => setTab(item.key)}
                        aria-current={tab === item.key ? 'page' : undefined}
                        className={`alop-side-btn${tab === item.key ? ' is-active' : ''}`}
                      >
                        <span aria-hidden="true" style={{ display: 'inline-flex', alignItems: 'center' }}>
                          {item.icon}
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
              <span>V7.0</span>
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
                    onChange={(e) => handleSwitchTenant(Number(e.target.value))}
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
                  onClick={() => setDarkMode((v) => !v)}
                  aria-label="切换明暗主题"
                >
                  {darkMode ? <Sun size={15} /> : <Moon size={15} />}
                </button>
                <button type="button" className="alop-btn-ghost" onClick={handleLogout}>
                  <SignOut size={15} />
                  <span>退出</span>
                </button>
              </div>
            </header>

            <main className="alop-main">
              {(tab === 'asset' || tab === 'crm' || tab === 'agreement') && (
                <LifecycleProgressBar
                  title="房源招租与签约全链路推进进度"
                  steps={leasingOverviewSteps}
                />
              )}
              {tab === 'dashboard' && <ListingDataDashboard />}
              {tab === 'asset' && <AssetDashboard onNavigateCrm={() => setTab('crm')} />}
              {tab === 'crm' && <CrmReservationConsole onNavigateAgreement={() => setTab('agreement')} />}
              {tab === 'agreement' && <AgreementConsole />}
              {tab === 'sales' && <SalesPresaleConsole />}
              {tab === 'finance' && <FinanceConsole />}
              {tab === 'payment' && <PaymentRefundConsole />}
              {tab === 'invoice' && <InvoiceTaxConsole />}
              {tab === 'ap' && <ApOwnerConsole />}
              {tab === 'notification' && <NotificationTenantConsole />}
              {tab === 'org' && <OrganizationConsole />}
              {tab === 'rbac' && <RbacConsole />}
              {tab === 'ops' && <OperationsConsole />}
            </main>
          </div>
        </div>
      </PermissionProvider>
    </ConfigProvider>
  );
};

export default App;
