export interface ApiEnvelope<T> {
  code: string;
  message: string;
  traceId: string;
  data?: T;
}

const TOKEN_KEY = 'alop_access_token';
const TENANT_ID_KEY = 'alop_selected_tenant_id';

export function getAuthToken(): string | null {
  return typeof localStorage !== 'undefined' ? localStorage.getItem(TOKEN_KEY) : null;
}

export function getSelectedTenantId(): number | null {
  if (typeof localStorage === 'undefined') return null;
  const raw = localStorage.getItem(TENANT_ID_KEY);
  return raw ? Number(raw) : null;
}

export function setSession(token: string, tenantId: number): void {
  if (typeof localStorage !== 'undefined') {
    localStorage.setItem(TOKEN_KEY, token);
    localStorage.setItem(TENANT_ID_KEY, String(tenantId));
  }
}

export function clearSession(): void {
  if (typeof localStorage !== 'undefined') {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(TENANT_ID_KEY);
  }
}

export async function apiRequest<T>(
  path: string,
  options: RequestInit & { baseUrl?: string; skipTenantHeader?: boolean } = {}
): Promise<T> {
  const { baseUrl = '', skipTenantHeader = false, headers: customHeaders, ...init } = options;
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    ...(customHeaders as Record<string, string> | undefined),
  };
  const token = getAuthToken();
  if (token) {
    headers['Authorization'] = `Bearer ${token}`;
  }
  const tenantId = getSelectedTenantId();
  if (!skipTenantHeader && tenantId) {
    headers['X-Tenant-Id'] = String(tenantId);
  }

  const res = await fetch(`${baseUrl}${path}`, { ...init, headers });
  if (res.status === 401) {
    clearSession();
    throw new Error('UNAUTHORIZED');
  }
  const envelope = (await res.json()) as ApiEnvelope<T>;
  if (!res.ok || String(envelope.code) !== '0') {
    throw new Error(envelope.message || `HTTP_${res.status}`);
  }
  return envelope.data as T;
}
