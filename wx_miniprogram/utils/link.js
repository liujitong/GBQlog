/**
 * 解析公开确认 / 签收链接与其他二维码内容（纯函数，可在 Node 中单测）。
 * 返回 { kind: 'confirm' | 'qso-card' | 'card', token } 或 null。
 * 既支持完整 URL，也支持用户只粘贴路径、或带空白/引号的内容。
 */
function normalize(raw) {
  if (raw === null || raw === undefined) return ''
  let text = String(raw).trim()
  if (!text) return ''
  try {
    text = decodeURIComponent(text)
  } catch (e) {
    // 保留原串
  }
  return text.replace(/^[\s"'<>]+|[\s"'<>]+$/g, '')
}

function parsePublicLink(raw) {
  const text = normalize(raw)
  if (!text) return null

  // /public/qso/{token}/card —— 必须先于 /public/qso/{token} 匹配
  let m = text.match(/\/public\/qso\/([A-Za-z0-9_-]+)\/card(?:[?#/]|$)/)
  if (m) return { kind: 'qso-card', token: m[1] }

  // /public/qso/{token}（通联确认）
  m = text.match(/\/public\/qso\/([A-Za-z0-9_-]+)(?:[?#/]|$)/)
  if (m) return { kind: 'confirm', token: m[1] }

  // 老版 /public/sign/{token} 直接进入卡片签收
  m = text.match(/\/public\/sign\/([A-Za-z0-9_-]+)(?:[?#/]|$)/)
  if (m) return { kind: 'qso-card', token: m[1] }

  // /public/card/{token}（独立 QSL 卡片签收）
  m = text.match(/\/public\/card\/([A-Za-z0-9_-]+)(?:[?#/]|$)/)
  if (m) return { kind: 'card', token: m[1] }

  // 小程序内部路径或带参数的 route（用于小程序码/调试）
  m = text.match(/pages\/confirm\/confirm\?token=([A-Za-z0-9_-]+)(?:&[^#\s]*)?/)
  if (m) {
    return { kind: /[?&]mode=card(?:&|$)/.test(text) ? 'qso-card' : 'confirm', token: m[1] }
  }
  m = text.match(/pages\/card-sign\/card-sign\?token=([A-Za-z0-9_-]+)/)
  if (m) return { kind: 'card', token: m[1] }

  // 直接粘贴 token 不支持（无法判断确认还是签收），避免误跳转
  return null
}

function routeForLink(link) {
  if (!link || !link.token) return ''
  const token = encodeURIComponent(link.token)
  if (link.kind === 'card') {
    return '/pages/card-sign/card-sign?token=' + token
  }
  if (link.kind === 'qso-card') {
    return '/pages/confirm/confirm?token=' + token + '&mode=card'
  }
  return '/pages/confirm/confirm?token=' + token
}

module.exports = { parsePublicLink, routeForLink }