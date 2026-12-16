<template>
  <div class="map-page">
    <header class="map-head">
      <div>
        <h2 class="page-title">地图</h2>
        <p class="page-sub">
          网格覆盖、DXCC 世界涂色、中国省份完成度；红色钉子为本台台站。
        </p>
      </div>
      <div class="map-controls">
        <el-radio-group v-model="mode" size="small" @change="onModeChange">
          <el-radio-button value="grid">网格</el-radio-button>
          <el-radio-button value="dxcc">DXCC 世界</el-radio-button>
          <el-radio-button value="china">中国省份</el-radio-button>
        </el-radio-group>
        <el-radio-group v-if="mode === 'grid'" v-model="gridSize" size="small" @change="drawGrids">
          <el-radio-button :value="4">4 位</el-radio-button>
          <el-radio-button :value="6">6 位</el-radio-button>
        </el-radio-group>
        <el-button size="small" @click="fitStations">回到台站</el-button>
        <el-button size="small" @click="fitAll">显示全部</el-button>
      </div>
    </header>

    <div class="map-body">
      <section class="map-panel">
        <div ref="mapEl" v-show="mode === 'grid'" class="map-canvas" />
        <div ref="geoEl" v-show="mode !== 'grid'" class="geo-canvas" />
        <div v-if="loading" class="map-loading">正在加载地图数据…</div>
        <div v-else-if="mapError" class="map-loading">{{ mapError }}</div>

        <div class="map-legend">
          <span class="legend-title">通联次数</span>
          <i v-for="(c, i) in legend" :key="i" :style="{ background: c.color }" />
          <span class="legend-range">{{ legend[0].label }} → {{ legend[legend.length - 1].label }}</span>
        </div>

        <div class="map-stats">
          <span>QSO <b>{{ data.total ?? 0 }}</b></span>
          <span>有网格 <b>{{ data.mapped ?? 0 }}</b></span>
          <span v-if="mode === 'grid'">{{ gridSize }} 位方格 <b>{{ activeGrids.length }}</b></span>
        </div>
      </section>

      <aside class="map-side">
        <el-tabs v-model="tab" class="side-tabs">
          <el-tab-pane label="DXCC" name="dxcc">
            <div class="progress-box">
              <div class="progress-label">
                <span>已通联 DXCC</span>
                <b>{{ data.dxcc?.worked ?? 0 }} / {{ data.dxcc?.total ?? 0 }}</b>
              </div>
              <el-progress :percentage="pct(data.dxcc?.worked, data.dxcc?.total)" :show-text="false"
                           :stroke-width="8" color="#e53935" />
            </div>
            <div class="side-list">
              <div v-for="row in data.dxcc?.rows || []" :key="row.country" class="side-row">
                <span v-if="row.flagIso2" class="flag-icon" :class="'flag-icon-' + row.flagIso2" />
                <span v-else class="flag-emoji">{{ row.flag || '🏳️' }}</span>
                <span class="side-name">{{ row.nameZh || row.country }}</span>
                <span class="side-bar"><i :style="{ width: barWidth(row.count, maxDxcc) + '%' }" /></span>
                <b class="side-num">{{ row.count }}</b>
              </div>
            </div>
          </el-tab-pane>

          <el-tab-pane label="省份" name="province">
            <div class="progress-box">
              <div class="progress-label">
                <span>中国省级行政区（含港澳台）</span>
                <b>{{ data.provinces?.worked ?? 0 }} / {{ data.provinces?.total ?? 0 }}</b>
              </div>
              <el-progress :percentage="pct(data.provinces?.worked, data.provinces?.total)" :show-text="false"
                           :stroke-width="8" color="#e53935" />
            </div>
            <div class="province-grid">
              <div v-for="row in data.provinces?.rows || []" :key="row.name" class="province-cell"
                   :style="{ background: provinceColor(row.count), color: row.count >= 4 ? '#fff' : '#3b0a0a' }"
                   :title="`${row.name} · ${row.count} 次（确认 ${row.confirmed}）`">
                <span class="prov-name"><i class="flag-icon flag-icon-cn"></i>{{ shortName(row.name) }}</span>
                <b>{{ row.count }}</b>
              </div>
            </div>
            <p class="muted small" style="margin-top: 10px">
              仅统计中国实体：内地按省级行政区，港澳台按 DXCC 实体。黄岩岛单列在列表里，地图不单独画点。
            </p>
          </el-tab-pane>
        </el-tabs>
      </aside>
    </div>

    <footer class="map-law">
    </footer>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import * as echarts from 'echarts'
