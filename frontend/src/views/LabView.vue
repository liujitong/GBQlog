<template>
  <div class="page lab-page">
    <div class="page-head">
      <div>
        <h2 class="page-title">
          通联实验室
          <el-tag size="small" type="warning" effect="plain" class="beta-tag">实验</el-tag>
        </h2>
        <p class="page-sub">
          参考 Wavelog / QLog 等主流日志软件：活动热力图、成就徽章、DXCC 时间线、奖项进度与波段时段热力图
        </p>
      </div>
      <div class="toolbar">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div v-if="loading && !loaded" class="loading-mask">
      <div class="loading-box">
        <el-icon class="is-loading" :size="26"><Loading /></el-icon>
        <span>数据加载中…</span>
      </div>
    </div>

    <template v-else-if="loaded">
      <!-- 概览 4 卡：等宽等高 -->
      <div class="lab-metrics">
        <div class="lab-metric">
          <span>累计通联</span>
          <b>{{ lab.total ?? 0 }}</b>
          <small>{{ lab.modeCount ?? 0 }} 种模式 · {{ lab.bandCount ?? 0 }} 个波段</small>
        </div>
        <div class="lab-metric">
          <span>活跃天数</span>
          <b>{{ lab.activeDays ?? 0 }}</b>
          <small>至少一条 QSO 的 UTC 日期</small>
        </div>
        <div class="lab-metric">
          <span>当前连续</span>
          <b>{{ lab.activity?.currentStreak ?? 0 }}<em>天</em></b>
          <small>最长连续 {{ lab.activity?.longestStreak ?? 0 }} 天</small>
        </div>
        <div class="lab-metric">
          <span>最佳单日</span>
          <b>{{ lab.activity?.bestDay?.count ?? 0 }}</b>
          <small>{{ lab.activity?.bestDay?.date || '暂无记录' }}</small>
        </div>
      </div>

      <!-- 成就徽章 -->
      <section class="panel panel-pad lab-panel">
        <div class="lab-panel-head">
          <div>
            <h3>成就徽章</h3>
            <p class="muted small">按当前账号可读日志簿实时判定，随通联记录自动解锁</p>
          </div>
          <span class="lab-count">已解锁 {{ achievedCount }} / {{ (lab.achievements || []).length }}</span>
        </div>
        <div class="ach-grid">
          <div v-for="a in lab.achievements || []" :key="a.id" class="ach-card" :class="{ done: a.achieved }">
            <div class="ach-icon"><el-icon><component :is="a.icon" /></el-icon></div>
            <div class="ach-body">
              <b>{{ a.title }}</b>
              <span>{{ a.desc }}</span>
              <div class="ach-bar"><i :style="{ width: (a.percent || 0) + '%' }"></i></div>
              <small>{{ a.achieved ? '已解锁' : `${a.current} / ${a.target}` }}</small>
            </div>
          </div>
        </div>
      </section>

      <!-- 活动热力图 -->
      <section class="panel panel-pad lab-panel">
        <div class="lab-panel-head">
          <div>
            <h3>通联活动热力图</h3>
            <p class="muted small">近 365 天每日通联量（UTC），左右滑动查看全年</p>
          </div>
          <span class="lab-count">最佳单日 {{ lab.activity?.bestDay?.count ?? 0 }} 条</span>
        </div>
        <div class="heat-wrap">
          <div class="heat-scroll" ref="heatScroll">
            <div class="heat-grid">
              <template v-for="cell in heatCells" :key="cell.key">
                <span v-if="cell.pad" class="heat-cell heat-pad"></span>
                <span v-else class="heat-cell" :class="'lv-' + cell.level" :title="`${cell.date} · ${cell.count} 条`"></span>
              </template>
            </div>
          </div>
          <div class="heat-legend">
            <span>少</span>
            <i class="heat-cell lv-0"></i><i class="heat-cell lv-1"></i><i class="heat-cell lv-2"></i>
            <i class="heat-cell lv-3"></i><i class="heat-cell lv-4"></i>
            <span>多</span>
          </div>
        </div>
      </section>

      <div class="lab-split">
        <!-- 波段 × UTC 时段 -->
        <section class="panel panel-pad lab-panel">
          <div class="lab-panel-head">
            <div>
              <h3>波段 × 时段热力图</h3>
              <p class="muted small">各波段在 24 小时（UTC）内的通联分布，用于找开通联窗口</p>
            </div>
            <span class="lab-count" v-if="lab.hourBand?.peakCount">
              高峰 {{ lab.hourBand.peakHour }}:00 UTC
            </span>
          </div>
          <div class="hb-empty muted" v-if="!bandRows.length">暂无带波段的通联记录</div>
          <div class="hb-scroll" v-else>
            <div class="hb-grid">
              <span class="hb-band"></span>
              <span v-for="h in hourCols" :key="'h' + h" class="hb-hour">{{ h % 3 === 0 ? h : '' }}</span>
              <template v-for="row in bandRows" :key="row.band">
                <span class="hb-band mono">{{ row.band }}</span>
                <span v-for="c in row.cells" :key="row.band + c.hour" class="hb-cell"
                      :class="{ hot: c.hot }" :style="c.style"
                      :title="`${row.band} · ${c.hour}:00 UTC · ${c.count} 次`">
                  <i v-if="c.count">{{ c.count }}</i>
                </span>
              </template>
            </div>
            <div class="hb-axis muted small">横轴：UTC 0–23 时 · 纵轴：波段（按通联量取前 8）</div>
          </div>
        </section>

        <!-- DXCC 时间线 -->
        <section class="panel panel-pad lab-panel">
          <div class="lab-panel-head">
            <div>
              <h3>DXCC 时间线</h3>
              <p class="muted small">每个实体首次通联的时间与累计次数</p>
            </div>
            <span class="lab-count">{{ lab.dxccTimeline?.total ?? 0 }} 个实体</span>
          </div>
          <div v-if="timelineItems.length" class="timeline-scroll">
            <div v-for="item in timelineItems" :key="item.country" class="timeline-item">
              <span class="tl-date mono">{{ item.firstDate || '—' }}</span>
              <span class="tl-flag">
                <span v-if="item.iso2" class="flag-icon" :class="'flag-icon-' + item.iso2"></span>
                <span v-else>{{ item.flag || '🌐' }}</span>
              </span>
              <span class="tl-name">{{ countryLabel(item) }}</span>
              <span class="tl-count">{{ item.count }} 次</span>
            </div>
          </div>
          <div v-else class="muted small">暂无 DXCC 实体记录</div>
        </section>
      </div>

      <!-- 奖项进度 -->
      <section class="panel panel-pad lab-panel">
        <div class="lab-panel-head">
          <div>
            <h3>奖项进度</h3>
            <p class="muted small">DXCC / WAS / WAZ / IOTA 等常见奖状与个人里程碑（% 为当前进度）</p>
          </div>
          <span class="lab-count">共 {{ (lab.awards || []).length }} 项</span>
        </div>
        <div class="award-grid">
          <div v-for="a in lab.awards || []" :key="a.id" class="award-card">
            <div class="award-top">
              <b>{{ a.name }}</b>
              <span>{{ a.value }}<em>/{{ a.target }}</em></span>
            </div>
            <div class="award-bar"><i :style="{ width: (a.percent || 0) + '%' }"></i></div>
            <small>{{ a.desc }}</small>
            <footer>{{ a.extra }}<span v-if="!String(a.extra || '').endsWith(a.unit)"> · {{ a.unit }}</span></footer>
          </div>
        </div>
        <div v-if="(lab.dxccByBand || []).length" class="band-dxcc">
          <span class="muted small">各波段 DXCC（已通联 / 已确认）：</span>
          <span v-for="b in lab.dxccByBand" :key="b.band" class="band-chip">
            <span class="mono">{{ b.band }}</span>
            <b>{{ b.worked }}</b>
            <em>/ {{ b.confirmed }}</em>
          </span>
        </div>
      </section>

      <p class="lab-foot muted small">
        实验性功能：数据实时聚合自当前账号可读日志簿，不新增数据表，统计口径与「统计分析」一致。
      </p>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Refresh, Loading } from '@element-plus/icons-vue'
