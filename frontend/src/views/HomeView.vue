<template>
  <div class="home-page pub-wrap" :style="homeStyle">
    <div class="home-wrap">
      <PublicLangBar />

      <header class="home-nav">
        <div class="brand">
          <span class="brand-mark" :class="{ 'brand-has-icon': site.icon }">
            <img v-if="site.icon" :src="site.icon" alt="" />
            <template v-else>{{ (site.name || 'G').slice(0, 1) }}</template>
          </span>
          <div>
            <b>{{ site.name }}</b>
            <span>{{ site.brandSubtitle || 'Amateur Radio Logbook' }}</span>
          </div>
        </div>
        <div class="nav-actions">
          <el-button link @click="$router.push('/public/log')">公开日志</el-button>
          <el-button v-if="loggedIn" type="primary" @click="$router.push('/dashboard')">进入控制台</el-button>
          <el-button v-else type="primary" @click="$router.push('/login')">登录</el-button>
        </div>
      </header>

      <section class="hero" :style="{ ...heroStyle, '--hero-text': site.heroTextColor || '#ffffff', '--hero-sub': site.heroTextColor || '#cbd5e1' }">
        <div class="hero-copy">
          <h1>{{ site.title }}</h1>
          <p>{{ site.subtitle }}</p>
          <div class="hero-actions">
            <el-button v-if="!loggedIn" type="primary" size="large" @click="$router.push('/login')">
              登录 / 注册
            </el-button>
            <el-button v-else type="primary" size="large" @click="$router.push('/dashboard')">
              进入控制台
            </el-button>
            <el-button size="large" @click="$router.push('/public/log')">浏览公开日志</el-button>
            <el-button v-if="site.showQrz && site.qrzUrl" size="large" @click="openQrz">QRZ</el-button>
          </div>
        </div>
        <div class="hero-mark">
          <span v-if="!site.icon" class="mark-ring"></span>
          <span class="mark-core mark-icon" :class="{ 'mark-has-icon': site.icon }">
            <img v-if="site.icon" :src="site.icon" alt="" />
            <template v-else>{{ (site.name || 'G').slice(0, 1) }}</template>
          </span>
          <span v-if="site.brandSubtitle" class="mark-caption">{{ site.brandSubtitle }}</span>
        </div>
      </section>

      <section v-if="site.showStats && homeMetrics.length" class="home-stats">
        <div v-for="m in homeMetrics" :key="m.key" class="stat">
          <b>{{ m.value }}</b>
          <span>{{ m.label }}</span>
        </div>
      </section>

      <section v-if="site.showMarkdown && site.markdown" id="home-intro" class="home-custom panel panel-pad intro-panel">
        <IntroFrame :html="site.markdown" />
      </section>

      <section v-if="site.showPublicLogs" id="home-logs" class="logbooks panel panel-pad">
        <div class="section-head">
          <h2>公开日志簿</h2>
          <span class="muted">无需登录即可浏览</span>
        </div>

        <el-skeleton v-if="loading" :rows="3" animated />
        <el-empty v-else-if="!books.length" description="还没有公开的日志簿" />
        <div v-else class="book-grid">
          <article v-for="b in books" :key="b.id" class="book-card" @click="openBook(b)">
            <div class="book-cover" :style="bookCoverStyle">
              <span class="book-spine"></span>
              <span class="book-cover-mark">{{ (b.callsign || b.name || 'G').slice(0, 1).toUpperCase() }}</span>
              <span class="book-cover-badge">{{ b.qsoCount || 0 }} QSO</span>
            </div>
            <div class="book-body">
              <div class="book-title">{{ b.name }}</div>
              <div class="book-meta">
                <span>{{ b.callsign || '公开日志簿' }}</span>
                <span class="book-dot">·</span>
                <span>{{ b.qsoCount || 0 }} 条通联</span>
              </div>
              <div class="book-link">查看公开日志 <span class="book-arrow">→</span></div>
            </div>
          </article>
        </div>
      </section>

      <section v-if="site.showSpots" id="home-spot" class="home-custom panel panel-pad">
        <div class="section-head">
          <h2>呼号 Spot</h2>
          <span v-if="onAir" class="on-air">● 目前 ON AIR · {{ lastSpotText }}</span>
          <a v-else-if="spotList.length" class="spot-hamalert"
             :href="`https://hamalert.org/spot?callsign=${encodeURIComponent(spotList[0])}`"
             target="_blank" rel="noopener">最近没有新的聚合 Spot，去 HamAlert 查看 →</a>
          <span v-else class="muted">还没有配置 Spot 呼号</span>
        </div>
        <div v-if="spots.length" class="spot-table">
          <div v-for="s in spots" :key="s.id" class="spot-row">
            <el-tag size="small" effect="plain">{{ s.source }}</el-tag>
            <span class="mono strong">{{ s.call }}</span>
            <span class="mono">{{ s.mhz ? s.mhz + ' MHz' : '—' }}</span>
            <span>{{ s.mode || '—' }}</span>
            <span class="muted">by {{ s.spotter || '—' }}</span>
            <span class="muted">{{ formatSpotTime(s.spottedAt) }}</span>
            <span v-if="s.reference" class="mono muted">{{ s.reference }}</span>
            <span v-if="s.comment" class="muted spot-comment">{{ s.comment }}</span>
          </div>
        </div>
        <div v-else class="spot-list">
          <template v-if="spotList.length">
            <a v-for="c in spotList" :key="c" class="spot-item"
               :href="`https://hamalert.org/spot?callsign=${encodeURIComponent(c)}`"
               target="_blank" rel="noopener">
              <span class="mono">{{ c }}</span>
              <span class="muted">暂无聚合数据，去 HamAlert 查询 →</span>
            </a>
          </template>
          <el-alert v-else type="info" :closable="false" show-icon
                    title="还没有配置 Spot 呼号，无法跳转 HamAlert"
                    description="请在管理员后台「系统管理 → 站点设置 → Spot 呼号」里填写本站呼号（多个用逗号分隔），保存后这里会自动显示聚合 Spot，并提供 HamAlert 查询链接。" />
        </div>
      </section>

      <nav v-if="site.showMarkdown || site.showPublicLogs || site.showSpots"
           class="home-fab" aria-label="页面导航">
        <button v-if="site.showMarkdown && site.markdown" type="button" @click="scrollTo('home-intro')">
          {{ t('介绍') }}
        </button>
        <button v-if="site.showPublicLogs" type="button" @click="scrollTo('home-logs')">
          {{ t('公开日志簿') }}
        </button>
        <button v-if="site.showSpots" type="button" @click="scrollTo('home-spot')">
          {{ t('SPOT 信息') }}
        </button>
      </nav>

      <footer class="home-foot">
        <span>{{ site.name }} · 业余无线电通联日志管理系统</span>
        <span class="foot-right">
          <a v-if="site.filingNo" class="filing" href="https://beian.miit.gov.cn/" target="_blank" rel="noopener">{{ site.filingNo }}</a>
          <span class="mono">v{{ version || '—' }}</span>
        </span>
      </footer>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import api from '@/api'