import api from '@/api'
import { gridBounds } from '@/utils/geo'
import worldJson from '@/assets/maps/world.json'
import chinaJson from '@/assets/maps/china.json'
import WORLD_ZH from '@/assets/maps/world-zh.js'

echarts.registerMap('gbq-world', worldJson)
echarts.registerMap('gbq-china', chinaJson)

const mapEl = ref(null)
const geoEl = ref(null)
const map = shallowRef(null)
const config = ref({ configured: false })
const data = ref({ stations: [], grids4: [], grids6: [], dxcc: {}, provinces: {} })
const mode = ref('grid')
const gridSize = ref(4)
const tab = ref('dxcc')
const loading = ref(false)
const mapError = ref('')
const provider = ref('gaode')
let gridLayer = null
let stationLayer = null
let geoChart = null

// 暖色高对比色阶：红/橙/黄，和蓝灰色底图区分明显
// 参考老版本仪表板的黄→红色阶（#ffeb3b → #f44336），加大明暗差
const PAINT = ['#FFF59D', '#FFEB3B', '#FFC107', '#FF9800', '#F44336', '#B71C1C']
const legend = [
  { label: '1', color: PAINT[0], max: 1 },
  { label: '2', color: PAINT[1], max: 2 },
  { label: '3–4', color: PAINT[2], max: 4 },
  { label: '5–9', color: PAINT[3], max: 9 },
  { label: '10–19', color: PAINT[4], max: 19 },
  { label: '20+', color: PAINT[5], max: 1e9 }
]

const activeGrids = computed(() => (gridSize.value === 6 ? data.value.grids6 : data.value.grids4) || [])
const maxDxcc = computed(() => Math.max(1, ...(data.value.dxcc?.rows || []).map((r) => r.count || 0)))

function pct(a, b) {
  if (!b) return 0
  return Math.round((Number(a || 0) * 100) / Number(b))
}
function barWidth(v, max) {
  if (!max) return 0
  return Math.max(4, Math.round((Number(v || 0) * 100) / max))
}
function shortName(name) {
  return (name || '').replace('维吾尔自治区', '').replace('壮族自治区', '').replace('回族自治区', '')
    .replace('自治区', '').replace('特别行政区', '').replace('省', '').replace('市', '')
}
function levelColor(count) {
  const c = Number(count || 0)
  for (const l of legend) {
    if (c <= l.max) return l.color
  }
  return PAINT[PAINT.length - 1]
}
function provinceColor(count) {
  return Number(count || 0) <= 0 ? '#eef2f7' : levelColor(count)
}

/* ---------------- 坐标转换：高德/腾讯瓦片是 GCJ-02 ---------------- */
function outsideChina(lat, lon) {
  return lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271
}
function transformLat(x, y) {
  let ret = -100 + 2 * x + 3 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
  ret += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3
  ret += (20 * Math.sin(y * Math.PI) + 40 * Math.sin(y / 3 * Math.PI)) * 2 / 3
  ret += (160 * Math.sin(y / 12 * Math.PI) + 320 * Math.sin(y * Math.PI / 30)) * 2 / 3
  return ret
}
function transformLon(x, y) {
  let ret = 300 + x + 2 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
  ret += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3
  ret += (20 * Math.sin(x * Math.PI) + 40 * Math.sin(x / 3 * Math.PI)) * 2 / 3
  ret += (150 * Math.sin(x / 12 * Math.PI) + 300 * Math.sin(x / 30 * Math.PI)) * 2 / 3
  return ret
}
function wgs84ToGcj02(lat, lon) {
  if (outsideChina(lat, lon)) return [lat, lon]
  let dLat = transformLat(lon - 105, lat - 35)
  let dLon = transformLon(lon - 105, lat - 35)
  const radLat = lat / 180 * Math.PI
  let magic = Math.sin(radLat)
  magic = 1 - 0.00669342162296594323 * magic * magic
  const sqrtMagic = Math.sqrt(magic)
  dLat = (dLat * 180) / ((6335552.717 / (magic * sqrtMagic)) * Math.PI)
  dLon = (dLon * 180) / ((6378245 / (sqrtMagic * Math.cos(radLat))) * Math.PI)
  return [lat + dLat, lon + dLon]
}
function projected(lat, lon) {
  return config.value.coord === 'gcj02' ? wgs84ToGcj02(Number(lat), Number(lon)) : [Number(lat), Number(lon)]
}

