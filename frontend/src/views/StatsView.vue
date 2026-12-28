<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.stats') }}</h2>
        <p class="page-sub">
          {{ scopeSummary }} · 共 {{ stats.qsoTotal ?? 0 }} 条 QSO
          <el-tag v-if="scopeTag" size="small" effect="plain" class="scope-tag">{{ scopeTag }}</el-tag>
        </p>
      </div>
      <div class="toolbar">
        <el-button @click="$router.push('/lab')">
          <el-icon style="margin-right: 4px"><TrendCharts /></el-icon>通联实验室
        </el-button>
        <el-button :icon="Refresh" :loading="loading" @click="reload">刷新</el-button>
      </div>
    </div>

    <div v-if="loading" class="loading-mask">
      <div class="loading-box">
        <el-icon class="is-loading" :size="26"><Loading /></el-icon>
        <span>数据加载中…</span>
      </div>
    </div>

    <!-- 统计范围：全局 / 按日志簿 -->
    <div class="scope-bar panel">
      <span class="scope-label">统计范围</span>
      <el-radio-group v-model="scope" @change="onScopeChange">
        <el-radio-button value="all">全局</el-radio-button>
        <el-radio-button value="logbook">按日志簿</el-radio-button>
      </el-radio-group>
      <el-select
        v-if="scope === 'logbook'"
        v-model="scopeLogbookId"
        placeholder="选择日志簿"
        style="width: 260px"
        @change="onLogbookChange"
      >
        <el-option
          v-for="lb in logbooks"
          :key="lb.id"
          :value="lb.id"
          :label="lb.name"
        />
      </el-select>
      <span v-if="scope === 'logbook' && !logbooks.length" class="muted scope-empty">
        还没有日志簿，先去「台站与资源」建台站
      </span>
    </div>

    <!-- 空簿 -->
    <div v-if="isEmpty" class="panel empty-state">
      <h3>暂无通联</h3>
      <p class="muted">
        {{ scope === 'logbook' ? '这本日志簿还没有任何通联记录。' : '当前账号下还没有任何通联记录。' }}
        换一个统计范围，或先录入通联后再看统计。
      </p>
    </div>

    <div class="stat-grid">
      <div class="stat-card">
        <div class="stat-label">通联总数</div>
        <div class="stat-value">{{ stats.qsoTotal ?? 0 }}</div>
        <div class="stat-hint">{{ scope === 'all' ? '全部日志簿累计' : '本日志簿累计' }}</div>
      </div>
      <div class="stat-card accent">
        <div class="stat-label">DXCC 实体</div>
        <div class="stat-value">{{ stats.dxccCount ?? 0 }}</div>
        <div class="stat-hint">按 DXCC 实体去重</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">已确认</div>
        <div class="stat-value">{{ num(stats.confirmed) }}</div>
        <div class="stat-hint">确认率 {{ stats.confirmRate == null ? '—' : stats.confirmRate + '%' }}</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">QSL 收 / 发</div>
        <div class="stat-value">{{ num(stats.qslRcvd) }} / {{ num(stats.qslSent) }}</div>
        <div class="stat-hint">卡片收发统计</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">LoTW</div>
        <div class="stat-value">{{ num(stats.lotwSent) }} <span class="unit">/ {{ num(stats.lotwRcvd) }}</span></div>
        <div class="stat-hint">已上传 / 已确认</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">POTA 公园</div>
        <div class="stat-value">{{ (stats.byPota || []).length }}</div>
        <div class="stat-hint">已通联/激活的公园编号数</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">网格统计</div>
        <div class="stat-value">{{ stats.grids4 ?? 0 }}</div>
        <div class="stat-hint">4 位网格；6 位网格 {{ stats.grids6 ?? 0 }} 个</div>
      </div>
      <div class="stat-card accent">
        <div class="stat-label">活跃天数</div>
        <div class="stat-value">{{ num(stats.activeDays) }}</div>
        <div class="stat-hint">有通联记录的 UTC 天数</div>
      </div>
    </div>

    <div v-if="!isEmpty" class="panel panel-pad distance-panel">
      <div class="distance-head">
        <div>
          <div class="chart-title" style="margin: 0">通联距离</div>
          <p class="muted small" style="margin: 4px 0 0">
            按 my_grid（本台操作网格）与对方 grid 计算大圆距离；缺少网格时用经纬度，二者都缺则该条不计入。
          </p>
        </div>
        <el-select v-model="distanceFields" multiple collapse-tags collapse-tags-tooltip
                   placeholder="选择要显示的字段" style="width: 320px">
          <el-option label="总距离" value="total" />
          <el-option label="≈ 赤道圈数" value="equator" />
          <el-option label="≈ 地月距离" value="moon" />
          <el-option label="平均距离" value="avg" />
          <el-option label="最远通联" value="max" />
          <el-option label="最近通联" value="min" />
          <el-option label="总光行时" value="light" />
          <el-option label="有效计算条数" value="coverage" />
        </el-select>
      </div>
      <div class="distance-grid">
        <div v-if="showDist('total')" class="distance-card">
          <span>总距离</span>
          <b>{{ fmtKm(dist.totalKm) }} <small>km</small></b>
          <em>累计 {{ dist.qsoCount || 0 }} 条有效距离</em>
        </div>
        <div v-if="showDist('equator')" class="distance-card">
          <span>约等于赤道</span>
          <b>{{ fmtNum(dist.equatorMultiple, 2) }} <small>圈</small></b>
          <em>赤道周长按 40,075 km</em>
        </div>
        <div v-if="showDist('moon')" class="distance-card">
          <span>约等于地月距离</span>
          <b>{{ fmtNum(dist.moonMultiple, 3) }} <small>倍</small></b>
          <em>地月平均距离按 384,400 km</em>
        </div>
        <div v-if="showDist('avg')" class="distance-card">
          <span>平均每条通联</span>
          <b>{{ fmtKm(dist.avgKm) }} <small>km</small></b>
          <em>仅统计可计算距离的 QSO</em>
        </div>
        <div v-if="showDist('max')" class="distance-card">
          <span>最远通联</span>
          <b>{{ fmtKm(dist.maxKm) }} <small>km</small></b>
          <em>{{ dist.maxCallsign || '—' }}<template v-if="dist.maxQsoId"> · QSO #{{ dist.maxQsoId }}</template></em>
        </div>
        <div v-if="showDist('min')" class="distance-card">
          <span>最近通联</span>
          <b>{{ fmtKm(dist.minKm) }} <small>km</small></b>
          <em>{{ dist.minCallsign || '—' }}<template v-if="dist.minQsoId"> · QSO #{{ dist.minQsoId }}</template></em>
        </div>
        <div v-if="showDist('light')" class="distance-card">
          <span>总光行时</span>
          <b>{{ fmtNum(dist.lightSeconds, 2) }} <small>秒</small></b>
          <em>按真空中光速折算</em>
        </div>
        <div v-if="showDist('coverage')" class="distance-card">
          <span>有效计算条数</span>
          <b>{{ dist.qsoCount || 0 }} <small>条</small></b>
          <em>总 QSO {{ stats.qsoTotal ?? 0 }} 条</em>
        </div>
      </div>
    </div>

    <div v-if="!isEmpty" class="chart-grid">
      <div class="panel panel-pad col-8">
        <div class="chart-title">通联趋势（近 24 个月）</div>
        <ChartBox :option="monthlyOption" />
      </div>
      <div class="panel panel-pad col-4">
        <div class="chart-title">波段分布</div>
        <ChartBox :option="bandOption" />
      </div>
      <div class="panel panel-pad col-4">
        <div class="chart-title">模式分布</div>
        <ChartBox :option="modeOption" />
      </div>
      <div class="panel panel-pad col-4">
        <div class="chart-title">DXCC Top 10</div>
        <div class="country-rank">
          <div v-for="c in topCountryBars" :key="c.name" class="rank-row">
            <CountryTag :item="c" class="rank-name" />
            <div class="rank-bar"><span :style="{ width: c.percent + '%' }"></span></div>
            <b class="rank-value">{{ c.value }}</b>
          </div>
        </div>
      </div>
      <div class="panel panel-pad col-4">
        <div class="chart-title">台站分布</div>
        <ChartBox :option="stationOption" />
      </div>
      <div class="panel panel-pad col-6">
        <div class="chart-title">操作员贡献</div>
        <ChartBox :option="operatorOption" />
      </div>
      <div class="panel panel-pad col-6">
        <div class="chart-title">QSL / LoTW 完成度</div>
        <div class="progress-list">
          <div v-for="p in progressRows" :key="p.label" class="progress-row">
            <div class="progress-head">
              <span>{{ p.label }}</span>
              <span class="muted">{{ p.done }} / {{ stats.qsoTotal ?? 0 }}</span>
            </div>
            <el-progress :percentage="p.percent" :stroke-width="10" :show-text="false" :color="p.color" />
          </div>
        </div>
      </div>
    </div>

    <div v-if="!isEmpty" class="panel panel-pad">
      <div class="geo-tables">
        <div class="geo-col">
          <div class="geo-title">国家或地区 Top 20</div>
          <el-table :data="topCountries" size="small" height="260">
            <el-table-column label="DXCC" min-width="160">
              <template #default="{ row }"><CountryTag :item="row" /></template>
            </el-table-column>
            <el-table-column prop="value" label="QSO" width="90" align="right" />
            <el-table-column label="占比" width="90" align="right">
              <template #default="{ row }">{{ ratio(row.value, stats.qsoTotal) }}%</template>
            </el-table-column>
          </el-table>
        </div>
        <div class="geo-col">
          <div class="geo-title">POTA 公园 Top 20</div>
          <el-table :data="topPota" size="small" height="260">
            <el-table-column prop="name" label="编号" min-width="130">
              <template #default="{ row }"><span class="mono">{{ row.name }}</span></template>
            </el-table-column>
            <el-table-column prop="value" label="QSO" width="90" align="right" />
            <el-table-column label="占比" width="90" align="right">
              <template #default="{ row }">{{ ratio(row.value, stats.qsoTotal) }}%</template>
            </el-table-column>
            <template #empty><span class="muted">还没有记录 POTA 编号</span></template>
          </el-table>
        </div>
        <div class="geo-col">
          <div class="geo-title">网格 Top 20</div>
          <el-table :data="topGrids" size="small" height="260">
            <el-table-column prop="name" label="Maidenhead" min-width="120">
              <template #default="{ row }"><span class="mono">{{ row.name }}</span></template>
            </el-table-column>
            <el-table-column prop="value" label="QSO" width="90" align="right" />
            <el-table-column label="占比" width="90" align="right">
              <template #default="{ row }">{{ ratio(row.value, stats.qsoTotal) }}%</template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Refresh, LocationInformation, Loading } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import api from '@/api'
