<template>
  <div class="pub-wrap">
    <PublicLangBar />
    <div v-if="redirecting" class="mp-redirect-mask">
      <div class="mp-redirect-card">
        <div class="mp-redirect-title">正在打开微信小程序…</div>
        <el-button link type="primary" @click="stayOnWeb">留在网页版</el-button>
      </div>
    </div>
    <div class="pub-card panel">
      <div class="pub-head">
        <div class="brand-mark brand-has-icon">
          <img :src="site.icon || '/favicon.svg'" alt="" />
        </div>
        <div>
          <h1>{{ mode === 'card' ? siteName + ' 卡片签收' : siteName + ' 通联确认' }}</h1>
          <p class="muted">
            {{ mode === 'card' ? '请确认收到卡片。' : '请确认这次通联。' }}
          </p>
        </div>
      </div>

      <div v-if="loading" class="pub-body center">
        <el-skeleton :rows="5" animated />
      </div>

      <div v-else-if="error" class="pub-body center">
        <el-result icon="warning" title="链接无效或已过期" :sub-title="error">
          <template #extra>
            <el-button @click="$router.push('/login')">返回登录</el-button>
          </template>
        </el-result>
      </div>

      <div v-else class="pub-body">
        <div class="qso-head">
          <div class="call-pair">
            <span class="mono from">{{ qso.stationCallsign }}</span>
            <span class="arrow">⇄</span>
            <span class="call-target">
              <span class="mono to">{{ qso.callsign }}</span>
              <span v-if="qso.country || qso.countryZh || qso.countryEn || qso.flagIso2" class="call-dxcc">
                <CountryTag :item="qso" />
                <span v-if="regionText" class="call-region">· {{ regionText }}</span>
              </span>
            </span>
          </div>
          <div class="state-tags">
            <el-tag :type="qso.confirmed ? 'success' : 'info'" effect="plain" size="small">
              通联 {{ qso.confirmed ? '已确认' : '待确认' }}
            </el-tag>
            <el-tag :type="qso.signed ? 'success' : 'info'" effect="plain" size="small">
              卡片 {{ qso.signed ? '已签收' : '未签收' }}
            </el-tag>
          </div>
        </div>

        <div class="info-grid">
          <div class="info-item">
            <span class="muted">通联时间（本地）</span>
            <b>{{ utcToLocal(qso.qsoTimeUtc, 'YYYY-MM-DD HH:mm') }}</b>
          </div>
          <div class="info-item">
            <span class="muted">波段 / 频率</span>
            <b>{{ qso.band || '—' }}<template v-if="qso.freqMhz"> · {{ qso.freqMhz }} MHz</template></b>
          </div>
          <div class="info-item">
            <span class="muted">模式</span>
            <b>{{ qso.mode || '—' }}</b>
          </div>
          <div class="info-item">
            <span class="muted">DXCC</span>
            <b><CountryTag :item="qso" /></b>
          </div>
          <div class="info-item">
            <span class="muted">地区</span>
            <b>{{ qso.subdivision || qso.subdivisionEn || '—' }}</b>
          </div>
          <div class="info-item">
            <span class="muted">我方 RST</span>
            <b class="mono">{{ qso.rstSent || '—' }}</b>
          </div>
          <div class="info-item">
            <span class="muted">对方 RST</span>
            <b class="mono">{{ qso.rstRecv || '—' }}</b>
          </div>
          <div class="info-item">
            <span class="muted">操作员呼号</span>
            <b class="mono">{{ qso.operatorCallsign || '—' }}</b>
          </div>
          <div class="info-item">
            <span class="muted">我方网格</span>
            <b class="mono">{{ qso.myGrid || '—' }}</b>
          </div>
        </div>

        <!-- ============ 1. 通联确认（确认链接页） ============ -->
        <section v-if="mode === 'confirm'" class="block">
          <div class="block-head">
            <h2>通联确认</h2>
            <span class="muted">确认这次 QSO 真实发生；可纠正 RST、补充你使用的天馈</span>
          </div>

          <el-form v-if="!qso.confirmed" :model="confirmForm" label-width="112px" class="pub-form">
            <el-form-item label="你的呼号" required>
              <el-input v-model="confirmForm.callsign" class="mono" @blur="upperConfirm" />
            </el-form-item>
            <div class="grid-2">
              <el-form-item label="我方 RST">
                <el-input v-model="confirmForm.rstSent" class="mono" placeholder="发给对方的" />
              </el-form-item>
              <el-form-item label="对方 RST">
                <el-input v-model="confirmForm.rstRecv" class="mono" placeholder="收到对方的" />
              </el-form-item>
            </div>
            <el-form-item label="你的天馈">
              <el-input v-model="confirmForm.antenna" placeholder="如 Dipole 20m / Yagi 3ele / 车载天线"
                        maxlength="64" show-word-limit />
              <div class="hint">会写入 ADIF 标准字段 ANTENNA（对方天线），便于双方核对设备条件</div>
            </el-form-item>
            <el-form-item label="卡片需求">
              <el-radio-group v-model="confirmForm.cardNeed">
                <el-radio value="1">需要交换卡片</el-radio>
                <el-radio value="0">无需卡片</el-radio>
                <el-radio value="2">先前已交换过</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="备注">
              <el-input v-model="confirmForm.note" type="textarea" :rows="2" maxlength="500"
                        show-word-limit placeholder="设备、功率、天线方向等补充说明（可选）" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" size="large" :loading="submitting" @click="doConfirm">
                确认此次通联
              </el-button>
            </el-form-item>
          </el-form>

          <div v-else class="done-box">
            <el-icon class="done-icon"><CircleCheckFilled /></el-icon>
            <div>
              <b>已于 {{ utcToLocal(qso.confirmedAt, 'YYYY-MM-DD HH:mm') }} 确认</b>
              <p class="muted">
                来源 {{ sourceText(qso.confirmSource) }}
                <template v-if="qso.confirmNote"> · 备注：{{ qso.confirmNote }}</template>
              </p>
              <p v-if="qso.peerAntenna" class="muted">对方天馈：{{ qso.peerAntenna }}</p>
            </div>
          </div>
        </section>

        <!-- ============ 2. 卡片签收（签收链接页） ============ -->
        <section v-if="mode === 'card'" class="block">
          <div class="block-head">
            <h2>卡片签收</h2>
          </div>

          <el-form v-if="!qso.signed" :model="signForm" label-width="112px" class="pub-form">
            <div class="grid-2">
              <el-form-item label="签收人">
                <el-input v-model="signForm.callsign" class="mono" placeholder="默认你的呼号" />
              </el-form-item>
              <el-form-item label="收卡方式">
                <template v-if="qso.qslSentVia">
                  <el-input :model-value="viaText(qso.qslSentVia)" disabled />
                </template>
                <el-select v-else v-model="signForm.qslVia" placeholder="选择">
                  <el-option label="卡片局 (Bureau)" value="B" />
                  <el-option label="直邮 (Direct)" value="D" />
                  <el-option label="电子 (Electronic)" value="E" />
                  <el-option label="管理员 (Manager)" value="M" />
                </el-select>
              </el-form-item>
            </div>
            <el-form-item label="备注">
              <el-input v-model="signForm.note" maxlength="255" placeholder="可选" />
            </el-form-item>
            <el-form-item>
              <el-button type="success" size="large" :loading="signing" @click="doSign">
                我已收到卡片，签收
              </el-button>
            </el-form-item>
          </el-form>

          <div v-else class="done-box">
            <el-icon class="done-icon ok"><CircleCheckFilled /></el-icon>
            <div>
              <b>已于 {{ utcToLocal(qso.signedAt, 'YYYY-MM-DD HH:mm') }} 签收</b>
              <p class="muted">
                我方寄出状态 {{ qslSentText(qso.qslSent) }}
                <template v-if="qso.qslRcvdVia"> · 收卡方式 {{ viaText(qso.qslRcvdVia) }}</template>
              </p>
            </div>
          </div>
        </section>

        <!-- ============ 3. 索取通信地址（确认链接页） ============ -->
        <section v-if="mode === 'confirm'" class="block">
          <div class="block-head">
            <h2>索取通信地址</h2>
            <span class="muted">想寄卡给 {{ qso.stationCallsign }}？填上你的邮箱，系统会把本台地址发给你</span>
          </div>

          <el-form :model="mailForm" label-width="112px" class="pub-form" @submit.prevent>
            <el-form-item label="你的邮箱">
              <el-input
                v-model="mailForm.email"
                class="mono"
                placeholder="you@example.com"
                @keyup.enter="doSendAddress"
              />
            </el-form-item>
            <el-form-item label="邮件语言">
              <el-select v-model="mailForm.lang" style="width: 180px">
                <el-option label="中文" value="zh" />
                <el-option label="English" value="en" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button :loading="mailing" @click="doSendAddress">把本台地址发到我的邮箱</el-button>
              <span class="muted" style="margin-left: 12px; font-size: 12px">
                同一链接每小时最多 3 次；地址仅发送给你填写的邮箱，不做其他用途。
              </span>
            </el-form-item>
          </el-form>
        </section>

        <!-- 两个页面之间的入口：链接各自独立，这里只是导航 -->
        <div class="cross-link">
          <template v-if="mode === 'confirm'">
            <template v-if="!qso.signed">
              <span class="muted">收到实寄 QSL 卡片了？</span>
              <el-button link type="primary" @click="goCard">去签收卡片 →</el-button>
            </template>
            <span v-else class="muted">卡片已于 {{ utcToLocal(qso.signedAt, 'YYYY-MM-DD HH:mm') }} 签收</span>
          </template>
          <template v-else>
            <template v-if="!qso.confirmed">
              <span class="muted">还没确认这次通联？</span>
              <el-button link type="primary" @click="goConfirm">去确认通联 →</el-button>
            </template>
            <span v-else class="muted">
              通联已于 {{ utcToLocal(qso.confirmedAt, 'YYYY-MM-DD HH:mm') }} 确认
            </span>
          </template>
        </div>

        <p class="pub-foot muted">
          本页面由 {{ siteName }}<span v-if="version"> v{{ version }}</span> 生成，请勿转发此链接。
        </p>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheckFilled } from '@element-plus/icons-vue'
