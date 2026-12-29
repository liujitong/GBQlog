const api = require('../../utils/api.js')
const fmt = require('../../utils/format.js')
const config = require('../../config.js')

const CARD_NEED_OPTIONS = [
  { value: '1', label: '需要交换' },
  { value: '0', label: '无需卡片' },
  { value: '2', label: '先前已交换' }
]
const VIA_OPTIONS = [
  { value: 'B', label: '卡片局' },
  { value: 'D', label: '直邮' },
  { value: 'E', label: '电子' },
  { value: 'M', label: '管理员' }
]
const LANG_OPTIONS = [
  { value: 'zh', label: '中文' },
  { value: 'en', label: 'English' }
]

Page({
  data: {
    token: '',
    mode: 'confirm',
    loading: true,
    error: '',
    siteName: config.siteNameFallback,
    version: '',
    qso: {},
    timeText: '',
    countryLabel: '—',
    headDxccText: '',
    confirmedAtText: '',
    signedAtText: '',
    sourceText: '',
    qslViaText: '',
    qsoSentText: '',
    cardNeedOptions: CARD_NEED_OPTIONS,
    viaOptions: VIA_OPTIONS,
    langOptions: LANG_OPTIONS,
    confirmForm: { callsign: '', rstSent: '', rstRecv: '', antenna: '', cardNeed: '1', note: '' },
    signForm: { callsign: '', qslVia: 'B', note: '' },
    mailForm: { email: '', lang: 'zh' },
    submitting: false,
    signing: false,
    mailing: false
  },

  onLoad(options) {
    const token = (options && options.token) ? decodeURIComponent(options.token) : ''
    const mode = options && options.mode === 'card' ? 'card' : 'confirm'
    this.setData({ token, mode })
    this.updateTitle(mode)
    this.loadMeta()
    if (token) {
      this.loadQso()
    } else {
      this.setData({ loading: false, error: '链接无效或已过期' })
    }
  },

  updateTitle(mode) {
    wx.setNavigationBarTitle({
      title: (this.data.siteName || config.siteNameFallback) + ' · ' + (mode === 'card' ? '卡片签收' : '通联确认')
    })
  },

  async loadMeta() {
    try {
      const [cfg, site] = await Promise.all([
        api.get('/meta/config').catch(() => ({})),
        api.get('/meta/site').catch(() => ({}))
      ])
      const siteName = (site && site.name) || config.siteNameFallback
      this.setData({ siteName, version: (cfg && cfg.version) || '' })
      this.updateTitle(this.data.mode)
    } catch (e) {
      // 忽略元信息错误
    }
  },

  async loadQso() {
    this.setData({ loading: true, error: '' })
    try {
      const q = await api.get('/public/qso/' + this.data.token)
      const prevConfirm = this.data.confirmForm
      const prevSign = this.data.signForm
      this.setData({
        qso: q,
        timeText: fmt.utcToLocal(q.qsoTimeUtc),
        countryLabel: q.countryZh || q.countryEn || q.country || '—',
        headDxccText: fmt.dxccText(q),
        confirmedAtText: fmt.utcToLocal(q.confirmedAt),
        signedAtText: fmt.utcToLocal(q.signedAt),
        sourceText: fmt.sourceText(q.confirmSource),
        qslViaText: q.qslSentVia ? fmt.viaText(q.qslSentVia) : '',
        qsoSentText: fmt.qslSentText(q.qslSent),
        confirmForm: {
          callsign: prevConfirm.callsign || q.callsign || '',
          rstSent: prevConfirm.rstSent || q.rstRecv || '59',
          rstRecv: prevConfirm.rstRecv || q.rstSent || '59',
          antenna: prevConfirm.antenna || q.peerAntenna || '',
          cardNeed: prevConfirm.cardNeed || q.cardNeed || '1',
          note: prevConfirm.note || ''
        },
        signForm: {
          callsign: prevSign.callsign || q.callsign || '',
          qslVia: prevSign.qslVia || q.qslSentVia || 'B',
          note: prevSign.note || ''
        }
      })
    } catch (e) {
      this.setData({ error: e.message || '无法读取该通联记录' })
    } finally {
      this.setData({ loading: false })
    }
  },

  onConfirmInput(e) {
    const field = e.currentTarget.dataset.field
    this.setData({ ['confirmForm.' + field]: e.detail.value })
  },

  onConfirmCallBlur() {
    const value = (this.data.confirmForm.callsign || '').trim().toUpperCase()
    this.setData({ 'confirmForm.callsign': value })
  },

  selectCardNeed(e) {
    this.setData({ 'confirmForm.cardNeed': e.currentTarget.dataset.value })
  },

  onSignInput(e) {
    const field = e.currentTarget.dataset.field
    this.setData({ ['signForm.' + field]: e.detail.value })
  },

  onSignCallBlur() {
    const value = (this.data.signForm.callsign || '').trim().toUpperCase()
    this.setData({ 'signForm.callsign': value })
  },

  selectVia(e) {
    this.setData({ 'signForm.qslVia': e.currentTarget.dataset.value })
  },

  onMailInput(e) {
    this.setData({ 'mailForm.email': e.detail.value })
  },

  selectLang(e) {
    this.setData({ 'mailForm.lang': e.currentTarget.dataset.value })
  },

  async doConfirm() {
    const callsign = (this.data.confirmForm.callsign || '').trim().toUpperCase()
    if (!callsign) {
      wx.showToast({ title: '请填写你的呼号', icon: 'none' })
      return
    }
    const form = this.data.confirmForm
    this.setData({ submitting: true })
    try {
      await api.post('/public/qso/' + this.data.token + '/confirm', {
        callsign,
        rstSent: form.rstSent,
        rstRecv: form.rstRecv,
        antenna: form.antenna,
        cardNeed: form.cardNeed,
        note: form.note
      })
      wx.showToast({ title: '确认成功', icon: 'success' })
      await this.loadQso()
    } catch (e) {
      wx.showToast({ title: e.message || '确认失败', icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  },

  async doSign() {
    const form = this.data.signForm
    this.setData({ signing: true })
    try {
      await api.post('/public/qso/' + this.data.token + '/sign', {
        callsign: (form.callsign || '').trim().toUpperCase() || undefined,
        qslVia: form.qslVia,
        note: form.note
      })
      wx.showToast({ title: '卡片已签收', icon: 'success' })
      await this.loadQso()
    } catch (e) {
      wx.showToast({ title: e.message || '签收失败', icon: 'none' })
    } finally {
      this.setData({ signing: false })
    }
  },

  async doSendAddress() {
    const email = (this.data.mailForm.email || '').trim()
    if (!email) {
      wx.showToast({ title: '请先填写你的邮箱', icon: 'none' })
      return
    }
    this.setData({ mailing: true })
    try {
      const res = await api.post('/public/qso/' + this.data.token + '/address-mail', {
        email,
        lang: this.data.mailForm.lang
      })
      wx.showToast({ title: '已发送到 ' + ((res && res.to) || email), icon: 'none' })
      this.setData({ 'mailForm.email': '' })
    } catch (e) {
      wx.showToast({ title: e.message || '发送失败', icon: 'none' })
    } finally {
      this.setData({ mailing: false })
    }
  },

  switchMode(e) {
    const mode = e.currentTarget.dataset.mode
    if (!mode || mode === this.data.mode) return
    wx.navigateTo({
      url: '/pages/confirm/confirm?token=' + encodeURIComponent(this.data.token) + (mode === 'card' ? '&mode=card' : '')
    })
  },

  retry() {
    this.loadQso()
  },

  goHome() {
    wx.switchTab({ url: '/pages/index/index' })
  }
})