import { useAppStore } from '@/store/app'
import ChartBox from '@/components/ChartBox.vue'
import { countryName } from '@/utils/dxcc'
import CountryTag from '@/components/CountryTag.vue'
// Leaflet 只在展开地图时才加载（约 150 KB），避免拉慢统计页首屏
let L = null

const { t, locale } = useI18n()
const app = useAppStore()
const loading = ref(false)
const stats = ref({})
const distanceFields = ref(['total', 'equator', 'moon', 'avg', 'max', 'min', 'light', 'coverage'])
const dist = computed(() => stats.value.distance || {})
function showDist(key) { return distanceFields.value.includes(key) }
function fmtNum(v, n = 0) {
  if (v === null || v === undefined || v === '') return '—'
  return Number(v).toLocaleString('zh-CN', { minimumFractionDigits: n, maximumFractionDigits: n })
}
function fmtKm(v) { return fmtNum(v, 0) }
const geo = ref({})
const mapConfig = ref({ configured: false })
const palette = ['#1f6feb', '#0f9d94', '#f59e0b', '#8b5cf6', '#ef4444', '#06b6d4', '#84cc16', '#ec4899', '#64748b', '#a855f7']

const mapEl = ref(null)
const mapReady = ref(false)
const mapError = ref('')
const selected = ref(null)
const stationFilter = ref(0)
let map = null
let stationLayer = null
let bubbleLayer = null

