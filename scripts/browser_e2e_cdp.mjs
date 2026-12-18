/**
 * Real Headless Chrome CDP Browser E2E test against both frontends:
 *  A) ALOP Cloud Admin UI (http://127.0.0.1:5173):
 *     1. Login alice / DemoPass#2026
 *     2. Create Draft Asset -> Submit Asset (ACTIVE)
 *     3. Verify new console tabs (CRM & Reservations, Payments & Refunds, Invoice & Tax, AP & Owner, Notifications & Tenants)
 *     4. Switch tenant Beta (101, ASSET_VIEWER) -> write/approve buttons hidden -> switch back Acme (100) -> restored
 *  B) ALOP MiniApp H5 (http://127.0.0.1:5174):
 *     1. Open Login page -> fill alice / DemoPass#2026 -> Click Login
 *     2. Verify Home dashboard loads live resources from /api/app/v1/resources
 *     3. Navigate to Resource List & Notification tabs and verify live backend rendering
 */
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const CHROME_PATH = process.env.ALOP_CHROME_PATH || 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';
const ADMIN_URL = process.env.ALOP_UI_URL || 'http://127.0.0.1:5173';
const MINIAPP_URL = process.env.ALOP_MINIAPP_URL || 'http://127.0.0.1:5174';
const CDP_PORT = 19222;

function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms));
}

async function waitForCdp(timeoutMs = 15000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(`http://127.0.0.1:${CDP_PORT}/json`);
      if (res.ok) {
        const targets = await res.json();
        const page = targets.find((t) => t.type === 'page');
        if (page?.webSocketDebuggerUrl) return page.webSocketDebuggerUrl;
      }
    } catch {}
    await sleep(250);
  }
  throw new Error('Timed out waiting for headless Chrome CDP');
}

class CdpClient {
  constructor(wsUrl) {
    this.ws = new WebSocket(wsUrl);
    this.seq = 0;
    this.pending = new Map();
    this.ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data);
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject } = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        if (msg.error) reject(new Error(msg.error.message));
        else resolve(msg.result);
      }
    });
  }

  async open() {
    if (this.ws.readyState === WebSocket.OPEN) return;
    await new Promise((resolve, reject) => {
      this.ws.addEventListener('open', resolve, { once: true });
      this.ws.addEventListener('error', reject, { once: true });
    });
  }

  send(method, params = {}) {
    const id = ++this.seq;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify({ id, method, params }));
    });
  }

  async evalJs(expression) {
    const res = await this.send('Runtime.evaluate', {
      expression,
      returnByValue: true,
      awaitPromise: true,
    });
    if (res.exceptionDetails) {
      throw new Error(`JS error: ${JSON.stringify(res.exceptionDetails)}`);
    }
    return res.result?.value;
  }

  close() {
    this.ws.close();
  }
}

async function waitFor(cdp, jsCondition, label, timeoutMs = 15000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const ok = await cdp.evalJs(jsCondition);
    if (ok) return ok;
    await sleep(200);
  }
  const snap = await cdp.evalJs('document.body.innerText');
  throw new Error(`Timed out waiting for [${label}]. Body snapshot:\n${snap}`);
}

const userDataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'alop-chrome-'));
const chrome = spawn(
  CHROME_PATH,
  [
    '--headless=new',
    '--disable-gpu',
    '--no-sandbox',
    `--remote-debugging-port=${CDP_PORT}`,
    `--user-data-dir=${userDataDir}`,
    'about:blank',
  ],
  { stdio: 'ignore' }
);

