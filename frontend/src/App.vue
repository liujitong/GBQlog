<template>
  <el-config-provider :locale="locale">
    <router-view />
  </el-config-provider>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import en from 'element-plus/es/locale/lang/en'
import { useI18n } from 'vue-i18n'
import api from '@/api'
import { applySiteFavicon } from '@/utils/favicon'

const { locale: i18nLocale } = useI18n()
const locale = computed(() => (i18nLocale.value === 'en' ? en : zhCn))

onMounted(async () => {
  try {
    const site = await api.get('/meta/site')
    applySiteFavicon(site?.icon)
    if (site?.name) document.title = `${site.name} · ${site.title || ''}`
  } catch (e) {
    // 匿名元数据不可用时保留静态 favicon
  }
})
</script>
