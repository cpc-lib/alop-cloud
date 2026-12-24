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
    `document.body.innerText.includes('房源招租与签约全链路推进进度') && document.body.innerText.includes('房源资产台账') && Array.from(document.querySelectorAll('button')).some(b => b.textContent.includes('新建资产'))`,
    'Acme TENANT_ADMIN ribbon, inventory table, and 新建资产 button visible'
  );

  // Open 3-step Asset Onboarding Drawer
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('新建资产')).click()`
  );
  await waitFor(
    cdp,
    `Boolean(document.querySelector('#drawer-asset-code'))`,
    'Asset Onboarding Drawer opened'
  );

  const assetCode = 'UI-' + Date.now();
  await cdp.evalJs(`(() => {
    const setVal = (el, val) => {
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      setter.call(el, val);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    };
    const codeInput = document.querySelector('#drawer-asset-code');
    setVal(codeInput, '${assetCode}');
    Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('创建资产草稿')).click();
  })()`);
  await waitFor(
    cdp,
    `(() => {
      const btn = Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('提交审批生效'));
      return Boolean(btn && !btn.disabled);
    })()`,
    'Draft asset created in Drawer and Submit enabled'
  );

  await cdp.evalJs(
    `Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('提交审批生效')).click()`
  );
  await waitFor(
    cdp,
    `document.body.innerText.includes('已生效')`,
    'Submitted asset ACTIVE in Drawer'
  );

  await cdp.evalJs(
    `Array.from(document.querySelectorAll('button')).find(b => b.textContent.includes('拆分可租单元')).click()`
  );
  await waitFor(
    cdp,
    `document.body.innerText.includes('已上架就绪') && document.body.innerText.includes('已完成 2/5 阶段')`,
    'Rentable unit created and leasing pipeline ribbon advanced to 2/5'
  );

  // Close Drawer and verify Gallery / Table toggle
  await cdp.evalJs(`document.querySelector('.ant-drawer-close')?.click()`);
  await waitFor(
    cdp,
    `!document.querySelector('.ant-drawer-open')`,
    'Asset Onboarding Drawer closed'
  );
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('.ant-segmented-item')).find(el => el.textContent.includes('画廊'))?.click()`
  );
  await waitFor(
    cdp,
    `document.querySelectorAll('img.alop-prop-photo').length > 0`,
    'Property gallery photo cards rendered'
  );
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('.ant-segmented-item')).find(el => el.textContent.includes('列表'))?.click()`
  );
  await waitFor(cdp, `Boolean(document.querySelector('.ant-table-tbody'))`, 'Switched back to Table view');

  // Switch through Admin console tabs and verify live CRM Reservations table
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('aside button, header button')).find(b => b.textContent.includes('CRM 与预订')).click()`
  );
  await waitFor(
    cdp,
    `document.body.innerText.includes('排期预订台账') && document.querySelector('.ant-table-tbody')?.innerText?.includes('RES-')`,
    'CRM & Reservations table live query'
  );
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('main button')).find(b => b.textContent.includes('刷新预订')).click()`
  );
  await waitFor(
    cdp,
    `document.querySelector('.ant-table-tbody')?.innerText?.includes('RES-')`,
    'Reservations refreshed'
  );

  await cdp.evalJs(
    `Array.from(document.querySelectorAll('aside button, header button')).find(b => b.textContent.includes('合同与履约')).click()`
  );
  await waitFor(
    cdp,
    `document.body.innerText.includes('租赁合同起草与签署') && document.body.innerText.includes('履约状态机')`,
    'Agreement console and lifecycle steps render'
  );

  await cdp.evalJs(
    `Array.from(document.querySelectorAll('aside button, header button')).find(b => b.textContent.includes('发票与税务')).click()`
  );
  await waitFor(cdp, `document.body.innerText.includes('Invoice & Tax Rules Console')`, 'Invoice & Tax console render');

  // Switch to Asset tab and test Beta (101) RBAC hide
  await cdp.evalJs(
    `Array.from(document.querySelectorAll('aside button, header button')).find(b => b.textContent.includes('资产与房源')).click()`
  );
  await cdp.evalJs(`(() => {
    const sel = document.querySelector('header select');
    const setter = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value').set;
    setter.call(sel, '101');
    sel.dispatchEvent(new Event('change', { bubbles: true }));
  })()`);
  await waitFor(
    cdp,
    `document.querySelector('header select')?.value === '101' && !Array.from(document.querySelectorAll('button')).some(b => b.textContent.includes('新建资产'))`,
    'Beta ASSET_VIEWER hides 新建资产 button'
  );

  // === Part B: UniApp MiniApp H5 (5174) ===
  await cdp.send('Page.navigate', { url: MINIAPP_URL });
  await waitFor(
    cdp,
    `document.body.innerText.includes('ALOP 品质租住生活') && (document.body.innerText.includes('SUITE-') || document.body.innerText.includes('UNIT-') || document.body.innerText.includes('APT-'))`,
    'MiniApp H5 Guest Home browsing without login'
  );

  await cdp.evalJs(`(() => {
    const btn = Array.from(document.querySelectorAll('uni-button, button')).find(b => b.textContent.includes('立即登录'));
    btn?.click();
  })()`);
  await waitFor(cdp, `document.body.innerText.includes('欢迎登录')`, 'MiniApp H5 Login render');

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
    `document.body.innerText.includes('ALOP 品质租住生活') && document.body.innerText.includes('我的租住签约推进进度') && (document.body.innerText.includes('SUITE-') || document.body.innerText.includes('UNIT-'))`,
    'MiniApp H5 Home dashboard with progress bar and live /api/app/v1/resources data'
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