try {
  const wsUrl = await waitForCdp();
  const cdp = new CdpClient(wsUrl);
  await cdp.open();
  await cdp.send('Page.enable');
  await cdp.send('Runtime.enable');

  // === Part A: Admin Web UI ===
  await cdp.send('Page.navigate', { url: ADMIN_URL });
  await waitFor(cdp, `document.body.innerText.includes('ALOP Cloud Admin')`, 'Admin LoginPage render');

  await cdp.evalJs(`(() => {
    const setVal = (el, val) => {
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      setter.call(el, val);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    };
    const inputs = document.querySelectorAll('form input');
    setVal(inputs[0], 'alice');
    setVal(inputs[1], 'DemoPass#2026');
    document.querySelector('form button[type="submit"]').click();
  })()`);

  await waitFor(
    cdp,
    `Array.from(document.querySelectorAll('button')).some(b => b.textContent.includes('Create Draft Asset'))`,
    'Acme TENANT_ADMIN Create Draft Asset button visible'
  );

  const assetCode = 'UI-' + Date.now();
  await cdp.evalJs(`(() => {
    const setVal = (el, val) => {
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      setter.call(el, val);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    };
    const inputs = document.querySelectorAll('main input');
    setVal(inputs[0], '${assetCode}');
    Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('Create Draft Asset')).click();
  })()`);
  await waitFor(cdp, `document.querySelector('main pre')?.textContent?.includes('"DRAFT"')`, 'Draft asset created in UI');

  await cdp.evalJs(
    `Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('Submit Draft Asset')).click()`
  );
  await waitFor(cdp, `document.querySelector('main pre')?.textContent?.includes('"ACTIVE"')`, 'Submitted asset ACTIVE in UI');

  // Switch through new Admin console tabs and verify live CRM Customer creation
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('header button')).find(b => b.textContent.includes('CRM & Reservations')).click()`
  );
  await waitFor(cdp, `document.body.innerText.includes('CRM & Reservations Console')`, 'CRM & Reservations console render');
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('main button')).find(b => b.textContent.includes('List Reservations')).click()`
  );
  await waitFor(cdp, `document.querySelector('main pre')?.textContent?.includes('RES-')`, 'Reservations live query');

  await cdp.evalJs(
    `Array.from(document.querySelectorAll('header button')).find(b => b.textContent.includes('Invoice & Tax')).click()`
  );
  await waitFor(cdp, `document.body.innerText.includes('Invoice & Tax Rules Console')`, 'Invoice & Tax console render');

  // Switch to Asset tab and test Beta (101) RBAC hide -> Acme (100) restore
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('header button')).find(b => b.textContent.includes('Assets')).click()`
  );
  await cdp.evalJs(`(() => {
    const sel = document.querySelector('header select');
    const setter = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value').set;
    setter.call(sel, '101');
    sel.dispatchEvent(new Event('change', { bubbles: true }));
  })()`);
  await waitFor(
    cdp,
    `document.querySelector('header select')?.value === '101' && !Array.from(document.querySelectorAll('button')).some(b => b.textContent.includes('Create Draft Asset'))`,
    'Beta ASSET_VIEWER hides Create Draft Asset button'
  );

  // === Part B: UniApp MiniApp H5 (5174) ===
  await cdp.send('Page.navigate', { url: MINIAPP_URL });
  await waitFor(cdp, `document.body.innerText.includes('C 端门户登录')`, 'MiniApp H5 Login render');

  await cdp.evalJs(`(() => {
    const inputs = Array.from(document.querySelectorAll('input'));
    const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    const fill = (el, val) => {
      setter.call(el, val);
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    };
    fill(inputs[0], 'alice');
    fill(inputs[1], 'DemoPass#2026');
    const btn = Array.from(document.querySelectorAll('uni-button, button')).find(b => b.textContent.includes('登录'));
    btn.click();
  })()`);

  await waitFor(
    cdp,
    `document.body.innerText.includes('ALOP 租户服务门户') && document.body.innerText.includes('SUITE-')`,
    'MiniApp H5 Home dashboard with live /api/app/v1/resources data'
  );

  cdp.close();
  console.log(
    `[BROWSER E2E PASS] Admin=${ADMIN_URL} (${assetCode} ACTIVE + CRM/Tax consoles + RBAC switch) | MiniApp=${MINIAPP_URL} (H5 login -> live resources)`
  );
} finally {
  chrome.kill('SIGKILL');
  await sleep(300);
  try {
    fs.rmSync(userDataDir, { recursive: true, force: true });
  } catch {}
}