/* ---------------- 世界地图名称对齐（ADIF 实体 → GeoJSON 名称） ---------------- */
const WORLD_ALIAS = {
  'Asiatic Russia': 'Russia',
  'European Russia': 'Russia',
  'Republic of Korea': 'Korea',
  'Dem. Rep. Korea': 'Dem. Rep. Korea',
  'Fed. Rep. of Germany': 'Germany',
  'Laos': 'Lao PDR',
  'England': 'United Kingdom',
  'Alaska': 'United States',
  'Hawaii': 'United States',
  'Canary Islands': 'Spain',
  'Madeira Islands': 'Portugal',
  'Vienna Intl Ctr': 'Austria',
  'West Malaysia': 'Malaysia',
  'East Malaysia': 'Malaysia',
  'Central Kiribati': 'Kiribati',
  'French Polynesia': 'Fr. Polynesia',
  // 一个中国原则：港澳台按中国实体处理，不上色为独立国家
  '中国香港': 'China',
  '中国澳门': 'China',
  '中国台湾': 'China'
}
// 中国地图（ECharts 官方简版 + 九段线）使用短省名
const CHINA_ALIAS = {
  '北京市': '北京', '天津市': '天津', '河北省': '河北', '山西省': '山西',
  '内蒙古自治区': '内蒙古', '辽宁省': '辽宁', '吉林省': '吉林', '黑龙江省': '黑龙江',
  '上海市': '上海', '江苏省': '江苏', '浙江省': '浙江', '安徽省': '安徽',
  '福建省': '福建', '江西省': '江西', '山东省': '山东', '河南省': '河南',
  '湖北省': '湖北', '湖南省': '湖南', '广东省': '广东', '广西壮族自治区': '广西',
  '海南省': '海南', '重庆市': '重庆', '四川省': '四川', '贵州省': '贵州',
  '云南省': '云南', '西藏自治区': '西藏', '陕西省': '陕西', '甘肃省': '甘肃',
  '青海省': '青海', '宁夏回族自治区': '宁夏', '新疆维吾尔自治区': '新疆',
  '中国香港': '香港', '中国澳门': '澳门', '中国台湾': '台湾'
}

function worldRows() {
  return (data.value.dxcc?.rows || [])
    .map((r) => {
      const name = WORLD_ALIAS[r.country] || WORLD_ALIAS[r.nameEn] || r.nameEn || r.country
      return { name, value: r.count, raw: r, itemStyle: { areaColor: r.count > 0 ? levelColor(r.count) : '#eef2f7' } }
    })
    .filter((r) => r.name)
}
function chinaRows() {
  return (data.value.provinces?.rows || [])
    .map((r) => ({ name: CHINA_ALIAS[r.name] || r.name, value: r.count, raw: r,
      itemStyle: { areaColor: r.count > 0 ? levelColor(r.count) : '#eef2f7' } }))
    .filter((r) => r.name && r.name !== '黄岩岛')
}

