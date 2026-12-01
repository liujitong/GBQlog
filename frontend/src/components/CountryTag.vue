<template>
  <span class="country-tag">
    <span v-if="iso2" class="flag-icon" :class="'flag-icon-' + iso2" :title="label"></span>
    <span v-else class="flag-emoji">{{ flag || '🌐' }}</span>
    <span class="country-text">{{ label || '—' }}</span>
  </span>
</template>

<script setup>
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

const props = defineProps({
  /** 后端对象：country/countryZh/countryEn 或 name/nameZh/nameEn，flag/flagIso2 */
  item: { type: Object, default: null },
  /** 直接给名字（优先于 item） */
  name: { type: String, default: '' },
  iso2: { type: String, default: '' },
  flag: { type: String, default: '' }
})

const { locale } = useI18n()

const label = computed(() => {
  if (props.name) return props.name
  const it = props.item || {}
  return String(locale.value).toLowerCase().startsWith('zh')
    ? (it.countryZh || it.nameZh || it.country || it.name || '')
    : (it.countryEn || it.nameEn || it.country || it.name || '')
})

const iso2 = computed(() => props.iso2 || (props.item && props.item.flagIso2) || '')
const flag = computed(() => props.flag || (props.item && props.item.flag) || '')
</script>

<style scoped>
.country-tag {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
}
.flag-icon {
  flex: none;
  width: 18px;
  height: 13.5px;
  border-radius: 2px;
  box-shadow: 0 0 0 1px rgba(15, 23, 42, 0.08);
  background-size: contain;
  background-position: center;
  background-repeat: no-repeat;
}
.flag-emoji {
  flex: none;
  width: 18px;
  text-align: center;
  line-height: 1;
}
.country-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>