import { applySiteFavicon } from '@/utils/favicon'
import { useAuthStore } from '@/store/auth'
import { utcToLocal } from '@/utils/format'
import PublicLangBar from '@/components/PublicLangBar.vue'
import IntroFrame from '@/components/IntroFrame.vue'
import { usePublicLang } from '@/composables/usePublicLang'

const { t } = usePublicLang()
const router = useRouter()
const auth = useAuthStore()
const loggedIn = ref(false)
const books = ref([])
const stats = ref({})
const version = ref('')
const spots = ref([])
let spotTimer = null
onBeforeUnmount(() => { if (spotTimer) clearInterval(spotTimer) })
const site = ref({ name: 'GBQlog', brandSubtitle: 'Amateur Radio Logbook', title: '业余无线电通联日志', subtitle: '', icon: '', background: '', heroBgColor: '', heroBgImage: '', heroTextColor: '', bookBgColor: '', bookBgImage: '', markdown: '', qrzUrl: '', spotCallsigns: '', openTime: '', filingNo: '', homeStats: 'uptime,qso,dxcc,grids4', showPublicLogs: true, showStats: true, showQrz: true, showSpots: true, showMarkdown: true })
const loading = ref(true)

const homeStyle = computed(() => {
  const bg = site.value.background
  if (!bg) return {}
  return {
    backgroundImage: `linear-gradient(rgba(248,250,252,.22), rgba(248,250,252,.46)), url("${bg}")`,
    backgroundSize: 'cover',
    backgroundPosition: 'center',
    backgroundRepeat: 'no-repeat',
    backgroundAttachment: 'fixed'
  }
})

