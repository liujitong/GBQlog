import { createI18n } from 'vue-i18n'
import zh from './locales/zh-CN.js'
import en from './locales/en.js'





const i18n = createI18n({
  legacy: false,
  locale: localStorage.getItem('gbq_locale') || 'zh-CN',
  fallbackLocale: 'zh-CN',
  messages: { 'zh-CN': zh, en }
})

export default i18n
