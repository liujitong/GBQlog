<template>
  <div class="page ie-page">
    <div class="page-head">
      <div>
        <h2 class="page-title">导入/导出</h2>
        <p class="page-sub">{{ logbook ? logbook.name : '请先创建日志簿' }}</p>
      </div>
    </div>

    <div v-if="!logbook" class="panel panel-pad">
      <el-empty description="请先创建日志簿" />
    </div>

    <template v-else>
      <div class="ie-segmented">
        <el-radio-group v-model="tab" @change="onTabChange">
          <el-radio-button value="import">导入 ADIF</el-radio-button>
          <el-radio-button value="export-adif">导出 ADIF</el-radio-button>
          <el-radio-button value="export-csv">导出 CSV</el-radio-button>
        </el-radio-group>
      </div>

      <!-- 导入 ADIF -->
      <section v-if="tab === 'import'" class="panel panel-pad ie-panel">
        <div class="ie-section-head">
          <h3 class="ie-section-title">导入 ADIF</h3>
          <el-switch v-model="skipDuplicates" active-text="跳过 1 分钟内重复记录" />
        </div>

        <el-upload drag class="ie-upload" :auto-upload="false" :limit="1"
                   accept=".adi,.adif,.txt"
                   :on-change="onFileChange" :on-remove="() => (importFile = null)">
          <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
          <div class="el-upload__text">拖拽 ADIF 文件到此处，或 <em>点击选择</em></div>
          <template #tip>
            <div class="el-upload__tip">.adi / .adif / .txt（UTF-8）</div>
          </template>
        </el-upload>

        <div class="ie-or">或粘贴 ADIF 内容</div>
        <el-input v-model="importText" type="textarea" :rows="5"
                  placeholder="<call:5>BG5IOW <band:3>40m ..." />

        <div class="ie-subhead">导入默认值（可选）</div>
        <div class="ie-form-grid">
          <div class="ie-field">
            <label>台站地址</label>
            <el-select v-model="importStationId" clearable filterable placeholder="日志簿默认台站" style="width: 100%">
              <el-option v-for="s in importStations" :key="s.id"
                         :label="`${s.name}${s.callsign ? ' · ' + s.callsign : ''}`" :value="s.id" />
            </el-select>
          </div>
          <div class="ie-field">
            <label>设备</label>
            <el-select v-model="importDeviceId" clearable filterable placeholder="不指定" style="width: 100%">
              <el-option v-for="d in importDevices" :key="d.id" :label="`${d.dno} · ${d.name}`" :value="d.id" />
            </el-select>
          </div>
          <div class="ie-field">
            <label>本台呼号</label>
            <el-input v-model="importStationCallsign" class="mono" placeholder="默认使用台站呼号" />
          </div>
          <div class="ie-field">
            <label>操作呼号</label>
            <el-input v-model="importOperatorCallsign" class="mono" placeholder="默认使用本台呼号" />
          </div>
          <div class="ie-field">
            <label>天线</label>
            <el-input v-model="importAntenna" placeholder="例如：DP 20m" />
          </div>
          <div class="ie-field">
            <label>功率 (W)</label>
            <el-input-number v-model="importTxPower" :min="0" :max="100000" :precision="2"
                             :controls="false" placeholder="只填数字，例如 100" style="width: 100%" />
          </div>
        </div>

        <div v-if="importResult" class="import-result">
          <el-alert :title="importResult.messages?.[0]" :type="importResult.failed ? 'warning' : 'success'" :closable="false" />
          <div class="import-stats">
            <span>成功 <b>{{ importResult.imported }}</b></span>
            <span>重复 <b>{{ importResult.duplicated }}</b></span>
            <span>失败 <b>{{ importResult.failed }}</b></span>
          </div>
        </div>

        <div class="ie-actions">
          <span v-if="!canWrite" class="muted ie-hint">只读权限，无法导入</span>
          <el-button type="primary" :icon="Upload" :loading="importing" :disabled="!canWrite" @click="doImport">
            开始导入
          </el-button>
        </div>
      </section>

      <!-- 导出 ADIF -->
      <section v-else-if="tab === 'export-adif'" class="panel panel-pad ie-panel">
        <div class="ie-section-head">
          <h3 class="ie-section-title">导出 ADIF</h3>
        </div>

        <div v-if="adifCatalogLoading" class="adif-loading muted">正在加载字段目录…</div>
        <template v-else-if="adifCatalog">
          <div class="adif-presets">
            <span class="adif-label">导出预设</span>
            <el-radio-group v-model="adifPreset" size="small" @change="applyAdifPreset">
              <el-radio-button v-for="p in adifCatalog.presets || []" :key="p.key" :value="p.key">
                {{ p.label }}
              </el-radio-button>
            </el-radio-group>
            <span v-if="adifPreset === 'custom'" class="adif-custom-tag">自定义</span>
          </div>
          <p class="adif-preset-desc muted">{{ adifPresetDesc }}</p>

          <div class="adif-field-groups">
            <div v-for="g in adifCatalog.groups || []" :key="g.key" class="adif-group">
              <div class="adif-group-head">
                <el-checkbox :model-value="groupAllChecked(g)" :indeterminate="groupIndeterminate(g)"
                             @change="toggleAdifGroup(g, $event)">{{ g.label }}</el-checkbox>
                <span class="muted">{{ groupSelectedCount(g) }} / {{ g.fields.length }}</span>
              </div>
              <div class="adif-field-grid">
                <el-checkbox v-for="f in g.fields" :key="f.tag" :model-value="adifSelected.includes(f.tag)"
                             :disabled="f.required" @change="toggleAdifField(f.tag, $event)">
                  <span class="adif-field-label">{{ f.label }}</span>
                  <span class="adif-tag mono">{{ f.tag }}</span>
                  <span v-if="f.required" class="adif-req">必选</span>
                </el-checkbox>
              </div>
            </div>
          </div>

          <div class="ie-export-foot">
            <span class="adif-selected-count muted">
              已选 <b>{{ adifSelected.length }}</b> / {{ adifCatalog?.allFields?.length || 0 }} 个字段
            </span>
            <el-button type="primary" :icon="Download" :loading="exportingAdif"
                       :disabled="!adifCatalog || adifCatalogLoading" @click="doExportAdif">导出 .adi</el-button>
          </div>
        </template>
        <el-empty v-else description="字段目录不可用" :image-size="64" />
      </section>

      <!-- 导出 CSV -->
      <section v-else class="panel panel-pad ie-panel">
        <div class="ie-section-head">
          <h3 class="ie-section-title">导出 CSV</h3>
          <el-button type="primary" :icon="Download" :loading="exportingCsv" @click="exportCsv">导出 .csv</el-button>
        </div>

        <div class="ie-form-grid csv-grid">
          <div class="ie-field">
            <label>对方呼号</label>
            <el-input v-model="csvFilters.callsign" clearable placeholder="全部" @keyup.enter="exportCsv" />
          </div>
          <div class="ie-field">
            <label>波段</label>
            <el-select v-model="csvFilters.band" clearable placeholder="全部" style="width: 100%">
              <el-option v-for="b in app.bands" :key="b.name" :label="b.name" :value="b.name" />
            </el-select>
          </div>
          <div class="ie-field">
            <label>模式</label>
            <el-select v-model="csvFilters.mode" clearable placeholder="全部" style="width: 100%">
              <el-option v-for="m in app.modes" :key="m.name" :label="m.name" :value="m.name" />
            </el-select>
          </div>
          <div class="ie-field">
            <label>QSL 发</label>
            <el-select v-model="csvFilters.qslSent" clearable placeholder="全部" style="width: 100%">
              <el-option label="已发" value="Y" /><el-option label="未发" value="N" />
            </el-select>
          </div>
          <div class="ie-field">
            <label>QSL 收</label>
            <el-select v-model="csvFilters.qslRcvd" clearable placeholder="全部" style="width: 100%">
              <el-option label="已收" value="Y" /><el-option label="未收" value="N" />
            </el-select>
          </div>
          <div class="ie-field">
            <label>日期范围</label>
            <el-date-picker v-model="csvFilters.dateRange" type="daterange" value-format="YYYY-MM-DD"
                            start-placeholder="开始日期" end-placeholder="结束日期" style="width: 100%" />
          </div>
          <div class="ie-field ie-field-wide">
            <label>关键词</label>
            <el-input v-model="csvFilters.keyword" clearable placeholder="网格 / QTH / 备注" @keyup.enter="exportCsv" />
          </div>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Download, Upload, UploadFilled } from '@element-plus/icons-vue'
