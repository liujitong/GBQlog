<template>
  <div class="globe-page">
    <div class="stage">
      <QsoGlobe
        :points="visiblePoints"
        :stations="stations"
        :options="globeOptions"
        @hover="onHover"
      />

      <!-- 左上角：口径说明。数字必须跟着筛选走，否则用户会以为是总数 -->
      <header class="stage-head">
        <div class="head-title">
          <el-icon class="title-icon"><Compass /></el-icon>
          通联日志
          <em>{{ headline }}</em>
        </div>
        <p class="head-line">
          筛选结果: <b>{{ visiblePoints.length }}</b> 条 / 总计: {{ data.total ?? 0 }} 条通联记录
        </p>
        <p class="head-line">
          唯一呼号: <b>{{ uniqueCalls }}</b>
          <span v-if="data.mapped !== undefined" class="head-dim">
            · 有坐标 {{ data.mapped }} 条
          </span>
        </p>
      </header>

      <!-- 右上角：DXCC 卡片 -->
      <aside class="stage-panel">
        <div class="panel-head">
          <span>DXCC 桌面</span>
          <div class="tabs">
            <button
              v-for="tab in tabs"
              :key="tab.key"
              :class="{ active: activeTab === tab.key }"
              @click="activeTab = tab.key"
            >
              {{ tab.label }}
            </button>
          </div>
        </div>

        <div class="dxcc-hero">
          <div class="hero-label">已通联 DXCC</div>
          <div class="hero-value">{{ dxccWorked }}</div>
        </div>

        <div class="dxcc-hero">
          <div class="hero-label">已确认 DXCC</div>
          <div class="hero-value confirm">{{ dxccConfirmed }}</div>
        </div>

        <div class="dxcc-grid">
          <div class="dxcc-cell">
            <div class="cell-label">已通联呼号</div>
            <div class="cell-value">{{ uniqueCalls }}</div>
          </div>
          <div class="dxcc-cell">
            <div class="cell-label">待确认 QSO</div>
            <div class="cell-value">{{ pendingCount }}</div>
          </div>
        </div>

        <!-- 切到波段/模式时给出分解，否则这四个数字没法解释 -->
        <div v-if="activeTab !== 'total'" class="dxcc-breakdown">
          <div class="break-title">
            {{ activeTab === 'band' ? '按波段' : '按模式' }} · 已通联 DXCC
          </div>
          <div v-for="row in breakdown" :key="row.name" class="break-row">
            <span class="break-name">{{ row.name || '—' }}</span>
            <span class="break-bar">
              <i :style="{ width: row.percent + '%', background: row.color }" />
            </span>
            <span class="break-num">{{ row.value }}</span>
          </div>
          <div v-if="!breakdown.length" class="break-empty">暂无数据</div>
        </div>
      </aside>

      <!-- 底部：筛选条 -->
      <footer class="stage-bar">
        <label class="bar-field">
          <span>数量</span>
          <el-select v-model="limit" size="small" style="width: 108px">
            <el-option :value="500" label="最近 500" />
            <el-option :value="2000" label="最近 2000" />
            <el-option :value="5000" label="最近 5000" />
            <el-option :value="20000" label="全部" />
          </el-select>
        </label>

        <label v-if="stations.length > 1" class="bar-field">
          <span>台站</span>
          <el-select v-model="stationId" size="small" style="width: 150px" placeholder="全部">
            <el-option :value="null" label="全部台站" />
            <el-option
              v-for="s in stations"
              :key="s.id"
              :value="s.id"
              :label="`${s.name || s.callsign} · ${s.callsign}`"
            />
          </el-select>
        </label>

        <label class="bar-field">
          <span>波段</span>
          <el-select v-model="band" size="small" style="width: 104px" placeholder="全部">
            <el-option value="" label="全部" />
            <el-option v-for="b in bands" :key="b" :value="b" :label="b || '—'" />
          </el-select>
        </label>

        <label class="bar-field">
          <span>模式</span>
          <el-select v-model="mode" size="small" style="width: 104px" placeholder="全部">
            <el-option value="" label="全部" />
            <el-option v-for="m in modes" :key="m" :value="m" :label="m || '—'" />
          </el-select>
        </label>

        <el-switch v-model="onlyConfirmed" size="small" active-text="只看已确认" />
        <el-switch v-model="showArcs" size="small" active-text="显示通联网络" />
        <el-switch v-model="autoRotate" size="small" active-text="自动旋转" />

        <span class="bar-spacer" />
        <span class="bar-tip">点住地球拖动 · 滚轮缩放</span>
      </footer>

      <div v-if="loading" class="stage-loading">
        <el-icon class="spinner"><Loading /></el-icon>
        正在加载通联数据…
      </div>
      <div v-else-if="!data.points?.length" class="stage-loading empty">
        还没有带坐标的通联记录。导入 ADIF 或新增 QSO 后，这里会自动画出弧线。
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { Loading } from '@element-plus/icons-vue'
import api from '@/api'
import QsoGlobe from '@/components/QsoGlobe.vue'
import { colorOfBand } from '@/globe/QsoGlobeScene'

