const api = require('../../utils/api.js')
const fmt = require('../../utils/format.js')
const config = require('../../config.js')

Page({
  data: {
    token: '',
    loading: true,
    error: '',
    siteName: config.siteNameFallback,
    card: {},
    signedAtText: '',
    viaText: '',
    contactDxccText: '',
    stationDxccText: '',
    form: { callsign: '', note: '' },
    saving: false
  },

  onLoad(options) {
    const token = (options && options.token) ? decodeURIComponent(options.token) : ''
    this.setData({ token })
    this.loadMeta()
    if (token) {
      this.loadCard()
    } else {
      this.setData({ loading: false, error: '链接无效或已过期' })
    }
  },

  async loadMeta() {
    try {
      const site = await api.get('/meta/site').catch(() => ({}))
      const siteName = (site && site.name) || config.siteNameFallback
      this.setData({ siteName })
      wx.setNavigationBarTitle({ title: siteName + ' · 卡片签收' })
    } catch (e) {
      // 忽略
    }
  },

  async loadCard() {
    this.setData({ loading: true, error: '' })
    try {
      const card = await api.get('/public/card/' + this.data.token)
      const prev = this.data.form
      this.setData({
        card,
        signedAtText: fmt.utcToLocal(card.signedAt),
        viaText: card.qslVia ? fmt.viaText(card.qslVia) : '',
        contactDxccText: fmt.cardDxccText(card, 'contact'),
        stationDxccText: fmt.cardDxccText(card, 'station'),
        form: {
          callsign: prev.callsign || card.contactCallsign || '',
          note: prev.note || ''
        }
      })
    } catch (e) {
      this.setData({ error: e.message || '无法读取卡片信息' })
    } finally {
      this.setData({ loading: false })
    }
  },

  onInput(e) {
    const field = e.currentTarget.dataset.field
    this.setData({ ['form.' + field]: e.detail.value })
  },

  onCallBlur() {
    this.setData({ 'form.callsign': (this.data.form.callsign || '').trim().toUpperCase() })
  },

  async doSign() {
    const callsign = (this.data.form.callsign || '').trim().toUpperCase()
    if (!callsign) {
      wx.showToast({ title: '请填写签收人呼号', icon: 'none' })
      return
    }
    this.setData({ saving: true })
    try {
      await api.post('/public/card/' + this.data.token + '/sign', {
        callsign,
        note: (this.data.form.note || '').trim() || undefined
      })
      wx.showToast({ title: '签收成功', icon: 'success' })
      await this.loadCard()
    } catch (e) {
      wx.showToast({ title: e.message || '签收失败', icon: 'none' })
    } finally {
      this.setData({ saving: false })
    }
  },

  retry() {
    this.loadCard()
  },

  goHome() {
    wx.switchTab({ url: '/pages/index/index' })
  }
})