// 公开页多语言入口。每种语言一个独立文件，见 ./locales/public.*.js。
import zhCN from './locales/public.zh-CN.js'
import zhTW from './locales/public.zh-TW.js'
import en from './locales/public.en.js'
import ja from './locales/public.ja.js'
import es from './locales/public.es.js'

export const PUBLIC_LANGUAGES = [
  {
    "code": "zh-CN",
    "label": "中文"
  },
  {
    "code": "zh-TW",
    "label": "繁體中文"
  },
  {
    "code": "en",
    "label": "English"
  },
  {
    "code": "ja",
    "label": "日本語"
  },
  {
    "code": "es",
    "label": "Español"
  }
]

export const PUBLIC_MESSAGES = {
  'zh-CN': zhCN,
  'zh-TW': zhTW,
  'en': en,
  'ja': ja,
  'es': es
}
