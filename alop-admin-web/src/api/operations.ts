import { apiRequest } from '@/api/client';

export const organizationApi = {
  listOrgs: () => apiRequest('/api/admin/v1/organizations', { method: 'GET' }),
  createOrg: (payload: { parentId?: number; orgCode: string; orgName: string; orgType?: string }) =>
    apiRequest('/api/admin/v1/organizations', { method: 'POST', body: JSON.stringify(payload) }),
  createTeam: (payload: { teamCode: string; teamName: string }) =>
    apiRequest('/api/admin/v1/management-teams', { method: 'POST', body: JSON.stringify(payload) }),
  evaluateDataScope: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/data-scope/evaluate', { method: 'POST', body: JSON.stringify(payload) }),
};

export const operationsApi = {
  createWorkOrder: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/work-orders', { method: 'POST', body: JSON.stringify(payload) }),
  completeWorkOrder: (workOrderId: number, assigneeId: number) =>
    apiRequest(`/api/admin/v1/work-orders/${workOrderId}/complete?assigneeId=${assigneeId}`, { method: 'POST' }),
  enqueueNotification: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/notifications/enqueue', { method: 'POST', body: JSON.stringify(payload) }),
  search: (q: string, docType?: string) =>
    apiRequest(`/api/admin/v1/search?q=${encodeURIComponent(q)}${docType ? `&docType=${encodeURIComponent(docType)}` : ''}`, { method: 'GET' }),
};

const PLATFORM_API_BASE = (
  (import.meta as ImportMeta & { env?: Record<string, string | undefined> }).env?.VITE_PLATFORM_API_BASE || ''
)
  .trim()
  .replace(/\/+$/, '');

export const notificationTenantApi = {
  listRules: () => apiRequest('/api/admin/v1/notification-rules', { method: 'GET' }),
  createRule: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/notification-rules', { method: 'POST', body: JSON.stringify(payload) }),
  createTemplate: (payload: Record<string, unknown>) =>
    apiRequest('/api/admin/v1/notification-templates', { method: 'POST', body: JSON.stringify(payload) }),
  enqueueNotification: operationsApi.enqueueNotification,
  createTenant: (payload: Record<string, unknown>, idempotencyKey: string) =>
    apiRequest('/api/platform/v1/tenants', {
      baseUrl: PLATFORM_API_BASE,
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(payload),
    }),
  suspendTenant: (tenantId: number, reason: string) =>
    apiRequest(`/api/platform/v1/tenants/${tenantId}/suspend`, {
      baseUrl: PLATFORM_API_BASE,
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
  resumeTenant: (tenantId: number, reason: string) =>
    apiRequest(`/api/platform/v1/tenants/${tenantId}/resume`, {
      baseUrl: PLATFORM_API_BASE,
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
  terminateTenant: (tenantId: number, reason: string) =>
    apiRequest(`/api/platform/v1/tenants/${tenantId}/terminate`, {
      baseUrl: PLATFORM_API_BASE,
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
  finalizeTenantTermination: (tenantId: number, reason: string) =>
    apiRequest(`/api/platform/v1/tenants/${tenantId}/finalize-termination`, {
      baseUrl: PLATFORM_API_BASE,
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
};
