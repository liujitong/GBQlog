const api = require('../../utils/api.js')
const fmt = require('../../utils/format.js')
const config = require('../../config.js')

const BAND_OPTIONS = ['全部波段', '160m', '80m', '60m', '40m', '30m', '20m', '17m', '15m', '12m', '10m', '6m', '2m', '70cm']
const MODE_OPTIONS = ['全部模式', 'CW', 'SSB', 'FM', 'AM', 'RTTY', 'FT8', 'FT4', 'PSK31', 'JS8', 'MFSK', 'SSTV']

Page({
  data: {
    siteName: config.siteNameFallback,
    siteIcon: '',
    version: '',
    loadingBooks: true,
    books: [],
    currentId: null,
    cardData: null,
    cardStats: [],
    callsign: '',
    bandOptions: BAND_OPTIONS,
    modeOptions: MODE_OPTIONS,
    bandIndex: 0,
    modeIndex: 0,
    hasFilter: false,
    rows: [],
    total: 0,
    page: 1,
    pageSize: config.pageSize,
    loadingRows: false,
    loadingMore: false
  },

  onLoad() {
    this.loadMeta()
    this.loadBooks()
  },

  async onPullDownRefresh() {
    try {
      await this.loadMeta()
      await this.loadBooks(true)
    } finally {
      wx.stopPullDownRefresh()
    }
  },

  async loadMeta() {
    try {
      const [cfg, site] = await Promise.all([
        api.get('/meta/config').catch(() => ({})),
        api.get('/meta/site').catch(() => ({}))
      ])
      const siteName = (site && site.name) || config.siteNameFallback
      const app = getApp()
      if (app && app.globalData) {
        app.globalData.site = { name: siteName, icon: (site && site.icon) || '' }
        app.globalData.version = (cfg && cfg.version) || ''
      }
      if (siteName) wx.setNavigationBarTitle({ title: siteName })
      this.setData({
        siteName,
        siteIcon: (site && site.icon) ? api.assetUrl(site.icon) : '',
        version: (cfg && cfg.version) || ''
      })
    } catch (e) {
      // 元信息失败不影响日志列表
    }
  },

  async loadBooks(keepBook) {
    this.setData({ loadingBooks: true })
    try {
      const books = await api.get('/public/logbooks')
      const list = Array.isArray(books) ? books : []
      if (!list.length) {
        this.setData({ books: [], currentId: null, rows: [], total: 0, cardData: null, cardStats: [] })
        return
      }
      let currentId = keepBook ? this.data.currentId : null
      if (!currentId || !list.some((b) => b.id === currentId)) {
        currentId = list[0].id
      }
      this.setData({ books: list, currentId })
      await Promise.all([this.loadRows(true), this.loadCards()])
    } catch (e) {
      this.setData({ books: [], rows: [], total: 0, cardData: null, cardStats: [] })
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    } finally {
      this.setData({ loadingBooks: false })
    }
  },

  async loadRows(reset) {
    const logbookId = this.data.currentId
    if (!logbookId) return
    const page = reset ? 1 : this.data.page + 1
    this.setData(reset ? { loadingRows: true } : { loadingMore: true })
    try {
      const band = this.data.bandIndex > 0 ? BAND_OPTIONS[this.data.bandIndex] : ''
      const mode = this.data.modeIndex > 0 ? MODE_OPTIONS[this.data.modeIndex] : ''
      const callsign = (this.data.callsign || '').trim()
      const data = await api.get('/public/logbooks/' + logbookId + '/qso', {
        callsign: callsign || undefined,
        band: band || undefined,
        mode: mode || undefined,
        page,
        size: this.data.pageSize
      })
      const incoming = (data.records || []).map((r) => this.mapRow(r))
      const rows = reset ? incoming : this.data.rows.concat(incoming)
      this.setData({
        rows,
        total: data.total || 0,
        page: data.page || page
      })
    } catch (e) {
      if (reset) {
        this.setData({ rows: [], total: 0 })
      }
      wx.showToast({ title: e.message || '加载失败', icon: 'none' })
    } finally {
      this.setData({ loadingRows: false, loadingMore: false })
    }
  },

  mapRow(r) {
    const country = r.countryZh || r.countryEn || r.country || ''
    return {
      id: r.id,
      callsign: r.callsign || '—',
      timeText: fmt.utcToLocal(r.qsoTimeUtc),
      dxccText: fmt.dxccText(r),
      countryLabel: country || '—',
      band: r.band || '—',
      mode: r.mode || '—',
      rstSent: r.rstSent || '—',
      rstRecv: r.rstRecv || '—',
      grid: r.grid || '',
      confirmed: !!r.confirmed,
      signed: !!r.signed,
      qslSentText: fmt.qslSentText(r.qslSent),
      qslRcvdText: fmt.qslRcvdText(r.qslRcvd)
    }
  },

  async loadCards() {
    const logbookId = this.data.currentId
    if (!logbookId) return
    try {
      const cardData = await api.get('/public/logbooks/' + logbookId + '/cards')
      if (!cardData) {
        this.setData({ cardData: null, cardStats: [] })
        return
      }
      this.setData({
        cardData,
        cardStats: [
          { label: '寄出', value: cardData.outbound || 0 },
          { label: '收到', value: cardData.inbound || 0 },
          { label: '已签收', value: cardData.signed || 0 },
          { label: '已收到', value: cardData.received || 0 }
        ]
      })
    } catch (e) {
      this.setData({ cardData: null, cardStats: [] })
    }
  },

  onBookTap(e) {
    const id = Number(e.currentTarget.dataset.id)
    if (!id || id === this.data.currentId) return
    this.setData({ currentId: id, rows: [], total: 0, cardData: null, cardStats: [] })
    this.loadRows(true)
    this.loadCards()
  },

  onCallsignInput(e) {
    this.setData({ callsign: e.detail.value })
  },

  onBandChange(e) {
    this.setData({ bandIndex: Number(e.detail.value) })
    this.applyFilter()
  },

  onModeChange(e) {
    this.setData({ modeIndex: Number(e.detail.value) })
    this.applyFilter()
  },

  applyFilter() {
    const callsign = (this.data.callsign || '').trim()
    this.setData({
      hasFilter: !!(callsign || this.data.bandIndex > 0 || this.data.modeIndex > 0),
      page: 1
    })
    this.loadRows(true)
  },

  resetFilters() {
    this.setData({ callsign: '', bandIndex: 0, modeIndex: 0, hasFilter: false, page: 1 })
    this.loadRows(true)
  },

  loadMore() {
    if (this.data.loadingMore || this.data.loadingRows) return
    if (this.data.rows.length >= this.data.total) return
    this.loadRows(false)
  },

  onShareAppMessage() {
    return {
      title: this.data.siteName + ' · 公开通联日志',
      path: '/pages/index/index'
    }
  }
})