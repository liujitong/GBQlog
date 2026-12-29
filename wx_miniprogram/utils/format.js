function parseUtc(value) {
  if (!value) return null
  const text = String(value).trim()
  if (!text) return null
  // 后端返回 UTC 时间且通常不带时区后缀；直接 new Date(text) 会被当成设备本地时间
  if (/[zZ]$/.test(text) || /[+-]\d{2}:?\d{2}$/.test(text)) {
    return new Date(text)
  }
  const iso = text.indexOf(' ') >= 0 ? text.replace(' ', 'T') : text
  return new Date(iso + 'Z')
}

function pad(n) {
  return n < 10 ? '0' + n : '' + n
}

function formatDate(date, withSeconds) {
  if (!date || isNaN(date.getTime())) return ''
  let out = date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate())
    + ' ' + pad(date.getHours()) + ':' + pad(date.getMinutes())
  if (withSeconds) out += ':' + pad(date.getSeconds())
  return out
}

function utcToLocal(value, withSeconds) {
  if (!value) return '—'
  const d = parseUtc(value)
  const formatted = formatDate(d, withSeconds)
  return formatted || String(value)
}

function formatDateTimeLocal(date) {
  return formatDate(date, false)
}

const QSL_SENT = { Y: '已寄出', N: '未寄出', R: '已请求', Q: '已排队', I: '无需寄出' }
const QSL_RCVD = { Y: '已收到', N: '未收到', R: '已索卡' }
const CARD_STATUS = {
  PENDING: '待寄出', QUEUED: '已排期', SENT: '已寄出', SIGNED: '已签收',
  IGNORED: '无需寄出', EXPECTED: '等待来卡', REQUESTED: '已索卡', RECEIVED: '已收到',
  CANCELLED: '已取消'
}
const VIA_TEXT = { B: '卡片局', D: '直邮', E: '电子', H: '面交', M: '管理员' }
const SOURCE_TEXT = {
  PUBLIC_LINK: '对方自助确认',
  MANUAL: '本机手动标记',
  IMPORT: 'ADIF 导入',
  LOTW: 'LoTW',
  EQSL: 'eQSL',
  LEGACY: '老版本迁移'
}

function qslSentText(v) {
  return QSL_SENT[v] || (v ? String(v) : '—')
}
function qslRcvdText(v) {
  return QSL_RCVD[v] || (v ? String(v) : '—')
}
function cardStatusText(v) {
  return CARD_STATUS[v] || (v ? String(v) : '—')
}
function viaText(v) {
  return VIA_TEXT[v] || (v ? String(v) : '—')
}
function sourceText(v) {
  return SOURCE_TEXT[v] || (v ? String(v) : '—')
}

function regionText(item) {
  if (!item) return ''
  const value = item.subdivision || item.subdivisionEn || ''
  if (value) return value
  const state = item.state || ''
  return state && state !== item.country && state !== item.countryZh && state !== item.countryEn ? state : ''
}

/** 呼号右侧的旗帜 + DXCC 实体 + 下一级地区，如「🇨🇳 中国 · 江西省」。 */
function dxccText(item) {
  if (!item) return ''
  const country = item.countryZh || item.countryEn || item.country || ''
  const region = regionText(item)
  const flag = item.flag || ''
  const place = [country, region].filter(Boolean).join(' · ')
  return [flag, place].filter(Boolean).join(' ')
}

/** 卡片签收接口把对方 / 台站字段带前缀拆开返回。 */
function cardDxccText(card, prefix) {
  if (!card || !prefix) return ''
  return dxccText({
    flag: card[prefix + 'Flag'],
    countryZh: card[prefix + 'CountryZh'],
    countryEn: card[prefix + 'CountryEn'],
    country: card[prefix + 'Country'],
    subdivision: card[prefix + 'Subdivision'],
    subdivisionEn: card[prefix + 'SubdivisionEn']
  })
}

module.exports = {
  parseUtc,
  utcToLocal,
  formatDateTimeLocal,
  qslSentText,
  qslRcvdText,
  cardStatusText,
  viaText,
  sourceText,
  regionText,
  dxccText,
  cardDxccText
}