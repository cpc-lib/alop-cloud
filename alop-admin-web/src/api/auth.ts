import { apiRequest, clearSession, setSession } from '@/api/client';

export interface MembershipView {
  tenantId: number;
  tenantCode: string;
  tenantName: string;
  status: 'ACTIVE' | 'DISABLED' | 'SUSPENDED';
  isDefault?: boolean;
}

export interface LoginResponse {
  token: string;
  tokenType: string;
  expiresIn: number;
  memberships: MembershipView[];
}

export interface CurrentUserView {
  userId: number;
  username: string;
  displayName: string;
  permissions: string[];
  memberships: MembershipView[];
}

export async function login(account: string, password: string, tenantCode?: string): Promise<LoginResponse> {
  const data = await apiRequest<LoginResponse>('/api/admin/v1/auth/login', {
    method: 'POST',
    skipTenantHeader: true,
    body: JSON.stringify({ account, password, ...(tenantCode ? { tenantCode } : {}) }),
  });
  const active = data.memberships.find((m) => m.isDefault) ?? data.memberships[0];
  if (active) {
    setSession(data.token, active.tenantId);
  }
  return data;
}

export async function fetchCurrentUser(): Promise<CurrentUserView> {
  return apiRequest<CurrentUserView>('/api/admin/v1/auth/me', { method: 'GET' });
}

export async function switchTenant(tenantId: number): Promise<LoginResponse> {
  const data = await apiRequest<LoginResponse>('/api/admin/v1/auth/switch-tenant', {
    method: 'POST',
    body: JSON.stringify({ tenantId }),
  });
  setSession(data.token, tenantId);
  return data;
}

export async function logout(): Promise<void> {
  try {
    await apiRequest<void>('/api/admin/v1/auth/logout', { method: 'POST' });
  } finally {
    clearSession();
  }
}
