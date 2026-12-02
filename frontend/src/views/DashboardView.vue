<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.dashboard') }}</h2>
        <p class="page-sub" v-if="logbook">
          {{ logbook.callsign || logbook.name }}
          <el-tag size="small" effect="plain" class="role-tag">{{ roleText }}</el-tag>
        </p>
        <p class="page-sub" v-else>还没有可用的日志簿，先完成三步初始化</p>
      </div>
      <div class="toolbar" v-if="logbook">
        <el-button :icon="Plus" type="primary" @click="$router.push('/qso?new=1')">新增 QSO</el-button>
        <el-button :icon="Upload" @click="$router.push('/qso?import=1')">导入 ADIF</el-button>
      </div>
    </div>

    <div v-if="!logbook" class="panel empty-state">
      <el-icon :size="42" color="#1f6feb"><Compass /></el-icon>
      <h3>开始你的第一本日志</h3>
      <p class="muted">按顺序完成：绑定呼号 → 创建台站 → 创建日志簿。之后即可记录 QSO、导入 ADIF。</p>
      <div class="onboard-actions">
        <el-button type="primary" @click="$router.push('/profile?tab=callsigns')">1. 绑定呼号</el-button>
        <el-button @click="$router.push('/resources?tab=stations')">2. 创建台站</el-button>
        <el-button @click="$router.push('/logbooks')">3. 创建日志簿</el-button>
      </div>
    </div>

    <template v-else>
      <div class="stat-grid">
        <div class="stat-card">
          <div class="stat-label">通联总数</div>
          <div class="stat-value">{{ stats.qsoTotal ?? 0 }}</div>
          <div class="stat-hint">累计 QSO 记录</div>
        </div>
        <div class="stat-card accent">
          <div class="stat-label">本月通联</div>
          <div class="stat-value">{{ stats.thisMonth ?? 0 }}</div>
          <div class="stat-hint">上月 {{ stats.lastMonth ?? 0 }} · 今年 {{ stats.thisYear ?? 0 }}</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">DXCC 实体</div>
          <div class="stat-value">{{ stats.dxccCount ?? 0 }}</div>
          <div class="stat-hint">按 DXCC 实体去重</div>
        </div>
        <div class="stat-card">
          <div class="stat-label">QSL 待处理</div>
          <div class="stat-value">{{ stats.qslPending ?? 0 }}</div>
          <div class="stat-hint">已发 {{ stats.qslSent ?? 0 }} · 已收 {{ stats.qslRcvd ?? 0 }}</div>
        </div>
      </div>

      <div class="chart-grid">
        <div class="panel panel-pad col-8">
          <div class="chart-title">通联趋势（按月）</div>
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
          <div class="chart-title">DXCC Top 8</div>
          <ChartBox :option="countryOption" />
          <div class="country-chips">
            <span v-for="c in topCountries" :key="c.name" class="chip">
              <CountryTag :item="c" /><b>{{ c.value }}</b>
            </span>
          </div>
        </div>
        <div class="panel panel-pad col-4">
          <div class="chart-title">操作员贡献</div>
          <ChartBox :option="operatorOption" />
        </div>

        <div class="panel col-12">
          <div class="panel-pad recent-head">
            <div class="chart-title" style="margin: 0">最近通联</div>
            <el-button text type="primary" @click="$router.push('/qso')">查看全部</el-button>
          </div>
          <el-table :data="stats.recent || []" style="width: 100%">
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ utcToLocal(row.qsoTimeUtc) }}</template>
            </el-table-column>
            <el-table-column prop="callsign" label="呼号" width="130">
              <template #default="{ row }"><span class="mono call">{{ row.callsign }}</span></template>
            </el-table-column>
            <el-table-column label="波段 / 模式" width="150">
              <template #default="{ row }">
                <el-tag size="small" effect="plain">{{ row.band || '—' }}</el-tag>
                <span class="mode">{{ row.mode }}</span>
              </template>
            </el-table-column>
            <el-table-column label="DXCC" min-width="150">
              <template #default="{ row }"><CountryTag :item="row" /></template>
            </el-table-column>
            <el-table-column label="频率" width="110">
              <template #default="{ row }">{{ row.freqMhz ? row.freqMhz + ' MHz' : '—' }}</template>
            </el-table-column>
            <el-table-column label="QSL" width="130">
              <template #default="{ row }">
                <el-tag size="small" :type="row.qslSent === 'Y' ? 'success' : 'info'" effect="plain">发</el-tag>
                <el-tag size="small" :type="row.qslRcvd === 'Y' ? 'success' : 'info'" effect="plain">收</el-tag>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Plus, Upload, Compass } from '@element-plus/icons-vue'