/* ---------------- 统计范围（全局 / 单本日志簿） ---------------- */

const SCOPE_KEY = 'gbq_stats_scope'
const LOGBOOK_KEY = 'gbq_stats_logbook'

/** 'all' = 整个账号；'logbook' = 指定一本日志簿。选择结果记住在 localStorage。 */
const scope = ref(localStorage.getItem(SCOPE_KEY) === 'logbook' ? 'logbook' : 'all')
const scopeLogbookId = ref(Number(localStorage.getItem(LOGBOOK_KEY)) || 0)

const logbooks = computed(() => app.logbooks)
const scopeLogbook = computed(() => app.logbooks.find((l) => l.id === scopeLogbookId.value) || null)
/** 单簿口径下后端未返回的字段（如 confirmed / lotwSent）显示为 —，不要假装是 0 */
const num = (v) => (typeof v === 'number' ? v : '—')
const isEmpty = computed(() => {
  if (scope.value === 'logbook' && !scopeLogbookId.value) return true
  return (stats.value.qsoTotal ?? 0) === 0
})

const scopeSummary = computed(() => {
  if (scope.value === 'all') return `全局 · 跨 ${stats.value.logbookCount ?? 0} 本日志簿汇总`
  if (!scopeLogbook.value) return '按日志簿 · 尚未选择'
  return `按日志簿 · ${scopeLogbook.value.name}`
})

