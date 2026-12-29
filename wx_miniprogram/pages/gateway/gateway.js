const api = require('../../utils/api.js')

Page({
  data: {
    loading: true,
    error: '',
    scene: ''
  },

  onLoad(options) {
    let scene = (options && options.scene) || ''
    if (scene) {
      try {
        scene = decodeURIComponent(scene)
      } catch (e) {
        // 保留原值
      }
    }
    this.scene = scene
    if (options && options.token && options.type) {
      const token = encodeURIComponent(options.token)
      const route = options.type === 'card'
        ? '/pages/card-sign/card-sign?token=' + token
        : (options.type === 'qso-card'
          ? '/pages/confirm/confirm?token=' + token + '&mode=card'
          : '/pages/confirm/confirm?token=' + token)
      wx.redirectTo({ url: route })
      return
    }
    this.resolveScene()
  },

  async resolveScene() {
    if (!this.scene) {
      this.setData({ loading: false, error: '缺少二维码参数' })
      return
    }
    this.setData({ loading: true, error: '' })
    try {
      const data = await api.get('/public/mp/resolve', { scene: this.scene })
      if (!data || !data.route) {
        throw new Error('二维码无效或已过期')
      }
      wx.redirectTo({ url: data.route })
    } catch (e) {
      this.setData({ loading: false, error: e.message || '二维码无效或已过期' })
    }
  },

  retry() {
    this.resolveScene()
  },

  goHome() {
    wx.switchTab({ url: '/pages/index/index' })
  }
})