// UI 巡检：逐页打开，收集 console 错误 / 页面异常 / 失败请求，并截图。
const fs = require('fs');
const path = require('path');
const puppeteer = require('puppeteer-core');

const BASE = process.env.GBQ_BASE || 'http://localhost:8088';
const API = process.env.GBQ_API || 'http://localhost:8080';
const USER = process.env.GBQ_USER || 'admin';
const PASS = process.env.GBQ_PASS || 'admin123';
const EDGE = process.env.GBQ_EDGE || 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const SHOTS = process.env.GBQ_SHOTS || path.join(__dirname, 'shots');

const ROUTES = [
  ['login', '/login', false],
  ['setup', '/setup', false],
  ['dashboard', '/dashboard', true],
  ['qso', '/qso', true],
  ['logbooks', '/logbooks', true],
  ['stats', '/stats', true],
  ['globe', '/globe', true],
  ['qsl', '/qsl', true],
  ['lotw', '/lotw', true],
  ['resources', '/resources', true],
  ['profile', '/profile', true],
  ['admin', '/admin', true],
  ['public-log', '/public/log', false],
];

async function main() {
  fs.mkdirSync(SHOTS, { recursive: true });
  // 1. 取令牌
  const res = await fetch(`${API}/api/auth/login`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASS, encrypted: false }),
  });
  const login = await res.json();
  if (login.code !== 200) { console.error('登录失败', JSON.stringify(login)); process.exit(2); }
  const token = login.data.accessToken;
  const me = await (await fetch(`${API}/api/me`, { headers: { Authorization: `Bearer ${token}` } })).json();
  console.log('登录用户:', me.data.user.username, '角色:', me.data.user.role);

  const browser = await puppeteer.launch({
    executablePath: EDGE, headless: 'new',
    args: ['--no-sandbox', '--disable-gpu', '--window-size=1440,960', '--lang=zh-CN'],
  });
  const results = [];
  for (const [name, route, needAuth] of ROUTES) {
    const page = await browser.newPage();
    await page.setViewport({ width: 1440, height: 960 });
    const errors = [];
    page.on('console', m => {
      if (m.type() === 'error') errors.push('[console] ' + m.text().slice(0, 300));
    });
    page.on('pageerror', e => errors.push('[pageerror] ' + String(e).slice(0, 300)));
    page.on('requestfailed', r => {
      const u = r.url();
      // 地图瓦片/字体外链失败不算页面错误
      if (/tile|map\.qq|fonts\.|webrd|webgl/i.test(u)) return;
      errors.push('[requestfailed] ' + u.slice(0, 200) + ' ' + (r.failure()?.errorText || ''));
    });
    page.on('response', r => {
      const u = r.url();
      if (r.status() >= 500 && u.startsWith(API)) errors.push('[http500] ' + u + ' ' + r.status());
    });
    await page.goto(BASE + '/', { waitUntil: 'domcontentloaded' });
    if (needAuth) {
      await page.evaluate((t) => {
        localStorage.setItem('gbq_access_token', t);
      }, token);
    }
    await page.goto(BASE + route, { waitUntil: 'networkidle2', timeout: 60000 }).catch(e => errors.push('[goto] ' + e.message));
    await new Promise(r => setTimeout(r, 2500));
    const title = await page.title();
    const bodyText = (await page.evaluate(() => document.body.innerText || '')).slice(0, 4000);
    const shot = path.join(SHOTS, name + '.png');
    await page.screenshot({ path: shot, fullPage: false });
    const blank = bodyText.trim().length < 20;
    results.push({ name, route, title, blank, errors, shot, text: bodyText.replace(/\s+/g, ' ').slice(0, 160) });
    await page.close();
  }
  await browser.close();

  let bad = 0;
  for (const r of results) {
    const ok = r.errors.length === 0 && !r.blank;
    if (!ok) bad++;
    console.log(`${ok ? 'PASS' : 'FAIL'}  ${r.route.padEnd(16)} title=${r.title} blank=${r.blank}`);
    if (r.text) console.log('      text:', r.text);
    for (const e of r.errors) console.log('      ', e);
  }
  console.log(`\n页面 ${results.length} 个，异常 ${bad} 个`);
  process.exit(bad ? 1 : 0);
}

main().catch(e => { console.error(e); process.exit(2); });