const loading = ref(false)
const data = ref({ points: [], stations: [], total: 0, mapped: 0, uniqueCalls: 0 })
const limit = ref(2000)
const stationId = ref(null)
const band = ref('')
const mode = ref('')
const onlyConfirmed = ref(false)
const showArcs = ref(true)
const autoRotate = ref(true)
const activeTab = ref('total')
const hovered = ref(null)

const tabs = [
  { key: 'total', label: '总体' },
  { key: 'band', label: '波段' },
  { key: 'mode', label: '模式' }
]

const stations = computed(() => data.value.stations || [])
const headline = computed(() => {
  const list = stations.value
  if (!list.length) return ''
  if (stationId.value) {
    const s = list.find((x) => x.id === stationId.value)
    return s ? `${s.name || ''} · ${s.callsign || ''}` : ''
  }
  // 同一执照呼号下有多个台站时，标题只显示一次呼号 + 台站数，
  // 不再把 N0CALL 重复贴十遍
  const licenses = [...new Set(list.map((s) => (s.callsign || '').split('/')[0]).filter(Boolean))]
  return `${licenses.join(' / ')} · ${list.length} 个台站`
})

const globeOptions = computed(() => ({
  showArcs: showArcs.value,
  autoRotate: autoRotate.value
}))

/** 波段/模式/确认状态在本地筛，改一次不用再打后端。 */
const visiblePoints = computed(() => {
  const list = data.value.points || []
  return list.filter((p) => {
    if (band.value && p.band !== band.value) return false
    if (mode.value && p.mode !== mode.value) return false
    if (onlyConfirmed.value && !p.confirmed) return false
    return true
  })
})

const bands = computed(() => {
  const set = new Set((data.value.points || []).map((p) => p.band).filter(Boolean))
  return [...set].sort(sortBand)
})
const modes = computed(() => {
  const set = new Set((data.value.points || []).map((p) => p.mode).filter(Boolean))
  return [...set].sort()
})

const uniqueCalls = computed(() => new Set(visiblePoints.value.map((p) => p.call)).size)
const dxccWorked = computed(() => new Set(visiblePoints.value.map((p) => p.country).filter(Boolean)).size)
const dxccConfirmed = computed(
  () => new Set(visiblePoints.value.filter((p) => p.confirmed).map((p) => p.country).filter(Boolean)).size
)
const pendingCount = computed(() => visiblePoints.value.filter((p) => !p.confirmed).length)

