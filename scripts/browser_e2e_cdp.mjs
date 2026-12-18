/**
 * Real Headless Chrome CDP Browser E2E test against http://127.0.0.1:5173:
 *  1. Opens ALOP Cloud Admin UI in real Chrome.
 *  2. Types alice / DemoPass#2026 and clicks Sign In.
 *  3. Verifies TENANT_ADMIN (Acme Corp) loads Create Draft Asset & Submit Draft Asset buttons.
 *  4. Clicks Create Draft Asset (DRAFT persisted in MySQL), then Submit Draft Asset (ACTIVE via CAS).
 *  5. Switches tenant dropdown to Beta Corp (101, ASSET_VIEWER) and verifies write/approve buttons vanish.
 *  6. Switches back to Acme Corp (100) and verifies write/approve buttons reappear.
 */
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const CHROME_PATH = process.env.ALOP_CHROME_PATH || 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';
const BASE_URL = process.env.ALOP_UI_URL || 'http://127.0.0.1:5173';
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

  // 1. Navigate to Login Page
  await cdp.send('Page.navigate', { url: BASE_URL });
  await waitFor(cdp, `document.body.innerText.includes('ALOP Cloud Admin')`, 'LoginPage render');

  // 2. Fill credentials using React native setter & click Sign In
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

  // 3. Wait for Asset & Resource Hierarchy dashboard & Create Draft Asset button (asset:edit)
  await waitFor(
    cdp,
    `Array.from(document.querySelectorAll('button')).some(b => b.textContent.includes('Create Draft Asset'))`,
    'Acme TENANT_ADMIN Create Draft Asset button visible'
  );
  const submitDisabledInitially = await cdp.evalJs(
    `Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('Submit Draft Asset'))?.disabled`
  );
  if (submitDisabledInitially !== true) {
    throw new Error('Expected Submit Draft Asset button initially disabled');
  }

  // 4. Create Draft Asset via UI button click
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

  // 5. Click Submit Draft Asset (requires asset:approve) -> transitions DRAFT -> ACTIVE
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('Submit Draft Asset')).click()`
  );
  await waitFor(cdp, `document.querySelector('main pre')?.textContent?.includes('"ACTIVE"')`, 'Submitted asset ACTIVE in UI');

  // 6. Switch tenant dropdown to Beta Corp (101, ASSET_VIEWER) -> Create/Submit buttons MUST disappear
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
  const hasSubmitOnBeta = await cdp.evalJs(
    `Array.from(document.querySelectorAll('button')).some(b => b.textContent.includes('Submit Draft Asset'))`
  );
  if (hasSubmitOnBeta) {
    throw new Error('Expected Submit Draft Asset button to be hidden on Beta ASSET_VIEWER');
  }

  // 7. Switch back to Acme Corp (100, TENANT_ADMIN) -> Create Draft Asset button MUST reappear
  await cdp.evalJs(`(() => {
    const sel = document.querySelector('header select');
    const setter = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value').set;
    setter.call(sel, '100');
    sel.dispatchEvent(new Event('change', { bubbles: true }));
  })()`);
  await waitFor(
    cdp,
    `document.querySelector('header select')?.value === '100' && Array.from(document.querySelectorAll('button')).some(b => b.textContent.includes('Create Draft Asset'))`,
    'Switching back to Acme restores Create Draft Asset button'
  );

  cdp.close();
  console.log(`[BROWSER E2E PASS] Chrome verified login -> create(${assetCode}:DRAFT) -> submit(ACTIVE) -> switchTenant(101 hides buttons) -> switchTenant(100 restores buttons)`);
} finally {
  chrome.kill('SIGKILL');
  await sleep(300);
  try {
    fs.rmSync(userDataDir, { recursive: true, force: true });
  } catch {}
}
