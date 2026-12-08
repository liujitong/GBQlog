import { defineStore } from 'pinia'
import api from '@/api'
import JSEncrypt from 'jsencrypt'

function readUser() {
  try {
    return JSON.parse(localStorage.getItem('gbq_user') || 'null')
  } catch (e) {
    return null
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    accessToken: localStorage.getItem('gbq_access_token') || '',
    refreshToken: localStorage.getItem('gbq_refresh_token') || '',
    user: readUser(),
    config: null
  }),
  getters: {
    isLoggedIn: (state) => !!state.accessToken,
    isAdmin: (state) => state.user?.role === 'SYSTEM_ADMIN',
    isOperator: (state) => state.user?.role === 'OPERATOR',
    isVisitor: (state) => !state.user || state.user.role === 'VISITOR',
    roleLabel: (state) => ({ SYSTEM_ADMIN: '管理员', OPERATOR: '操作员', VISITOR: '访客' }[state.user?.role] || '访客')
  },
  actions: {
    async loadConfig() {
      if (this.config) return this.config
      this.config = await api.get('/meta/config')
      return this.config
    },
    async encryptPassword(raw) {
      const config = await this.loadConfig()
      if (!config?.rsaEnabled) return { password: raw, encrypted: false }
      const key = await api.get('/auth/public-key')
      if (!key?.publicKey) return { password: raw, encrypted: false }
      const rsa = new JSEncrypt()
      rsa.setPublicKey(key.publicKey)
      const encryptedText = rsa.encrypt(raw)
      return encryptedText
        ? { password: encryptedText, encrypted: true }
        : { password: raw, encrypted: false }
    },
    applySession(data) {
      this.accessToken = data.accessToken
      this.refreshToken = data.refreshToken
      this.user = data.user
      localStorage.setItem('gbq_access_token', data.accessToken)
      localStorage.setItem('gbq_refresh_token', data.refreshToken)
      localStorage.setItem('gbq_user', JSON.stringify(data.user))
    },
    async login(username, password) {
      const { password: payload, encrypted } = await this.encryptPassword(password)
      const data = await api.post('/auth/login', { username, password: payload, encrypted })
      this.applySession(data)
      return data.user
    },
    async register(form) {
      const { password: payload, encrypted } = await this.encryptPassword(form.password)
      const data = await api.post('/auth/register', {
        username: form.username,
        nickname: form.nickname,
        email: form.email,
        code: form.code,
        password: payload,
        encrypted
      })
      this.applySession(data)
      return data.user
    },
    async fetchMe() {
      const data = await api.get('/me')
      this.user = data.user
      localStorage.setItem('gbq_user', JSON.stringify(data.user))
      return data
    },
    async changePassword(oldPassword, newPassword) {
      const oldOne = await this.encryptPassword(oldPassword)
      const newOne = await this.encryptPassword(newPassword)
      await api.put('/me/password', {
        oldPassword: oldOne.password,
        newPassword: newOne.password,
        encrypted: oldOne.encrypted && newOne.encrypted
      })
    },
    logout() {
      this.accessToken = ''
      this.refreshToken = ''
      this.user = null
      localStorage.removeItem('gbq_access_token')
      localStorage.removeItem('gbq_refresh_token')
      localStorage.removeItem('gbq_user')
      localStorage.removeItem('gbq_logbook')
    }
  }
})
