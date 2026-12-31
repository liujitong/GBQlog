<template>
  <div class="public-page">
    <div v-if="redirecting" class="mp-redirect-mask">
      <div class="mp-redirect-card">
        <div class="mp-redirect-title">正在打开微信小程序…</div>
        <el-button link type="primary" @click="stayOnWeb">留在网页版</el-button>
      </div>
    </div>
    <div class="public-card">
      <header class="head">
        <div>
          <h1>QSL 卡片签收</h1>
          <p class="muted">{{ card.qslNo || '—' }}</p>
        </div>
      </header>

      <el-skeleton v-if="loading" :rows="3" animated />

      <el-result v-else-if="error" icon="error" title="链接无效或已过期" :sub-title="error">
        <template #extra><el-button @click="load">重试</el-button></template>
      </el-result>

      <template v-else>
        <section class="block">
          <div class="row"><span class="muted">卡片编号</span><b class="mono">{{ card.qslNo }}</b></div>
          <div class="row">
            <span class="muted">收件呼号</span>
            <b class="mono call-with-dxcc">
              <span>{{ card.contactCallsign || '—' }}</span>
              <template v-if="contactItem">
                <CountryTag :item="contactItem" />
                <span v-if="contactRegion" class="region">· {{ contactRegion }}</span>
              </template>
            </b>
          </div>
          <div class="row">
            <span class="muted">发卡台站</span>
            <b class="mono call-with-dxcc">
              <span>{{ card.stationCallsign || '—' }}</span>
              <template v-if="stationItem">
                <CountryTag :item="stationItem" />
                <span v-if="stationRegion" class="region">· {{ stationRegion }}</span>
              </template>
            </b>
          </div>
          <div class="row" v-if="card.qsoDate"><span class="muted">对应通联</span><b>{{ card.qsoDate }} {{ card.qsoBand }} {{ card.qsoMode }}</b></div>
          <div class="row" v-if="card.eyeball"><span class="muted">类型</span><b>Eyeball / 无关联 QSO 卡片</b></div>
        </section>

        <div v-if="card.signed" class="done">
          <el-icon><CircleCheckFilled /></el-icon>
          <div>
            <b>已于 {{ card.signedAt }} 签收</b>
            <p class="muted" v-if="card.signedBy">签收人：{{ card.signedBy }}</p>
          </div>
        </div>

        <el-form v-else :model="form" label-width="104px" class="sign-form">
          <el-form-item label="签收人" required>
            <el-input v-model="form.callsign" class="mono" placeholder="你的呼号" />
          </el-form-item>
          <el-form-item label="发卡方式">
            <el-input :model-value="card.qslVia ? viaText(card.qslVia) : '—'" disabled />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="form.note" maxlength="255" placeholder="可选" />
          </el-form-item>
          <el-form-item>
            <el-button type="success" size="large" :loading="saving" @click="doSign">
              我已收到卡片，签收
            </el-button>
          </el-form-item>
        </el-form>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheckFilled } from '@element-plus/icons-vue'
import api from '@/api'
import { isWechatBrowser, fetchWechatMiniProgramEntry } from '@/utils/miniprogram'
import CountryTag from '@/components/CountryTag.vue'

const route = useRoute()
const router = useRouter()
const loading = ref(true)
const error = ref('')
const saving = ref(false)
const card = ref({})
const form = reactive({ callsign: '', note: '' })
const redirecting = ref(false)
let redirectCancelled = false

function makeItem(prefix, c) {
  if (!c[prefix + 'Country'] && !c[prefix + 'CountryZh'] && !c[prefix + 'CountryEn'] && !c[prefix + 'FlagIso2']) return null
  return {
    country: c[prefix + 'Country'],
    countryZh: c[prefix + 'CountryZh'],
    countryEn: c[prefix + 'CountryEn'],
    flag: c[prefix + 'Flag'],
    flagIso2: c[prefix + 'FlagIso2']
  }
}
const contactItem = computed(() => makeItem('contact', card.value))
const stationItem = computed(() => makeItem('station', card.value))
const contactRegion = computed(() => card.value.contactSubdivision || card.value.contactSubdivisionEn || '')
const stationRegion = computed(() => card.value.stationSubdivision || card.value.stationSubdivisionEn || '')

const viaText = (v) => ({ B: '卡片局', D: '直邮', H: '面交', E: '电子', M: '管理员' }[v] || v)

async function tryWechatRedirect() {
  if (route.query.web === '1' || !isWechatBrowser() || redirecting.value) return
  redirecting.value = true
  redirectCancelled = false
  const url = await fetchWechatMiniProgramEntry(`/public/card/${route.params.token}/wechat-entry`)
  if (redirectCancelled) return
  if (url) {
    window.location.replace(url)
  } else {
    redirecting.value = false
  }
}

function stayOnWeb() {
  redirectCancelled = true
  redirecting.value = false
  router.replace({ path: route.path, query: { ...route.query, web: '1' } })
}

onMounted(() => {
  load()
  api.get('/meta/config', { silent: true })
    .then((cfg) => {
      if (cfg?.miniprogramWechatRedirect) tryWechatRedirect()
    })
    .catch(() => {})
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    card.value = await api.get(`/public/card/${route.params.token}`)
    form.callsign = card.value.contactCallsign || ''
  } catch (e) {
    error.value = e?.message || ''
  } finally {
    loading.value = false
  }
}

async function doSign() {
  if (!form.callsign.trim()) {
    ElMessage.warning('请填写签收人呼号')
    return
  }
  saving.value = true
  try {
    await api.post(`/public/card/${route.params.token}/sign`, {
      callsign: form.callsign.trim(),
      note: form.note.trim() || undefined
    })
    ElMessage.success('签收成功')
    await load()
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '签收失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.mp-redirect-mask {
  position: fixed;
  inset: 0;
  z-index: 3000;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(15, 23, 42, 0.38);
  backdrop-filter: blur(2px);
}
.mp-redirect-card {
  width: min(320px, 100%);
  padding: 22px 20px 16px;
  border-radius: 16px;
  background: #fff;
  border: 1px solid #e2e8f0;
  box-shadow: 0 16px 40px rgba(15, 23, 42, 0.18);
  text-align: center;
}
.mp-redirect-title {
  margin-bottom: 10px;
  font-size: 15px;
  font-weight: 600;
  color: #0f172a;
}
.public-page { min-height: 100vh; display: flex; align-items: flex-start; justify-content: center; padding: 48px 16px; background: #f1f5f9; }
.public-card { width: min(680px, 100%); background: #fff; border: 1px solid #e2e8f0; border-radius: 16px; padding: 28px; box-shadow: 0 10px 30px rgba(15, 23, 42, .06); }
.head h1 { margin: 0 0 4px; font-size: 22px; }
.block { border: 1px solid #e2e8f0; border-radius: 12px; padding: 14px 16px; margin: 18px 0; }
.row { display: flex; justify-content: space-between; align-items: center; gap: 16px; padding: 5px 0; }
.call-with-dxcc { display: inline-flex; align-items: center; gap: 5px; flex-wrap: wrap; justify-content: flex-end; text-align: right; }
.call-with-dxcc .region { color: #64748b; font-size: 12px; font-weight: 500; }
.done { display: flex; gap: 12px; align-items: center; margin-top: 16px; color: #15803d; }
.done .el-icon { font-size: 30px; }
.sign-form { margin-top: 16px; }
</style>