<template>
  <div class="pub-lang-bar">
    <el-select v-model="current" size="small" style="width: 132px" @change="setLang">
      <el-option v-for="l in languages" :key="l.code" :label="l.label" :value="l.code" />
    </el-select>
    <span v-if="isTranslated" class="pub-lang-note">
      {{ t('机器翻译提示') }}
    </span>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { usePublicLang } from '@/composables/usePublicLang'

const { languages, locale, isTranslated, t, setLang } = usePublicLang()
const current = computed({
  get: () => locale.value,
  set: (v) => setLang(v)
})
</script>

<style scoped>
.pub-lang-bar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.pub-lang-note {
  color: #94a3b8;
  font-size: 12px;
}
</style>