import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
// 国旗用 SVG 而不是 emoji：Windows 上的 Segoe UI Emoji 不渲染「区域指示符号对」，
// 🇨🇳 会退化成两个字母方块，看起来像旗帜没生效。
import 'flag-icon-css/css/flag-icons.min.css'
import './styles/main.css'
import App from './App.vue'
import router from './router'
import i18n from './i18n'

const app = createApp(App)
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}
app.use(createPinia())
app.use(router)
app.use(i18n)
app.use(ElementPlus, { locale: zhCn })
app.mount('#app')