import api, { downloadFile } from '@/api'
import { useAppStore } from '@/store/app'
import { localToUtc } from '@/utils/format'

const { t } = useI18n()
const route = useRoute()
const app = useAppStore()

const logbook = computed(() => app.currentLogbook)
const canWrite = computed(() => app.canWrite)

const TABS = ['import', 'export-adif', 'export-csv']
const tab = ref(TABS.includes(route.query.tab) ? route.query.tab : 'import')

// ---- 导入 ADIF ----
const importing = ref(false)
const importFile = ref(null)
const importText = ref('')
const importResult = ref(null)
const skipDuplicates = ref(true)
const importStations = ref([])
const importDevices = ref([])
const importStationId = ref(null)
const importDeviceId = ref(null)
const importStationCallsign = ref('')
const importOperatorCallsign = ref('')
const importAntenna = ref('')
const importTxPower = ref(null)
let importOptionsLoaded = false

async function ensureImportOptions() {
  if (importOptionsLoaded) return
  importOptionsLoaded = true
  try {
    importStations.value = await api.get('/stations')
  } catch {
    /* 列表拿不到也能导入，只是没有可选项 */
  }
  try {
    importDevices.value = await api.get('/devices')
  } catch {
    /* 同上 */
  }
}

function onFileChange(file) {
  importFile.value = file.raw
}

