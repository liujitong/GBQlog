<template>
  <div class="pub-lang-bar">
    <el-dropdown trigger="click" @command="setLang">
      <el-button type="primary" size="small" class="lang-button">
        {{ currentLabel }}
        <el-icon class="el-icon--right"><ArrowDown /></el-icon>
      </el-button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item v-for="l in languages" :key="l.code" :command="l.code"
                            :disabled="l.code === locale">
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
import { ArrowDown } from '@element-plus/icons-vue'
import { usePublicLang } from '@/composables/usePublicLang'

const { languages, locale, isTranslated, t, setLang } = usePublicLang()
const currentLabel = computed(() => languages.find((l) => l.code === locale.value)?.label || '中文')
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
.lang-button {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.pub-lang-note {
  color: #94a3b8;
  font-size: 11px;
}
</style>