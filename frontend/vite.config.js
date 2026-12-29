import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'
import { readFileSync } from 'node:fs'

const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8'))

export default defineConfig({
  plugins: [vue()],
  define: {
    __APP_VERSION__: JSON.stringify(pkg.version)
  },
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  // `npm run preview` 预览生产构建产物时同样需要代理 /api，
  // 这样本地可以直接在 8088 上验证 dist（与 Docker 里的 nginx 入口一致）。
  preview: {
    port: 8088,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    outDir: 'dist',
    chunkSizeWarningLimit: 1000,
    rollupOptions: {
      output: {
        // 拆出稳定的第三方依赖：业务代码更新后，浏览器仍可命中缓存；
        // 图表 / 地图 / 二维码只有对应页面才加载。
        manualChunks(id) {
          if (!id.includes('node_modules')) return
          const p = id.replace(/\\/g, '/')
          if (p.includes('@element-plus/icons-vue')) return 'vue-vendor'
          if (p.includes('element-plus')) return 'element-plus'
          if (p.includes('echarts') || p.includes('zrender')) return 'echarts'
          if (p.includes('leaflet')) return 'leaflet'
          if (p.includes('qrcode')) return 'qrcode'
          if (p.includes('/vue/') || p.includes('vue-router') || p.includes('pinia')
            || p.includes('@vue/') || p.includes('vue-i18n') || p.includes('@intlify')) return 'vue-vendor'
          return 'vendor'
        }
      }
    }
  }
})
