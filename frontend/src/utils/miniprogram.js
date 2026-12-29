import api from '@/api'

let cachedEnabled = null

/** 后端是否已配置微信小程序 AppID/AppSecret（公开 meta 配置，失败按未启用处理）。 */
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