const scopeTag = computed(() => (scope.value === 'all' ? '全局' : '单本日志簿'))

const topCountries = computed(() => (geo.value.countries || []).slice(0, 20))
const topGrids = computed(() => (geo.value.grids || []).filter((g) => g.name && g.name !== 'UNKNOWN').slice(0, 20))
const topPota = computed(() => (stats.value.byPota || []).slice(0, 20))

const progressRows = computed(() => {
  const total = stats.value.qsoTotal || 0
  // 单簿统计不返回 LoTW / 确认字段；缺数据就不画这条进度，避免被当成 0%
  const row = (label, done, color) => (typeof done === 'number'
    ? { label, done, percent: total ? Math.round((done * 100) / total) : 0, color }
    : null)
  return [
    row('已发出 QSL', stats.value.qslSent, '#1f6feb'),
    row('已收到 QSL', stats.value.qslRcvd, '#0f9d94'),
    row('对方确认', stats.value.confirmed, '#f59e0b'),
    row('LoTW 已上传', stats.value.lotwSent, '#8b5cf6'),
    row('LoTW 已互认', stats.value.lotwRcvd, '#ef4444')
  ].filter(Boolean)
})

onMounted(async () => {
  if (!app.logbooks.length) await app.loadLogbooks()
  // 记住的选择可能指向已删除的日志簿：回落到当前 / 第一本
  if (!app.logbooks.some((l) => l.id === scopeLogbookId.value)) {
    scopeLogbookId.value = app.currentId || app.logbooks[0]?.id || 0
    localStorage.setItem(LOGBOOK_KEY, String(scopeLogbookId.value))
  }
  await reload()
})
onBeforeUnmount(destroyMap)

function onScopeChange(v) {
  scope.value = v
  localStorage.setItem(SCOPE_KEY, v)
  if (v === 'logbook' && !scopeLogbookId.value) {
    scopeLogbookId.value = app.currentId || app.logbooks[0]?.id || 0
    localStorage.setItem(LOGBOOK_KEY, String(scopeLogbookId.value))
  }
  reload()
}

function onLogbookChange(id) {
  localStorage.setItem(LOGBOOK_KEY, String(id))
  reload()
}

