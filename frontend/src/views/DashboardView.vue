<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.dashboard') }}</h2>
        <p class="page-sub" v-if="logbook">
          {{ logbook.name }}
          <el-tag size="small" effect="plain" class="role-tag">{{ roleText }}</el-tag>
        </p>
        <p class="page-sub" v-else>还没有可用的日志簿，先完成初始配置</p>
      </div>
      <div class="toolbar" v-if="logbook">
        <el-button :icon="Plus" type="primary" @click="$router.push('/qso?new=1')">新增 QSO</el-button>
        <el-button :icon="Postcard" @click="$router.push('/qsl')">卡片管理</el-button>
      </div>
    </div>

    <div v-if="loading" class="loading-mask">
      <div class="loading-box">
        <el-icon class="is-loading" :size="26"><Loading /></el-icon>
        <span>数据加载中…</span>
      </div>
    </div>

    <div v-if="!logbook" class="panel empty-state">
      <el-icon :size="42" color="#1f6feb"><Compass /></el-icon>
      <h3>开始你的第一本日志</h3>
      <p class="muted">按顺序完成：绑定呼号 → 创建台站 → 创建日志簿。</p>
      <div class="onboard-actions">
        <el-button type="primary" @click="$router.push('/resources?tab=stations')">配置台站</el-button>
        <el-button @click="$router.push('/logbooks')">日志簿</el-button>
      </div>
    </div>

    <template v-else>
      <div class="stat-grid">
        <div class="stat-card">
          <div class="stat-label">通联总数</div>
          <div class="stat-value">{{ data.qsoTotal ?? 0 }}</div>
          <div class="stat-hint">当前日志簿累计</div>
        </div>
        <div class="stat-card accent">
          <div class="stat-label">本月通联</div>
          <div class="stat-value">{{ data.thisMonth ?? 0 }}</div>
          <div class="stat-hint">本月新增 QSO</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">VUCC 网格</div>
          <div class="stat-value">{{ data.vucc ?? 0 }}</div>
          <div class="stat-hint">6 位网格 {{ data.grids6 ?? 0 }} 个</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">DXCC 实体</div>
          <div class="stat-value">{{ data.dxccCount ?? 0 }}</div>
          <div class="stat-hint">按实体去重</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">QSL 待处理</div>
          <div class="stat-value">{{ data.qslPending ?? 0 }}</div>
          <div class="stat-hint">寄出未签收 {{ data.cardOutNotSigned ?? 0 }}</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">已收到来卡</div>
          <div class="stat-value">{{ data.cardInReceived ?? 0 }}</div>
          <div class="stat-hint">等待来卡 {{ data.cardInWaiting ?? 0 }}</div>
        </div>
      </div>

      <div class="system-grid">
        <div class="system-card"><el-icon><Monitor /></el-icon><div><span>设备</span><b>{{ data.devices ?? 0 }}</b></div></div>
        <div class="system-card"><el-icon><OfficeBuilding /></el-icon><div><span>台站</span><b>{{ data.stations ?? 0 }}</b></div></div>
        <div class="system-card"><el-icon><Collection /></el-icon><div><span>日志簿</span><b>{{ data.logbookCount ?? 0 }}</b></div></div>
        <div class="system-card"><el-icon><Timer /></el-icon><div><span>运行时长</span><b>{{ uptimeText }}</b></div></div>
        <div class="system-card"><el-icon><Cpu /></el-icon><div><span>版本</span><b>v{{ data.version || app.meta?.version || '—' }}</b></div></div>
      </div>

      <div class="chart-grid">
        <div class="panel panel-pad col-8">
          <div class="chart-title">通联趋势（按月）</div>
          <ChartBox :option="monthlyOption" />
        </div>
        <div class="panel panel-pad col-4">
          <div class="chart-title">卡片状态</div>
          <div class="card-progress">
            <div class="cp-row"><span>待处理</span><b>{{ data.qslPending ?? 0 }}</b></div>
            <div class="cp-row"><span>寄出未签收</span><b>{{ data.cardOutNotSigned ?? 0 }}</b></div>
            <div class="cp-row"><span>对方已签收</span><b>{{ data.cardOutSigned ?? 0 }}</b></div>
            <div class="cp-row"><span>已收到来卡</span><b>{{ data.cardInReceived ?? 0 }}</b></div>
          </div>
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
          <div class="chart-title">主要 DXCC</div>
          <div class="country-list">
            <div v-for="c in topCountries" :key="c.name" class="country-row">
              <CountryTag :item="c" />
              <b>{{ c.value }}</b>
            </div>
          </div>
        </div>

        <div class="panel col-12">
          <div class="panel-pad recent-head">
            <div class="chart-title" style="margin: 0">最近卡片</div>
            <el-button text type="primary" @click="$router.push('/qsl')">卡片管理</el-button>
          </div>
          <el-table :data="data.recentCards || []" style="width: 100%">
            <el-table-column label="卡片号" width="160">
              <template #default="{ row }"><span class="mono">{{ row.qslNo }}</span></template>
            </el-table-column>
            <el-table-column label="方向" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.direction === 'OUT' ? 'warning' : 'success'" effect="plain">
                  {{ row.direction === 'OUT' ? '寄出' : '收到' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="呼号" width="130">
              <template #default="{ row }"><span class="mono call">{{ row.contactCallsign || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="状态" width="140">
              <template #default="{ row }">{{ statusText(row.status) }}</template>
            </el-table-column>
            <el-table-column label="方式" width="100">
              <template #default="{ row }">{{ viaText(row.qslVia) }}</template>
            </el-table-column>
            <el-table-column label="时间" min-width="170">
              <template #default="{ row }">{{ utcToLocal(row.signedAt || row.sentAt || row.createdAt) }}</template>
            </el-table-column>
            <template #empty><span class="muted">还没有卡片记录</span></template>
          </el-table>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  Plus, Compass, Postcard, Loading, Monitor, OfficeBuilding,
  Collection, Timer, Cpu
} from '@element-plus/icons-vue'
import api from '@/api'
import { useAppStore } from '@/store/app'
import ChartBox from '@/components/ChartBox.vue'
import { utcToLocal } from '@/utils/format'
import CountryTag from '@/components/CountryTag.vue'

const { t } = useI18n()
const app = useAppStore()
const data = ref({})
const loading = ref(false)
const palette = ['#1f6feb', '#0f9d94', '#f59e0b', '#8b5cf6', '#ef4444', '#06b6d4']

const logbook = computed(() => app.currentLogbook)
const roleText = computed(() => ({ SUPER_ADMIN: '超级管理员', OPERATOR: '操作员', VIEWER: '只读' }[logbook.value?.role] || ''))
const topCountries = computed(() => (data.value.byCountry || []).slice(0, 5))

const uptimeText = computed(() => {
  let s = Number(data.value.uptimeSeconds || 0)
  const d = Math.floor(s / 86400); s %= 86400
  const h = Math.floor(s / 3600); s %= 3600
  const m = Math.floor(s / 60)
  return d ? `${d}天${h}小时` : (h ? `${h}小时${m}分` : `${m}分`)
})

const STATUS = {
  PENDING: '待处理', QUEUED: '已排期', SENT: '已寄出', SIGNED: '对方已签收',
  EXPECTED: '等待来卡', REQUESTED: '已索卡', RECEIVED: '已收到', IGNORED: '无需寄出', CANCELLED: '已取消'
}
const statusText = (s) => STATUS[s] || s || '—'
const viaText = (v) => ({ B: '卡片局', D: '直邮', H: '面交', E: '电子', M: '管理员' }[v] || '—')

onMounted(async () => {
  await app.loadMeta()
  await load()
})
watch(() => app.currentLogbook?.id, load)

async function load() {
  if (!logbook.value) { data.value = {}; return }
  loading.value = true
  try {
    data.value = await api.get('/stats/dashboard', { params: { logbookId: logbook.value.id } })
  } finally {
    loading.value = false
  }
}

function pieOption(items, name) {
  const rows = (items || []).slice(0, 8).map((i) => ({ name: i.name, value: i.value }))
  return {
    color: palette,
    tooltip: { trigger: 'item' },
    legend: { type: 'scroll', bottom: 0, textStyle: { color: '#6b7a90', fontSize: 11 } },
    series: [{
      name, type: 'pie', radius: ['46%', '68%'], center: ['50%', '44%'],
      itemStyle: { borderColor: '#fff', borderWidth: 2, borderRadius: 4 },
      label: { show: false }, data: rows
    }]
  }
}

const monthlyOption = computed(() => {
  const rows = (data.value.byMonth || []).slice(-12)
  return {
    color: ['#1f6feb'],
    tooltip: { trigger: 'axis' },
    grid: { left: 36, right: 16, top: 18, bottom: 28 },
    xAxis: { type: 'category', data: rows.map((r) => r.month.slice(2)), axisLabel: { color: '#6b7a90', fontSize: 11 } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef2f8' } }, axisLabel: { color: '#6b7a90', fontSize: 11 } },
    series: [{
      type: 'line', smooth: true, symbolSize: 6, data: rows.map((r) => r.value),
      areaStyle: { color: 'rgba(31,111,235,0.15)' }, lineStyle: { width: 2.5 }
    }]
  }
})
const bandOption = computed(() => pieOption(data.value.byBand, '波段'))
const modeOption = computed(() => pieOption(data.value.byMode, '模式'))
</script>

<style scoped>
.role-tag { margin-left: 8px; }
.onboard-actions { display: flex; gap: 10px; justify-content: center; margin-top: 18px; flex-wrap: wrap; }
.recent-head { display: flex; align-items: center; justify-content: space-between; border-bottom: 1px solid var(--line); }
.call { font-weight: 650; color: var(--text); }
.system-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 14px; margin-bottom: 18px; }
.system-card { display: flex; align-items: center; gap: 12px; padding: 16px 18px; background: #fff; border: 1px solid var(--line); border-radius: 14px; }
.system-card .el-icon { font-size: 24px; color: #1f6feb; }
.system-card div { display: flex; flex-direction: column; gap: 2px; }
.system-card span { font-size: 12px; color: var(--muted); }
.system-card b { font-size: 18px; }
.card-progress { display: flex; flex-direction: column; gap: 12px; padding-top: 6px; }
.cp-row { display: flex; justify-content: space-between; padding: 8px 10px; border-radius: 8px; background: #f8fafc; }
.cp-row span { color: var(--muted); font-size: 13px; }
.country-list { display: flex; flex-direction: column; gap: 9px; padding-top: 4px; }
.country-row { display: flex; justify-content: space-between; gap: 10px; font-size: 13px; }
.loading-mask { position: fixed; inset: 0; z-index: 3000; display: flex; align-items: center; justify-content: center; background: rgba(241,245,249,.62); backdrop-filter: blur(3px); }
.loading-box { display: flex; align-items: center; gap: 10px; padding: 14px 22px; border-radius: 12px; background: #fff; border: 1px solid #e2e8f0; box-shadow: 0 10px 30px rgba(15,23,42,.12); color: #334155; font-size: 14px; }
@media (max-width: 1100px) { .system-grid { grid-template-columns: repeat(2, minmax(0,1fr)); } }
</style>