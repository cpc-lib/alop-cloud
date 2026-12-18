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