async function reload() {
  loading.value = true
  try {
    const scoped = scope.value === 'logbook'
    const statsReq = scoped && !scopeLogbookId.value
      ? Promise.resolve({})
      : api.get(scoped ? `/stats/logbook/${scopeLogbookId.value}` : '/stats/all')
    const geoUrl = stationFilter.value
      ? `/stats/geo?limit=2000&stationId=${stationFilter.value}`
      : '/stats/geo?limit=2000'
    // 统计、底图配置、地图点位三路并行，少等两次串行往返
    const [all, mc, g] = await Promise.all([
      statsReq,
      api.get('/stats/map-config').catch(() => ({ configured: false })),
      api.get(geoUrl).catch(() => null)
    ])
    stats.value = all || {}
    mapConfig.value = mc || { configured: false }
    if (g) geo.value = g
    await nextTick()
    if (mapReady.value) {
      try {
        drawStations()
        drawPoints()
      } catch (e) {
        console.error('[stats] draw failed', e)
      }
    }
  } catch (e) {
    console.error('[stats] reload failed', e)
  } finally {
    loading.value = false
  }
}

function ratio(v, total) {
  if (!total) return 0
  return Math.round((v * 1000) / total) / 10
}

function pieOption(items, name) {
  const data = (items || []).slice(0, 10).map((i) => ({ name: i.name, value: i.value }))
  return {
    color: palette,
    tooltip: { trigger: 'item' },
    legend: { type: 'scroll', bottom: 0, textStyle: { color: '#6b7a90', fontSize: 11 } },
    series: [{
      name,
      type: 'pie',
      radius: ['46%', '68%'],
      center: ['50%', '44%'],
      itemStyle: { borderColor: '#fff', borderWidth: 2, borderRadius: 4 },
      label: { show: false },
      data
    }]
  }
}

function barOption(items, color, take = 8, labelOf = (r) => r.name, left = 96) {
  const rows = (items || []).slice(0, take).reverse()
  return {
    color: [color],
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { left, right: 18, top: 8, bottom: 12 },
    xAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef2f8' } }, axisLabel: { color: '#6b7a90', fontSize: 11 } },
    yAxis: { type: 'category', data: rows.map(labelOf), axisLabel: { color: '#6b7a90', fontSize: 11 }, axisLine: { show: false } },
    series: [{ type: 'bar', data: rows.map((r) => r.value), barWidth: 12, itemStyle: { borderRadius: [0, 6, 6, 0] } }]
  }
}

const monthlyOption = computed(() => {
  const rows = (stats.value.byMonth || []).slice(-24)
  return {
    color: ['#1f6feb'],
    tooltip: { trigger: 'axis' },
    grid: { left: 40, right: 16, top: 18, bottom: 28 },
    xAxis: {
      type: 'category',
      data: rows.map((r) => r.month),
      axisLine: { lineStyle: { color: '#dfe6f0' } },
      axisLabel: { color: '#6b7a90', fontSize: 11, interval: Math.max(0, Math.floor(rows.length / 12)) }
    },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef2f8' } }, axisLabel: { color: '#6b7a90', fontSize: 11 } },
    series: [{
      type: 'line',
      smooth: true,
      symbolSize: 5,
      data: rows.map((r) => r.value),
      areaStyle: {
        color: {
          type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [{ offset: 0, color: 'rgba(31,111,235,0.22)' }, { offset: 1, color: 'rgba(31,111,235,0.02)' }]
        }
      },
      lineStyle: { width: 2.5 }
    }]
  }
})

const bandOption = computed(() => pieOption(stats.value.byBand, '波段'))
const modeOption = computed(() => pieOption(stats.value.byMode, '模式'))
// 国家名不拼 emoji：ECharts 画在 canvas 上，放不了 SVG 旗帜，
// 而 Windows 的字体又渲染不出「区域指示符号对」，只会显示成两个字母方块。
// 左侧留白加宽，避免长实体名被截断
const topCountryBars = computed(() => {
  const rows = (stats.value.byCountry || []).slice(0, 10)
  const max = Math.max(1, ...rows.map((r) => Number(r.value) || 0))
  return rows.map((r) => ({ ...r, percent: Math.round(((Number(r.value) || 0) * 100) / max) }))
})
const stationOption = computed(() => barOption(stats.value.byStation, '#f59e0b', 8))
const operatorOption = computed(() => barOption(stats.value.byOperator, '#8b5cf6', 8))