async function doImport() {
  if (!logbook.value || !canWrite.value) return
  if (!importFile.value && !importText.value.trim()) {
    ElMessage.warning('请选择文件或粘贴 ADIF 内容')
    return
  }
  importing.value = true
  try {
    const data = new FormData()
    if (importFile.value) data.append('file', importFile.value)
    if (importText.value.trim()) data.append('content', importText.value)
    data.append('skipDuplicates', String(skipDuplicates.value))
    if (importStationId.value) data.append('stationId', String(importStationId.value))
    if (importDeviceId.value) data.append('deviceId', String(importDeviceId.value))
    if (importStationCallsign.value.trim()) data.append('stationCallsign', importStationCallsign.value.trim())
    if (importOperatorCallsign.value.trim()) data.append('operatorCallsign', importOperatorCallsign.value.trim())
    if (importAntenna.value.trim()) data.append('antenna', importAntenna.value.trim())
    if (importTxPower.value !== null && importTxPower.value !== undefined && importTxPower.value !== '') {
      data.append('txPower', String(importTxPower.value).trim())
    }
    importResult.value = await api.post(
      `/logbooks/${logbook.value.id}/adif/import`, data,
      { headers: { 'Content-Type': 'multipart/form-data' }, timeout: 300000 }
    )
    ElMessage.success(`导入完成，共 ${importResult.value.imported} 条`)
    await app.loadLogbooks()
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '导入失败')
  } finally {
    importing.value = false
  }
}

// ---- 导出 ADIF ----
const adifCatalog = ref(null)
const adifCatalogLoading = ref(false)
const adifPreset = ref('all')
const adifSelected = ref([])
const exportingAdif = ref(false)

async function loadAdifCatalog() {
  if (!logbook.value || adifCatalog.value || adifCatalogLoading.value) return
  adifCatalogLoading.value = true
  try {
    const data = await api.get(`/logbooks/${logbook.value.id}/adif/export-fields`)
    adifCatalog.value = data || { groups: [], presets: [], allFields: [], requiredFields: [] }
    if (!adifSelected.value.length) {
      adifPreset.value = 'all'
      adifSelected.value = [...(adifCatalog.value.allFields || [])]
    }
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '字段目录加载失败')
  } finally {
    adifCatalogLoading.value = false
  }
}

function applyAdifPreset(key) {
  const p = (adifCatalog.value?.presets || []).find((x) => x.key === key)
  if (!p) return
  adifSelected.value = [...(p.fields || [])]
}

const adifPresetDesc = computed(() => {
  const p = (adifCatalog.value?.presets || []).find((x) => x.key === adifPreset.value)
  return p?.desc || '自定义字段'
})

function syncAdifPresetFromSelection() {
  const sel = new Set(adifSelected.value)
  const match = (adifCatalog.value?.presets || []).find((p) =>
    p.fields?.length === sel.size && p.fields.every((tag) => sel.has(tag)))
  adifPreset.value = match ? match.key : 'custom'
}

function toggleAdifField(tag, checked) {
  const set = new Set(adifSelected.value)
  if (checked) set.add(tag)
  else set.delete(tag)
  for (const req of adifCatalog.value?.requiredFields || []) set.add(req)
  adifSelected.value = [...set]
  syncAdifPresetFromSelection()
}

