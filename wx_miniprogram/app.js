const config = require('./config.js')

App({
  globalData: {
    site: { name: config.siteNameFallback, icon: '' },
    version: ''
  },
  onLaunch() {
    // 开发者可在调试时通过 Storage 覆盖 API 地址，无需改代码
    try {
      const override = wx.getStorageSync('gbq_api_base')
      if (override && typeof override === 'string') {
        this.globalData.apiBaseOverride = override
      }
    } catch (e) {
      // ignore
    }
  }
})
