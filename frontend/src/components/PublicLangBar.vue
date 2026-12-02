<template>
  <div class="pub-lang-bar">
    <el-dropdown trigger="click" @command="onPick">
      <span class="pub-lang-trigger">
        <span class="globe-dot">◎</span>{{ currentLabel }}
        <span class="caret">▾</span>
      </span>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item v-for="l in languages" :key="l.code" :command="l.code">
            {{ l.label }}
          </el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
    <span v-if="isTranslated" class="pub-lang-note">{{ t('机器翻译提示') }}</span>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { usePublicLang } from '@/composables/usePublicLang'

const { languages, locale, isTranslated, t, setLang } = usePublicLang()
const currentLabel = computed(() => languages.find((l) => l.code === locale.value)?.label || '中文')
function onPick(code) {
  setLang(code)
}
</script>

<style scoped>
.pub-lang-bar {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  margin-bottom: 6px;
  flex-wrap: wrap;
}
.pub-lang-trigger {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: #64748b;
  font-size: 13px;
  cursor: pointer;
  padding: 2px 4px;
  border-radius: 6px;
  transition: color 0.15s ease, background 0.15s ease;
}
.pub-lang-trigger:hover {
  color: #2563eb;
  background: rgba(37, 99, 235, 0.07);
}
.globe-dot {
  font-size: 13px;
}
.caret {
  font-size: 10px;
  opacity: 0.7;
}
.pub-lang-note {
  color: #94a3b8;
  font-size: 11px;
}
</style>