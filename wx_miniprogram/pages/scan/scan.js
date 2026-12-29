const { parsePublicLink, routeForLink } = require('../../utils/link.js')

Page({
  data: {
    linkText: ''
  },

  onInput(e) {
    this.setData({ linkText: e.detail.value })
  },

  scan() {
    wx.scanCode({
      onlyFromCamera: false,
      scanType: ['qrCode'],
      success: (res) => {
        this.openText(res.result)
      },
      fail: (err) => {
        if (err && err.errMsg && err.errMsg.indexOf('cancel') >= 0) return
        wx.showToast({ title: '扫码失败', icon: 'none' })
      }
    })
  },

  openLink() {
    this.openText(this.data.linkText)
  },

  openText(raw) {
    const link = parsePublicLink(raw)
    if (!link) {
      wx.showToast({ title: '未识别到确认或签收链接', icon: 'none' })
      return
    }
    wx.navigateTo({ url: routeForLink(link) })
  }
})