/** 波段/模式分解：每一档里又通联了多少个 DXCC 实体。 */
const breakdown = computed(() => {
  if (activeTab.value === 'total') return []
  const key = activeTab.value === 'band' ? 'band' : 'mode'
  const map = new Map()
  visiblePoints.value.forEach((p) => {
    const k = p[key] || '—'
    if (!map.has(k)) map.set(k, new Set())
    if (p.country) map.get(k).add(p.country)
  })
  const rows = [...map.entries()]
    .map(([name, set]) => ({ name, value: set.size }))
    .filter((r) => r.value > 0)
    .sort((a, b) => b.value - a.value)
    .slice(0, 6)
  const max = rows[0]?.value || 1
  return rows.map((r) => ({
    ...r,
    percent: Math.round((r.value / max) * 100),
    color: activeTab.value === 'band' ? colorOfBand(r.name) : '#4f8cff'
  }))
})

/** 波段按频率排，字符串排序会把 10m 排到 160m 前面。 */
function sortBand(a, b) {
  const rank = (v) => {
    const table = ['160m', '80m', '60m', '40m', '30m', '20m', '17m', '15m', '12m', '10m', '6m', '4m', '2m', '70cm', '23cm']
    const i = table.indexOf(v)
    return i < 0 ? 99 : i
  }
  return rank(a) - rank(b)
}

function onHover(p) {
  hovered.value = p
}

async function load() {
  loading.value = true
  try {
    const params = new URLSearchParams({ limit: String(limit.value) })
    if (stationId.value) params.set('stationId', String(stationId.value))
    const res = await api.get(`/stats/globe?${params.toString()}`)
    data.value = res || { points: [], stations: [] }
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}

watch([limit, stationId], load)
onMounted(load)
</script>

<style scoped>
.globe-page {
  /* 顶栏是 64px 的 sticky 条，用 100vh 会让底部筛选条被顶出视口 */
  height: calc(100vh - 64px);
  padding: 16px;
  box-sizing: border-box;
}

.stage {
  position: relative;
  height: 100%;
  border-radius: 18px;
  overflow: hidden;
  background:
    radial-gradient(120% 120% at 50% 38%, #0e2136 0%, #071120 42%, #04070d 72%, #03050a 100%);
  border: 1px solid rgba(56, 92, 140, 0.22);
  box-shadow: 0 24px 60px rgba(3, 10, 22, 0.28);
}

/* 一层极淡的星云，避免纯渐变看起来像 PPT */
.stage::after {
  content: '';
  position: absolute;
  inset: 0;
  pointer-events: none;
  background:
    radial-gradient(45% 38% at 26% 22%, rgba(56, 122, 214, 0.12), transparent 70%),
    radial-gradient(38% 32% at 76% 72%, rgba(88, 74, 190, 0.1), transparent 72%);
}

.stage > .globe-wrap {
  position: absolute;
  inset: 0;
}

.stage-head {
  position: absolute;
  left: 26px;
  top: 22px;
  z-index: 3;
  pointer-events: none;
}

.title-icon {
  color: #1f6feb;
  margin-right: 6px;
  vertical-align: -2px;
}
.head-title {
  font-size: 19px;
  font-weight: 700;
  color: #eef5ff;
  letter-spacing: 0.01em;
  text-shadow: 0 2px 14px rgba(0, 0, 0, 0.6);
}

.head-title em {
  margin-left: 8px;
  font-style: normal;
  font-size: 13px;
  font-weight: 600;
  color: #7fa6d6;
  letter-spacing: 0.04em;
}

.head-line {
  margin: 5px 0 0;
  font-size: 12px;
  color: #8ba3c2;
}

.head-line b {
  color: #d7e6f8;
  font-weight: 600;
}

.head-dim {
  color: #5f7691;
}

/* ---------------- 右侧 DXCC 卡片 ---------------- */
.stage-panel {
  position: absolute;
  right: 20px;
  top: 20px;
  width: 232px;
  z-index: 4;
  padding: 12px;
  border-radius: 14px;
  background: rgba(10, 18, 30, 0.78);
  border: 1px solid rgba(70, 108, 158, 0.28);
  backdrop-filter: blur(8px);
  box-shadow: 0 16px 40px rgba(0, 0, 0, 0.35);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  font-size: 12px;
  color: #a9c0da;
  letter-spacing: 0.06em;
}

.tabs {
  display: flex;
  gap: 2px;
  padding: 2px;
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.05);
}

.tabs button {
  padding: 2px 7px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: #7f95ae;
  font-size: 11px;
  cursor: pointer;
  transition: all 0.16s;
}

.tabs button.active {
  background: rgba(79, 140, 255, 0.9);
  color: #fff;
}

.dxcc-hero {
  padding: 9px 11px;
  margin-bottom: 8px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(90, 130, 180, 0.16);
}

.dxcc-hero:first-of-type {
  background: linear-gradient(135deg, rgba(43, 92, 168, 0.32), rgba(23, 42, 72, 0.28));
  border-color: rgba(88, 144, 220, 0.3);
}

.hero-label {
  font-size: 11px;
  color: #8fa6c2;
  letter-spacing: 0.04em;
}

.hero-value {
  margin-top: 2px;
  font-size: 26px;
  font-weight: 700;
  line-height: 1.15;
  color: #f2f8ff;
  font-variant-numeric: tabular-nums;
}

.hero-value.confirm {
  color: #34d399;
}

.dxcc-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.dxcc-cell {
  padding: 8px 10px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(90, 130, 180, 0.14);
}

.cell-label {
  font-size: 11px;
  color: #8299b4;
}

.cell-value {
  font-size: 18px;
  font-weight: 600;
  color: #dceaf9;
  font-variant-numeric: tabular-nums;
}

.dxcc-breakdown {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid rgba(90, 130, 180, 0.18);
}

.break-title {
  font-size: 11px;
  color: #7e94ae;
  margin-bottom: 7px;
}

.break-row {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-bottom: 6px;
  font-size: 11px;
  color: #93a9c3;
}

.break-name {
  width: 42px;
  flex: none;
}

.break-bar {
  flex: 1;
  height: 5px;
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.07);
  overflow: hidden;
}

