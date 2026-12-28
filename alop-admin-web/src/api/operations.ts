import { apiRequest } from '@/api/client';

export interface OrgUnit {
  id: number;
  parentId?: number | null;
  orgCode: string;
  orgName: string;
  orgType: string;
  path?: string;
  levelNo?: number;
  status?: string;
}

export interface MembershipDepartmentView {
  id: number;
  membershipId: number;
  orgId: number;
  isPrimary: boolean;
  title?: string | null;
  status: string;
}

export interface DeptAssignment {
  orgId: number;
  isPrimary: boolean;
  title?: string | null;
}

export interface MyDepartmentView {
  orgId: number;
  orgName: string;
  isPrimary: boolean;
  title?: string | null;
}

export const organizationApi = {
  listOrgs: () => apiRequest<OrgUnit[]>('/api/admin/v1/organizations', { method: 'GET' }),
  getMyDepartments: () =>
    apiRequest<MyDepartmentView[]>('/api/admin/v1/organizations/my-departments', { method: 'GET' }),
  createOrg: (payload: { parentId?: number | null; orgCode: string; orgName: string; orgType?: string }) =>
    apiRequest<OrgUnit>('/api/admin/v1/organizations', { method: 'POST', body: JSON.stringify(payload) }),
  listMembershipDepartments: () =>
    apiRequest<MembershipDepartmentView[]>('/api/admin/v1/organizations/memberships', { method: 'GET' }),
  listOrgMembers: (orgId: number) =>
    apiRequest<MembershipDepartmentView[]>(`/api/admin/v1/organizations/${orgId}/members`, { method: 'GET' }),
  replaceMembershipDepartments: (membershipId: number, departments: DeptAssignment[]) =>
    apiRequest<MembershipDepartmentView[]>(
      `/api/admin/v1/organizations/memberships/${membershipId}/departments`,
      { method: 'PUT', body: JSON.stringify({ departments }) },
    ),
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

export interface WorkOrderCharge {
  id: number;
  workOrderId: number;
  chargeMode: 'FREE' | 'PAID';
  payerType: 'TENANT' | 'OWNER' | 'PLATFORM';
  responsibilityReason: string | null;
  materialFee: number;
  laborFee: number;
  totalAmount: number;
  vendorSettleAmount: number;
  currency: string;
  paymentStatus: string;
  billId?: number | string | null;
  apPayableId?: number | string | null;
  version: number;
}

export interface WorkOrderPoolItem {
  dispatchId: number;
  workOrderId: number;
  assigneeType: string;
  status: string;
  respondDeadlineAt: string | null;
  warrantyDays: number;
  version: number;
}

export const workOrderBillingDispatchApi = {
  upsertCharge: (workOrderId: number, payload: Record<string, unknown>) =>
    apiRequest<WorkOrderCharge>(`/api/admin/v1/work-orders/${workOrderId}/charge`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  getCharge: (workOrderId: number) =>
    apiRequest<WorkOrderCharge>(`/api/admin/v1/work-orders/${workOrderId}/charge`, { method: 'GET' }),
  confirmQuote: (workOrderId: number, version: number) =>
    apiRequest<WorkOrderCharge>(`/api/admin/v1/work-orders/${workOrderId}/charge/confirm-quote`, {
      method: 'POST',
      body: JSON.stringify({ version }),
    }),
  createDispatch: (workOrderId: number, payload: Record<string, unknown>) =>
    apiRequest(`/api/admin/v1/work-orders/${workOrderId}/dispatches`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  listPool: () =>
    apiRequest<{ items: WorkOrderPoolItem[] }>('/api/admin/v1/work-orders/dispatch-pool', { method: 'GET' }),
  claimPool: (dispatchId: number, payload: { version: number; assigneeType: string; assigneeId: number; supplierId?: number }) =>
    apiRequest(`/api/admin/v1/work-orders/dispatches/${dispatchId}/claim`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  recommendTechnicians: (payload: {
    orderLat: number;
    orderLng: number;
    maxDistanceMeters?: number;
    limit?: number;
    candidates: Array<{
      technicianId: number;
      displayName: string;
      latitude: number;
      longitude: number;
      activeOrders: number;
      rating: number;
    }>;
  }) =>
    apiRequest<{
      items: Array<{
        technicianId: number;
        displayName: string;
        distanceMeters: number;
        activeOrders: number;
        rating: number;
        score: number;
      }>;
    }>('/api/admin/v1/work-orders/dispatch/recommend', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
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
