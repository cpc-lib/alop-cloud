import test from 'node:test';
import assert from 'node:assert/strict';

import {
  apiRequest,
  clearSession,
  getAuthToken,
  getSelectedTenantId,
  setSession,
  UNAUTHORIZED_EVENT,
} from '@/api/client';
import { ALL_NAV_CONFIG_ITEMS, NAV_CONFIG } from '@/config/navigation';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

function installMemoryStorage() {
  const store = new Map<string, string>();
  (globalThis as Record<string, unknown>).localStorage = {
    getItem: (k: string) => (store.has(k) ? store.get(k)! : null),
    setItem: (k: string, v: string) => {
      store.set(k, String(v));
    },
    removeItem: (k: string) => {
      store.delete(k);
    },
    clear: () => store.clear(),
  };
  return store;
}

test('apiRequest preserves 64-bit Snowflake IDs as exact strings and injects auth/tenant headers', async () => {
  installMemoryStorage();
  setSession('jwt-test-token', 100);
  assert.equal(getAuthToken(), 'jwt-test-token');
  assert.equal(getSelectedTenantId(), 100);

  let capturedUrl = '';
  let capturedHeaders: Record<string, string> = {};
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (url: string | URL | Request, init?: RequestInit) => {
    capturedUrl = String(url);
    capturedHeaders = (init?.headers ?? {}) as Record<string, string>;
    return new Response(
      '{"code":"0","message":"OK","traceId":"tr-1","data":{"id":413714280911859712,"amount":12000.5,"small":42}}',
      { status: 200, headers: { 'Content-Type': 'application/json' } }
    );
  }) as typeof fetch;

  try {
    const data = await apiRequest<{ id: string; amount: number; small: number }>('/api/admin/v1/assets');
    assert.equal(capturedUrl, '/api/admin/v1/assets');
    assert.equal(capturedHeaders['Authorization'], 'Bearer jwt-test-token');
    assert.equal(capturedHeaders['X-Tenant-Id'], '100');
    // 18-digit Snowflake ID MUST remain exact string (Number would corrupt last 2 digits!)
    assert.equal(data.id, '413714280911859712');
    assert.equal(data.amount, 12000.5);
    assert.equal(data.small, 42);
  } finally {
    globalThis.fetch = origFetch;
    clearSession();
  }
});

test('apiRequest clears session and dispatches UNAUTHORIZED_EVENT on HTTP 401', async () => {
  installMemoryStorage();
  setSession('expired-token', 100);
  const events: string[] = [];
  (globalThis as Record<string, unknown>).window = {
    dispatchEvent: (ev: Event) => {
      events.push(ev.type);
      return true;
    },
  };
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async () => new Response('{"code":"401","message":"Token expired"}', { status: 401 })) as typeof fetch;

  try {
    await assert.rejects(() => apiRequest('/api/admin/v1/assets'), /UNAUTHORIZED/);
    assert.equal(getAuthToken(), null);
    assert.equal(getSelectedTenantId(), null);
    assert.deepEqual(events, [UNAUTHORIZED_EVENT]);
  } finally {
    globalThis.fetch = origFetch;
    delete (globalThis as Record<string, unknown>).window;
  }
});

test('apiRequest throws envelope message when business code is non-zero', async () => {
  installMemoryStorage();
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async () =>
    new Response('{"code":"OPTIMISTIC_LOCK_CONFLICT","message":"Version mismatch","traceId":"t-2"}', {
      status: 409,
    })) as typeof fetch;

  try {
    await assert.rejects(() => apiRequest('/api/admin/v1/reservations'), /Version mismatch/);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test('NAV_CONFIG maintains unique keys, non-empty RBAC permissions, and accurate scope visibility', () => {
  assert.ok(NAV_CONFIG.length >= 3);
  assert.equal(ALL_NAV_CONFIG_ITEMS.length, 16);

  const keys = new Set<string>();
  for (const item of ALL_NAV_CONFIG_ITEMS) {
    assert.ok(!keys.has(item.key), `Duplicate nav key: ${item.key}`);
    keys.add(item.key);
    assert.ok(item.requiredPermissions.length > 0, `Nav item ${item.key} must declare requiredPermissions`);
  }

  const visibleFor = (perms: string[]) =>
    ALL_NAV_CONFIG_ITEMS.filter((it) => it.requiredPermissions.some((p) => perms.includes(p))).map((it) => it.key);

  const viewerMenus = visibleFor(['asset:view']);
  assert.ok(viewerMenus.includes('dashboard'));
  assert.ok(viewerMenus.includes('asset'));
  assert.ok(!viewerMenus.includes('rbac'));
  assert.ok(!viewerMenus.includes('finance'));

  const auditorMenus = visibleFor(['audit:view']);
  assert.ok(auditorMenus.includes('governance'));
  assert.ok(auditorMenus.includes('integration-file'));
});

test('useLeasingFlowStore tracks lifecycle transitions and resets cleanly', () => {
  const store = useLeasingFlowStore.getState();
  store.resetFlow();

  useLeasingFlowStore.getState().setAssetDraft('101', 'AST-001');
  assert.equal(useLeasingFlowStore.getState().assetStatus, 'DRAFT');

  useLeasingFlowStore.getState().setAssetActive('');
  assert.equal(useLeasingFlowStore.getState().assetId, '101');
  assert.equal(useLeasingFlowStore.getState().assetStatus, 'ACTIVE');

  useLeasingFlowStore.getState().setBillingJump('5001', '8800.00', 'BILL-WO-1');
  useLeasingFlowStore.getState().setApPayableJump('6001');
  assert.equal(useLeasingFlowStore.getState().focusBillId, '5001');
  assert.equal(useLeasingFlowStore.getState().focusApPayableId, '6001');

  useLeasingFlowStore.getState().clearJumpTargets();
  assert.equal(useLeasingFlowStore.getState().focusBillId, '');
  assert.equal(useLeasingFlowStore.getState().focusApPayableId, '');
  assert.equal(useLeasingFlowStore.getState().assetId, '101');

  useLeasingFlowStore.getState().resetFlow();
  assert.equal(useLeasingFlowStore.getState().assetId, '');
});
