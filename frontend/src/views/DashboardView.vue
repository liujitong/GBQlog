<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">系统仪表板</h2>
        <p class="page-sub">运行状态、资源占用、数据资产与处理量；QSO 分析请前往统计分析</p>
      </div>
      <div class="toolbar">
        <span v-if="data.admin" class="muted small">每 30 秒自动刷新</span>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div v-if="loading && !data.generatedAt" class="loading-mask">
      <div class="loading-box">
        <el-icon class="is-loading" :size="24"><Loading /></el-icon>
        <span>数据加载中…</span>
      </div>
    </div>

    <template v-if="data.generatedAt">
      <el-alert v-if="!data.admin" type="info" :closable="false" show-icon class="scope-alert"
                title="当前为普通账号视图：仅展示你有权限读取的日志簿聚合数据；主机与资源信息不对普通账号开放。" />

      <!-- 系统状态 -->
      <div v-if="data.system" class="status-strip panel">
        <div class="status-item">
          <span class="status-dot up"></span>
          <div><span>服务状态</span><b>运行中</b></div>
        </div>
        <div class="status-item">
          <el-icon><Cpu /></el-icon>
          <div><span>版本</span><b>v{{ data.system.version || '—' }}</b></div>
        </div>
        <div class="status-item">
          <el-icon><Timer /></el-icon>
          <div><span>运行时长</span><b>{{ duration(data.system.uptimeSeconds) }}</b></div>
        </div>
        <div class="status-item">
          <el-icon><Monitor /></el-icon>
          <div><span>部署方式</span><b>{{ data.system.deployment || '—' }}</b></div>
        </div>
        <div class="status-item">
          <el-icon><Connection /></el-icon>
          <div><span>数据库</span><b :class="data.system.database?.status === 'UP' ? 'ok' : 'bad'">
            {{ data.system.database?.status === 'UP' ? '正常' : '异常' }}
            <small v-if="data.system.database?.latencyMs != null">{{ data.system.database.latencyMs }} ms</small>
          </b></div>
        </div>
      </div>

      <!-- 资源占用（仅管理员） -->
      <template v-if="data.system">
        <div class="section-head">
          <h3>运行资源</h3>
          <span class="muted small">主机与 JVM 实时指标，后端缓存 5 秒</span>
        </div>
        <div class="resource-grid">
          <div class="panel panel-pad resource-card">
            <div class="resource-head"><span>CPU 使用率</span><b>{{ pct(data.system.resources?.cpuPercent) }}</b></div>
            <el-progress :percentage="clamp(data.system.resources?.cpuPercent)" :stroke-width="8"
                         :show-text="false" color="#1f6feb" />
            <div class="resource-foot">
              <span>进程 {{ pct(data.system.resources?.processCpuPercent) }}</span>
              <span>负载 {{ data.system.resources?.loadAverage ?? '—' }}</span>
              <span>{{ data.system.resources?.cores ?? '—' }} 核</span>
            </div>
          </div>
          <div class="panel panel-pad resource-card">
            <div class="resource-head"><span>内存使用</span><b>{{ pct(data.system.resources?.memoryPercent) }}</b></div>
            <el-progress :percentage="clamp(data.system.resources?.memoryPercent)" :stroke-width="8"
                         :show-text="false" color="#0f9d94" />
            <div class="resource-foot">
              <span>{{ bytes(data.system.resources?.memoryUsedBytes) }} / {{ bytes(data.system.resources?.memoryTotalBytes) }}</span>
            </div>
          </div>
          <div class="panel panel-pad resource-card">
            <div class="resource-head"><span>磁盘使用</span><b>{{ pct(data.system.resources?.storage?.diskPercent) }}</b></div>
            <el-progress :percentage="clamp(data.system.resources?.storage?.diskPercent)" :stroke-width="8"
                         :show-text="false" color="#f59e0b" />
            <div class="resource-foot">
              <span>可用 {{ bytes(data.system.resources?.storage?.diskUsableBytes) }}</span>
              <span>总 {{ bytes(data.system.resources?.storage?.diskTotalBytes) }}</span>
            </div>
          </div>
          <div class="panel panel-pad resource-card">
            <div class="resource-head"><span>JVM 堆内存</span><b>{{ pct(data.system.resources?.jvmHeapPercent) }}</b></div>
            <el-progress :percentage="clamp(data.system.resources?.jvmHeapPercent)" :stroke-width="8"
                         :show-text="false" color="#8b5cf6" />
            <div class="resource-foot">
              <span>{{ bytes(data.system.resources?.jvmHeapUsedBytes) }} / {{ bytes(data.system.resources?.jvmHeapMaxBytes) }}</span>
            </div>
          </div>
          <div class="panel panel-pad resource-card compact">
            <div class="resource-head"><span>JVM 线程</span><b>{{ data.system.resources?.jvmThreads ?? '—' }}</b></div>
            <div class="resource-foot">
              <span>GC {{ data.system.resources?.gcCount ?? 0 }} 次 / {{ durationMs(data.system.resources?.gcTimeMs) }}</span>
            </div>
          </div>
          <div class="panel panel-pad resource-card compact">
            <div class="resource-head"><span>存储占用</span><b>{{ bytes((data.system.resources?.storage?.databaseBytes || 0) + (data.system.resources?.storage?.uploadBytes || 0)) }}</b></div>
            <div class="resource-foot">
              <span>数据库 {{ bytes(data.system.resources?.storage?.databaseBytes) }}</span>
              <span>上传 {{ bytes(data.system.resources?.storage?.uploadBytes) }}</span>
            </div>
          </div>
        </div>

        <div class="system-columns">
          <div class="panel panel-pad">
            <div class="chart-title">机器与运行环境</div>
            <div class="info-list">
              <div><span>操作系统</span><b>{{ data.system.resources?.host?.os || '—' }} {{ data.system.resources?.host?.osVersion }}</b></div>
              <div><span>架构</span><b>{{ data.system.resources?.host?.arch || '—' }}</b></div>
              <div><span>CPU</span><b>{{ data.system.resources?.host?.cpuModel || '—' }}</b></div>
              <div><span>核心数</span><b>{{ data.system.resources?.host?.cores ?? '—' }}</b></div>
              <div><span>物理内存</span><b>{{ bytes(data.system.resources?.host?.memoryTotalBytes) }}</b></div>
              <div><span>容器内存限额</span><b>{{ bytes(data.system.resources?.host?.containerMemoryLimitBytes) }}</b></div>
              <div><span>启动时间</span><b>{{ utcToLocal(data.system.startedAt) }}</b></div>
            </div>
          </div>
          <div class="panel panel-pad">
            <div class="chart-title">服务组件</div>
            <div class="component-list">
              <div v-for="c in data.system.components || []" :key="c.name" class="component-row">
                <span>{{ c.name }}</span>
                <el-tag size="small" :type="c.status === '运行中' || c.status === '正常' ? 'success' : 'danger'"
                        effect="plain">{{ c.status }}</el-tag>
              </div>
            </div>
            <p class="muted small component-hint">不读取 Docker Socket，不展示环境变量、密钥、容器 ID、主机名和内网地址。</p>
          </div>
        </div>
      </template>

      <!-- 数据资产 -->
      <div class="section-head">
        <h3>{{ data.admin ? '系统数据资产' : '我的数据资产' }}</h3>
        <span class="muted small">
          {{ data.admin ? `全系统累计 · 用户 ${n(data.data.users)} 个` : '有权限读取的日志簿范围' }}
        </span>
      </div>
      <div class="asset-grid">
        <div class="asset-card accent"><span>QSO 记录</span><b>{{ n(data.data.qsoTotal) }}</b><small>累计通联</small></div>
        <div class="asset-card"><span>DXCC 实体</span><b>{{ n(data.data.dxcc) }}</b><small>按国家去重</small></div>
        <div class="asset-card"><span>活跃天数</span><b>{{ n(data.data.activeDays) }}</b><small>有通联的日期</small></div>
        <div class="asset-card"><span>日志簿</span><b>{{ n(data.data.logbooks) }}</b><small>可读日志簿</small></div>
        <div class="asset-card"><span>呼号</span><b>{{ n(data.data.callsigns) }}</b><small>已配置</small></div>
        <div class="asset-card"><span>台站</span><b>{{ n(data.data.stations) }}</b><small>已配置</small></div>
        <div class="asset-card"><span>设备</span><b>{{ n(data.data.devices) }}</b><small>已配置</small></div>
        <div class="asset-card"><span>QSL 卡片</span><b>{{ n(data.data.cards) }}</b><small>收发记录</small></div>
      </div>

      <!-- 存储跨度 -->
      <div class="span-grid">
        <div class="panel panel-pad span-card">
          <div class="chart-title">数据时间跨度</div>
          <div class="span-main" v-if="data.data.earliestQso">
            <div><span>最早 QSO</span><b>{{ date(data.data.earliestQso) }}</b></div>
            <div class="span-arrow">→</div>
            <div><span>最新 QSO</span><b>{{ date(data.data.latestQso) }}</b></div>
          </div>
          <p v-else class="muted">暂无 QSO 数据</p>
          <div class="span-note">
            跨度 <b>{{ spanText }}</b>
          </div>
        </div>
        <div class="panel panel-pad span-card">
          <div class="chart-title">数据年份分布</div>
          <div class="year-chart"><ChartBox :option="yearOption" /></div>
        </div>
      </div>

      <!-- 处理量与日志簿 -->
      <div class="span-grid">
        <div v-if="data.data.processing" class="panel panel-pad">
          <div class="chart-title">本系统处理量</div>
          <div class="process-list">
            <div><span>ADIF / QLog / Wavelog 导入</span><b>{{ n(data.data.processing.imports) }}</b></div>
            <div><span>CSV 导出</span><b>{{ n(data.data.processing.exports) }}</b></div>
            <div><span>LoTW 上传 / 下载</span><b>{{ n(data.data.processing.lotw) }}</b></div>
            <div><span>电子 QSL 发送</span><b>{{ n(data.data.processing.eqsl) }}</b></div>
            <div><span>卡片签收确认</span><b>{{ n(data.data.processing.cardsSigned) }}</b></div>
          </div>
        </div>
        <div class="panel panel-pad">
          <div class="chart-title">日志簿数据量</div>
          <el-table :data="data.data.logbookRows || []" size="small" max-height="260" style="width: 100%">
            <el-table-column prop="name" label="日志簿" min-width="160" show-overflow-tooltip />
            <el-table-column prop="count" label="QSO" width="100" align="right" />
            <template #empty><span class="muted">暂无数据</span></template>
          </el-table>
        </div>
      </div>

      <p class="dashboard-foot muted small">
        生成时间 {{ utcToLocal(data.generatedAt) }} · 仅展示权限范围内的聚合数据
      </p>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  Refresh, Loading, Cpu, Timer, Monitor, Connection
} from '@element-plus/icons-vue'
import api from '@/api'
import ChartBox from '@/components/ChartBox.vue'
import { utcToLocal } from '@/utils/format'

