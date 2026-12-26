import { apiRequest } from '@/api/client';

export interface TenantUserView {
  userId: number;
  membershipId: number;
  username: string;
  displayName: string;
  status: string;
  primaryOrgId?: number | null;
  version: number;
}

export interface RoleRecord {
  roleId: number;
  tenantId: number;
  roleCode: string;
  roleName: string;
  status: string;
  riskLevel: number;
}

export interface PermissionNode {
  permissionId: number;
  permissionCode: string;
  name: string;
  type: 'MENU' | 'ACTION';
  children: PermissionNode[];
}

export const iamRbacApi = {
  listUsers: (pageNo = 1, pageSize = 50, keyword?: string, status?: string) => {
    const params = new URLSearchParams({
      pageNo: String(pageNo),
      pageSize: String(pageSize),
    });
    if (keyword?.trim()) params.set('keyword', keyword.trim());
    if (status?.trim()) params.set('status', status.trim());
    return apiRequest<TenantUserView[]>(`/api/admin/v1/users?${params.toString()}`, { method: 'GET' });
  },
  createUser: (payload: {
    username: string;
    displayName: string;
    initialPassword: string;
    roleIds?: number[];
    organizationUnitId?: number;
  }) => apiRequest<{ userId: number }>('/api/admin/v1/users', { method: 'POST', body: JSON.stringify(payload) }),
  updateUser: (
    userId: number,
    payload: { displayName?: string; status?: string; roleIds?: number[]; version?: number },
  ) => apiRequest<void>(`/api/admin/v1/users/${userId}`, { method: 'PUT', body: JSON.stringify(payload) }),
  disableUser: (userId: number, payload: { reason: string; version?: number }) =>
    apiRequest<void>(`/api/admin/v1/users/${userId}/disable`, { method: 'POST', body: JSON.stringify(payload) }),
  listRoles: () => apiRequest<RoleRecord[]>('/api/admin/v1/roles', { method: 'GET' }),
  createRole: (payload: { roleCode: string; roleName: string; permissionIds?: number[] }) =>
    apiRequest<{ roleId: number }>('/api/admin/v1/roles', { method: 'POST', body: JSON.stringify(payload) }),
  updateRole: (
    roleId: number,
    payload: { roleName?: string; status?: string; permissionIds?: number[]; version?: number },
  ) => apiRequest<void>(`/api/admin/v1/roles/${roleId}`, { method: 'PUT', body: JSON.stringify(payload) }),
  getPermissions: () => apiRequest<PermissionNode[]>('/api/admin/v1/permissions', { method: 'GET' }),
};