/* ---------------- 底图：高德/腾讯免 key，天地图 key ---------------- */

const mapProviderLabel = computed(() => ({
  gaode: '高德底图（免 key）',
  tencent: '腾讯底图（免 key）',
  tianditu: '天地图',
  none: '未启用底图'
}[mapConfig.value.provider] || '底图'))

function outsideChina(lat, lon) {
  return lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271
}
function transformLat(x, y) {
  let ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
  ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
  ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0
  ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0
  return ret
}
function transformLon(x, y) {
  let ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
  ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
  ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0
  ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0
  return ret
}
/** WGS84 → GCJ-02：高德/腾讯瓦片是国测局坐标，不转换会整体偏移约 500 m。 */
function wgs84ToGcj02(lat, lon) {
  if (outsideChina(lat, lon)) return [lat, lon]
  let dLat = transformLat(lon - 105.0, lat - 35.0)
  let dLon = transformLon(lon - 105.0, lat - 35.0)
  const radLat = lat / 180.0 * Math.PI
  let magic = Math.sin(radLat)
  magic = 1 - 0.00669342162296594323 * magic * magic
  const sqrtMagic = Math.sqrt(magic)
  dLat = (dLat * 180.0) / ((6335552.717000426 / (magic * sqrtMagic)) * Math.PI)
  dLon = (dLon * 180.0) / ((6378245.0 / (sqrtMagic * Math.cos(radLat))) * Math.PI)
  return [lat + dLat, lon + dLon]
}
function projected(lat, lon) {
  return mapConfig.value.coord === 'gcj02'
    ? wgs84ToGcj02(Number(lat), Number(lon))
    : [Number(lat), Number(lon)]
}
function flagHtml(item) {
  const iso = item.flagIso2 || ''
  return iso
    ? `<span class="flag-icon flag-icon-${iso}"></span>`
    : `<span class="flag-emoji">${item.flag || '🌐'}</span>`
}

async function loadGeo() {
  const q = stationFilter.value
    ? `/stats/geo?limit=2000&stationId=${stationFilter.value}`
    : '/stats/geo?limit=2000'
  const data = await api.get(q).catch(() => null)
  if (data) geo.value = data
  await nextTick()
  if (mapReady.value) {
    try {
      drawStations()
      drawPoints()
    } catch (e) {
      console.error('[stats] draw failed', e)
    }
  }
}

async function ensureMap() {
  if (!mapConfig.value.configured || map) return
  if (!mapEl.value) return
  mapError.value = ''
  try {
    if (!L) {
      const [mod] = await Promise.all([
        import('leaflet'),
        import('leaflet/dist/leaflet.css')
      ])
      L = mod.default || mod
    }
    map = L.map(mapEl.value, {
      center: [mapConfig.value.centerLat || 34.5, mapConfig.value.centerLon || 108.9],
      zoom: mapConfig.value.zoom || 4,
      worldCopyJump: true
    })
    const cfg = mapConfig.value
    L.tileLayer(cfg.tileUrl, {
      subdomains: cfg.subdomains || ['a', 'b', 'c'],
      maxZoom: cfg.maxZoom || 18,
      attribution: cfg.attribution || ''
    }).addTo(map)
    if (cfg.overlayUrl) {
      L.tileLayer(cfg.overlayUrl, {
        subdomains: cfg.subdomains || ['a', 'b', 'c'],
        maxZoom: cfg.maxZoom || 18
      }).addTo(map)
    }
    map.on('zoomend', () => { drawStations() })
    mapReady.value = true
    // geo 已随 reload 并行取回，直接绘制；没有数据时再按需拉一次
    if (geo.value && (geo.value.points || geo.value.stations)) {
      drawStations()
      drawPoints()
    } else {
      loadGeo()
    }
  } catch (e) {
    console.error('[stats] map init failed', e)
    mapError.value = e.message || String(e)
  }
}

