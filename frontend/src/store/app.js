import { defineStore } from 'pinia'
import api from '@/api'

export const useAppStore = defineStore('app', {
  state: () => ({
    meta: null,
    logbooks: [],
    currentId: Number(localStorage.getItem('gbq_logbook') || 0),
    loading: false
  }),
  getters: {
    currentLogbook: (state) => state.logbooks.find((l) => l.id === state.currentId) || state.logbooks[0] || null,
    bands: (state) => state.meta?.bands || [],
    modes: (state) => state.meta?.modes || [],
    canWrite() {
      const role = this.currentLogbook?.role
      return role === 'SUPER_ADMIN' || role === 'OPERATOR'
    },
    canManage() {
      return this.currentLogbook?.role === 'SUPER_ADMIN'
    }
  },
  actions: {
    async loadMeta() {
      if (this.meta) return this.meta
      this.meta = await api.get('/meta/config')
      return this.meta
    },
    async loadLogbooks() {
      this.loading = true
      try {
        this.logbooks = await api.get('/logbooks')
        if (!this.logbooks.some((l) => l.id === this.currentId)) {
          this.currentId = this.logbooks[0]?.id || 0
          localStorage.setItem('gbq_logbook', String(this.currentId))
        }
      } finally {
        this.loading = false
      }
    },
    selectLogbook(id) {
      this.currentId = id
      localStorage.setItem('gbq_logbook', String(id))
    }
  }
})
