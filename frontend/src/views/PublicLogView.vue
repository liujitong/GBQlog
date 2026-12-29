<template>
  <div class="pub-wrap">
    <PublicLangBar />
    <div class="pub-card panel">
      <div class="pub-head">
        <div class="brand-mark" :class="{ 'brand-has-icon': site.icon }">
          <img v-if="site.icon" :src="site.icon" alt="" />
          <template v-else>{{ (site.name || 'G').slice(0, 1) }}</template>
        </div>
        <div>
          <h1>{{ site.name || 'GBQlog' }} · 公开通联日志</h1>
          <p class="muted">
            无需登录即可查看日志簿公开的通联记录，只展示通联要素与 QSL 卡收发状态。
          </p>
        </div>
      </div>

      <div v-if="loadingBooks" class="pub-body center">
        <el-skeleton :rows="4" animated />
      </div>

      <div v-else-if="!books.length" class="pub-body center">
        <el-empty description="暂无公开日志簿" />
        <p class="muted center-text">如果这是你的日志簿，请到「日志簿」把可见性改为「公开」。</p>
      </div>

      <div v-else class="pub-body">
        <div class="filters">
          <el-select
            v-if="books.length > 1"
            v-model="currentId"
            style="width: 220px"
            @change="onBookChange"
          >
            <el-option v-for="b in books" :key="b.id" :label="b.name" :value="b.id" />
          </el-select>
          <el-input
            v-model="filters.callsign"
            placeholder="呼号前缀，如 JA"
            clearable
            style="width: 180px"
            @keyup.enter="applyFilter"
            @clear="applyFilter"
          />
          <el-select v-model="filters.band" placeholder="波段" clearable style="width: 130px" @change="applyFilter">
            <el-option v-for="b in bandOptions" :key="b" :label="b" :value="b" />
          </el-select>
          <el-select v-model="filters.mode" placeholder="模式" clearable style="width: 130px" @change="applyFilter">
            <el-option v-for="m in modeOptions" :key="m" :label="m" :value="m" />
          </el-select>
          <el-button :icon="Search" @click="applyFilter">查询</el-button>
          <span class="spacer" />
          <span class="muted total">共 {{ total }} 条</span>
        </div>

        <div class="book-meta">
          <span class="book-name">{{ book?.name || '—' }}</span>
        </div>

        <div v-if="cardData" class="card-activity">
          <div class="card-activity-head">
            <b>近期 QSL 卡片</b>
            <span class="muted">呼号已脱敏</span>
          </div>
          <div class="card-stats">
            <span>寄出 <b>{{ cardData.outbound || 0 }}</b></span>
            <span>收到 <b>{{ cardData.inbound || 0 }}</b></span>
            <span>已签收 <b>{{ cardData.signed || 0 }}</b></span>
            <span>已收到 <b>{{ cardData.received || 0 }}</b></span>
          </div>
          <div v-if="cardData.recent?.length" class="card-recent">
            <div v-for="(c, i) in cardData.recent" :key="i" class="card-row">
              <span class="card-dir" :class="c.direction === 'OUT' ? 'out' : 'in'">
                {{ c.direction === 'OUT' ? '寄出' : '收到' }}
              </span>
              <span class="mono card-call">{{ c.contactCallsign || '***' }}</span>
              <span class="card-status">{{ cardStatusText(c.status) }}</span>
              <span class="muted card-date">{{ c.date || '—' }}</span>
            </div>
          </div>
          <p v-else class="muted card-empty">暂无卡片记录</p>
        </div>

        <div class="pub-table-wrap">
        <el-table :data="rows" v-loading="loadingRows" size="small" class="pub-table">
          <el-table-column label="时间（本地）" width="160">
            <template #default="{ row }">
              <span class="mono">{{ utcToLocal(row.qsoTimeUtc, 'YYYY-MM-DD HH:mm') }}</span>
            </template>
          </el-table-column>
          <el-table-column label="呼号" width="130">
            <template #default="{ row }">
              <span class="mono strong">{{ row.callsign }}</span>
            </template>
          </el-table-column>
          <el-table-column label="DXCC 实体" min-width="150">
            <template #default="{ row }">
              <div class="pub-dxcc">
                <CountryTag :item="row" />
                <span v-if="regionText(row)" class="pub-region">· {{ regionText(row) }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="band" label="波段" width="90" />
          <el-table-column prop="mode" label="模式" width="90" />
          <el-table-column label="RST" width="110">
            <template #default="{ row }">
              <span class="mono">{{ row.rstSent || '—' }} / {{ row.rstRecv || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="grid" label="网格" width="100" />
          <el-table-column label="发卡" width="86">
            <template #default="{ row }">{{ qslSentText(row.qslSent) }}</template>
          </el-table-column>
          <el-table-column label="收卡" width="86">
            <template #default="{ row }">{{ qslRcvdText(row.qslRcvd) }}</template>
          </el-table-column>
          <el-table-column label="签收" width="80">
            <template #default="{ row }">{{ row.signed ? '已签收' : '—' }}</template>
          </el-table-column>
          <el-table-column label="确认" width="90">
            <template #default="{ row }">
              <el-tag v-if="row.confirmed" type="success" size="small" effect="plain">已确认</el-tag>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
        </div>

        <div class="pub-mobile-list" v-loading="loadingRows">
          <article v-for="row in rows" :key="row.id" class="pub-mobile-card">
            <header>
              <div class="pmc-call">
                <b class="mono">{{ row.callsign }}</b>
                <span v-if="row.country || row.countryZh || row.countryEn || row.flagIso2" class="pmc-dxcc">
                  <CountryTag :item="row" class="pmc-country" />
                  <span v-if="regionText(row)" class="pmc-region">· {{ regionText(row) }}</span>
                </span>
              </div>
              <span class="muted pmc-time">{{ utcToLocal(row.qsoTimeUtc, 'MM-DD HH:mm') }}</span>
            </header>
            <div class="pmc-meta">
              <el-tag size="small" effect="plain">{{ row.band || '—' }}</el-tag>
              <span>{{ row.mode || '—' }}</span>
              <span class="mono">{{ row.rstSent || '—' }} / {{ row.rstRecv || '—' }}</span>
              <span v-if="row.grid" class="mono">{{ row.grid }}</span>
            </div>
            <div class="pmc-tags">
              <el-tag size="small" :type="row.qslSent === 'Y' ? 'success' : 'info'" effect="plain">
                发卡 {{ qslSentText(row.qslSent) }}
              </el-tag>
              <el-tag size="small" :type="row.qslRcvd === 'Y' ? 'success' : 'info'" effect="plain">
                收卡 {{ qslRcvdText(row.qslRcvd) }}
              </el-tag>
              <el-tag size="small" :type="row.confirmed ? 'success' : 'info'" effect="plain">
                {{ row.confirmed ? '已确认' : '待确认' }}
              </el-tag>
              <el-tag v-if="row.signed" size="small" type="success" effect="plain">已签收</el-tag>
            </div>
          </article>
          <el-empty v-if="!rows.length && !loadingRows" description="暂无公开通联记录" />
        </div>

        <div class="pager">
          <el-pagination
            background
            layout="prev, pager, next"
            :total="total"
            :page-size="pageSize"
            :current-page="page"
            @current-change="onPageChange"
          />
        </div>
      </div>

      <div class="pub-foot muted">
        <span>{{ stationLine }}</span>
        <span v-if="version" class="mono">v{{ version }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import api from '@/api'
import { utcToLocal } from '@/utils/format'
import { subdivisionName } from '@/utils/dxcc'
import CountryTag from '@/components/CountryTag.vue'
import PublicLangBar from '@/components/PublicLangBar.vue'
import { usePublicLang } from '@/composables/usePublicLang'

const { locale } = usePublicLang()
const route = useRoute()
const router = useRouter()
const regionText = (row) => subdivisionName(row, locale.value)

const loadingBooks = ref(true)
const site = ref({ name: 'GBQlog', icon: '' })
const loadingRows = ref(false)
const books = ref([])
const rows = ref([])
const cardData = ref(null)
const total = ref(0)
const page = ref(1)
const pageSize = 30
const version = ref('')

const filters = reactive({ callsign: '', band: '', mode: '' })

const bandOptions = ['160m', '80m', '60m', '40m', '30m', '20m', '17m', '15m', '12m', '10m', '6m', '2m', '70cm']
const modeOptions = ['CW', 'SSB', 'FM', 'AM', 'RTTY', 'FT8', 'FT4', 'PSK31', 'JS8', 'MFSK', 'SSTV']

const currentId = ref(null)
const book = computed(() => books.value.find((b) => b.id === currentId.value) || null)

const QSL_SENT = { Y: '已寄出', N: '未寄出', R: '已请求', Q: '已排队', I: '无需寄出' }
const QSL_RCVD = { Y: '已收到', N: '未收到', R: '已索卡' }
const qslSentText = (v) => QSL_SENT[v] || (v ? v : '—')
const qslRcvdText = (v) => QSL_RCVD[v] || (v ? v : '—')

const stationLine = computed(() => {
  const b = book.value
  const credit = '© 2026 ' + (site.value.name || 'GBQlog') + ' contributors'
  if (!b) return (site.value.name || 'GBQlog') + ' · 业余无线电通联日志 · ' + credit
  return (b.name || '') + ' · ' + credit
})

async function loadBooks() {
  loadingBooks.value = true
  try {
    books.value = await api.get('/public/logbooks')
    const fromRoute = Number(route.params.id)
    const hit = books.value.find((b) => b.id === fromRoute)
    currentId.value = hit ? hit.id : books.value[0]?.id || null
    if (currentId.value) {
      await loadRows()
    }
  } catch (e) {
    books.value = []
  } finally {
    loadingBooks.value = false
  }
}

async function loadRows() {
  if (!currentId.value) return
  loadingRows.value = true
  try {
    const data = await api.get(`/public/logbooks/${currentId.value}/qso`, {
      params: {
        callsign: filters.callsign || undefined,
        band: filters.band || undefined,
        mode: filters.mode || undefined,
        page: page.value,
        size: pageSize
      }
    })
    rows.value = data.records || []
    total.value = data.total || 0
    loadCards()
  } catch (e) {
    rows.value = []
    total.value = 0
  } finally {
    loadingRows.value = false
  }
}

async function loadCards() {
  if (!currentId.value) { cardData.value = null; return }
  try {
    cardData.value = await api.get(`/public/logbooks/${currentId.value}/cards`)
  } catch {
    cardData.value = null
  }
}

const CARD_STATUS = {
  PENDING: '待寄出', QUEUED: '已排期', SENT: '已寄出', SIGNED: '已签收',
  IGNORED: '无需寄出', EXPECTED: '等待来卡', REQUESTED: '已索卡', RECEIVED: '已收到'
}
function cardStatusText(s) {
  return CARD_STATUS[s] || s || '—'
}

function applyFilter() {
  page.value = 1
  loadRows()
}

function onBookChange(id) {
  page.value = 1
  router.replace(`/public/log/${id}`)
  loadRows()
}

function onPageChange(p) {
  page.value = p
  loadRows()
}

watch(() => route.params.id, (id) => {
  const n = Number(id)
  if (n && n !== currentId.value && books.value.some((b) => b.id === n)) {
    currentId.value = n
    page.value = 1
    loadRows()
  }
})

onMounted(async () => {
  try {
    const [cfg, siteCfg] = await Promise.all([
      api.get('/meta/config'),
      api.get('/meta/site')
    ])
    version.value = cfg.version || ''
    site.value = { ...site.value, ...(siteCfg || {}) }
    if (site.value.name) document.title = `${site.value.name} · 公开通联日志`
  } catch (e) {
    /* 忽略 */
  }
  await loadBooks()
})
</script>

<style scoped>
.pub-wrap {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  place-items: start center;
  padding: 28px 16px;
  overflow-x: hidden;
  background:
    radial-gradient(1200px 420px at 12% -10%, #e8f1ff 0%, transparent 60%),
    radial-gradient(900px 380px at 92% 4%, #e6f7f5 0%, transparent 55%),
    var(--bg);
}

.pub-card {
  width: 100%;
  max-width: 1040px;
  min-width: 0;
  padding: 26px 28px 20px;
}

.pub-table-wrap {
  width: 100%;
  max-width: 100%;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
}
.pub-table {
  min-width: 980px;
}
.pub-dxcc {
  display: flex;
  align-items: center;
  gap: 3px;
  min-width: 0;
  white-space: nowrap;
}
.pub-region {
  color: var(--muted);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.pub-mobile-list {
  display: none;
  flex-direction: column;
  gap: 10px;
}
.pub-mobile-card {
  padding: 12px 13px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
}
.pub-mobile-card header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.pmc-call {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1;
  min-width: 0;
}
.pmc-call b {
  flex: none;
  font-size: 16px;
  white-space: nowrap;
}
.pmc-dxcc {
  display: flex;
  align-items: center;
  gap: 3px;
  flex: 1;
  min-width: 0;
  color: var(--muted);
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
}
.pmc-country { min-width: 0; }
.pmc-country :deep(.country-text) {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pmc-region {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pmc-time {
  flex: none;
  font-size: 12px;
  white-space: nowrap;
}
.pmc-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  color: var(--muted);
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
}
.pmc-meta > * { flex: none; }
.pmc-meta > span:last-child {
  overflow: hidden;
  text-overflow: ellipsis;
}
.pmc-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 9px;
}

.pub-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 16px;
  margin-bottom: 14px;
  border-bottom: 1px dashed var(--line);
}

.pub-head h1 {
  font-size: 18px;
  margin: 0 0 3px;
  letter-spacing: -0.01em;
  color: var(--text);
}

.pub-head p {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.65;
  color: var(--muted);
}

.brand-mark {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  background: linear-gradient(135deg, #1f6feb, #0f9d94);
  color: #fff;
  font-size: 20px;
  font-weight: 800;
  display: grid;
  place-items: center;
  flex: none;
}
.brand-mark.brand-has-icon {
  background: transparent;
  box-shadow: none;
}
.brand-mark.brand-has-icon img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  border-radius: 10px;
}

.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin-bottom: 12px;
}

.spacer {
  flex: 1;
}

.total {
  font-size: 13px;
}

.book-meta {
  display: flex;
  gap: 8px;
  align-items: baseline;
  margin-bottom: 10px;
  font-size: 13px;
}

.book-meta .call {
  font-size: 15px;
  font-weight: 700;
  color: var(--primary);
}

.card-activity {
  margin: 10px 0 16px;
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #f8fafc;
}
.card-activity-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10px; }
.card-stats { display: flex; flex-wrap: wrap; gap: 8px 22px; margin-bottom: 10px; color: var(--muted); font-size: 12px; }
.card-stats b { color: var(--text); margin-left: 4px; }
.card-recent { display: flex; flex-direction: column; gap: 4px; }
.card-row { display: flex; align-items: center; gap: 12px; padding: 6px 0; border-top: 1px dashed var(--line); font-size: 12px; }
.card-dir { width: 42px; color: var(--muted); }
.card-dir.out { color: #b45309; }
.card-dir.in { color: #0f766e; }
.card-call { width: 90px; }
.card-status { width: 80px; color: var(--muted); }
.card-date { margin-left: auto; }
.card-empty { margin: 4px 0 0; font-size: 12px; }
.pager {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}

.pub-foot {
  display: flex;
  justify-content: space-between;
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
  font-size: 12px;
}

.center {
  display: grid;
  place-items: center;
  padding: 40px 0;
  gap: 8px;
}

.center-text {
  text-align: center;
  font-size: 13px;
}

.mono {
  font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;
}

.strong {
  color: var(--text);
  font-weight: 600;
}

@media (max-width: 720px) {
  .pub-card {
    padding: 18px 14px 14px;
  }
  .pub-table-wrap {
    display: none;
  }
  .pub-mobile-list {
    display: flex;
  }
  .spacer {
    display: none;
  }
  .filters > .el-input,
  .filters > .el-select {
    width: 100% !important;
  }
  .filters > .el-button {
    flex: 1;
  }
}
</style>
