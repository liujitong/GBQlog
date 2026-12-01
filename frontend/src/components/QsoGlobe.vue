<template>
  <div ref="wrap" class="globe-wrap" @pointermove="trackPointer" @pointerleave="hover = null">
    <canvas ref="canvas" class="globe-canvas" />
    <!-- 悬停卡片：跟手但不挡视线，指到点上才出现 -->
    <div v-if="hover" class="globe-tip" :style="tipStyle">
      <div class="tip-call">
        <span v-if="hover.flagIso2" class="flag-icon" :class="'flag-icon-' + hover.flagIso2"></span>
        <span v-else class="tip-flag">{{ hover.flag }}</span>{{ hover.call }}
      </div>
      <div class="tip-row">
        <span>{{ hover.countryZh || hover.country || '未知实体' }}</span>
        <span class="tip-dot" :style="{ background: colorOfBand(hover.band) }">{{ hover.band || '—' }}</span>
        <span>{{ hover.mode || '—' }}</span>
      </div>
      <div class="tip-row tip-time">
        {{ formatTime(hover.utc) }}
        <em :class="hover.confirmed ? 'ok' : 'wait'">{{ hover.confirmed ? '已确认' : '未确认' }}</em>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import dayjs from 'dayjs'
import { QsoGlobeScene, colorOfBand } from '@/globe/QsoGlobeScene'

const props = defineProps({
  points: { type: Array, default: () => [] },
  stations: { type: Array, default: () => [] },
  options: { type: Object, default: () => ({}) }
})
const emit = defineEmits(['hover', 'ready'])

const wrap = ref(null)
const canvas = ref(null)
const hover = ref(null)
const pointer = ref({ x: 0, y: 0 })
let scene = null
let centered = false

/** 数据是异步来的，挂载时 stations 多半还是空数组 —— 首个台站到位后才转过去。 */
function centerOnStation() {
  if (centered || !props.stations?.length) return
  const s = props.stations[0]
  if (s.lat == null || s.lon == null) return
  scene?.flyTo(s.lat, s.lon)
  centered = true
}

const tipStyle = computed(() => {
  const w = wrap.value?.clientWidth || 0
  // 靠近右边时卡片翻到指针左侧，避免被容器裁掉
  const left = pointer.value.x > w - 220 ? pointer.value.x - 208 : pointer.value.x + 16
  return { left: `${left}px`, top: `${pointer.value.y + 14}px` }
})

function trackPointer(e) {
  const rect = wrap.value.getBoundingClientRect()
  pointer.value = { x: e.clientX - rect.left, y: e.clientY - rect.top }
}

function formatTime(v) {
  return v ? dayjs(v).format('YYYY-MM-DD HH:mm') + ' UTC' : '—'
}

onMounted(() => {
  scene = new QsoGlobeScene(canvas.value, {
    onHover: (p) => {
      hover.value = p
      emit('hover', p)
    }
  })
  scene.setData({ points: props.points, stations: props.stations })
  scene.setOptions(props.options)
  centerOnStation()
  // 便于自动化验证弧线是否真的进了场景（不影响界面）
  if (typeof window !== 'undefined') window.__gbqGlobe = scene
  emit('ready', scene)
})

watch(
  () => [props.points, props.stations],
  () => {
    scene?.setData({ points: props.points, stations: props.stations })
    centerOnStation()
  },
  { deep: false }
)
watch(() => props.options, (o) => scene?.setOptions(o), { deep: true })

defineExpose({
  flyTo: (lat, lon) => scene?.flyTo(lat, lon)
})

onBeforeUnmount(() => {
  scene?.dispose()
  scene = null
})
</script>

<style scoped>
.globe-wrap {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
}

.globe-canvas {
  display: block;
  width: 100%;
  height: 100%;
  touch-action: none;
}

.globe-tip {
  position: absolute;
  z-index: 5;
  min-width: 176px;
  padding: 9px 11px;
  border-radius: 10px;
  background: rgba(9, 17, 28, 0.92);
  border: 1px solid rgba(88, 140, 210, 0.35);
  box-shadow: 0 10px 28px rgba(0, 0, 0, 0.45);
  color: #dbe8f8;
  font-size: 12px;
  pointer-events: none;
  backdrop-filter: blur(6px);
}

.tip-call {
  font-size: 14px;
  font-weight: 700;
  letter-spacing: 0.02em;
  color: #fff;
  margin-bottom: 4px;
}

.tip-flag {
  margin-right: 6px;
}

.tip-row {
  display: flex;
  align-items: center;
  gap: 8px;
  color: #9fb3cc;
  line-height: 1.7;
}

.tip-dot {
  padding: 0 6px;
  border-radius: 6px;
  color: #06111f;
  font-weight: 700;
  font-size: 11px;
}

.tip-time {
  justify-content: space-between;
  margin-top: 2px;
  font-variant-numeric: tabular-nums;
}

.tip-time em {
  font-style: normal;
  font-size: 11px;
}

.tip-time .ok {
  color: #34d399;
}

.tip-time .wait {
  color: #7b8ea6;
}

.flag-icon {
  display: inline-block;
  width: 18px;
  height: 13.5px;
  margin-right: 6px;
  border-radius: 2px;
  background-size: contain;
  background-position: center;
  background-repeat: no-repeat;
  vertical-align: -1px;
  box-shadow: 0 0 0 1px rgba(15, 23, 42, 0.08);
}</style>