.break-bar i {
  display: block;
  height: 100%;
  border-radius: 3px;
  transition: width 0.35s ease;
}

.break-num {
  width: 20px;
  text-align: right;
  color: #cfdff0;
  font-variant-numeric: tabular-nums;
}

.break-empty {
  font-size: 11px;
  color: #5f7691;
}

/* ---------------- 底部筛选条 ---------------- */
.stage-bar {
  position: absolute;
  left: 20px;
  right: 20px;
  bottom: 16px;
  z-index: 4;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
  padding: 9px 14px;
  border-radius: 12px;
  background: rgba(8, 15, 26, 0.72);
  border: 1px solid rgba(70, 108, 158, 0.22);
  backdrop-filter: blur(8px);
}

.bar-field {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #8ba3c2;
}

.bar-spacer {
  flex: 1;
}

.bar-tip {
  font-size: 11px;
  color: #5a708a;
}

.stage-bar :deep(.el-switch__label) {
  color: #8ba3c2;
  font-size: 12px;
}

.stage-bar :deep(.el-switch__label.is-active) {
  color: #d7e6f8;
}

/* Element Plus 的下拉默认是浅色，在深色底上要单独压一下 */
.stage-bar :deep(.el-select__wrapper) {
  background: rgba(255, 255, 255, 0.06);
  box-shadow: none;
  border: 1px solid rgba(90, 130, 180, 0.25);
}

.stage-bar :deep(.el-select__selected-item),
.stage-bar :deep(.el-select__placeholder) {
  color: #cfe0f3;
  font-size: 12px;
}

.stage-loading {
  position: absolute;
  inset: 0;
  z-index: 6;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: #9fb3cc;
  font-size: 13px;
  background: rgba(4, 8, 14, 0.55);
  backdrop-filter: blur(2px);
}

.stage-loading.empty {
  background: transparent;
  color: #6f849e;
}

.spinner {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 1180px) {
  .stage-panel {
    width: 200px;
  }
  .stage-bar {
    gap: 10px;
  }
  .bar-tip {
    display: none;
  }
}
</style>