import api from '@/api'
import { utcToLocal } from '@/utils/format'
import { subdivisionName } from '@/utils/dxcc'
import { isWechatBrowser, fetchWechatMiniProgramEntry } from '@/utils/miniprogram'
import CountryTag from '@/components/CountryTag.vue'
import PublicLangBar from '@/components/PublicLangBar.vue'
import { usePublicLang } from '@/composables/usePublicLang'

const { locale: publicLocale } = usePublicLang()
const isEnPublic = computed(() => String(publicLocale.value || '').toLowerCase().startsWith('en'))
const route = useRoute()
const router = useRouter()
const token = computed(() => route.params.token)
const redirecting = ref(false)
let redirectCancelled = false
/**
 * 一个组件渲染两种页面：确认链接页（通联确认 + 索取地址）与卡片签收页。
 * 老版本印出去的 /public/qso/{token}（原三合一页面）与 /public/sign/{token}
 * 都保持有效：前者落到确认页并提供「去签收」入口，后者直接进签收页。
 */
const mode = computed(() =>
  route.name === 'public-qso-card' || route.name === 'public-sign' ? 'card' : 'confirm')

const loading = ref(true)
const error = ref('')
const qso = ref({})
const regionText = computed(() => subdivisionName(qso.value, publicLocale.value))
const site = ref({ name: 'GBQlog', icon: '' })
const siteName = computed(() => site.value.name || 'GBQlog')
const submitting = ref(false)
const signing = ref(false)
const version = ref('')

