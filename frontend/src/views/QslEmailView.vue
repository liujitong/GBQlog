<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">邮件发送电子 QSL</h2>
      </div>
    </div>

    <div v-if="loading" class="loading-mask">
      <div class="loading-box"><el-icon class="is-loading" :size="24"><Loading /></el-icon>数据加载中…</div>
    </div>

    <el-tabs v-model="tab">
      <el-tab-pane label="发送电子 QSL" name="send">
        <div class="email-grid">
          <div class="panel panel-pad">
            <el-form label-width="96px">
              <el-form-item label="QSO" required>
                <el-select v-model="form.qsoId" filterable remote :remote-method="searchQso"
                           :loading="searching" placeholder="输入呼号搜索" style="width: 100%">
                  <el-option v-for="q in qsoOptions" :key="q.id" :value="q.id"
                             :label="`${q.callsign} · ${q.band || ''} ${q.mode || ''} · ${q.qsoTimeUtc || ''}`" />
                </el-select>
                <el-checkbox v-model="hideCardSent" style="margin-top: 4px" @change="onHideCardSentChange">
                  隐藏已发卡 QSO
                </el-checkbox>
              </el-form-item>
              <el-form-item label="模板">
                <el-select v-model="form.templateId" style="width: 100%" @change="applyTemplate">
                  <el-option v-for="t in templates" :key="t.id" :label="t.name" :value="t.id" />
                </el-select>
              </el-form-item>
              <el-form-item label="对方邮箱" required>
                <el-input v-model="form.to" class="mono" placeholder="om@example.com" />
              </el-form-item>
              <el-form-item label="邮件语言">
                <el-select v-model="form.lang" style="width: 180px">
                  <el-option label="中文" value="zh" />
                  <el-option label="English" value="en" />
                </el-select>
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="sending" @click="send">发送电子 QSL</el-button>
              </el-form-item>
            </el-form>
          </div>
          <div class="panel panel-pad preview-panel">
            <div class="chart-title">卡片预览（将作为邮件附件发送）</div>
            <canvas ref="sendCanvasEl" class="card-canvas"></canvas>
            <p class="muted attachment-tip">
              卡片图片会作为图片附件随邮件发送；邮件正文使用「系统管理 → 邮件模板 → 电子 QSL 邮件」，不再内嵌卡片图。
            </p>
            <p v-if="previewHint" class="muted">{{ previewHint }}</p>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="图片模板" name="templates">
        <div class="email-grid">
          <div class="panel panel-pad">
            <el-form label-width="110px">
              <el-form-item label="模板名称" required>
                <el-input v-model="tpl.name" />
              </el-form-item>
              <el-form-item label="背景图片">
                <el-input v-model="tpl.backgroundUrl" placeholder="URL 或上传" />
                <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" :on-change="uploadBg">
                  <el-button size="small">上传图片</el-button>
                </el-upload>
                <el-select v-model="tpl.imageCode" clearable filterable placeholder="或从 QSL 卡面选择"
                           style="width: 100%; margin-top: 6px" @change="applyImageCode">
                  <el-option v-for="i in qslImages" :key="i.id" :label="i.name || i.code" :value="i.code" />
                </el-select>
              </el-form-item>
              <div class="grid-2">
                <el-form-item label="X"><el-input-number v-model="cfg.block.x" :min="0" :max="4000" /></el-form-item>
                <el-form-item label="Y"><el-input-number v-model="cfg.block.y" :min="0" :max="4000" /></el-form-item>
                <el-form-item label="宽"><el-input-number v-model="cfg.block.w" :min="100" :max="4000" /></el-form-item>
                <el-form-item label="高"><el-input-number v-model="cfg.block.h" :min="80" :max="4000" /></el-form-item>
              </div>
              <div class="grid-2">
                <el-form-item label="块颜色"><el-color-picker v-model="cfg.block.color" /></el-form-item>
                <el-form-item label="透明度"><el-slider v-model="cfg.block.opacity" :min="0" :max="1" :step="0.05" /></el-form-item>
                <el-form-item label="文字颜色"><el-color-picker v-model="cfg.text.color" /></el-form-item>
                <el-form-item label="字号"><el-input-number v-model="cfg.text.size" :min="10" :max="80" /></el-form-item>
              </div>
              <el-form-item label="可用字段">
                <div class="field-buttons">
                  <el-button v-for="f in imageFields" :key="f.key" size="small" plain
                             @click="insertImageField(f.key)">
                    {{ f.label }}
                  </el-button>
                </div>
              </el-form-item>
              <el-form-item label="图片文字">
                <el-input ref="textTemplateRef" v-model="cfg.text.template" type="textarea" :rows="5"
                          class="mono" placeholder="每行一段，可插入字段，例如：&#10;{{qsoCallsign}} · {{qsoBand}} {{qsoMode}}&#10;{{qsoTime}} · RST {{qsoRstSent}} / {{qsoRstRecv}}" />
              </el-form-item>
              <el-form-item label="附加文字">
                <el-input v-model="cfg.customText" type="textarea" :rows="2" placeholder="可选，显示在字段文字之后" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="savingTpl" @click="saveTemplate">保存模板</el-button>
                <el-button @click="newTemplate">新建模板</el-button>
              </el-form-item>
            </el-form>
          </div>
          <div class="panel panel-pad preview-panel">
            <div class="chart-title">模板预览</div>
            <canvas ref="tplCanvasEl" class="card-canvas"></canvas>
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, watch, nextTick } from 'vue'
import { useAppStore } from '@/store/app'
import api from '@/api'
import { ElMessage } from 'element-plus'
import { Loading } from '@element-plus/icons-vue'
import { utcToLocal } from '@/utils/format'