import api from '@/api'

const { locale } = useI18n()
const loading = ref(false)
const loaded = ref(false)
const lab = ref({})
const heatScroll = ref(null)
const hourCols = Array.from({ length: 24 }, (_, i) => i)

async function load() {
  loading.value = true
  try {
    lab.value = (await api.get('/stats/lab')) || {}
    loaded.value = true
    await nextTick()
    // 默认滚到最右侧，显示最近一年
    if (heatScroll.value) heatScroll.value.scrollLeft = heatScroll.value.scrollWidth
  } catch (e) {
    if (!e?._notified) console.error('[lab] load failed', e)
  } finally {
    loading.value = false
  }
}

onMounted(load)

const achievedCount = computed(() => (lab.value.achievements || []).filter((a) => a.achieved).length)

const heatMax = computed(() => Math.max(
  1, ...(lab.value.activity?.days || []).map((d) => Number(d.count) || 0)
))

function heatLevel(count, max) {
  if (!count) return 0
  const r = count / max
  if (r <= 0.25) return 1
  if (r <= 0.5) return 2
  if (r <= 0.75) return 3
  return 4
}

/** 365 天按周对齐（周一为每列第一格），前导空格补齐列 */
const heatCells = computed(() => {
  const days = lab.value.activity?.days || []
  if (!days.length) return []
  const first = new Date(days[0].date + 'T00:00:00Z')
  const mondayIdx = (first.getUTCDay() + 6) % 7
  const cells = []
  for (let i = 0; i < mondayIdx; i++) cells.push({ pad: true, key: 'pad' + i })
  const max = heatMax.value
  for (const d of days) {
    cells.push({
      key: d.date,
      date: d.date,
      count: d.count || 0,
      level: heatLevel(d.count || 0, max)
    })
  }
  return cells
})