const confirmForm = reactive({ callsign: '', rstSent: '', rstRecv: '', antenna: '', cardNeed: '1', note: '' })
const signForm = reactive({ callsign: '', qslVia: 'B', note: '' })
const mailForm = reactive({ email: '', lang: 'zh' })
watch(isEnPublic, (v) => { mailForm.lang = v ? 'en' : 'zh' }, { immediate: true })
const mailing = ref(false)

/** 在两个独立页面之间跳转（链接各自独立，这里只是导航捷径） */
function goCard() {
  window.location.href = `/public/qso/${token.value}/card`
}

function goConfirm() {
  window.location.href = `/public/qso/${token.value}`
}

const SOURCE_TEXT = {
  PUBLIC_LINK: '对方自助确认',
  MANUAL: '本机手动标记',
  IMPORT: 'ADIF 导入',
  LOTW: 'LoTW',
  EQSL: 'eQSL',
  LEGACY: '老版本迁移'
}
const VIA_TEXT = { B: '卡片局', D: '直邮', E: '电子', M: '管理员' }
const QSL_SENT_TEXT = { Y: '已寄出', N: '未寄出', R: '已请求', Q: '已排队', I: '无需寄出' }

const sourceText = (v) => SOURCE_TEXT[v] || v || '—'
const viaText = (v) => VIA_TEXT[v] || v || '—'
const qslSentText = (v) => QSL_SENT_TEXT[v] || v || '未寄出'

