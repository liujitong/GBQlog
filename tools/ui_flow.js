// UI 交互流程：真实登录 → 新建 QSO（API 造数）→ 公开确认页提交 → 公开日志页
const puppeteer = require('puppeteer-core');
const BASE = process.env.GBQ_BASE || 'http://localhost:8088';
const API = process.env.GBQ_API || 'http://localhost:8080';
const USER = process.env.GBQ_USER || 'admin';
const PASS = process.env.GBQ_PASS || 'admin123';
const EDGE = process.env.GBQ_EDGE || 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';

let failures = 0;
function check(name, ok, detail = '') {
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${ok ? '' : '  ' + detail}`);
  if (!ok) failures++;
}

async function api(path, opts = {}, token) {
  const res = await fetch(API + path, {
    ...opts,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(opts.headers || {}) },
  });
  return res.json();
}

(async () => {
  const login = await api('/api/auth/login', { method: 'POST', body: JSON.stringify({ username: USER, password: PASS, encrypted: false }) });
  if (login.code !== 200) throw new Error('API 登录失败 ' + JSON.stringify(login));
  const token = login.data.accessToken;

  // 造一条全新 QSO，避免公开页是「已确认」状态
  const books = (await api('/api/logbooks', {}, token)).data;
  const lb = books[0];
  const call = 'JA1UI' + Math.floor(Math.random() * 900 + 100);
  const created = await api(`/api/logbooks/${lb.id}/qso`, {
    method: 'POST',
    body: JSON.stringify({
      logbookId: lb.id, callsign: call, mode: 'SSB', band: '20m', freqMhz: 14.2,
      qsoTimeUtc: new Date(Date.now() - 3600e3).toISOString().slice(0, 19), rstSent: '59', rstRecv: '59',
      txPower: 100, grid: 'PM95', remark: 'UI flow',
    }),
  }, token);
  if (created.code !== 200) throw new Error('造数失败 ' + JSON.stringify(created));
  const links = (await api(`/api/qso/${created.data.id}/public-links`, {}, token)).data;
  const tok = links.confirmUrl.replace(/\/+$/, '').split('/').pop();

  const browser = await puppeteer.launch({
    executablePath: EDGE, headless: 'new',
    args: ['--no-sandbox', '--disable-gpu', '--window-size=1440,960', '--lang=zh-CN'],
    defaultViewport: { width: 1440, height: 960 },
  });
  const page = await browser.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(String(e).slice(0, 200)));
  page.on('console', m => { if (m.type() === 'error') errors.push(m.text().slice(0, 200)); });

  // ---- 1. 表单登录 ----
  await page.goto(BASE + '/login', { waitUntil: 'networkidle2' });
  const inputs = await page.$$('input');
  await inputs[0].type(USER, { delay: 15 });
  await inputs[1].type(PASS, { delay: 15 });
  await Promise.all([
    page.waitForFunction(() => location.pathname !== '/login', { timeout: 20000 }).catch(() => {}),
    page.click('button.submit'),
  ]);
  await new Promise(r => setTimeout(r, 2500));
  const afterLogin = await page.evaluate(() => ({ path: location.pathname, text: document.body.innerText.slice(0, 300) }));
  check('表单登录后离开登录页', afterLogin.path !== '/login', afterLogin.path);
  check('登录后进入仪表盘', /仪表盘|Dashboard/.test(afterLogin.text), afterLogin.text.slice(0, 80));

  // ---- 2. 公开确认页 ----
  await page.goto(`${BASE}/public/qso/${tok}`, { waitUntil: 'networkidle2' });
  await new Promise(r => setTimeout(r, 1500));
  let text = await page.evaluate(() => document.body.innerText);
  check('公开页展示通联信息', text.includes(call), text.slice(0, 120));
  check('公开页有确认表单', text.includes('确认') || text.includes('Confirm'), '');
  // 第一个输入框填呼号
  const pubInputs = await page.$$('.pub-form input.el-input__inner');
  if (pubInputs.length) {
    await pubInputs[0].click();
    await page.keyboard.down('Control');
    await page.keyboard.press('A');
    await page.keyboard.up('Control');
    await page.keyboard.press('Backspace');
    await pubInputs[0].type(call, { delay: 15 });
  }
  const buttons = await page.$$('button');
  let clicked = false;
  for (const b of buttons) {
    const t = await page.evaluate(el => el.innerText, b);
    if (/确认此[次刻]通联|确认通联|提交确认|Confirm/.test(t)) {
      await b.evaluate(el => el.scrollIntoView({ block: 'center' }));
      await b.click();
      clicked = true;
      break;
    }
  }
  check('找到并点击「确认」按钮', clicked, 'buttons=' + buttons.length);
  await new Promise(r => setTimeout(r, 3000));
  text = await page.evaluate(() => document.body.innerText);
  check('确认后有成功反馈', /已确认|确认成功|谢谢|success/i.test(text), text.slice(0, 200));

  // ---- 3. 公开日志页（私有状态下应提示未公开） ----
  await page.goto(`${BASE}/public/log`, { waitUntil: 'networkidle2' });
  await new Promise(r => setTimeout(r, 1200));
  const plog = await page.evaluate(() => document.body.innerText);
  check('公开日志页可访问', plog.includes('公开通联日志'), plog.slice(0, 80));

  // ---- 4. 路由兜底 ----
  await page.goto(`${BASE}/not-exist-xyz`, { waitUntil: 'networkidle2' });
  await new Promise(r => setTimeout(r, 800));
  const nf = await page.evaluate(() => document.body.innerText);
  check('未知路由有 404 页面', /404|找不到|不存在/.test(nf), nf.slice(0, 100));

  await browser.close();
  check('无控制台/pageerror', errors.length === 0, errors.join(' | '));
  console.log(failures ? `\n失败 ${failures} 项` : '\nUI 交互流程全部通过');
  process.exit(failures ? 1 : 0);
})().catch(e => { console.error(e); process.exit(2); });