const heroStyle = computed(() => {
  const color = site.value.heroBgColor
  const image = site.value.heroBgImage
  if (!color && !image) return {}
  return {
    backgroundColor: color || '#0f172a',
    backgroundImage: image
      ? `linear-gradient(rgba(15,23,42,.42), rgba(15,23,42,.42)), url("${image}")`
      : 'none',
    backgroundSize: 'cover',
    backgroundPosition: 'center',
    backgroundRepeat: 'no-repeat'
  }
})

const bookCoverStyle = computed(() => {
  const color = site.value.bookBgColor
  const image = site.value.bookBgImage
  if (!color && !image) return {}
  return {
    backgroundColor: color || '#0f172a',
    backgroundImage: image
      ? `linear-gradient(rgba(15,23,42,.38), rgba(15,23,42,.38)), url("${image}")`
      : 'none',
    backgroundSize: 'cover',
    backgroundPosition: 'center'
  }
})

onMounted(async () => {
  loggedIn.value = auth.isLoggedIn
  try {
        const [list, st, cfg, siteCfg] = await Promise.all([
      api.get('/public/logbooks').catch(() => []),
      api.get('/meta/stats').catch(() => ({})),
      api.get('/meta/config').catch(() => ({})),
      api.get('/meta/site').catch(() => ({}))
    ])
    books.value = Array.isArray(list) ? list : []
    stats.value = st || {}
    version.value = cfg?.version || ''
    site.value = { ...site.value, ...(siteCfg || {}) }
    if (site.value.name) document.title = `${site.value.name} · ${site.value.title || ''}`
    await loadSpots()
    spotTimer = setInterval(loadSpots, 60000) 
  } finally {
    loading.value = false
  }
})

const spotList = computed(() => String(site.value.spotCallsigns || '')
  .split(/[,，\s]+/).map((x) => x.trim().toUpperCase()).filter(Boolean))

const homeMetrics = computed(() => {
  const keys = String(site.value.homeStats || 'uptime,qso,dxcc,grids4').split(',')
    .map(s => s.trim()).filter(Boolean).map(k => k === 'vucc' ? 'grids4' : k)
  const defs = {
    uptime: { label: '稳定运行', value: uptimeText() },
    qso: { label: '通联记录', value: stats.value.qsoTotal ?? '—' },
    dxcc: { label: 'DXCC 实体', value: stats.value.dxcc ?? '—' },
    grids4: { label: '网格统计', value: stats.value.grids4 ?? '—' },
    logbooks: { label: '公开日志簿', value: stats.value.logbooks ?? books.value.length },
    users: { label: '注册用户', value: stats.value.users ?? '—' }
  }
  return keys.filter(k => defs[k]).map(k => ({ key: k, ...defs[k] }))
})

function uptimeText() {
  if (!site.value.openTime) return '—'
  const start = new Date(site.value.openTime).getTime()
  if (!start) return '—'
  const diff = Math.max(0, Date.now() - start)
  const days = Math.floor(diff / 86400000)
  const hours = Math.floor((diff % 86400000) / 3600000)
  return days > 0 ? `${days} 天 ${hours} 小时` : `${hours} 小时`
}

const latestSpot = computed(() => spots.value[0] || null)
const onAir = computed(() => {
  if (!latestSpot.value?.spottedAt) return false
  const t = new Date(String(latestSpot.value.spottedAt).replace(' ', 'T') + (String(latestSpot.value.spottedAt).endsWith('Z') ? '' : 'Z')).getTime()
  return t > 0 && Date.now() - t < 30 * 60 * 1000
})
const lastSpotText = computed(() => {
  const s0 = latestSpot.value
  if (!s0) return ''
  return `${formatSpotTime(s0.spottedAt)} · ${s0.spotter || ''}`
})



async function loadSpots() {
  if (!site.value.showSpots) return
  spots.value = await api.get('/meta/spots', { params: { limit: 30 } }).catch(() => [])
}

