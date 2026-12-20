import React, { useState } from 'react';
import { fetchCurrentUser, logout, switchTenant, type LoginResponse, type MembershipView } from '@/api/auth';
import { getAuthToken, getSelectedTenantId, setSession } from '@/api/client';
import { AgreementConsole } from '@/features/agreement/AgreementConsole';
import { ApOwnerConsole } from '@/features/ap/ApOwnerConsole';
import { AssetDashboard } from '@/features/asset/AssetDashboard';
import { CrmReservationConsole } from '@/features/crm/CrmReservationConsole';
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

type TabKey =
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

const TABS: Array<{ key: TabKey; label: string }> = [
  { key: 'asset', label: 'Assets' },
  { key: 'crm', label: 'CRM & Reservations' },
  { key: 'agreement', label: 'Agreements' },
  { key: 'sales', label: 'Presale & Sales' },
  { key: 'finance', label: 'Billing & Finance' },
  { key: 'payment', label: 'Payments & Refunds' },
  { key: 'invoice', label: 'Invoice & Tax' },
  { key: 'ap', label: 'AP & Owner' },
  { key: 'notification', label: 'Notifications & Tenants' },
  { key: 'org', label: 'Organization' },
  { key: 'rbac', label: 'IAM RBAC' },
  { key: 'ops', label: 'Operations & Search' },
];

export const App: React.FC = () => {
  const [token, setToken] = useState<string | null>(getAuthToken());
  const [memberships, setMemberships] = useState<MembershipView[]>([]);
  const [activeTenantId, setActiveTenantId] = useState<number | null>(getSelectedTenantId());
  const [tab, setTab] = useState<TabKey>('asset');

  React.useEffect(() => {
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
  };

  const handleLogout = async () => {
    await logout();
    setToken(null);
    setMemberships([]);
    setActiveTenantId(null);
  };

  if (!token) {
    return <LoginPage onSuccess={handleLoginSuccess} />;
  }

  return (
    <PermissionProvider token={token} tenantId={activeTenantId}>
      <div style={{ fontFamily: 'system-ui, sans-serif' }}>
        <header style={{ display: 'flex', justifyContent: 'space-between', padding: '12px 16px', borderBottom: '1px solid #e5e7eb', gap: 12, flexWrap: 'wrap' }}>
          <div style={{ display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
            <strong>ALOP Cloud V7.0</strong>
            {TABS.map((t) => (
              <button
                key={t.key}
                onClick={() => setTab(t.key)}
                style={{ fontWeight: tab === t.key ? 700 : 400 }}
              >
                {t.label}
              </button>
            ))}
          </div>
          <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
            {memberships.length > 0 && (
              <select value={activeTenantId ?? ''} onChange={(e) => handleSwitchTenant(Number(e.target.value))}>
                {memberships.map((m) => (
                  <option key={m.tenantId} value={m.tenantId}>
                    {m.tenantName} ({m.tenantCode})
                  </option>
                ))}
              </select>
            )}
            <button onClick={handleLogout}>Logout</button>
          </div>
        </header>
        <main>
          {tab === 'asset' && <AssetDashboard />}
          {tab === 'crm' && <CrmReservationConsole />}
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
    </PermissionProvider>
  );
};

export default App;