import api from '@/api'
import { useAppStore } from '@/store/app'
import ChartBox from '@/components/ChartBox.vue'
import { utcToLocal } from '@/utils/format'
import { countryName } from '@/utils/dxcc'
import CountryTag from '@/components/CountryTag.vue'

const { t, locale } = useI18n()
const app = useAppStore()
const stats = ref({})
const palette = ['#1f6feb', '#0f9d94', '#f59e0b', '#8b5cf6', '#ef4444', '#06b6d4', '#84cc16', '#ec4899', '#64748b']

const logbook = computed(() => app.currentLogbook)
const roleText = computed(() => ({ OWNER: '所有者', OPERATOR: '操作员', VIEWER: '只读' }[logbook.value?.role] || ''))

onMounted(async () => {
  await app.loadMeta()
  await load()
})

watch(() => app.currentLogbook?.id, load)

async function load() {
  if (!logbook.value) {
    stats.value = {}
    return
  }
  stats.value = await api.get(`/stats/logbook/${logbook.value.id}`)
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
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#fff', borderWidth: 2, borderRadius: 4 },
      label: { show: false },
      data
    }]
  }
}

const monthlyOption = computed(() => {
  const rows = (stats.value.byMonth || []).slice(-12)
  return {
    color: ['#1f6feb'],
    tooltip: { trigger: 'axis' },
    grid: { left: 36, right: 16, top: 18, bottom: 28 },
    xAxis: {
      type: 'category',
      data: rows.map((r) => r.month.slice(2)),
      axisLine: { lineStyle: { color: '#dfe6f0' } },
      axisLabel: { color: '#6b7a90', fontSize: 11 }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#eef2f8' } },
      axisLabel: { color: '#6b7a90', fontSize: 11 }
    },
    series: [{
      type: 'line',
      smooth: true,
      symbolSize: 6,
      data: rows.map((r) => r.value),
      areaStyle: { color: { type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
        colorStops: [{ offset: 0, color: 'rgba(31,111,235,0.22)' }, { offset: 1, color: 'rgba(31,111,235,0.02)' }] } },
      lineStyle: { width: 2.5 }
    }]
  }
})

const bandOption = computed(() => pieOption(stats.value.byBand, '波段'))
const modeOption = computed(() => pieOption(stats.value.byMode, '模式'))

const topCountries = computed(() => (stats.value.byCountry || []).slice(0, 6))

const countryOption = computed(() => {
  const rows = (stats.value.byCountry || []).slice(0, 8).reverse()
  return {
    color: ['#0f9d94'],
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { left: 92, right: 18, top: 8, bottom: 12 },
    xAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef2f8' } }, axisLabel: { color: '#6b7a90', fontSize: 11 } },
    yAxis: { type: 'category', data: rows.map((r) => countryName(r, locale)), axisLabel: { color: '#6b7a90', fontSize: 11 }, axisLine: { show: false } },
    series: [{ type: 'bar', data: rows.map((r) => r.value), barWidth: 12,
      itemStyle: { borderRadius: [0, 6, 6, 0] } }]
  }
})

const operatorOption = computed(() => pieOption(stats.value.byOperator, '操作员'))
</script>

<style scoped>
.role-tag {
  margin-left: 8px;
}
.onboard-actions {
  display: flex;
  gap: 10px;
  justify-content: center;
  margin-top: 18px;
  flex-wrap: wrap;
}
.recent-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--line);
}
.call {
  font-weight: 650;
  color: var(--text);
}
.mode {
  margin-left: 8px;
  color: var(--muted);
  font-size: 12px;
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
}</style>