async function tryWechatRedirect() {
  if (route.query.web === '1' || !isWechatBrowser() || redirecting.value) return
  redirecting.value = true
  redirectCancelled = false
  const url = await fetchWechatMiniProgramEntry(
    `/public/qso/${token.value}/wechat-entry`,
    { mode: mode.value === 'card' ? 'card' : 'confirm' }
  )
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

onMounted(async () => {
  try {
    const [cfg, siteCfg] = await Promise.all([
      api.get('/meta/config'),
      api.get('/meta/site')
    ])
    version.value = cfg.version || ''
    site.value = { ...site.value, ...(siteCfg || {}) }
    if (site.value.name) document.title = `${site.value.name} · ${mode.value === 'card' ? '卡片签收' : '通联确认'}`
    if (cfg?.miniprogramWechatRedirect) tryWechatRedirect()
  } catch (e) {
    /* 忽略 */
  }
  await reload()
})

async function reload() {
  try {
    qso.value = await api.get(`/public/qso/${token.value}`)
    confirmForm.callsign = confirmForm.callsign || qso.value.callsign || ''
    confirmForm.rstSent = qso.value.rstRecv || '59'
    confirmForm.rstRecv = qso.value.rstSent || '59'
    confirmForm.antenna = qso.value.peerAntenna || ''
    confirmForm.cardNeed = qso.value.cardNeed || '1'
    signForm.qslVia = qso.value.qslSentVia || signForm.qslVia
    signForm.callsign = signForm.callsign || qso.value.callsign || ''
    signForm.qslVia = qso.value.qslSentVia || signForm.qslVia
    signForm.qslVia = qso.value.qslSentVia || signForm.qslVia
  } catch (e) {
    // 拦截器抛出的是普通 Error（message 就是后端原文），response 里没有东西可读
    error.value = e?.message || e?.response?.data?.message || '无法读取该通联记录'
  } finally {
    loading.value = false
  }
}

function upperConfirm() {
  confirmForm.callsign = (confirmForm.callsign || '').trim().toUpperCase()
}

async function doConfirm() {
  upperConfirm()
  if (!confirmForm.callsign) {
    ElMessage.warning('请填写你的呼号')
    return
  }
  submitting.value = true
  try {
    await api.post(`/public/qso/${token.value}/confirm`, {
      callsign: confirmForm.callsign,
      rstSent: confirmForm.rstSent,
      rstRecv: confirmForm.rstRecv,
      antenna: confirmForm.antenna,
      cardNeed: confirmForm.cardNeed,
      note: confirmForm.note
    })
    ElMessage.success('确认成功，73！')
    await reload()
  } catch (e) {
    // 公开页的提示只在这里弹一次（拦截器对 /public/* 的请求保持静默）
    ElMessage.error(e?.message || e?.response?.data?.message || '确认失败')
  } finally {
    submitting.value = false
  }
}

async function doSign() {
  signing.value = true
  try {
    await api.post(`/public/qso/${token.value}/sign`, {
      callsign: (signForm.callsign || '').trim().toUpperCase() || undefined,
      qslVia: signForm.qslVia,
      note: signForm.note
    })
    ElMessage.success('卡片已签收，73！')
    await reload()
  } catch (e) {
    ElMessage.error(e?.message || e?.response?.data?.message || '签收失败')
  } finally {
    signing.value = false
  }
}

async function doSendAddress() {
  if (!mailForm.email.trim()) {
    ElMessage.warning('请先填写你的邮箱')
    return
  }
  mailing.value = true
  try {
    const res = await api.post(`/public/qso/${token.value}/address-mail`, { email: mailForm.email.trim(), lang: mailForm.lang })
    ElMessage.success('已发送到 ' + (res?.to || mailForm.email))
  } catch (e) {
    // 公开页拦截器不弹提示，这里自己弹（一条）
    ElMessage.error(e?.message || e?.response?.data?.message || '发送失败')
  } finally {
    mailing.value = false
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
  border: 1px solid var(--line);
  box-shadow: 0 16px 40px rgba(15, 23, 42, 0.18);
  text-align: center;
}
.mp-redirect-title {
  margin-bottom: 10px;
  font-size: 15px;
  font-weight: 600;
  color: #0f172a;
}

.pub-wrap {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 28px 16px;
  background:
    radial-gradient(1200px 420px at 12% -10%, #e8f1ff 0%, transparent 60%),
    radial-gradient(900px 380px at 92% 4%, #e6f7f5 0%, transparent 55%),
    var(--bg);
}

.pub-card {
  width: 100%;
  max-width: 680px;
  padding: 26px 28px 22px;
}

.pub-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--line);
}

.brand-mark {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  background: #f0f9ff;
  border: 1px solid var(--line);
  padding: 4px;
  box-sizing: border-box;
  display: grid;
  place-items: center;
  flex-shrink: 0;
}
.brand-mark img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  border-radius: 8px;
}

.pub-head h1 {
  font-size: 18px;
  margin: 0 0 3px;
  letter-spacing: -0.01em;
}

.pub-head p {
  margin: 0;
  font-size: 12.5px;
}

.pub-body {
  padding-top: 18px;
}

.center {
  padding: 10px 0;
}

.qso-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.state-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.call-pair {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 19px;
  font-weight: 700;
}

.call-pair .from {
  color: var(--muted);
  font-weight: 600;
  font-size: 16px;
}

.call-pair .to {
  color: var(--primary);
}
.call-target {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  min-width: 0;
}
.call-dxcc {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  min-width: 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}
.call-region {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.arrow {
  color: var(--muted);
  font-weight: 400;
}

.info-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 10px;
  background: var(--panel-soft);
  border-radius: 12px;
  padding: 14px 16px;
}

.info-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 13px;
}

