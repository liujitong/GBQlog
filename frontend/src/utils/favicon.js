/**
 * 浏览器标签页图标跟随站点 logo；未上传时使用内置 favicon.svg。
 */
export function applySiteFavicon(icon) {
  const href = (icon && String(icon).trim()) || '/favicon.svg'
  let link = document.querySelector('link[rel="icon"]')
  if (!link) {
    link = document.createElement('link')
    link.rel = 'icon'
    document.head.appendChild(link)
  }
  link.href = href
  if (!href.endsWith('.svg')) {
    link.type = 'image/png'
  } else {
    link.type = 'image/svg+xml'
  }
}