function visualOption(mapName, rows, maxValue, isChina) {
  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'item',
      formatter: (p) => {
        const raw = p.data?.raw
        if (!raw) return `${p.name || '未知'}：暂无通联`
        const iso = raw.flagIso2 ? String(raw.flagIso2).toLowerCase() : ''
        const flag = iso ? `<span class="flag-icon flag-icon-${iso}"></span> ` : (raw.flag ? raw.flag + ' ' : '')
        return `${flag}${raw.nameZh || raw.name || p.name}<br/>通联 ${raw.count} 次 · 确认 ${raw.confirmed} 条`
      }
    },
    series: [{
      type: 'map',
      map: mapName,
      roam: true,
      scaleLimit: { min: 0.8, max: 12 },
      zoom: isChina ? 1.2 : 1.05,
      center: isChina ? [104.5, 35.5] : undefined,
      selectedMode: false,
      label: {
        show: true,
        color: isChina ? '#3b0a0a' : '#334155',
        fontSize: isChina ? 10 : 8,
        formatter: (p) => (isChina ? shortName(p.name) : (WORLD_ZH[p.name] || p.name))
      },
      labelLayout: { hideOverlap: !isChina },
      itemStyle: {
        areaColor: '#eef2f7',
        borderColor: '#cbd5e1',
        borderWidth: 0.6
      },
      emphasis: {
        label: { show: true, color: '#fff', fontWeight: 600 },
        itemStyle: { areaColor: '#E53935', borderColor: '#fff' }
      },
      data: rows
    }]
  }
}

function renderGeo() {
  if (!geoEl.value) return
  if (!geoChart) geoChart = echarts.init(geoEl.value)
  const maxv = mode.value === 'dxcc'
    ? Math.max(1, ...(data.value.dxcc?.rows || []).map((r) => r.count || 0))
    : Math.max(1, ...(data.value.provinces?.rows || []).map((r) => r.count || 0))
  const option = mode.value === 'dxcc'
    ? visualOption('gbq-world', worldRows(), maxv, false)
    : visualOption('gbq-china', chinaRows(), maxv, true)
  geoChart.setOption(option, true)
  if (typeof window !== 'undefined') window.__geoChart = geoChart
  geoChart.resize()
}

function onModeChange(v) {
  tab.value = v === 'china' ? 'province' : 'dxcc'
  if (v === 'grid') {
    nextTick(() => {
      ensureMap()
      map.value?.invalidateSize()
      drawStations()
      drawGrids()
    })
  } else {
    nextTick(renderGeo)
  }
}

async function load() {
  loading.value = true
  mapError.value = ''
  try {
    const site = await api.get('/meta/site').catch(() => ({}))
    provider.value = site.mapProvider || 'gaode'
    const [cfg, d] = await Promise.all([
      api.get('/stats/map-config', { params: { provider: provider.value } }).catch(() => ({ configured: false })),
      api.get('/stats/gridmap')
    ])
    config.value = cfg || { configured: false }
    data.value = d || data.value
    await nextTick()
    if (mode.value === 'grid') {
      ensureMap()
      drawStations()
      drawGrids()
      fitStations()
    } else {
      renderGeo()
    }
  } catch (e) {
    mapError.value = '地图数据加载失败：' + (e?.message || e)
  } finally {
    loading.value = false
  }
}

function tileUrl() {
  if (provider.value === 'gaode-satellite' && config.value.satelliteUrl) return config.value.satelliteUrl
  return config.value.tileUrl
}

function ensureMap() {
  if (map.value) {
    map.value.invalidateSize()
    return
  }
  if (!mapEl.value) return
  if (!config.value.configured) {
    mapError.value = '底图未启用（GBQLOG_MAP_PROVIDER=none）'
    return
  }
  map.value = L.map(mapEl.value, {
    center: [34.5, 108.9],
    zoom: 4,
    minZoom: 3,
    worldCopyJump: true
  })
  L.tileLayer(tileUrl(), {
    subdomains: config.value.subdomains || ['1', '2', '3', '4'],
    minZoom: 3,
    maxZoom: config.value.maxZoom || 18,
    attribution: config.value.attribution || ''
  }).addTo(map.value)
  map.value.on('zoomend', () => { if (mode.value === 'grid') drawStations() })
}

function drawGrids() {
  if (!map.value || mode.value !== 'grid') return
  gridLayer?.remove()
  gridLayer = L.layerGroup().addTo(map.value)
  ;(activeGrids.value || []).forEach((row) => {
    const b = gridBounds(row.grid)
    if (!b) return
    const sw = projected(b[0][0], b[0][1])
    const ne = projected(b[1][0], b[1][1])
    const color = levelColor(row.count)
    const rect = L.rectangle([sw, ne], {
      color: '#ffffff',
      weight: 0.8,
      opacity: 0.65,
      fillColor: color,
      fillOpacity: 0.68
    })
    rect.bindPopup(`<b>${row.grid}</b><br/>通联 ${row.count} 次 · 确认 ${row.confirmed} 条`)
    rect.addTo(gridLayer)
  })
}