const { t } = useI18n()
const data = ref({})
const loading = ref(false)
let timer = null

const yearOption = computed(() => {
  const rows = data.value.data?.years || []
  return {
    color: ['#1f6feb'],
    tooltip: { trigger: 'axis' },
    grid: { left: 42, right: 16, top: 16, bottom: 28 },
    xAxis: { type: 'category', data: rows.map((r) => String(r.year)), axisLabel: { color: '#6b7a90', fontSize: 11 } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#eef2f8' } }, axisLabel: { color: '#6b7a90', fontSize: 11 } },
    series: [{ type: 'bar', barMaxWidth: 28, data: rows.map((r) => r.count), itemStyle: { borderRadius: [4, 4, 0, 0] } }]
  }
})

const spanText = computed(() => {
  const d = data.value.data || {}
  if (!d.earliestQso) return '—'
  let months = Number(d.spanMonths || 0)
  const years = Math.floor(months / 12)
  months %= 12
  return years ? `${years} 年 ${months} 个月` : `${months} 个月`
})

onMounted(async () => {
  await load()
  timer = setInterval(load, 30000)
})
onBeforeUnmount(() => { if (timer) clearInterval(timer) })

async function load() {
  loading.value = true
  try {
    data.value = await api.get('/dashboard/overview')
  } finally {
    loading.value = false
  }
}

function n(v) {
  if (v == null) return '0'
  return Number(v).toLocaleString('zh-CN')
}

function pct(v) {
  return v == null ? '—' : `${Number(v).toFixed(1)}%`
}

function clamp(v) {
  const n = Number(v)
  return Number.isFinite(n) ? Math.min(100, Math.max(0, Math.round(n))) : 0
}

function bytes(v) {
  if (v == null) return '—'
  const n = Number(v)
  if (!Number.isFinite(n) || n <= 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let i = 0
  let x = n
  while (x >= 1024 && i < units.length - 1) { x /= 1024; i++ }
  return `${x.toFixed(x >= 100 || i === 0 ? 0 : 1)} ${units[i]}`
}

function duration(seconds) {
  let s = Number(seconds || 0)
  const d = Math.floor(s / 86400); s %= 86400
  const h = Math.floor(s / 3600); s %= 3600
  const m = Math.floor(s / 60)
  return d ? `${d} 天 ${h} 小时` : (h ? `${h} 小时 ${m} 分` : `${m} 分`)
}

function durationMs(ms) {
  const s = Math.floor(Number(ms || 0) / 1000)
  return s >= 60 ? `${Math.floor(s / 60)} 分 ${s % 60} 秒` : `${s} 秒`
}

function date(v) {
  return v ? utcToLocal(v).slice(0, 10) : '—'
}
</script>

<style scoped>
.scope-alert { margin-bottom: 14px; }
.status-strip { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px 18px; padding: 14px 20px; margin-bottom: 18px; }
.status-item { display: flex; align-items: center; gap: 9px; min-width: 0; }
.status-item .el-icon { color: var(--primary); font-size: 18px; }
.status-item div { display: flex; flex-direction: column; }
.status-item span { color: var(--muted); font-size: 11px; }
.status-item b { font-size: 14px; }
.status-item small { color: var(--muted); font-weight: 400; margin-left: 4px; }
.status-dot { width: 9px; height: 9px; border-radius: 50%; background: #22c55e; box-shadow: 0 0 0 4px rgba(34,197,94,.12); }
.ok { color: #16a34a; } .bad { color: #dc2626; }
.section-head { display: flex; align-items: baseline; justify-content: space-between; margin: 6px 0 10px; }
.section-head h3 { margin: 0; font-size: 15px; }
.resource-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 12px; margin-bottom: 18px; }
.resource-card { padding: 14px 16px; min-height: 112px; display: flex; flex-direction: column; justify-content: space-between; }
.resource-card.compact { display: flex; flex-direction: column; justify-content: center; gap: 6px; }
.resource-head { display: flex; justify-content: space-between; align-items: baseline; margin-bottom: 10px; }
.resource-head span { color: var(--muted); font-size: 12px; }
.resource-head b { font-size: 17px; }
.resource-foot { display: flex; flex-wrap: wrap; gap: 4px 12px; margin-top: 8px; color: var(--muted); font-size: 11px; }
.system-columns { display: grid; grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr); gap: 14px; margin-bottom: 20px; }
.info-list { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 18px; }
.info-list div { display: flex; justify-content: space-between; gap: 12px; border-bottom: 1px dashed var(--line); padding: 6px 0; }
.info-list span { color: var(--muted); font-size: 12px; }
.info-list b { font-size: 12px; text-align: right; word-break: break-all; }
.component-list { display: flex; flex-direction: column; gap: 8px; }
.component-row { display: flex; align-items: center; justify-content: space-between; padding: 8px 0; border-bottom: 1px dashed var(--line); }
.component-hint { margin: 12px 0 0; line-height: 1.6; }
.asset-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 20px; }
.asset-card { background: #fff; border: 1px solid var(--line); border-radius: 12px; padding: 14px 16px; display: flex; flex-direction: column; justify-content: center; gap: 4px; min-height: 98px; }
.asset-card.accent { background: linear-gradient(135deg, #0f172a, #1e3a8a); border-color: #1e3a8a; color: #fff; }
.asset-card span { color: var(--muted); font-size: 12px; }
.asset-card.accent span, .asset-card.accent small { color: rgba(255,255,255,.7); }
.asset-card b { font-size: 24px; line-height: 1.1; }
.asset-card small { color: var(--muted); font-size: 11px; }
.year-chart { height: 220px; }
.span-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 14px; margin-bottom: 16px; }
.span-main { display: flex; align-items: center; gap: 18px; margin: 10px 0 14px; }
.span-main div { display: flex; flex-direction: column; gap: 3px; }
.span-main span { color: var(--muted); font-size: 11px; }
.span-main b { font-size: 18px; }
.span-arrow { color: var(--muted); font-size: 20px; }
.span-note { color: var(--muted); font-size: 13px; }
.span-note b { color: var(--text); font-size: 16px; margin-left: 4px; }
.process-list { display: flex; flex-direction: column; }
.process-list div { display: flex; justify-content: space-between; padding: 9px 0; border-bottom: 1px dashed var(--line); }
.process-list span { color: var(--muted); font-size: 12px; }
.process-list b { font-size: 15px; }
.dashboard-foot { margin: 16px 0 4px; text-align: right; }
@media (max-width: 1400px) {
  .resource-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
@media (max-width: 900px) {
  .system-columns, .span-grid { grid-template-columns: 1fr; }
  .status-strip { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .resource-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .asset-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .info-list { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .status-strip { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 12px; padding: 12px 14px; }
  .status-item:last-child { grid-column: 1 / -1; }
  .resource-grid, .asset-grid { gap: 10px; }
  .resource-card { min-height: 104px; padding: 12px 13px; }
  .asset-card { min-height: 92px; padding: 12px 13px; }
}
</style>