/**
 * 游客端接口地址与站点默认配置。
 *
 * 正式发布前请确认：
 * 1. 这里填写的域名已在小程序后台「开发管理 → 开发设置 → 服务器域名」中登记为 request 合法域名；
 * 2. 需要 HTTPS（本地调试可在微信开发者工具中勾选「不校验合法域名」）。
 */
module.exports = {
  apiBase: 'https://ham.mlxkj.xyz',
  siteNameFallback: 'GBQlog',
  pageSize: 30,
  clientVersion: '1.83.0'
}