const app = useAppStore()
const loading = ref(true)
const tab = ref('send')
const sendCanvasEl = ref(null)
const tplCanvasEl = ref(null)
const textTemplateRef = ref(null)
const previewHint = ref('')
const qsoOptions = ref([])
const templates = ref([])
const qslImages = ref([])
const sending = ref(false)
const savingTpl = ref(false)
const searching = ref(false)
const hideCardSent = ref(true)
const form = reactive({ qsoId: null, templateId: null, to: '', lang: 'zh' })
const tpl = reactive({ id: null, name: '', backgroundUrl: '', imageCode: '', configJson: '' })
const cfg = reactive({
  block: { x: 80, y: 80, w: 1100, h: 320, color: '#000000', opacity: 0.45 },
  text: {
    color: '#ffffff',
    size: 30,
    template: '{{qsoCallsign}}  ·  {{qsoFreqMhz}} MHz {{qsoBand}} {{qsoMode}}\n时间 {{qsoTime}}  ·  RST {{qsoRstSent}} / {{qsoRstRecv}}\nQTH {{myQth}}  ·  GRID {{myGrid}}'
  },
  customText: ''
})

const imageFields = [
  { key: 'qsoCallsign', label: '对方呼号' },
  { key: 'qsoName', label: '对方姓名' },
  { key: 'qsoEmail', label: '对方邮箱' },
  { key: 'qsoDate', label: '通联日期' },
  { key: 'qsoTime', label: '通联时间' },
  { key: 'qsoFreqMhz', label: '通联频率' },
  { key: 'qsoBand', label: '波段' },
  { key: 'qsoMode', label: '模式' },
  { key: 'qsoSubmode', label: '子模式' },
  { key: 'qsoTxPower', label: '发射功率' },
  { key: 'qsoRstSent', label: '我方 RST' },
  { key: 'qsoRstRecv', label: '对方 RST' },
  { key: 'qsoQth', label: '对方 QTH' },
  { key: 'qsoGrid', label: '对方网格' },
  { key: 'qsoCountry', label: '国家/地区' },
  { key: 'qsoState', label: '省/州' },
  { key: 'qsoCont', label: '大洲' },
  { key: 'qsoCqZone', label: 'CQ 区' },
  { key: 'qsoItuZone', label: 'ITU 区' },
  { key: 'qsoIota', label: 'IOTA 编号' },
  { key: 'qsoSota', label: 'SOTA 编号' },
  { key: 'qsoPota', label: 'POTA 编号' },
  { key: 'qsoPropMode', label: '传播模式' },
  { key: 'qsoSatName', label: '卫星名称' },
  { key: 'qsoSatMode', label: '卫星模式' },
  { key: 'qsoQslVia', label: 'QSL 方式' },
  { key: 'qsoQslSent', label: 'QSL 已寄出' },
  { key: 'qsoQslRcvd', label: 'QSL 已收到' },
  { key: 'qsoOperator', label: '操作员' },
  { key: 'qsoLogbook', label: '日志簿' },
  { key: 'qsoRemark', label: 'QSO 备注' },
  { key: 'qsoNotes', label: 'QSO 附加备注' },
  { key: 'qsoCountryEn', label: '国家/地区（英文）' },
  { key: 'qsoSubdivision', label: 'DXCC 下一级地区' },
  { key: 'qsoSubdivisionEn', label: 'DXCC 地区（英文）' },
  { key: 'qsoDxcc', label: 'DXCC 编号' },
  { key: 'qsoFlag', label: '国旗 Emoji' },
  { key: 'qsoLotwSent', label: 'LoTW 已上传' },
  { key: 'qsoLotwRcvd', label: 'LoTW 已确认' },
  { key: 'qsoEqslSent', label: 'eQSL 已发送' },
  { key: 'qsoEqslRcvd', label: 'eQSL 已收到' },
  { key: 'qsoQslSentVia', label: 'QSL 寄出方式' },
  { key: 'qsoQslRcvdVia', label: 'QSL 收到方式' },
  { key: 'qsoPeerAntenna', label: '对方天馈' },
  { key: 'qsoAntenna', label: '我方 QSO 天馈' },
  { key: 'qsoRig', label: '我方 QSO 电台' },
  { key: 'qsoDeviceDno', label: '设备编号' },
  { key: 'qsoDeviceAntenna', label: '设备天馈' },
  { key: 'qsoDevicePower', label: '设备功率' },
  { key: 'qsoOperatorName', label: '操作员姓名' },
  { key: 'qsoConfirmedAt', label: '通联确认时间' },
  { key: 'qsoConfirmSource', label: '通联确认来源' },
  { key: 'qsoConfirmNote', label: '通联确认备注' },
  { key: 'qsoCardNeed', label: 'QSL 需求' },
  { key: 'qsoSignedAt', label: '卡片签收时间' },
  { key: 'stationCallsign', label: '本台呼号' },
  { key: 'stationName', label: '台站名称' },
  { key: 'myQth', label: '我方 QTH' },
  { key: 'myGrid', label: '我方网格' },
  { key: 'myCountry', label: '我方国家/地区' },
  { key: 'myState', label: '我方省/州' },
  { key: 'myDevice', label: '我方设备' },
  { key: 'myRig', label: '我方电台' },
  { key: 'myPower', label: '我方功率' },
  { key: 'myAntenna', label: '我方天馈' },
  { key: 'qslCardNo', label: '电子 QSL 号' }
]

