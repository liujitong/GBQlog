<template>
  <div class="geo-input">
    <el-input :model-value="grid" class="mono" placeholder="OL78VR"
              @update:model-value="(v) => emit('update:grid', v)"
              @blur="onGridBlur" />
    <div class="geo-coords">
      <el-input :model-value="lat" placeholder="纬度 28.7188"
                @update:model-value="(v) => emit('update:lat', v)" />
      <el-input :model-value="lon" placeholder="经度 115.8207"
                @update:model-value="(v) => emit('update:lon', v)" />
    </div>
    <div class="geo-actions">
      <el-button size="small" @click="gridToCoord">网格 → 坐标</el-button>
      <el-button size="small" @click="coordToGrid">坐标 → 网格</el-button>
      <el-button v-if="showLocate" size="small" :loading="locating" @click="useCurrent">使用当前位置</el-button>
    </div>
    <p class="geo-hint muted small">
      网格与经纬度可互相换算；网格取方格中心，6 位精度约 5–10 km。
    </p>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { gridToLatLon, latLonToGrid, locateCurrent } from '@/utils/geo'

const props = defineProps({
  grid: { type: String, default: '' },
  lat: { type: [String, Number], default: '' },
  lon: { type: [String, Number], default: '' },
  showLocate: { type: Boolean, default: true }
})
const emit = defineEmits(['update:grid', 'update:lat', 'update:lon'])
const locating = ref(false)

function onGridBlur() {
  // 只补空值，不覆盖用户已经填好的精确坐标
  if (props.lat !== '' && props.lat != null && props.lon !== '' && props.lon != null) return
  const c = gridToLatLon(props.grid)
  if (!c) return
  emit('update:lat', c.lat.toFixed(6))
  emit('update:lon', c.lon.toFixed(6))
}

function gridToCoord() {
  const c = gridToLatLon(props.grid)
  if (!c) {
    ElMessage.warning('网格格式不正确，应为 AA00 或 AA00aa（如 OL78VR）')
    return
  }
  emit('update:lat', c.lat.toFixed(6))
  emit('update:lon', c.lon.toFixed(6))
}

function coordToGrid() {
  const la = Number(props.lat)
  const lo = Number(props.lon)
  if (!Number.isFinite(la) || !Number.isFinite(lo)) {
    ElMessage.warning('请先填写纬度和经度')
    return
  }
  if (la < -90 || la > 90 || lo < -180 || lo > 180) {
    ElMessage.warning('经纬度超出范围：纬度 -90~90，经度 -180~180')
    return
  }
  const g = latLonToGrid(la, lo)
  if (!g) {
    ElMessage.warning('无法换算网格，请检查经纬度')
    return
  }
  emit('update:grid', g)
}

async function useCurrent() {
  locating.value = true
  try {
    const p = await locateCurrent()
    emit('update:lat', p.lat.toFixed(6))
    emit('update:lon', p.lon.toFixed(6))
    emit('update:grid', latLonToGrid(p.lat, p.lon) || '')
    ElMessage.success(`已取当前位置（精度约 ${Math.round(p.accuracy || 0)} m）`)
  } catch (e) {
    ElMessage.error(e.message || '定位失败')
  } finally {
    locating.value = false
  }
}
</script>

<style scoped>
.geo-input {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.geo-coords {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.geo-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.geo-hint {
  margin: 0;
  line-height: 1.5;
}
</style>