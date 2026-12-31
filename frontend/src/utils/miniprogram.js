import api from '@/api'

let cachedEnabled = null

/** 后端是否已启用且已配置微信小程序（公开 meta 配置，失败按未启用处理）。 */
export async function isMiniProgramEnabled() {
  if (typeof cachedEnabled === 'boolean') return cachedEnabled
  try {
    const cfg = await api.get('/meta/config', { silent: true })
    cachedEnabled = !!cfg?.miniprogramEnabled
    return cachedEnabled
  } catch (e) {
    return false
  }
}

/** 当前是否在微信内置浏览器中。 */
export function isWechatBrowser() {
  return typeof navigator !== 'undefined' && /MicroMessenger/i.test(navigator.userAgent || '')
}

/** 请求后端生成小程序码，返回 data URL；未配置或生成失败返回空串，由调用方回退网页二维码。 */
export async function fetchMiniProgramCode(path, body) {
  try {
    const data = await api.post(path, body, { silent: true })
    if (data?.dataUrl) return data.dataUrl
    if (data?.imageBase64) return `data:${data.mimeType || 'image/png'};base64,${data.imageBase64}`
  } catch (e) {
    /* 回退网页二维码 */
  }
  return ''
}

/**
 * 微信内打开公开确认/签收网页时，换取 wxaurl.cn 小程序直达链接。
 * 未开启、生成失败或返回非官方域名时返回空串，调用方留在网页版。
 */
export async function fetchWechatMiniProgramEntry(path, params) {
  try {
    const data = await api.get(path, { silent: true, timeout: 15000, params })
    const url = typeof data === 'string' ? data : data?.urlLink
    if (typeof url === 'string' && /^https:\/\/wxaurl\.cn\//i.test(url)) return url
  } catch (e) {
    /* 回退网页版 */
  }
  return ''
}