function groupSelectedCount(g) {
  const sel = new Set(adifSelected.value)
  return (g.fields || []).filter((f) => sel.has(f.tag)).length
}
function groupAllChecked(g) {
  return (g.fields || []).length > 0 && groupSelectedCount(g) === g.fields.length
}
function groupIndeterminate(g) {
  const n = groupSelectedCount(g)
  return n > 0 && n < (g.fields || []).length
}
function toggleAdifGroup(g, checked) {
  const set = new Set(adifSelected.value)
  for (const f of g.fields || []) {
    if (checked) set.add(f.tag)
    else if (!f.required) set.delete(f.tag)
  }
  for (const req of adifCatalog.value?.requiredFields || []) set.add(req)
  adifSelected.value = [...set]
  syncAdifPresetFromSelection()
}

async function doExportAdif() {
  if (!logbook.value || !adifCatalog.value) return
  if (!adifSelected.value.length) {
    ElMessage.warning('请至少选择一个导出字段')
    return
  }
  const all = adifCatalog.value.allFields || []
  const selected = adifSelected.value
  const isAll = selected.length === all.length && all.every((tag) => selected.includes(tag))
  const params = new URLSearchParams()
  const preset = adifPreset.value
  if (preset && preset !== 'custom' && preset !== 'all') {
    params.set('preset', preset)
  } else if (!isAll) {
    params.set('fields', selected.join(','))
  }
  const qs = params.toString()
  const suffix = preset && preset !== 'custom' ? `-${preset}` : ''
  exportingAdif.value = true
  try {
    await downloadFile(`/logbooks/${logbook.value.id}/adif/export${qs ? '?' + qs : ''}`,
      `gbqlog-${logbook.value.id}${suffix}.adi`)
    ElMessage.success(t('qso.exportAdifDone'))
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || t('qso.exportFailed'))
  } finally {
    exportingAdif.value = false
  }
}

// ---- 导出 CSV ----
const csvFilters = reactive({
  callsign: '', band: '', mode: '', dateRange: [], qslSent: '', qslRcvd: '', keyword: ''
})
const exportingCsv = ref(false)

function resetCsvFilters() {
  csvFilters.callsign = ''
  csvFilters.band = ''
  csvFilters.mode = ''
  csvFilters.dateRange = []
  csvFilters.qslSent = ''
  csvFilters.qslRcvd = ''
  csvFilters.keyword = ''
}

async function exportCsv() {
  if (!logbook.value) return
  const q = new URLSearchParams()
  if (csvFilters.callsign) q.set('callsign', csvFilters.callsign)
  if (csvFilters.band) q.set('band', csvFilters.band)
  if (csvFilters.mode) q.set('mode', csvFilters.mode)
  if (csvFilters.qslSent) q.set('qslSent', csvFilters.qslSent)
  if (csvFilters.qslRcvd) q.set('qslRcvd', csvFilters.qslRcvd)
  if (csvFilters.keyword) q.set('keyword', csvFilters.keyword)
  if (csvFilters.dateRange?.length === 2) {
    q.set('start', localToUtc(`${csvFilters.dateRange[0]}T00:00:00`))
    q.set('end', localToUtc(`${csvFilters.dateRange[1]}T23:59:59`))
  }
  const suffix = q.toString() ? `?${q}` : ''
  exportingCsv.value = true
  try {
    await downloadFile(`/logbooks/${logbook.value.id}/qso/export${suffix}`, `gbqlog-${logbook.value.id}.csv`)
    ElMessage.success(t('qso.exportCsvDone'))
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || t('qso.exportFailed'))
  } finally {
    exportingCsv.value = false
  }
}

function onTabChange(name) {
  if (name === 'import') ensureImportOptions()
  if (name === 'export-adif') loadAdifCatalog()
}

function resetForLogbook() {
  importResult.value = null
  adifCatalog.value = null
  adifSelected.value = []
  adifPreset.value = 'all'
  resetCsvFilters()
}

watch(() => app.currentLogbook?.id, (id, old) => {
  if (id === old) return
  resetForLogbook()
  if (id && tab.value === 'export-adif') loadAdifCatalog()
})

onMounted(async () => {
  await app.loadMeta()
  if (!app.logbooks.length) await app.loadLogbooks()
  if (tab.value === 'import') await ensureImportOptions()
  if (tab.value === 'export-adif') await loadAdifCatalog()
})
</script>

