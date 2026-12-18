import React, { useState } from 'react';
import { fetchCurrentUser, logout, switchTenant, type LoginResponse, type MembershipView } from '@/api/auth';
import { getAuthToken, getSelectedTenantId, setSession } from '@/api/client';
import { AgreementConsole } from '@/features/agreement/AgreementConsole';
import { AssetDashboard } from '@/features/asset/AssetDashboard';
import { FinanceConsole } from '@/features/finance/FinanceConsole';
import { LoginPage } from '@/features/iam/LoginPage';
import { RbacConsole } from '@/features/iam/RbacConsole';
import { OperationsConsole } from '@/features/operations/OperationsConsole';
import { OrganizationConsole } from '@/features/organization/OrganizationConsole';
import { PermissionProvider } from '@/permissions/PermissionProvider';

export const App: React.FC = () => {
  const [token, setToken] = useState<string | null>(getAuthToken());
  const [memberships, setMemberships] = useState<MembershipView[]>(() => {
    const saved = getAuthToken();
    return saved ? [] : [];
  });
  const [activeTenantId, setActiveTenantId] = useState<number | null>(getSelectedTenantId());
  const [tab, setTab] = useState<'asset' | 'agreement' | 'finance' | 'org' | 'rbac' | 'ops'>('asset');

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
      <header style={{ display: 'flex', justifyContent: 'space-between', padding: '12px 16px', borderBottom: '1px solid #e5e7eb' }}>
        <div style={{ display: 'flex', gap: 12, alignItems: 'center' }}>
          <strong>ALOP Cloud V7.0</strong>
          <button onClick={() => setTab('asset')}>Assets</button>
          <button onClick={() => setTab('agreement')}>Reservations & Agreements</button>
          <button onClick={() => setTab('finance')}>Billing & Finance</button>
          <button onClick={() => setTab('org')}>Organization</button>
          <button onClick={() => setTab('rbac')}>IAM RBAC</button>
          <button onClick={() => setTab('ops')}>Operations & Search</button>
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
        {tab === 'agreement' && <AgreementConsole />}
        {tab === 'finance' && <FinanceConsole />}
        {tab === 'org' && <OrganizationConsole />}
        {tab === 'rbac' && <RbacConsole />}
        {tab === 'ops' && <OperationsConsole />}
      </main>
    </div>
    </PermissionProvider>
  );
};

export default App;
