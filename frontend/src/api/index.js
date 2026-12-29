import axios from 'axios'
import { ElMessage } from 'element-plus'

const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api',
  timeout: 60000
})

const clientVersion = typeof __APP_VERSION__ === 'string' ? __APP_VERSION__ : ''

function withClientHeaders(config) {
  if (config.headers) {
    config.headers['X-GBQ-Client'] = 'web'
    if (clientVersion) config.headers['X-GBQ-Client-Version'] = clientVersion
  }
  return config
}

let refreshing = null

/**
 * /public/* 是发给对方（没有账号）的公开接口。
 * 这些请求不能带登录态：本机残留的过期 access token 会让后端按登录态判定。
 */
function isPublicRequest(url) {
  return typeof url === 'string' && url.startsWith('/public/')
}

/**
 * 当前是否停在公开页。
 * 公开页的 401 一律不跳登录、不清会话，错误原样抛给页面；提示由页面自己弹，
 * 避免"拦截器弹一条 + 页面再弹一条"。
 */
function onPublicPage() {
  return typeof window !== 'undefined' && window.location.pathname.startsWith('/public/')
}

function clearTokens() {
  localStorage.removeItem('gbq_access_token')
  localStorage.removeItem('gbq_refresh_token')
  localStorage.removeItem('gbq_user')
}

/**
 * 令牌失效时除了清 localStorage，还要清 pinia：
 * 路由守卫读的是 store 里的 accessToken，只清 localStorage 会先放行、再继续 401。
 */
async function clearAuth() {
  clearTokens()
  try {
    const { useAuthStore } = await import('@/store/auth')
    useAuthStore().logout()
  } catch (e) {
    /* pinia 还没就绪（极早期 401），localStorage 已清干净即可 */
  }
}

api.interceptors.request.use((config) => {
  withClientHeaders(config)
  if (isPublicRequest(config.url)) {
    // 公开页不带令牌：不清也不会被过期令牌干扰
    if (config.headers) {
      if (typeof config.headers.delete === 'function') config.headers.delete('Authorization')
      else delete config.headers.Authorization
    }
    return config
  }
  const token = localStorage.getItem('gbq_access_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

api.interceptors.response.use(
  (response) => {
    // blob 下载要把整个响应交回调用方：需要用 content-type 判断是不是错误 JSON
    if (response.config?.responseType === 'blob') return response
    const body = response.data
    if (body && typeof body.code === 'number') {
      if (body.code !== 200) {
        const err = new Error(body.message || '请求失败')
        if (!onPublicPage() && !response.config?.silent) {
          ElMessage.error(err.message)
          err._notified = true
        }
        return Promise.reject(err)
      }
      return body.data
    }
    return body
  },
  async (error) => {
    const { response, config } = error
    const publicPage = onPublicPage()
    if (response && response.status === 401) {
      if (publicPage) {
        // 公开页不受登录态影响：不清令牌、不跳登录
        return Promise.reject(error)
      }
      if (config && !config._retry) {
        const refreshToken = localStorage.getItem('gbq_refresh_token')
        if (refreshToken) {
          config._retry = true
          try {
            refreshing = refreshing || axios.post(
              `${api.defaults.baseURL}/auth/refresh`,
              { refreshToken },
              { headers: { 'X-GBQ-Client': 'web', ...(clientVersion ? { 'X-GBQ-Client-Version': clientVersion } : {}) } }
            )
            const data = await refreshing
            refreshing = null
            const payload = data.data?.data || data.data
            if (payload?.accessToken) {
              localStorage.setItem('gbq_access_token', payload.accessToken)
              localStorage.setItem('gbq_refresh_token', payload.refreshToken)
              localStorage.setItem('gbq_user', JSON.stringify(payload.user))
              config.headers.Authorization = `Bearer ${payload.accessToken}`
              return api(config)
            }
          } catch (e) {
            refreshing = null
          }
        }
      }
      await clearAuth()
      if (location.pathname !== '/login') {
        location.href = '/login'
      }
    }
    if (!publicPage && !config?.silent) {
      const message = response?.data?.message || error.message || '网络异常'
      ElMessage.error(message)
      error._notified = true
    }
    return Promise.reject(error)
  }
)

function headerValue(headers, name) {
  if (!headers) return ''
  if (typeof headers.get === 'function') return headers.get(name) || ''
  return headers[name] || ''
}

/**
 * 下载文件：走统一 api 实例（401 自动续期一次），并按 content-type 识别错误 JSON。
 * 直接裸 axios.get 会把 HTTP 200 + code≠200 的错误体当成 .adi/.csv 存盘。
 */
export async function downloadFile(path, filename) {
  const response = await api.get(path, { responseType: 'blob' })
  const blob = response.data
  const contentType = (headerValue(response.headers, 'content-type') || blob?.type || '').toLowerCase()
  if (contentType.includes('application/json')) {
    let message = ''
    try {
      const body = JSON.parse(await blob.text())
      message = body?.message || ''
    } catch (e) {
      /* 不是合法 JSON 就让调用方回落成自己的文案 */
    }
    throw new Error(message)
  }
  const url = window.URL.createObjectURL(blob instanceof Blob ? blob : new Blob([blob]))
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  window.URL.revokeObjectURL(url)
}

export default api