function drawStations() {
  if (!map) return
  stationLayer?.remove()
  stationLayer = L.layerGroup().addTo(map)
  const groups = []
  ;(geo.value.stations || []).forEach((s) => {
    const [lat, lon] = projected(s.lat, s.lon)
    const pt = map.latLngToContainerPoint([lat, lon])
    let group = groups.find((g) => g.pt.distanceTo(pt) < 52)
    if (!group) {
      group = { pt, ll: [lat, lon], items: [] }
      groups.push(group)
    }
    group.items.push(s)
  })
  groups.forEach((g) => {
    const first = g.items[0]
    const label = g.items.length > 1
      ? `${first.callsign || ''} 等${g.items.length}个台站`
      : `${first.callsign || ''}`
    const icon = L.divIcon({
      className: 'station-pin-wrap',
      html: `<div class="station-pin">${flagHtml(first)}<b>${label}</b>`
        + `<i>${g.items.length > 1 ? '点击放大查看' : (first.qth || first.name || '')}</i></div>`,
      iconSize: [160, 22],
      iconAnchor: [80, 11]
    })
    const mk = L.marker(g.ll, { icon, title: label })
    if (g.items.length > 1) {
      const list = g.items.slice(0, 10).map((s) =>
        `<div><b>${s.callsign || ''}</b> ${s.qth || s.name || ''}</div>`).join('')
      mk.bindPopup(list)
      mk.on('click', () => map.setView(g.ll, Math.min(map.getZoom() + 2, 12)))
    } else {
      mk.on('click', () => {
        stationFilter.value = Number(first.id)
        loadGeo()
      })
    }
    mk.addTo(stationLayer)
  })
}

function radiusOf(count) {
  return Math.min(6 + Math.sqrt(Math.max(count, 1)) * 2.4, 34)
}

function drawPoints() {
  if (!map) return
  bubbleLayer?.remove()
  bubbleLayer = L.layerGroup().addTo(map)
  const pts = (geo.value.points || []).slice(0, 600)
  pts.forEach((p) => {
    const [lat, lon] = projected(p.lat, p.lon)
    const marker = L.circleMarker([lat, lon], {
      radius: radiusOf(p.count),
      color: '#1f6feb',
      weight: 1,
      fillColor: '#1f6feb',
      fillOpacity: 0.42
    })
    marker.bindPopup(`<div class="map-pop">${flagHtml(p)}<b>${p.callsign}</b><br/>`
      + `${p.countryZh || p.country || ''} · ${p.count} 次</div>`)
    marker.on('click', () => { selected.value = p })
    marker.addTo(bubbleLayer)
  })
}

function fitAll() {
  if (!map) return
  const pts = [...(geo.value.points || []), ...(geo.value.stations || [])]
  if (!pts.length) return
  try {
    const ll = pts.map((p) => projected(p.lat, p.lon))
    map.fitBounds(L.latLngBounds(ll), { padding: [40, 40], maxZoom: 8 })
  } catch (e) {
    ElMessage.warning('点位范围计算失败，已保留默认视野')
  }
}

function destroyMap() {
  try {
    map?.remove?.()
  } catch (e) {
    /* 卸载失败不影响页面 */
  }
  map = null
  stationLayer = null
  bubbleLayer = null
}

</script>

