export interface ApiEnvelope<T> {
  code: string;
  message: string;
  traceId: string;
  data?: T;
}

const TOKEN_KEY = 'alop_access_token';
const TENANT_ID_KEY = 'alop_selected_tenant_id';
const CSRF_COOKIE_NAME = 'alop_csrf';
export const UNAUTHORIZED_EVENT = 'alop:unauthorized';
const USE_COOKIE_MODE =
  (import.meta as { env?: Record<string, string | undefined> }).env?.VITE_AUTH_MODE === 'cookie';

function readCookie(name: string): string | null {
  if (typeof document === 'undefined' || !document.cookie) return null;
  for (const part of document.cookie.split(';')) {
    const trimmed = part.trim();
    if (trimmed.startsWith(`${name}=`)) {
      return decodeURIComponent(trimmed.slice(name.length + 1));
    }
  }
  return null;
}

export function getAuthToken(): string | null {
  if (USE_COOKIE_MODE) return null;
  return typeof localStorage !== 'undefined' ? localStorage.getItem(TOKEN_KEY) : null;
}

export function getSelectedTenantId(): number | null {
  if (typeof localStorage === 'undefined') return null;
  const raw = localStorage.getItem(TENANT_ID_KEY);
  return raw ? Number(raw) : null;
}

export function setSession(token: string, tenantId: number): void {
  if (typeof localStorage !== 'undefined') {
    if (!USE_COOKIE_MODE) {
      localStorage.setItem(TOKEN_KEY, token);
    } else {
      localStorage.removeItem(TOKEN_KEY);
    }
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
  const method = (init.method || 'GET').toUpperCase();
  if (USE_COOKIE_MODE && ['POST', 'PUT', 'PATCH', 'DELETE'].includes(method)) {
    const csrf = readCookie(CSRF_COOKIE_NAME);
    if (csrf) {
      headers['X-CSRF-Token'] = csrf;
    }
  }
  const tenantId = getSelectedTenantId();
  if (!skipTenantHeader && tenantId) {
    headers['X-Tenant-Id'] = String(tenantId);
  }

  const res = await fetch(`${baseUrl}${path}`, {
    ...init,
    headers,
    ...(USE_COOKIE_MODE ? { credentials: 'include' as RequestCredentials } : {}),
  });
  if (res.status === 401) {
    clearSession();
    if (typeof window !== 'undefined' && !path.includes('/auth/login')) {
      window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT));
    }
    throw new Error('UNAUTHORIZED');
  }
  const rawText = await res.text();
  // Preserve 64-bit Snowflake IDs (>=16 digits, beyond JS Number.MAX_SAFE_INTEGER) as exact strings.
  const safeJson = rawText.replace(/([:\[,]\s*)(-?\d{16,})(?=\s*[,}\]])/g, '$1"$2"');
  const envelope = JSON.parse(safeJson) as ApiEnvelope<T>;
  if (!res.ok || String(envelope.code) !== '0') {
    throw new Error(envelope.message || `HTTP_${res.status}`);
  }
  return envelope.data as T;
}

export async function apiDownloadBlob(path: string, fallbackFilename: string): Promise<{ filename: string; bytes: number }> {
  const headers: Record<string, string> = {};
  const token = getAuthToken();
  if (token) {
    headers['Authorization'] = `Bearer ${token}`;
  }
  const tenantId = getSelectedTenantId();
  if (tenantId) {
    headers['X-Tenant-Id'] = String(tenantId);
  }
  const res = await fetch(path, {
    method: 'GET',
    headers,
    ...(USE_COOKIE_MODE ? { credentials: 'include' as RequestCredentials } : {}),
  });
  if (res.status === 401) {
    clearSession();
    if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT));
    }
    throw new Error('UNAUTHORIZED');
  }
  if (!res.ok) {
    throw new Error(`下载失败 (HTTP ${res.status})`);
  }
  const blob = await res.blob();
  const cd = res.headers.get('Content-Disposition') || '';
  const match = cd.match(/filename="?([^";]+)"?/i);
  const filename = match?.[1] || fallbackFilename;
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1500);
  return { filename, bytes: blob.size };
}