function stationIcon(s, count = 1) {
  const label = count > 1
    ? `${s.callsign || ''} 等${count}个台站`
    : `${s.callsign || ''}${s.qth ? ' · ' + s.qth : ''}`
  return L.divIcon({
    className: 'station-pin-wrap',
    html: `<div class="station-pin-red">`
      + `<svg width="18" height="26" viewBox="0 0 24 32"><path d="M12 0C5.4 0 0 5.4 0 12c0 9 12 20 12 20s12-11 12-20C24 5.4 18.6 0 12 0z" fill="#e53935"/><circle cx="12" cy="12" r="5" fill="#fff"/></svg>`
      + `<span>${label}</span></div>`,
    iconSize: [180, 28],
    iconAnchor: [9, 26]
  })
}

function drawStations() {
  if (!map.value) return
  stationLayer?.remove()
  stationLayer = L.layerGroup().addTo(map.value)
  const groups = []
  ;(data.value.stations || []).forEach((s) => {
    if (s.lat == null || s.lon == null) return
    const p = projected(s.lat, s.lon)
    const pt = map.value.latLngToContainerPoint(p)
    let group = groups.find((g) => g.pt.distanceTo(pt) < 46)
    if (!group) {
      group = { pt, p, items: [] }
      groups.push(group)
    }
    group.items.push(s)
  })
  groups.forEach((g) => {
    const first = g.items[0]
    const mk = L.marker(g.p, { icon: stationIcon(first, g.items.length),
      title: g.items.length > 1 ? `${first.callsign} 等${g.items.length}个台站` : first.name || first.callsign })
    const list = g.items.slice(0, 10).map((s) =>
      `<div><b>${s.callsign || ''}</b> ${s.name || ''}${s.qth ? ' · ' + s.qth : ''}</div>`).join('')
    mk.bindPopup(list + (g.items.length > 10 ? `<div class="muted">…等 ${g.items.length} 个台站</div>` : ''))
    if (g.items.length > 1) {
      mk.on('click', () => map.value.setView(g.p, Math.min(map.value.getZoom() + 2, 12)))
    }
    mk.addTo(stationLayer)
  })
}

function fitStations() {
  if (!map.value || mode.value !== 'grid') return
  const pts = (data.value.stations || [])
    .filter((s) => s.lat != null && s.lon != null)
    .map((s) => projected(s.lat, s.lon))
  if (!pts.length) {
    fitAll()
    return
  }
  map.value.fitBounds(L.latLngBounds(pts), { padding: [50, 50], maxZoom: 8 })
  if (map.value.getZoom() < 3) map.value.setZoom(3)
}

function fitAll() {
  if (!map.value || mode.value !== 'grid') return
  const pts = []
  ;(data.value.stations || []).forEach((s) => {
    if (s.lat != null && s.lon != null) pts.push(projected(s.lat, s.lon))
  })
  ;(activeGrids.value || []).forEach((row) => {
    const b = gridBounds(row.grid)
    if (!b) return
    pts.push(projected(b[0][0], b[0][1]))
    pts.push(projected(b[1][0], b[1][1]))
  })
  if (!pts.length) return
  const bounds = L.latLngBounds(pts)
  map.value.fitBounds(bounds, { padding: [30, 30], maxZoom: 6 })
  // 高德 z1/z2 瓦片是空白图；不允许缩到 3 以下，否则看起来「地图没了」
  if (map.value.getZoom() < 3) {
    map.value.setView(bounds.getCenter(), 3, { animate: true })
  }
}

watch(() => gridSize.value, () => {
  if (mode.value === 'grid') drawGrids()
})

onMounted(load)
onBeforeUnmount(() => {
  try { map.value?.remove() } catch (e) { /* ignore */ }
  try { geoChart?.dispose() } catch (e) { /* ignore */ }
  map.value = null
  geoChart = null
  gridLayer = null
  stationLayer = null
})
</script>