.info-item .muted {
  font-size: 11.5px;
}

.block {
  margin-top: 22px;
  padding-top: 18px;
  border-top: 1px dashed var(--line);
}

.block-head {
  margin-bottom: 14px;
}

.block-head h2 {
  font-size: 14.5px;
  margin: 0 0 3px;
  display: inline-block;
}

.block-head .muted {
  margin-left: 8px;
  font-size: 12px;
}

.pub-form {
  max-width: 520px;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 12px;
}

.hint {
  font-size: 11.5px;
  color: var(--muted);
  line-height: 1.5;
  margin-top: 2px;
}

.done-box {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  background: var(--panel-soft);
  border-radius: 10px;
  padding: 14px 16px;
  font-size: 13px;
}

.done-box p {
  margin: 4px 0 0;
  font-size: 12px;
}

.done-icon {
  color: var(--primary);
  font-size: 18px;
  margin-top: 1px;
}

.done-icon.ok {
  color: #12a150;
}

.cross-link {
  margin-top: 20px;
  padding-top: 14px;
  border-top: 1px dashed var(--line);
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.pub-foot {
  margin: 18px 0 0;
  font-size: 11.5px;
  text-align: center;
}

@media (max-width: 560px) {
  .pub-card {
    padding: 20px 16px 16px;
  }
  .grid-2 {
    grid-template-columns: 1fr;
  }
}
</style>
