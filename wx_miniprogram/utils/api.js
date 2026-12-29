const config = require('../config.js')

function getBaseUrl() {
  let base = ''
  try {
    const app = getApp()
    base = (app && app.globalData && app.globalData.apiBaseOverride) || ''
  } catch (e) {
    base = ''
  }
  if (!base) {
    try {
      base = wx.getStorageSync('gbq_api_base') || ''
    } catch (e) {
      base = ''
    }
  }
  base = base || config.apiBase || ''
  return String(base).trim().replace(/\/+$/, '')
}

function assetUrl(path) {
  if (!path) return ''
  const s = String(path)
  if (/^https?:\/\//i.test(s)) return s
  if (s.startsWith('/')) return getBaseUrl() + s
  return s
}

function cleanQuery(data) {
  const out = {}
  if (!data) return out
  Object.keys(data).forEach((key) => {
    const value = data[key]
    if (value === undefined || value === null || value === '') return
    out[key] = value
  })
  return out
}

function request(method, path, data) {
  return new Promise((resolve, reject) => {
    const url = getBaseUrl() + '/api' + path
    const options = {
      url,
      method,
      header: Object.assign(
        {
          'Content-Type': 'application/json',
          // 操作审计识别端：小程序游客操作统一归为 MINIPROGRAM
          'X-GBQ-Client': 'miniprogram'
        },
        config.clientVersion ? { 'X-GBQ-Client-Version': config.clientVersion } : {}
      ),
      timeout: 20000,
      success(res) {
        const body = res.data
        if (res.statusCode >= 200 && res.statusCode < 300 && body && typeof body.code === 'number') {
          if (body.code === 200) {
            resolve(body.data)
          } else {
            reject(new Error(body.message || '请求失败'))
          }
          return
        }
        if (res.statusCode === 401) {
          reject(new Error('登录已失效'))
          return
        }
        reject(new Error((body && body.message) || ('请求失败（' + res.statusCode + '）')))
      },
      fail(err) {
        const raw = (err && err.errMsg) || ''
        const message = raw.indexOf('timeout') >= 0 ? '请求超时，请稍后重试' : '网络异常，请检查网络后重试'
        reject(new Error(message))
      }
    }
    if (method === 'GET') {
      const query = cleanQuery(data)
      if (Object.keys(query).length) options.data = query
    } else if (data !== undefined) {
      options.data = data
    }
    wx.request(options)
  })
}

module.exports = {
  get: (path, data) => request('GET', path, data),
  post: (path, data) => request('POST', path, data),
  getBaseUrl,
  assetUrl,
  cleanQuery
}