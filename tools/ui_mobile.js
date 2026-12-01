// 移动端与英文界面检查：390px 竖屏下逐页检查横向溢出，并验证英文文案。
// 用法：GBQ_BASE=http://<host>:8088 GBQ_USER=admin GBQ_PASS=*** node ui_mobile.js
const puppeteer = require('puppeteer-core');
const path = require('path');

const BASE = process.env.GBQ_BASE || 'http://localhost:8088';
const API = process.env.GBQ_API || BASE;
const USER = process.env.GBQ_USER || 'admin';
const PASS = process.env.GBQ_PASS || 'admin123';
const EDGE = process.env.GBQ_EDGE || 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const SHOTS = process.env.GBQ_SHOTS || path.join(__dirname, 'shots');

const ROUTES = ['/dashboard', '/qso', '/logbooks', '/stats', '/globe', '/qsl', '/lotw',
  '/resources', '/profile', '/admin', '/public/log'];

let fails = 0;
const check = (n, ok, d = '') => { console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${ok ? '' : '  ' + d}`); if (!ok) fails++; };

(async () => {
  const fs = require('fs');
  fs.mkdirSync(SHOTS, { recursive: true });
  const login = await (await fetch(API + '/api/auth/login', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASS, encrypted: false }),
  })).json();
  if (login.code !== 200) throw new Error('登录失败：' + JSON.stringify(login));
  const token = login.data.accessToken;

  const browser = await puppeteer.launch({
    executablePath: EDGE, headless: 'new', args: ['--no-sandbox', '--disable-gpu'],
  });

  // ---- 1. 移动端逐页检查（iPhone 12 竖屏 390×844）----
  const page = await browser.newPage();
  await page.setViewport({ width: 390, height: 844, isMobile: true, deviceScaleFactor: 2 });
  const pageErrors = [];
  page.on('pageerror', e => pageErrors.push(String(e).slice(0, 160)));
  page.on('console', m => { if (m.type() === 'error') pageErrors.push(m.text().slice(0, 160)); });

  for (const route of ROUTES) {
    await page.goto(BASE + '/', { waitUntil: 'domcontentloaded' });
    await page.evaluate(t => localStorage.setItem('gbq_access_token', t), token);
    await page.goto(BASE + route, { waitUntil: 'networkidle2', timeout: 60000 }).catch(() => {});
    await new Promise(r => setTimeout(r, 2200));
    const m = await page.evaluate(() => ({
      sw: document.documentElement.scrollWidth,
      cw: document.documentElement.clientWidth,
      len: document.body.innerText.trim().length,
    }));
    check(`移动端 ${route} 无横向溢出且有内容`,
      m.sw <= m.cw + 2 && m.len > 20, `scrollWidth=${m.sw} clientWidth=${m.cw} text=${m.len}`);
    if (route === '/dashboard') {
      await page.screenshot({ path: path.join(SHOTS, 'mobile-dashboard.png') });
    }
  }
  check('移动端无 JS 错误', pageErrors.length === 0, pageErrors.join(' | '));
  await page.close();

  // ---- 2. 英文界面 ----
  const en = await browser.newPage();
  await en.setViewport({ width: 1440, height: 960 });
  const enErrors = [];
  en.on('pageerror', e => enErrors.push(String(e).slice(0, 160)));
  en.on('console', m => { if (m.type() === 'error') enErrors.push(m.text().slice(0, 160)); });
  await en.goto(BASE + '/', { waitUntil: 'domcontentloaded' });
  await en.evaluate(t => {
    localStorage.setItem('gbq_access_token', t);
    localStorage.setItem('gbq_locale', 'en');
  }, token);
  await en.goto(BASE + '/dashboard', { waitUntil: 'networkidle2' });
  await new Promise(r => setTimeout(r, 2500));
  const text = await en.evaluate(() => document.body.innerText);
  check('英文界面导航与文案', /Dashboard/.test(text) && /QSO Log|Logbook/i.test(text), text.slice(0, 160));
  check('英文界面无中文菜单残留', !/仪表盘|通联日志|日志簿/.test(text), text.slice(0, 200));
  check('英文界面无 JS 错误', enErrors.length === 0, enErrors.join(' | '));
  await en.screenshot({ path: path.join(SHOTS, 'dashboard-en.png') });
  await en.close();

  await browser.close();
  console.log(fails ? `\n失败 ${fails} 项` : '\n移动端与英文界面检查全部通过');
  process.exit(fails ? 1 : 0);
})().catch(e => { console.error(e); process.exit(2); });