import React, { useState } from 'react';
import { notificationTenantApi } from '@/api/operations';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const NotificationTenantConsole: React.FC = () => {
  const [ruleCode, setRuleCode] = useState('BILL_DUE_REMINDER');
  const [tenantCode, setTenantCode] = useState('gamma');
  const [tenantName, setTenantName] = useState('Gamma Park Group');
  const [tenantId, setTenantId] = useState('101');
  const [reason, setReason] = useState('Admin lifecycle action');
  const [output, setOutput] = useState('');

  const run = async (fn: () => Promise<unknown>) => {
    try {
      setOutput(JSON.stringify(await fn(), null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Request failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>Notifications & Platform Tenant Management</h3>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={ruleCode} onChange={(e) => setRuleCode(e.target.value)} placeholder="Notification Rule Code" />
        <PermissionGuard code="notification:rule:view">
          <button onClick={() => run(() => notificationTenantApi.listRules())}>List Notification Rules</button>
        </PermissionGuard>
        <PermissionGuard code="notification:rule:manage">
          <button
            onClick={() =>
              run(() =>
                notificationTenantApi.createRule({
                  ruleCode,
                  businessEventType: 'BILL_ISSUED',
                  category: 'TRANSACTIONAL',
                  recipientStrategy: 'CUSTOMER_PRIMARY',
                  channels: ['IN_APP', 'EMAIL'],
                  fallbackPolicy: 'NONE',
                  priority: 100,
                  quietHourPolicy: 'DEFAULT',
                })
              )
            }
          >
            Create Notification Rule
          </button>
        </PermissionGuard>
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={tenantCode} onChange={(e) => setTenantCode(e.target.value)} placeholder="Tenant Code" />
        <input value={tenantName} onChange={(e) => setTenantName(e.target.value)} placeholder="Tenant Name" />
        <input value={tenantId} onChange={(e) => setTenantId(e.target.value)} placeholder="Target Tenant ID" />
        <input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Lifecycle Reason" />
        <PermissionGuard code="platform:tenant:create">
          <button
            onClick={() =>
              run(() =>
                notificationTenantApi.createTenant(
                  {
                    tenantCode,
                    tenantName,
                    tenantType: 'ENTERPRISE',
                    packageCode: 'standard',
                    adminUserId: 1001,
                    timezone: 'Asia/Shanghai',
                    currency: 'CNY',
                  },
                  `idem-ten-${Date.now()}`
                )
              )
            }
          >
            Create Tenant
          </button>
        </PermissionGuard>
        <PermissionGuard code="platform:tenant:suspend">
          <button onClick={() => run(() => notificationTenantApi.suspendTenant(Number(tenantId), reason))}>
            Suspend Tenant
          </button>
          <button onClick={() => run(() => notificationTenantApi.resumeTenant(Number(tenantId), reason))}>
            Resume Tenant
          </button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
