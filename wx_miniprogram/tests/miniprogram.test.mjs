import test from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { readFileSync, existsSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import path from 'node:path'

const require = createRequire(import.meta.url)
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const { parsePublicLink, routeForLink } = require('../utils/link.js')
const fmt = require('../utils/format.js')
const api = require('../utils/api.js')

test('解析公开确认/签收链接的四种路径', () => {
  assert.deepEqual(
    parsePublicLink('https://ham.example.com/public/qso/abcDEF_123'),
    { kind: 'confirm', token: 'abcDEF_123' }
  )
  assert.deepEqual(
    parsePublicLink('https://ham.example.com/public/qso/abcDEF_123/card'),
    { kind: 'qso-card', token: 'abcDEF_123' }
  )
  assert.deepEqual(
    parsePublicLink('https://ham.example.com/public/sign/abcDEF_123'),
    { kind: 'qso-card', token: 'abcDEF_123' }
  )
  assert.deepEqual(
    parsePublicLink('https://ham.example.com/public/card/tok-999?from=qr'),
    { kind: 'card', token: 'tok-999' }
  )
})

test('支持带空白/引号、URL 编码与小程序内部路径', () => {
  assert.deepEqual(
    parsePublicLink('  "https://a.example/public/card/xyz_1"  '),
    { kind: 'card', token: 'xyz_1' }
  )
  assert.deepEqual(
    parsePublicLink(encodeURIComponent('https://a.example/public/qso/tok/card')),
    { kind: 'qso-card', token: 'tok' }
  )
  assert.deepEqual(
    parsePublicLink('pages/confirm/confirm?token=t1&mode=card'),
    { kind: 'qso-card', token: 't1' }
  )
  assert.deepEqual(
    parsePublicLink('pages/card-sign/card-sign?token=c1'),
    { kind: 'card', token: 'c1' }
  )
})

test('非法内容与裸 token 不误判', () => {
  assert.equal(parsePublicLink(''), null)
  assert.equal(parsePublicLink('hello world'), null)
  assert.equal(parsePublicLink('abc123'), null)
  assert.equal(parsePublicLink('https://a.example/other/abc'), null)
})

test('链接转小程序路由', () => {
  assert.equal(routeForLink({ kind: 'confirm', token: 't' }), '/pages/confirm/confirm?token=t')
  assert.equal(routeForLink({ kind: 'qso-card', token: 't' }), '/pages/confirm/confirm?token=t&mode=card')
  assert.equal(routeForLink({ kind: 'card', token: 'c' }), '/pages/card-sign/card-sign?token=c')
})

test('UTC 时间按本地时区展示', () => {
  assert.equal(fmt.utcToLocal('2026-10-18T06:30:00'), fmt.formatDateTimeLocal(new Date('2026-10-18T06:30:00Z')))
  assert.equal(fmt.utcToLocal(null), '—')
  assert.equal(fmt.qslSentText('Y'), '已寄出')
  assert.equal(fmt.qslRcvdText('N'), '未收到')
  assert.equal(fmt.viaText('B'), '卡片局')
})

test('呼号徽标：旗帜 + DXCC + 中国省份 / 日本呼号区', () => {
  assert.equal(fmt.dxccText({ flag: '🇨🇳', country: 'China', countryZh: '中国', subdivision: '江西省' }), '🇨🇳 中国 · 江西省')
  assert.equal(fmt.dxccText({ flag: '🇯🇵', country: 'Japan', countryZh: '日本', subdivision: '关东' }), '🇯🇵 日本 · 关东')
  assert.equal(fmt.dxccText({ flag: '🇵🇭', country: 'Philippines', countryZh: '菲律宾' }), '🇵🇭 菲律宾')
  assert.equal(fmt.dxccText({ country: 'China', countryZh: '中国', subdivision: '', state: '中国' }), '中国')
  assert.equal(fmt.cardDxccText({ contactFlag: '🇯🇵', contactCountryZh: '日本', contactSubdivision: '关东' }, 'contact'), '🇯🇵 日本 · 关东')
  assert.equal(fmt.cardDxccText(null, 'contact'), '')
})

test('GET 查询参数剔除 undefined、null 与空字符串', () => {
  assert.deepEqual(
    api.cleanQuery({ callsign: undefined, band: '', mode: null, page: 1, size: 30 }),
    { page: 1, size: 30 }
  )
  assert.deepEqual(api.cleanQuery(null), {})
})

test('小程序工程结构完整且配置合法 AppID', () => {
  const app = JSON.parse(readFileSync(path.join(root, 'app.json'), 'utf8'))
  assert.deepEqual(app.pages, [
    'pages/index/index',
    'pages/scan/scan',
    'pages/confirm/confirm',
    'pages/card-sign/card-sign',
    'pages/gateway/gateway'
  ])
  for (const page of app.pages) {
    for (const ext of ['.js', '.json', '.wxml', '.wxss']) {
      assert.ok(existsSync(path.join(root, page + ext)), `缺少 ${page + ext}`)
    }
  }
  const project = JSON.parse(readFileSync(path.join(root, 'project.config.json'), 'utf8'))
  assert.match(project.appid, /^(touristappid|wx[0-9a-f]{16})$/)
  assert.equal(project.compileType, 'miniprogram')
  const configText = readFileSync(path.join(root, 'config.js'), 'utf8')
  assert.match(configText, /apiBase:\s*'https:\/\//)
})

test('小程序请求携带操作审计使用端标识与版本', () => {
  const source = readFileSync(path.join(root, 'utils/api.js'), 'utf8')
  assert.match(source, /'X-GBQ-Client': 'miniprogram'/)
  assert.match(source, /'X-GBQ-Client-Version': config\.clientVersion/)
  const config = require('../config.js')
  assert.match(config.clientVersion, /^\d+\.\d+\.\d+$/)
})