<style scoped>
.ie-page {
  max-width: 1120px;
}
.ie-segmented {
  margin-bottom: 14px;
}
.ie-segmented :deep(.el-radio-group) {
  display: inline-flex;
  gap: 2px;
  padding: 3px;
  border-radius: 10px;
  background: #eef2f7;
}
.ie-segmented :deep(.el-radio-button__inner) {
  border: none !important;
  border-radius: 8px !important;
  background: transparent;
  box-shadow: none !important;
  color: var(--muted);
  font-weight: 500;
  padding: 8px 16px;
}
.ie-segmented :deep(.el-radio-button__original-radio:checked + .el-radio-button__inner) {
  background: #fff;
  color: var(--text);
  box-shadow: 0 1px 3px rgb(15 23 42 / 10%) !important;
}
.ie-panel {
  padding: 20px 22px;
}
.ie-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
.ie-section-title {
  margin: 0;
  font-size: 16px;
  font-weight: 650;
}
.ie-upload {
  width: 100%;
}
.ie-upload :deep(.el-upload),
.ie-upload :deep(.el-upload-dragger) {
  width: 100%;
}
.ie-upload :deep(.el-upload-dragger) {
  border-radius: 12px;
  padding: 26px 16px;
}
.ie-or {
  margin: 16px 0 8px;
  font-size: 12px;
  color: var(--muted);
}
.ie-subhead {
  margin: 18px 0 10px;
  font-size: 13px;
  font-weight: 600;
}
.ie-form-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px 16px;
}
.ie-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}
.ie-field > label {
  font-size: 12.5px;
  color: var(--muted);
}
.ie-field-wide {
  grid-column: span 2;
}
.ie-field :deep(.el-date-editor.el-input__wrapper) {
  width: 100%;
  box-sizing: border-box;
}
.ie-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 18px;
}
.ie-hint {
  font-size: 12.5px;
}
.import-result {
  margin-top: 16px;
}
.import-stats {
  display: flex;
  gap: 18px;
  margin-top: 10px;
  color: var(--muted);
  font-size: 13px;
}
.import-stats b {
  color: var(--text);
}

/* 导出 ADIF 字段选择 */
.adif-loading {
  padding: 24px 0;
  text-align: center;
}
.adif-presets {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  flex-wrap: wrap;
}
.adif-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text);
  white-space: nowrap;
  line-height: 24px;
}
.adif-custom-tag {
  font-size: 11px;
  color: #d46b08;
  background: #fff7e6;
  border: 1px solid #ffd591;
  border-radius: 999px;
  padding: 1px 8px;
  white-space: nowrap;
  line-height: 20px;
}
.adif-preset-desc {
  margin: 8px 0 12px;
  font-size: 12px;
  min-height: 18px;
}
.adif-field-groups {
  max-height: 52vh;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-right: 4px;
}
.adif-group {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 8px 12px 10px;
  background: #f8fafc;
}
.adif-group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}
.adif-group-head .muted {
  font-size: 11.5px;
}
.adif-field-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 2px 14px;
}
.adif-field-grid .el-checkbox {
  margin-right: 0;
  height: 28px;
}
.adif-field-grid :deep(.el-checkbox__label) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 12.5px;
}
.adif-field-label {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.adif-tag {
  font-size: 10.5px;
  color: var(--muted);
}
.adif-req {
  font-size: 10px;
  color: #0f766e;
  background: #ccfbf1;
  border-radius: 4px;
  padding: 0 4px;
}
.ie-export-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}
.adif-selected-count {
  font-size: 12.5px;
}

@media (max-width: 900px) {
  .ie-form-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .adif-field-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 640px) {
  .ie-page {
    padding-left: 14px;
    padding-right: 14px;
  }
  .ie-segmented {
    overflow-x: auto;
  }
  .ie-segmented :deep(.el-radio-group) {
    display: flex;
    width: 100%;
  }
  .ie-segmented :deep(.el-radio-button) {
    flex: 1;
    min-width: 0;
  }
  .ie-segmented :deep(.el-radio-button__inner) {
    width: 100%;
    padding: 8px 6px;
    font-size: 12.5px;
    white-space: nowrap;
  }
  .ie-panel {
    padding: 16px 14px;
  }
  .ie-form-grid {
    grid-template-columns: 1fr;
  }
  .ie-field-wide {
    grid-column: auto;
  }
  .adif-field-grid {
    grid-template-columns: 1fr;
  }
  .adif-field-groups {
    max-height: 46vh;
  }
  .ie-export-foot {
    flex-wrap: wrap;
  }
  .ie-section-head .el-button {
    flex: 1;
  }
}
</style>