onMounted(async () => {
  if (!app.logbooks.length) await app.loadLogbooks()
  await Promise.all([loadTemplates(), loadImages(), searchQso('')])
  loading.value = false
  nextTick(() => draw(sendCanvasEl.value)); nextTick(() => draw(tplCanvasEl.value))
})

watch(() => [form.qsoId, tpl.backgroundUrl, cfg.block.x, cfg.block.y, cfg.block.w, cfg.block.h,
  cfg.block.color, cfg.block.opacity, cfg.text.color, cfg.text.size, cfg.text.template, cfg.customText],
  () => nextTick(() => { draw(sendCanvasEl.value); draw(tplCanvasEl.value) }), { deep: true })

async function loadTemplates() {
  templates.value = await api.get('/qsl-email/templates') || []
  if (!templates.value.length) {
    await newTemplate()
    await saveTemplate()
    templates.value = await api.get('/qsl-email/templates') || []
  }
  if (!form.templateId && templates.value.length) {
    form.templateId = templates.value[0].id
    applyTemplate()
  }
}

async function newTemplate() {
  Object.assign(tpl, { id: null, name: '默认电子 QSL', backgroundUrl: '', imageCode: '', configJson: '' })
}

function applyTemplate() {
  const t = templates.value.find((x) => x.id === form.templateId)
  if (!t) return
  tpl.id = t.id; tpl.name = t.name; tpl.backgroundUrl = t.backgroundUrl || ''
  try {
    const c = JSON.parse(t.configJson || '{}')
    Object.assign(cfg.block, c.block || {})
    Object.assign(cfg.text, c.text || {})
    if (!cfg.text.template) {
      cfg.text.template = '{{qsoCallsign}}  ·  {{qsoFreqMhz}} MHz {{qsoBand}} {{qsoMode}}\n时间 {{qsoTime}}  ·  RST {{qsoRstSent}} / {{qsoRstRecv}}\nQTH {{myQth}}  ·  GRID {{myGrid}}'
    }
    cfg.customText = c.customText || ''
  } catch { /* ignore */ }
  nextTick(() => draw(sendCanvasEl.value)); nextTick(() => draw(tplCanvasEl.value))
}