<style scoped>
.distance-panel { margin-bottom: 14px; }
.distance-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.distance-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(155px, 1fr));
  gap: 10px;
}
.distance-card {
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--panel-soft);
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.distance-card span { font-size: 12px; color: var(--muted); }
.distance-card b { font-size: 22px; line-height: 1.15; font-weight: 700; }
.distance-card b small { font-size: 12px; font-weight: 500; color: var(--muted); }
.distance-card em { font-size: 11px; font-style: normal; color: var(--muted); }
.stat-value .unit { font-size: 14px; color: #94a3b8; font-weight: 500; }

.scope-tag {
  margin-left: 8px;
}
.scope-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 16px;
  margin-bottom: 14px;
}
.scope-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
}
.scope-empty {
  font-size: 12px;
}
.progress-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 6px 4px 0;
}
.progress-head {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  margin-bottom: 6px;
}
.map-panel {
  margin-top: 16px;
  overflow: hidden;
}
.map-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  border-bottom: 1px solid var(--line);
  gap: 12px;
  flex-wrap: wrap;
}
.map-sub {
  font-size: 12px;
  margin: 6px 0 0;
  max-width: 760px;
}
.map-actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
.map-wrap {
  position: relative;
  width: 100%;
}
.map-canvas {
  width: 100%;
  height: 460px;
  background: #eef2f8;
}
.map-overlay {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: rgba(255, 255, 255, 0.92);
  text-align: center;
  padding: 20px;
}
.map-card {
  position: absolute;
  left: 16px;
  bottom: 16px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 14px;
  box-shadow: 0 8px 24px rgba(15, 35, 65, 0.12);
}
.map-card-call {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}
.map-hint {
  padding: 26px 28px;
  text-align: left;
  border-bottom: 1px solid var(--line);
}
.map-hint h4 {
  margin: 8px 0 6px;
  font-size: 15px;
}
.map-hint .hint-steps {
  margin: 10px 0 6px 18px;
  font-size: 13px;
  line-height: 1.9;
  color: var(--text);
}
.map-hint code {
  background: var(--panel-2, #f1f5fb);
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 12px;
}
.small {
  font-size: 12px;
}
.geo-tables {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 1px;
  background: var(--line);
}
.geo-col {
  background: var(--panel);
  padding: 12px 14px 6px;
}
.geo-title {
  font-size: 13px;
  font-weight: 650;
  margin-bottom: 8px;
  color: var(--text);
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
.country-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 10px;
  margin-top: 8px;
}
.country-chips .chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--panel-soft, #f5f7fb);
  font-size: 12px;
}
.country-chips .chip b {
  color: var(--muted, #6b7a90);
  font-weight: 600;
}/* Leaflet 台站标记：呼号 + QTH 的小胶囊，点击按台站筛选 */
.station-pin-wrap {
  background: none !important;
  border: none !important;
}
.station-pin {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  max-width: 140px;
  overflow: hidden;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid rgba(31, 111, 235, 0.45);
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.18);
  white-space: nowrap;
  font-size: 12px;
  cursor: pointer;
}
.station-pin b {
  color: #1f6feb;
  font-weight: 700;
}
.station-pin i {
  color: #6b7a90;
  font-style: normal;
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.station-pin .flag-icon {
  width: 16px;
  height: 12px;
}
.map-pop {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 13px;
}
.map-pop .flag-icon {
  width: 18px;
  height: 13.5px;
}
.map-stations {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 0 18px 12px;
}
.map-stations-label {
  color: #6b7a90;
  font-size: 12px;
}
.map-stations :deep(.el-radio-button__inner) {
  padding: 5px 10px;
}

.loading-mask {
  position: fixed;
  inset: 0;
  z-index: 3000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(241, 245, 249, 0.62);
  backdrop-filter: blur(3px);
}
.loading-box {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 22px;
  border-radius: 12px;
  background: #fff;
  border: 1px solid #e2e8f0;
  box-shadow: 0 10px 30px rgba(15, 23, 42, .12);
  color: #334155;
  font-size: 14px;
}
.country-rank { display: flex; flex-direction: column; gap: 8px; padding-top: 4px; }
.rank-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.rank-name { width: 118px; flex: none; font-size: 12px; }
.rank-bar { flex: 1; height: 10px; border-radius: 999px; background: #eef2f8; overflow: hidden; }
.rank-bar span { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, #0f9d94, #34d399); }
.rank-value { width: 42px; text-align: right; font-size: 12px; }

/* 卡片块统一大小：8 张统计卡 = 桌面 4×2 / 手机 2×4；距离卡 4 列等宽等高 */
.stat-grid {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}
.stat-card {
  min-height: 118px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}
.distance-grid {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}
.distance-card {
  min-height: 92px;
  justify-content: center;
}
@media (max-width: 1100px) {
  .stat-grid,
  .distance-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 640px) {
  .stat-grid,
  .distance-grid {
    gap: 10px;
  }
  .stat-card {
    min-height: 104px;
  }
  .distance-card {
    min-height: 88px;
    padding: 10px 12px;
  }
  .distance-card b {
    font-size: 19px;
  }
}
</style>
