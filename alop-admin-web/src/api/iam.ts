import { apiRequest } from '@/api/client';

export const iamRbacApi = {
  listUsers: (pageNo = 1, pageSize = 20) =>
    apiRequest(`/api/admin/v1/users?pageNo=${pageNo}&pageSize=${pageSize}`, { method: 'GET' }),
  createUser: (payload: { username: string; displayName: string; initialPassword: string; roleIds?: number[] }) =>
    apiRequest('/api/admin/v1/users', { method: 'POST', body: JSON.stringify(payload) }),
  listRoles: () => apiRequest('/api/admin/v1/roles', { method: 'GET' }),
  createRole: (payload: { roleCode: string; roleName: string; permissionIds?: number[] }) =>
    apiRequest('/api/admin/v1/roles', { method: 'POST', body: JSON.stringify(payload) }),
  getPermissions: () => apiRequest('/api/admin/v1/permissions', { method: 'GET' }),
};