function formatSpotTime(v) {
  if (!v) return '—'
  const s = String(v)
  const iso = s.endsWith('Z') ? s : s.replace(' ', 'T') + 'Z'
  const d = new Date(iso)
  return isNaN(d.getTime()) ? s.replace('T', ' ').slice(0, 16)
    : utcToLocal(iso, 'YYYY-MM-DD HH:mm')
}

function scrollTo(id) {
  const el = document.getElementById(id)
  if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function openQrz() {
  window.open(site.value.qrzUrl, '_blank', 'noopener')
}

function openBook(b) {
  router.push(`/public/log/${b.id}`)
}
</script>

<style scoped>
.home-page {
  min-height: 100vh;
  background-color: #f1f5f9;
  background-image: radial-gradient(1200px 600px at 50% -10%, #dbeafe 0%, #f8fafc 55%, #f1f5f9 100%);
  background-size: cover;
  background-position: center;
  color: #0f172a;
}
.home-wrap {
  max-width: 1080px;
  margin: 0 auto;
  padding: 18px 24px 40px;
}
.home-nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 8px 0 24px;
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
}
.brand-mark {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: grid;
  place-items: center;
  color: #fff;
  font-weight: 800;
  font-size: 20px;
  background: linear-gradient(145deg, #2563eb, #0ea5e9);
  box-shadow: 0 8px 20px rgba(37, 99, 235, 0.28);
}
/* 上传了 logo 就不再套一层渐变底纹，图标本身是什么背景就显示什么 */
.brand-mark.brand-has-icon {
  background: transparent;
  box-shadow: none;
  border-radius: 0;
}
.brand-mark.brand-has-icon img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  border-radius: 9px;
}
.brand b {
  display: block;
  font-size: 18px;
}
.brand span {
  font-size: 11px;
  color: #64748b;
}
.nav-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.hero {
  color: var(--hero-text, #fff);
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 30px;
  align-items: center;
  padding: 46px 34px;
  border-radius: 22px;
  background: linear-gradient(135deg, #0f172a 0%, #1e3a8a 55%, #0e7490 100%);
  color: var(--hero-text, #fff);
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.25);
}
.hero-copy h1 {
  margin: 0 0 12px;
  font-size: 36px;
  letter-spacing: 1px;
}
.hero-copy p {
  margin: 0 0 20px;
  color: var(--hero-sub, #cbd5e1);
  line-height: 1.7;
  max-width: 560px;
}
.hero-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.hero-mark {
  position: relative;
  height: 220px;
  display: grid;
  place-items: center;
}
.mark-ring {
  position: absolute;
  width: 190px;
  height: 190px;
  border-radius: 50%;
  border: 1px dashed rgba(255, 255, 255, 0.35);
  animation: spin 24s linear infinite;
}
.mark-core {
  width: 110px;
  height: 110px;
  border-radius: 32px;
  display: grid;
  place-items: center;
  font-size: 52px;
  font-weight: 800;
  background: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(255, 255, 255, 0.25);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.3);
}
.mark-caption {
  position: absolute;
  bottom: 0;
  font-size: 12px;
  letter-spacing: 2px;
  color: var(--hero-sub, #93c5fd);
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
.home-stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin: 18px 0 26px;
}
.stat {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  box-shadow: 0 4px 14px rgba(15, 23, 42, 0.04);
}
.stat b {
  font-size: 22px;
  color: #1e3a8a;
}
.stat span {
  font-size: 12px;
  color: #64748b;
}
.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 12px;
}
.section-head h2 {
  margin: 0;
  font-size: 20px;
}
.logbooks {
  margin: 18px 0;
}
.book-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 16px;
}
.book-card {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 18px;
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.05);
}
.book-card:hover {
  transform: translateY(-4px);
  border-color: #93c5fd;
  box-shadow: 0 18px 38px rgba(37, 99, 235, 0.16);
}
.book-cover {
  position: relative;
  height: 96px;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background:
    radial-gradient(circle at 82% 18%, rgba(255, 255, 255, 0.28), transparent 30%),
    linear-gradient(135deg, #0f172a 0%, #1e3a8a 55%, #0e7490 100%);
}
.book-cover::after {
  content: '';
  position: absolute;
  inset: 0;
  background-image: radial-gradient(rgba(255,255,255,.22) 1px, transparent 1px);
  background-size: 14px 14px;
  opacity: .28;
}
.book-spine {
  position: absolute;
  left: 12px;
  top: 0;
  bottom: 0;
  width: 5px;
  background: rgba(255, 255, 255, 0.34);
  border-radius: 0 4px 4px 0;
}
.book-cover-mark {
  position: relative;
  z-index: 1;
  color: #fff;
  font-size: 34px;
  font-weight: 800;
  letter-spacing: 1px;
  text-shadow: 0 4px 18px rgba(0, 0, 0, .28);
}
.book-cover-badge {
  position: absolute;
  z-index: 1;
  right: 12px;
  top: 12px;
  padding: 4px 9px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.18);
  border: 1px solid rgba(255, 255, 255, 0.3);
  color: #eff6ff;
  font-size: 11px;
  font-weight: 600;
  backdrop-filter: blur(6px);
}
.book-body {
  padding: 14px 16px 15px;
}
.book-title {
  font-size: 16px;
  font-weight: 700;
  margin-bottom: 6px;
  word-break: break-all;
}
.book-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #64748b;
  font-size: 12px;
  margin-bottom: 12px;
}
.book-dot { color: #cbd5e1; }
.book-link {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: #2563eb;
  font-size: 12px;
  font-weight: 600;
}
.book-arrow { transition: transform .18s ease; }
.book-card:hover .book-arrow { transform: translateX(3px); }
.home-foot {
  display: flex;
  justify-content: space-between;
  color: #94a3b8;
  font-size: 12px;
  margin-top: 34px;
  padding-top: 14px;
  border-top: 1px solid #e2e8f0;
}
@media (max-width: 760px) {
  .hero { grid-template-columns: 1fr; padding: 34px 22px; }
  .hero-mark { display: none; }
  .home-stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .home-wrap { padding: 12px 14px 30px; }
}

.brand-mark img { width: 100%; height: 100%; object-fit: cover; border-radius: 11px; }
.home-custom { margin-top: 18px; }
.markdown-body { line-height: 1.8; color: #334155; }
.spot-hamalert { font-size: 12px; color: #2563eb; text-decoration: none; }
.spot-hamalert:hover { text-decoration: underline; }
.spot-list { display: flex; flex-wrap: wrap; gap: 10px; }
.spot-item { display: flex; flex-direction: column; gap: 2px; padding: 10px 12px; border: 1px solid #e2e8f0; border-radius: 10px; text-decoration: none; color: inherit; }
.spot-item:hover { border-color: #93c5fd; color: #2563eb; }

.spot-table { display: flex; flex-direction: column; gap: 6px; }
.spot-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; padding: 7px 0; border-bottom: 1px solid #f1f5f9; font-size: 13px; }
.spot-comment { flex: 1 1 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.on-air { color: #16a34a; font-weight: 600; font-size: 13px; }
.foot-right { display: inline-flex; align-items: center; gap: 14px; }
.filing { color: #94a3b8; font-size: 12px; text-decoration: none; }
.filing:hover { color: #2563eb; }

.home-fab {
  position: fixed;
  right: 18px;
  bottom: 24px;
  z-index: 40;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.86);
  border: 1px solid rgba(148, 163, 184, 0.35);
  box-shadow: 0 10px 30px rgba(15, 23, 42, 0.12);
  backdrop-filter: blur(10px);
}
.home-fab button {
  border: 0;
  background: transparent;
  color: #475569;
  font-size: 12px;
  line-height: 1;
  padding: 9px 12px;
  border-radius: 999px;
  cursor: pointer;
  white-space: nowrap;
  transition: background 0.15s, color 0.15s;
}
.home-fab button:hover {
  background: #eef4ff;
  color: #2563eb;
}
#home-intro, #home-logs, #home-spot {
  scroll-margin-top: 90px;
}
@media (max-width: 768px) {
  .home-fab {
    left: 50%;
    right: auto;
    bottom: 12px;
    transform: translateX(-50%);
    flex-direction: row;
  }
  .home-fab button {
    padding: 8px 10px;
    font-size: 11px;
  }
}

.mark-icon {
  overflow: hidden;
}
.mark-icon.mark-has-icon {
  background: transparent;
  border: none;
  box-shadow: none;
  overflow: visible;
}
.mark-icon.mark-has-icon img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  border-radius: 26px;
}
</style>