const bandRows = computed(() => {
  const hb = lab.value.hourBand || {}
  const lookup = new Map()
  for (const c of hb.cells || []) lookup.set(c.band + '|' + c.hour, Number(c.count) || 0)
  const max = Math.max(1, Number(hb.maxCell) || 1)
  return (hb.bands || []).map((band) => ({
    band,
    cells: hourCols.map((h) => {
      const count = lookup.get(band + '|' + h) || 0
      const ratio = count / max
      return {
        hour: h,
        count,
        hot: ratio > 0.55,
        style: count ? { background: `rgba(31,111,235,${(0.1 + 0.86 * ratio).toFixed(2)})` } : {}
      }
    })
  }))
})

const timelineItems = computed(() => lab.value.dxccTimeline?.items || [])

function countryLabel(item) {
  return locale.value === 'en' ? (item.nameEn || item.country) : (item.nameZh || item.country)
}
</script>

<style scoped>
.beta-tag { vertical-align: middle; margin-left: 6px; }
.loading-mask { display: flex; justify-content: center; padding: 48px 0; }
.loading-box { display: flex; align-items: center; gap: 10px; color: var(--muted); }
.lab-panel { margin-bottom: 14px; min-width: 0; }
.lab-panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.lab-panel-head h3 { margin: 0 0 3px; font-size: 15px; }
.lab-panel-head p { margin: 0; }
.lab-count {
  font-size: 12px;
  color: var(--primary);
  background: var(--primary-soft);
  padding: 4px 10px;
  border-radius: 999px;
  white-space: nowrap;
}
.lab-foot { text-align: center; margin: 8px 0 4px; }