<style scoped>
.map-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: calc(100vh - 120px);
}
.map-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
}
.map-head .page-title { margin: 0; }
.map-controls { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.map-body {
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 380px;
  gap: 14px;
  min-height: 0;
}
.map-panel {
  position: relative;
  border-radius: 10px;
  overflow: hidden;
  background: #f8fafc;
  border: 1px solid #e6edf5;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.06);
}
.map-canvas, .geo-canvas { position: absolute; inset: 0; }
.map-loading {
  position: absolute;
  z-index: 500;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  background: rgba(255, 255, 255, 0.94);
  border-radius: 10px;
  padding: 12px 18px;
  color: #334155;
}
.map-legend {
  position: absolute;
  z-index: 500;
  left: 14px;
  bottom: 14px;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.94);
  box-shadow: 0 2px 10px rgba(15, 23, 42, 0.18);
  font-size: 11px;
  color: #475569;
}
.map-legend i { width: 16px; height: 10px; border-radius: 2px; display: inline-block; }
.legend-title { font-weight: 600; margin-right: 2px; }
.legend-range { margin-left: 4px; }
.map-stats {
  position: absolute;
  z-index: 500;
  right: 14px;
  top: 14px;
  display: flex;
  gap: 14px;
  padding: 7px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.94);
  box-shadow: 0 2px 10px rgba(15, 23, 42, 0.18);
  font-size: 12px;
  color: #475569;
}
.map-stats b { color: #0f172a; }
.map-side {
  background: #fff;
  border-radius: 10px;
  padding: 10px 14px 14px;
  border: 1px solid #e6edf5;
  box-shadow: none;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.side-tabs { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.side-tabs :deep(.el-tabs__content) { flex: 1; min-height: 0; overflow: hidden; }
.side-tabs :deep(.el-tab-pane) { height: 100%; overflow: auto; }
.progress-box { padding: 4px 2px 10px; }
.progress-label {
  display: flex; justify-content: space-between; font-size: 12px; color: #64748b; margin-bottom: 6px;
}
.progress-label b { color: #0f172a; }
.side-list { display: flex; flex-direction: column; gap: 6px; }
.side-row {
  display: grid; grid-template-columns: 22px minmax(0, 1fr) 64px 34px; align-items: center; gap: 6px; font-size: 12px;
}
.side-row .flag-icon { width: 18px; height: 13px; }
.side-row .flag-emoji { font-size: 13px; line-height: 1; }
.side-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #334155; }
.side-bar { height: 6px; background: #eef2f7; border-radius: 999px; overflow: hidden; }
.side-bar i { display: block; height: 100%; background: #e53935; border-radius: 999px; }
.side-num { text-align: right; color: #0f172a; }
.province-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 6px; }
.prov-name { display: inline-flex; align-items: center; gap: 3px; }
.province-cell .flag-icon { width: 13px; height: 10px; }
.province-cell {
  display: flex; align-items: center; justify-content: space-between; gap: 4px;
  padding: 6px 7px; border-radius: 8px; font-size: 11px; border: 1px solid rgba(15, 23, 42, 0.06);
}
.station-pin-wrap { background: none !important; border: none !important; }
.station-pin-red { display: inline-flex; align-items: center; gap: 4px; transform: translate(-9px, -26px); }
.station-pin-red svg { filter: drop-shadow(0 2px 3px rgba(15, 23, 42, 0.35)); }
.station-pin-red span {
  padding: 1px 6px; border-radius: 999px; background: rgba(255, 255, 255, 0.95);
  color: #b91c1c; font-size: 11px; font-weight: 600; white-space: nowrap;
  border: 1px solid rgba(229, 57, 53, 0.35);
}
.map-law {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.6;
}
@media (max-width: 900px) {
  .map-page {
    height: auto;
    min-height: calc(100dvh - 150px);
  }
  .map-head {
    align-items: flex-start;
    flex-direction: column;
    gap: 8px;
  }
  .map-body {
    grid-template-columns: minmax(0, 1fr);
  }
  .map-panel {
    min-height: 360px;
    height: 56vh;
  }
  .map-side {
    max-height: none;
  }
}
</style>