async function saveTemplate() {
  if (!tpl.name.trim()) { ElMessage.warning('请填写模板名称'); return }
  savingTpl.value = true
  try {
    const body = { name: tpl.name, backgroundUrl: tpl.backgroundUrl, configJson: JSON.stringify(cfg) }
    const r = tpl.id
      ? await api.put(`/qsl-email/templates/${tpl.id}`, body)
      : await api.post('/qsl-email/templates', body)
    tpl.id = r.id
    ElMessage.success('模板已保存')
    await loadTemplates()
  } finally { savingTpl.value = false }
}

async function uploadBg(file) {
  const raw = file?.raw || file
  if (!raw) return
  const fd = new FormData()
  fd.append('file', raw)
  const url = await api.post('/qsl-email/upload', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
  tpl.backgroundUrl = typeof url === 'string' ? url : url?.url || ''
  nextTick(() => draw(sendCanvasEl.value)); nextTick(() => draw(tplCanvasEl.value))
}

function applyImageCode(code) {
  const img = qslImages.value.find((i) => i.code === code)
  if (img?.imageUrl) tpl.backgroundUrl = img.imageUrl
  nextTick(() => draw(sendCanvasEl.value)); nextTick(() => draw(tplCanvasEl.value))
}

async function loadImages() {
  qslImages.value = await api.get('/qsl-images').catch(() => []) || []
}

async function searchQso(keyword) {
  if (!app.currentLogbook) return
  searching.value = true
  try {
    const data = await api.get(`/logbooks/${app.currentLogbook.id}/qso`, {
      params: { callsign: keyword || undefined, size: 30, page: 1, hideCardSent: hideCardSent.value }
    })
    qsoOptions.value = data.records || []
    if (!form.qsoId && qsoOptions.value.length) form.qsoId = qsoOptions.value[0].id
  } finally { searching.value = false }
}

function currentQso() {
  return qsoOptions.value.find((q) => q.id === form.qsoId) || {}
}

async function draw(canvas) {
  if (!canvas) return
  const q = currentQso()
  const W = 1400, H = 900
  canvas.width = W; canvas.height = H
  const ctx = canvas.getContext('2d')
  ctx.clearRect(0, 0, W, H)
  ctx.fillStyle = '#e2e8f0'; ctx.fillRect(0, 0, W, H)
  if (tpl.backgroundUrl) {
    try {
      const img = await loadImage(tpl.backgroundUrl)
      const scale = Math.max(W / img.width, H / img.height)
      const w = img.width * scale, h = img.height * scale
      ctx.drawImage(img, (W - w) / 2, (H - h) / 2, w, h)
    } catch {
      previewHint.value = '背景图片无法加载（跨域或地址失效），发送时可能不包含背景'
    }
  }
  const b = cfg.block
  ctx.save()
  ctx.globalAlpha = Number(b.opacity ?? 0.45)
  ctx.fillStyle = b.color || '#000000'
  roundRect(ctx, b.x, b.y, b.w, b.h, 18); ctx.fill()
  ctx.restore()
  ctx.fillStyle = cfg.text.color || '#fff'
  ctx.font = `${cfg.text.size || 30}px -apple-system, BlinkMacSystemFont, Segoe UI, sans-serif`
  const lines = renderImageText(q)
  lines.forEach((line, i) => ctx.fillText(line, b.x + 28, b.y + 50 + i * ((cfg.text.size || 30) * 1.55)))
  previewHint.value = ''
}

function imageValues(q) {
  return {
    qsoCallsign: q.callsign || '',
    qsoName: q.name || '',
    qsoEmail: q.email || '',
    qsoDate: q.qsoTimeUtc ? q.qsoTimeUtc.slice(0, 10) : '',
    qsoTime: q.qsoTimeUtc ? utcToLocal(q.qsoTimeUtc) : '',
    qsoFreqMhz: q.freqMhz != null ? `${q.freqMhz} MHz` : '',
    qsoBand: q.band || '',
    qsoMode: q.mode || '',
    qsoSubmode: q.submode || '',
    qsoTxPower: q.txPower != null ? `${q.txPower} W` : '',
    qsoRstSent: q.rstSent || '',
    qsoRstRecv: q.rstRecv || '',
    qsoQth: q.qth || '',
    qsoGrid: q.grid || '',
    qsoCountry: q.countryZh || q.country || '',
    qsoState: q.subdivision || q.state || '',
    qsoCont: q.cont || '',
    qsoCqZone: q.cqz != null ? `CQ ${q.cqz}` : '',
    qsoItuZone: q.ituz != null ? `ITU ${q.ituz}` : '',
    qsoIota: q.iota || '',
    qsoSota: q.sotaRef || '',
    qsoPota: q.potaRef || '',
    qsoPropMode: q.propMode || '',
    qsoSatName: q.satName || '',
    qsoSatMode: q.satMode || '',
    qsoQslVia: q.qslVia || '',
    qsoQslSent: q.qslSent || '',
    qsoQslRcvd: q.qslRcvd || '',
    qsoOperator: q.operatorCallsign || '',
    qsoLogbook: q.logbookName || '',
    qsoRemark: q.remark || '',
    qsoNotes: q.notes || '',
    qsoCountryEn: q.countryEn || q.country || '',
    qsoSubdivision: q.subdivision || '',
    qsoSubdivisionEn: q.subdivisionEn || '',
    qsoDxcc: q.dxcc != null ? String(q.dxcc) : '',
    qsoFlag: q.flag || '',
    qsoLotwSent: q.lotwSent || '',
    qsoLotwRcvd: q.lotwRcvd || '',
    qsoEqslSent: q.eqslSent || '',
    qsoEqslRcvd: q.eqslRcvd || '',
    qsoQslSentVia: q.qslSentVia || '',
    qsoQslRcvdVia: q.qslRcvdVia || '',
    qsoPeerAntenna: q.peerAntenna || '',
    qsoAntenna: q.antenna || '',
    qsoRig: q.rig || '',
    qsoDeviceDno: q.deviceDno || '',
    qsoDeviceAntenna: q.deviceAntenna || '',
    qsoDevicePower: q.devicePowerWatts != null ? `${q.devicePowerWatts} W` : '',
    qsoOperatorName: q.operatorName || '',
    qsoConfirmedAt: q.confirmedAt ? utcToLocal(q.confirmedAt) : '',
    qsoConfirmSource: q.confirmSource || '',
    qsoConfirmNote: q.confirmNote || '',
    qsoCardNeed: q.cardNeed || '',
    qsoSignedAt: q.signedAt ? utcToLocal(q.signedAt) : '',
    stationCallsign: q.stationCallsign || '',
    stationName: q.stationName || '',
    myQth: q.stationQth || '',
    myGrid: q.stationGrid || '',
    myCountry: q.stationCountry || '',
    myState: q.stationState || '',
    myDevice: q.deviceName || '',
    myRig: q.rig || q.deviceName || '',
    myPower: q.devicePowerWatts != null ? `${q.devicePowerWatts} W` : (q.txPower != null ? `${q.txPower} W` : ''),
    myAntenna: q.antenna || q.deviceAntenna || '',
    qslCardNo: ''
  }
}

function renderImageText(q) {
  const values = imageValues(q)
  const raw = cfg.text.template || ''
  const rendered = raw.replace(/\{\{([\w]+)\}\}/g, (_, key) => values[key] ?? '')
  const lines = rendered.split('\n').map((line) => line.trim()).filter(Boolean)
  if (cfg.customText && cfg.customText.trim()) {
    cfg.customText.split('\n').filter(Boolean).forEach((line) => lines.push(line.trim()))
  }
  return lines
}

function insertImageField(key) {
  const token = `{{${key}}}`
  const el = textTemplateRef.value?.$el?.querySelector('textarea')
  if (!el) {
    cfg.text.template = `${cfg.text.template || ''}${token}`
    return
  }
  const start = el.selectionStart ?? cfg.text.template.length
  const end = el.selectionEnd ?? start
  const value = cfg.text.template || ''
  cfg.text.template = value.slice(0, start) + token + value.slice(end)
  nextTick(() => {
    el.focus()
    el.selectionStart = el.selectionEnd = start + token.length
  })
}

function roundRect(ctx, x, y, w, h, r) {
  ctx.beginPath()
  ctx.moveTo(x + r, y); ctx.arcTo(x + w, y, x + w, y + h, r)
  ctx.arcTo(x + w, y + h, x, y + h, r); ctx.arcTo(x, y + h, x, y, r)
  ctx.arcTo(x, y, x + w, y, r); ctx.closePath()
}

function loadImage(src) {
  return new Promise((resolve, reject) => {
    const img = new Image()
    img.crossOrigin = 'anonymous'
    img.onload = () => resolve(img)
    img.onerror = reject
    img.src = src
  })
}

async function send() {
  if (!form.qsoId || !form.to.trim()) { ElMessage.warning('请选择 QSO 并填写邮箱'); return }
  if (!cfg.block) { ElMessage.warning('请先配置图片模板'); return }
  const tplNow = templates.value.find((t) => t.id === form.templateId)
  if (!tplNow || !tplNow.backgroundUrl) {
    ElMessage.warning('当前电子 QSL 模板未设置背景图，请先到「图片模板」上传背景照片')
    return
  }
  // 邮件发送渲染后的电子卡；卡片管理只记录模板背景 URL，不保存渲染图。
  let imageBase64
  try {
    imageBase64 = sendCanvasEl.value.toDataURL('image/png')
  } catch (e) {
    ElMessage.error('背景图片跨域，无法生成图片；请改用本站上传的图片')
    return
  }
  sending.value = true
  try {
    const r = await api.post('/qsl-email/send', {
      qsoId: String(form.qsoId),
      to: form.to.trim(),
      templateId: form.templateId ? String(form.templateId) : '',
      lang: form.lang,
      imageBase64
    })
    ElMessage.success(`电子 QSL 已发送：${r.qslNo}`)
    form.to = ''
    form.qsoId = null
    await searchQso('')
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '发送失败')
  } finally { sending.value = false }
}
</script>

<style scoped>
.email-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 18px; }
.preview-panel { display: flex; flex-direction: column; gap: 10px; }
.attachment-tip { margin: 0; font-size: 12px; line-height: 1.6; }
.card-canvas { width: 100%; border-radius: 12px; border: 1px solid var(--line); background: #f8fafc; }
.loading-mask { position: fixed; inset: 0; z-index: 3000; display: flex; align-items: center; justify-content: center; background: rgba(241,245,249,.62); backdrop-filter: blur(3px); }
.loading-box { display: flex; align-items: center; gap: 10px; padding: 14px 22px; border-radius: 12px; background: #fff; border: 1px solid #e2e8f0; }
@media (max-width: 1100px) { .email-grid { grid-template-columns: 1fr; } }

.field-buttons { display: flex; flex-wrap: wrap; gap: 6px; }
.field-buttons .el-button { margin-left: 0; }
</style>