/* 概览 4 卡 */
.lab-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}
.lab-metric {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--shadow);
  padding: 14px 16px;
  min-height: 104px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 4px;
}
.lab-metric span { font-size: 12.5px; color: var(--muted); }
.lab-metric b { font-size: 26px; line-height: 1.1; font-weight: 700; letter-spacing: -0.02em; }
.lab-metric b em { font-size: 13px; font-style: normal; font-weight: 500; color: var(--muted); margin-left: 3px; }
.lab-metric small { font-size: 11.5px; color: var(--muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

/* 成就徽章：12 个 → 桌面 6×2 / 平板 4×3 / 手机 2×6 */
.ach-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 10px;
}
.ach-card {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  min-height: 106px;
  padding: 10px 11px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #f8fafc;
  opacity: 0.72;
}
.ach-card.done {
  opacity: 1;
  border-color: #bfdbfe;
  background: linear-gradient(160deg, #eff6ff, #ffffff);
}
.ach-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  background: #e2e8f0;
  color: #64748b;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
  flex: none;
}
.ach-card.done .ach-icon { background: var(--primary); color: #fff; }
.ach-body { min-width: 0; flex: 1; display: flex; flex-direction: column; gap: 3px; }
.ach-body b { font-size: 12.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ach-body span {
  font-size: 11px;
  line-height: 1.35;
  color: var(--muted);
  min-height: 30px;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.ach-bar { height: 4px; border-radius: 999px; background: #e2e8f0; overflow: hidden; }
.ach-bar i { display: block; height: 100%; border-radius: 999px; background: var(--primary); }
.ach-body small { font-size: 10px; color: var(--muted); }

/* 活动热力图 */
.heat-wrap { width: 100%; }
.heat-scroll { overflow-x: auto; padding: 2px 0 6px; }
.heat-grid {
  display: grid;
  grid-auto-flow: column;
  grid-template-rows: repeat(7, 11px);
  grid-auto-columns: 11px;
  gap: 3px;
  width: max-content;
}
.heat-cell {
  display: inline-block;
  width: 11px;
  height: 11px;
  border-radius: 3px;
  background: #eef2f8;
}
.heat-pad { background: transparent; }
.heat-cell.lv-0 { background: #eef2f8; }
.heat-cell.lv-1 { background: #cde3fd; }
.heat-cell.lv-2 { background: #8ec0fa; }
.heat-cell.lv-3 { background: #4b93f0; }
.heat-cell.lv-4 { background: #1f6feb; }
.heat-legend {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
  margin-top: 4px;
  font-size: 11px;
  color: var(--muted);
}
.heat-legend .heat-cell { width: 10px; height: 10px; }
.heat-legend span { margin: 0 3px; }

/* 中段两栏：时段热力图 + DXCC 时间线 */
.lab-split {
  display: grid;
  grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr);
  gap: 14px;
}
.hb-scroll { overflow-x: auto; }
.hb-grid {
  display: grid;
  grid-template-columns: 42px repeat(24, minmax(18px, 1fr));
  gap: 3px;
  align-items: center;
  min-width: 560px;
}
.hb-band { font-size: 11px; font-weight: 600; white-space: nowrap; }
.hb-hour { font-size: 9px; color: var(--muted); text-align: center; }
.hb-cell {
  height: 22px;
  border-radius: 4px;
  background: #f1f5f9;
  display: flex;
  align-items: center;
  justify-content: center;
}
.hb-cell i { font-style: normal; font-size: 9px; color: #1f6feb; font-weight: 600; }
.hb-cell.hot i { color: #fff; }
.hb-axis { margin-top: 8px; }
.hb-empty { padding: 18px 0; text-align: center; font-size: 12px; }

.timeline-scroll {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 318px;
  overflow-y: auto;
  padding-right: 4px;
}
.timeline-item {
  display: grid;
  grid-template-columns: 76px 18px minmax(0, 1fr) auto;
  gap: 8px;
  align-items: center;
  min-height: 38px;
  padding: 6px 9px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #f8fafc;
  font-size: 12px;
}
.tl-date { font-size: 11px; color: var(--muted); }
.tl-flag { display: inline-flex; width: 18px; height: 13px; overflow: hidden; border-radius: 2px; }
.tl-flag .flag-icon { width: 18px; height: 13px; line-height: 13px; background-size: contain; }
.tl-name { font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.tl-count { font-size: 11px; color: var(--muted); white-space: nowrap; }

/* 奖项进度：10 项 → 桌面 5×2 / 手机 2×5 */
.award-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 10px;
}
.award-card {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 6px;
  min-height: 112px;
  padding: 11px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
}
.award-top { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; }
.award-top b { font-size: 12.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.award-top span { font-size: 17px; font-weight: 700; color: var(--primary); white-space: nowrap; }
.award-top span em { font-size: 11px; font-style: normal; font-weight: 500; color: var(--muted); }
.award-bar { height: 6px; border-radius: 999px; background: #eef2f8; overflow: hidden; }
.award-bar i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #0f9d94, #1f6feb);
}
.award-card small { font-size: 11px; color: var(--muted); line-height: 1.4; min-height: 30px; }
.award-card footer { font-size: 10.5px; color: var(--muted); }
.band-dxcc {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed var(--line);
}
.band-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border-radius: 999px;
  background: #f1f5f9;
  font-size: 12px;
}
.band-chip b { color: var(--primary); }
.band-chip em { font-style: normal; color: var(--muted); font-size: 11px; }

@media (max-width: 1200px) {
  .ach-grid { grid-template-columns: repeat(4, minmax(0, 1fr)); }
  .award-grid { grid-template-columns: repeat(5, minmax(0, 1fr)); }
}
@media (max-width: 1100px) {
  .lab-split { grid-template-columns: minmax(0, 1fr); }
  .award-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 900px) {
  .lab-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .ach-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
@media (max-width: 640px) {
  .lab-metrics { gap: 10px; }
  .lab-metric { min-height: 96px; padding: 12px 13px; }
  .lab-metric b { font-size: 23px; }
  .ach-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
  .ach-card { min-height: 108px; padding: 9px 10px; }
  .award-grid { gap: 8px; }
  .award-card { min-height: 112px; padding: 10px 11px; }
  .heat-cell { width: 10px; height: 10px; }
  .heat-grid { grid-template-rows: repeat(7, 10px); grid-auto-columns: 10px; }
  .timeline-scroll { max-height: 286px; }
}
</style>