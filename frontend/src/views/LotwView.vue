<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.lotw') }}</h2>
        <p class="page-sub">
          LoTW 上传与确认结果下载
        </p>
      </div>
      <div class="toolbar">
        <el-button v-if="mismatches.length" type="warning" plain @click="mismatchVisible = true">
          台站不符确认（{{ mismatches.length }}）
        </el-button>
        <el-button :icon="Refresh" @click="loadAll">刷新</el-button>
      </div>
    </div>

    <!-- 同步状态 -->
    <div class="stat-row">
      <div class="stat-card">
        <div class="stat-label">待上传</div>
        <div class="stat-value">{{ status.pending ?? '—' }}</div>
        <div class="stat-hint">尚未同步到 LoTW 的通联</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">已上传</div>
        <div class="stat-value">{{ status.sent ?? '—' }}</div>
        <div class="stat-hint">等待对方确认</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">已确认</div>
        <div class="stat-value">{{ status.confirmed ?? '—' }}</div>
        <div class="stat-hint">对方已确认</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">证书</div>
        <div class="stat-value">{{ certs.length }}</div>
        <div class="stat-hint">{{ certs.length ? '已导入，可直接上传' : '需先导入 .p12' }}</div>
      </div>
    </div>
    <p class="muted hint" style="margin: -6px 0 14px">
      统计范围为整个账号：跨你所有日志簿与台站，不按单本日志簿分批。
    </p>

    <el-tabs v-model="tab">
      <!-- ============ 上传 ============ -->
      <el-tab-pane label="上传到 LoTW" name="upload">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-top: 16px">
            <el-button type="primary" :icon="Upload" :loading="uploading"
                       :disabled="!canWrite || !status.pending" @click="doUpload">
              上传 {{ status.pending || 0 }} 条待同步通联
            </el-button>
            <el-button :icon="Download" :disabled="!canWrite || !status.pending" @click="exportTq8">
              只导出 tQ8
            </el-button>
            <span class="muted" v-if="!certs.length">请先在下方「证书」中导入 .p12</span>
          </div>
          <p class="muted hint">上传/下载可能需要 1-3 分钟，请勿关闭页面。</p>
          <el-alert v-if="uploadResult" :title="uploadResult.message"
                    :type="uploadHasFailure || !uploadResult.uploaded ? 'warning' : 'success'"
                    :closable="false" show-icon style="margin-top: 16px">
            <div v-if="uploadResult.filename" class="mono muted">文件名：{{ uploadResult.filename }}</div>
            <div v-if="uploadResult.response" class="mono muted pre">{{ uploadResult.response }}</div>
          </el-alert>

          <!-- 按呼号分组的上传结果：某组失败不影响其它组已成功的那部分 -->
          <div v-if="uploadGroups.length" style="margin-top: 12px">
            <el-alert v-if="uploadHasFailure" type="warning" :closable="false" show-icon
                      title="部分呼号上传失败，已成功的部分仍然记为已上传；可稍后重试失败的呼号。" />
            <el-table :data="uploadGroups" size="small" style="width: 100%; margin-top: 8px">
              <el-table-column label="呼号" width="140">
                <template #default="{ row }"><span class="mono">{{ row.callsign || '—' }}</span></template>
              </el-table-column>
              <el-table-column label="条数" width="90">
                <template #default="{ row }">{{ groupCount(row) }}</template>
              </el-table-column>
              <el-table-column label="成功" width="90">
                <template #default="{ row }">
                  <span :class="groupFailed(row) ? 'text-danger' : ''">{{ groupSuccess(row) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="错误信息" min-width="220">
                <template #default="{ row }">
                  <span class="muted">{{ row.error || row.message || '—' }}</span>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </div>

        <div class="panel panel-pad" style="margin-top: 16px">
          <h3 class="section-title">自动上传</h3>
          <div class="toolbar">
            <el-switch v-model="account.autoUploadEnabled" active-text="启用" />
            <span class="muted">间隔</span>
            <el-select v-model="account.autoUploadIntervalHours" style="width: 110px">
              <el-option :value="6" label="6 小时" />
              <el-option :value="12" label="12 小时" />
              <el-option :value="24" label="24 小时" />
              <el-option :value="48" label="48 小时" />
              <el-option :value="72" label="72 小时" />
            </el-select>
            <el-button type="primary" :loading="savingAuto" @click="saveAutoUpload">保存</el-button>
            <span class="muted" v-if="account.lastAutoUploadAt">
              上次：{{ utcToLocal(account.lastAutoUploadAt) }}
              <span v-if="account.lastAutoUploadStatus"> · {{ account.lastAutoUploadStatus }}</span>
            </span>
          </div>
          <div class="toolbar" style="margin-top: 12px">
            <el-switch v-model="account.autoDownloadEnabled" active-text="自动下载" />
            <span class="muted">间隔</span>
            <el-select v-model="account.autoDownloadIntervalHours" style="width: 110px">
              <el-option :value="6" label="6 小时" />
              <el-option :value="12" label="12 小时" />
              <el-option :value="24" label="24 小时" />
              <el-option :value="48" label="48 小时" />
              <el-option :value="72" label="72 小时" />
            </el-select>
          </div>
          <p class="muted" style="margin: 8px 0 0">
            自动上传只处理尚未同步、且未获得 LoTW 确认的通联；自动下载会按上次下载时间增量拉取确认结果，
            需要先填写下载账号密码。
          </p>
        </div>

        <div class="panel panel-pad" style="margin-top: 16px">
          <h3 class="section-title">证书</h3>
          <p class="muted" style="margin-top: -6px">
            选择 LoTW 下发的 .p12 证书文件导入即可；通常不需要填写密码。
          </p>
          <div class="toolbar" style="margin: 12px 0">
            <el-upload :auto-upload="false" :show-file-list="false" accept=".p12,.pfx"
                       :on-change="onPickCert">
              <el-button :icon="FolderOpened">选择 .p12 文件</el-button>
            </el-upload>
            <el-input v-model="certPassword" type="password" show-password placeholder="p12 密码（通常留空）"
                      style="width: 240px" />
            <el-button type="primary" :loading="importing" :disabled="!certFile" @click="doImport">
              导入证书
            </el-button>
            <span v-if="certFile" class="muted mono">{{ certFile.name }}</span>
          </div>

          <el-table :data="certs" style="width: 100%">
            <el-table-column prop="callsign" label="呼号" width="140">
              <template #default="{ row }"><span class="mono">{{ row.callsign }}</span></template>
            </el-table-column>
            <el-table-column prop="dxcc" label="DXCC" width="80" />
            <el-table-column label="有效期" min-width="200">
              <template #default="{ row }">
                <span :class="row.expired ? 'text-danger' : ''">
                  {{ row.dateCreated || '—' }} ~ {{ row.dateExpires || '—' }}
                  <el-tag v-if="row.expired" type="danger" size="small" style="margin-left: 6px">已过期</el-tag>
                </span>
              </template>
            </el-table-column>
            <el-table-column label="最近上传" min-width="180">
              <template #default="{ row }">
                <span class="muted">{{ utcToLocal(row.lastUpload) || '—' }}</span>
                <el-tag v-if="row.lastUploadStatus" size="small" style="margin-left: 8px"
                        :type="row.lastUploadStatus === 'SUCCESS' ? 'success' : 'danger'">
                  {{ row.lastUploadStatus === 'SUCCESS' ? '成功' : '失败' }}
                </el-tag>
                <div v-if="row.lastUploadMessage" class="muted pre">{{ row.lastUploadMessage }}</div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="90" align="right">
              <template #default="{ row }">
                <el-button text type="danger" size="small" @click="removeCert(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <span class="muted">
                还没有导入证书。每个呼号需要单独导入一张 .p12 证书——一张证书只对应一个执照呼号，
                多个呼号就要导入多张。
              </span>
            </template>
          </el-table>
        </div>
      </el-tab-pane>

      <!-- ============ 下载 ============ -->
      <el-tab-pane label="下载确认结果" name="download">
        <div class="panel panel-pad">

          <el-form label-width="120px" style="max-width: 520px; margin-top: 18px">
            <el-form-item label="LoTW 用户名">
              <el-input v-model="account.login" placeholder="LoTW 登录名（呼号）" class="mono" />
            </el-form-item>
            <el-form-item label="密码">
              <el-input v-model="account.password" type="password" show-password
                        :placeholder="account.configured ? '已保存，留空则不修改' : 'LoTW 网站密码'" />
            </el-form-item>
            <el-form-item label="下载范围">
              <el-checkbox v-model="downloadAll">从头开始（不指定开始时间）</el-checkbox>
              <el-input-number v-if="!downloadAll" v-model="sinceDays" :min="1" :max="3650"
                               style="margin-left: 10px" />
              <span v-if="!downloadAll" class="muted" style="margin-left: 8px">默认 30 天</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :icon="Download" :loading="downloading" @click="doDownload">
                下载并回写确认结果
              </el-button>
              <el-button :icon="Delete" @click="clearAccount">清除账号</el-button>
            </el-form-item>
            <el-form-item>
              <span class="muted hint" style="margin: 0">上传/下载可能需要 1-3 分钟，请勿关闭页面。</span>
            </el-form-item>
            <p class="muted hint" style="margin: -8px 0 12px">
              自动下载采用增量：从上一次成功下载日期往前 1 天开始；首次没有历史时默认最近 30 天。
              手工填写天数只影响本次下载，不会把后续自动下载固定在某个旧日期。
            </p>
          </el-form>

          <div v-if="account.configured" class="muted" style="margin-top: 6px">
            上次下载：{{ utcToLocal(account.lastDownload) || '从未' }}
            <span v-if="account.lastDownloadStatus"> · {{ account.lastDownloadStatus }}</span>
          </div>
          <el-alert v-if="downloadResult" :title="downloadResult.message" type="success"
                    :closable="false" show-icon style="margin-top: 16px" />
        </div>
      </el-tab-pane>

      <!-- ============ 运行日志 ============ -->
      <el-tab-pane label="运行日志" name="runs">
        <div class="panel panel-pad">
          <div class="toolbar" style="justify-content: space-between; margin-bottom: 10px">
            <span class="muted">最近的上传/下载运行记录；定时任务也会写入。</span>
            <el-button size="small" :icon="Refresh" @click="loadRuns(1)">刷新</el-button>
          </div>
          <el-table :data="runs" size="small" style="width: 100%">
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ utcToLocal(row.finishedAt) || '—' }}</template>
            </el-table-column>
            <el-table-column label="类型" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="row.runType === 'UPLOAD' ? '' : 'success'" effect="plain">
                  {{ row.runType === 'UPLOAD' ? '上传' : '下载' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="itemCount" label="条数" width="80" />
            <el-table-column prop="message" label="结果" min-width="360" show-overflow-tooltip />
          </el-table>
          <div class="pager" style="margin-top: 12px; display: flex; justify-content: flex-end">
            <el-pagination background layout="total, prev, pager, next" :total="runsTotal"
                           :page-size="runsSize" :current-page="runsPage"
                           @current-change="loadRuns" />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="mismatchVisible" title="LoTW 报告与本地台站不符" width="820px">
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 10px"
                title="这些确认记录里的本台呼号与本地 QSO 的台站呼号不一致（例如报告是 /5、本地无后缀）。选择目标台站后会把 QSO 换到该台站并回写确认。" />
      <p class="muted" style="margin: -4px 0 10px">
        需要新的 /5 台站？可先到
        <el-link type="primary" href="/resources" target="_blank">台站与资源</el-link>
        新建或修改台站呼号，再回来处理。
      </p>
      <el-table :data="mismatches" size="small" @selection-change="onMismatchSelect" style="width: 100%">
        <el-table-column type="selection" width="46" />
        <el-table-column label="时间" width="150">
          <template #default="{ row }">{{ utcToLocal(row.qsoTimeUtc) || '—' }}</template>
        </el-table-column>
        <el-table-column prop="reportCall" label="对方呼号" width="110" />
        <el-table-column prop="currentStationCall" label="当前台站呼号" width="140" />
        <el-table-column prop="reportStationCall" label="LoTW 报告呼号" width="150">
          <template #default="{ row }"><span class="mono">{{ row.reportStationCall }}</span></template>
        </el-table-column>
        <el-table-column prop="band" label="波段" width="80" />
        <el-table-column prop="mode" label="模式" width="80" />
      </el-table>
      <template #footer>
        <div class="toolbar" style="justify-content: space-between; width: 100%">
          <el-select v-model="targetStationId" filterable placeholder="选择目标台站" style="width: 300px">
            <el-option v-for="st in mismatchStations" :key="st.id"
                       :label="`${st.name} · ${st.callsign}`" :value="st.id" />
          </el-select>
          <div>
            <el-button @click="mismatchVisible = false">稍后处理</el-button>
            <el-button type="primary" :loading="fixingMismatch"
                       :disabled="!selectedMismatches.length || !targetStationId"
                       @click="fixSelectedMismatches">
              处理选中（{{ selectedMismatches.length }}）
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Upload, Download, Delete, FolderOpened } from '@element-plus/icons-vue'
import api from '@/api'
import { useAppStore } from '@/store/app'
import { utcToLocal } from '@/utils/format'

const { t } = useI18n()
const app = useAppStore()

const tab = ref('upload')
/** 上传是账号级操作：只要对任一日志簿有写权限（OWNER/OPERATOR）就允许 */
const canWrite = computed(() => app.logbooks.some((l) => l.role === 'OWNER' || l.role === 'OPERATOR'))

const status = reactive({ pending: null, sent: null, confirmed: null })
const certs = ref([])
const account = reactive({ configured: false, login: '', password: '', lastDownload: null, lastDownloadStatus: '',
  autoUploadEnabled: false, autoUploadIntervalHours: 24, lastAutoUploadAt: null, lastAutoUploadStatus: '',
  autoDownloadEnabled: false, autoDownloadIntervalHours: 24, lastAutoDownloadAt: null, lastAutoDownloadStatus: '' })
const savingAuto = ref(false)
const sinceDays = ref(30)
const downloadAll = ref(false)

const certFile = ref(null)
const certPassword = ref('')
const importing = ref(false)
const uploading = ref(false)
const downloading = ref(false)
const uploadResult = ref(null)
const runs = ref([])
const runsPage = ref(1)
const runsSize = ref(20)
const runsTotal = ref(0)
const downloadResult = ref(null)
const mismatchVisible = ref(false)
const mismatches = ref([])
const selectedMismatches = ref([])
const mismatchStations = ref([])
const targetStationId = ref(null)
const fixingMismatch = ref(false)

/** 后端按呼号分组返回 groups；老版本后端没有该字段时按空数组处理 */
const uploadGroups = computed(() => (Array.isArray(uploadResult.value?.groups) ? uploadResult.value.groups : []))
const groupCount = (g) => g.count ?? g.total ?? g.qsoCount ?? 0
const groupSuccess = (g) => g.success ?? g.uploaded ?? g.sent ?? 0
const groupFailed = (g) => !!g.error || groupSuccess(g) < groupCount(g)
const uploadHasFailure = computed(() => uploadGroups.value.some(groupFailed))

async function loadAll() {
  await Promise.all([loadStatus(), loadCerts(), loadAccount(), loadRuns(1)])
  await loadMismatches()
}

async function loadRuns(page = runsPage.value) {
  runsPage.value = page
  const data = await api.get('/lotw/runs', {
    params: { page: runsPage.value, size: runsSize.value }
  }).catch(() => ({ records: [], total: 0 }))
  runs.value = data.records || []
  runsTotal.value = data.total || 0
}

async function loadStatus() {
  try {
    // 全局口径：不传 logbookId，后端按整个账号汇总
    const data = await api.get('/lotw/status')
    status.pending = data.pending
    status.sent = data.sent
    status.confirmed = data.confirmed
    if (Array.isArray(data.certificates)) certs.value = data.certificates
  } catch (e) {
    /* 已由拦截器提示 */
  }
}

async function loadCerts() {
  certs.value = await api.get('/lotw/certs')
}

async function loadAccount() {
  const data = await api.get('/lotw/account')
  account.configured = !!data.configured
  account.login = data.login || ''
  account.lastDownload = data.lastDownload || null
  account.lastDownloadStatus = data.lastDownloadStatus || ''
  account.autoUploadEnabled = !!data.autoUploadEnabled
  account.autoUploadIntervalHours = data.autoUploadIntervalHours || 24
  account.lastAutoUploadAt = data.lastAutoUploadAt || null
  account.lastAutoUploadStatus = data.lastAutoUploadStatus || ''
  account.autoDownloadEnabled = !!data.autoDownloadEnabled
  account.autoDownloadIntervalHours = data.autoDownloadIntervalHours || 24
  account.lastAutoDownloadAt = data.lastAutoDownloadAt || null
  account.lastAutoDownloadStatus = data.lastAutoDownloadStatus || ''
}

async function saveAutoUpload() {
  savingAuto.value = true
  try {
    await api.post('/lotw/account/auto', {
      enabled: account.autoUploadEnabled,
      intervalHours: account.autoUploadIntervalHours,
      downloadEnabled: account.autoDownloadEnabled,
      downloadIntervalHours: account.autoDownloadIntervalHours
    })
    ElMessage.success('自动上传设置已保存')
    await loadAccount()
  } finally {
    savingAuto.value = false
  }
}

function onPickCert(file) {
  certFile.value = file.raw || file
}

async function doImport() {
  if (!certFile.value) return
  importing.value = true
  try {
    const form = new FormData()
    form.append('file', certFile.value)
    if (certPassword.value) form.append('password', certPassword.value)
    const data = await api.post('/lotw/certs', form, { headers: { 'Content-Type': 'multipart/form-data' } })
    ElMessage.success(`证书已导入：${data.callsign}（有效期至 ${data.dateExpires}）`)
    certFile.value = null
    certPassword.value = ''
    await loadStatus()
    await loadCerts()
  } finally {
    importing.value = false
  }
}

async function removeCert(row) {
  await ElMessageBox.confirm(
    `删除 ${row.callsign} 的 LoTW 证书后，该呼号将无法上传。确认删除？`, '删除证书',
    { type: 'warning' })
  await api.delete(`/lotw/certs/${row.id}`)
  ElMessage.success('已删除')
  await loadStatus()
  await loadCerts()
}

async function pollJob(jobId) {
  for (let i = 0; i < 600; i++) {
    await new Promise((r) => setTimeout(r, 1500))
    const job = await api.get(`/jobs/${jobId}`).catch(() => null)
    if (!job) continue
    if (job.status === 'SUCCESS') return job
    if (job.status === 'FAILED') throw new Error(job.message || '任务失败')
  }
  throw new Error('任务超时')
}

async function doUpload() {
  uploading.value = true
  uploadResult.value = null
  try {
    const job = await api.post('/lotw/upload', null, { timeout: 30000 })
    const done = await pollJob(job.id)
    uploadResult.value = done.result || {}
    if (uploadResult.value.uploaded > 0) {
      ElMessage.success(uploadResult.value.message)
    } else {
      ElMessage.warning(uploadResult.value.message)
    }
    await loadStatus()
    await loadRuns(1)
  } finally {
    uploading.value = false
  }
}

/** 只导出 tQ8：可直接交给官方 TQSL 校验签名 */
async function exportTq8() {
  const resp = await api.get('/lotw/tq8', { responseType: 'blob' })
  const url = URL.createObjectURL(new Blob([resp], { type: 'application/octet-stream' }))
  const a = document.createElement('a')
  a.href = url
  a.download = 'gbqlog-lotw.tq8'
  a.click()
  URL.revokeObjectURL(url)
  ElMessage.success('已导出 tQ8，可交给 TQSL 验证或手动上传')
}

async function loadMismatches() {
  mismatches.value = await api.get('/lotw/mismatches').catch(() => [])
  if (mismatches.value.length) {
    mismatchStations.value = await api.get('/stations').catch(() => [])
    mismatchVisible.value = true
  }
}

function onMismatchSelect(rows) {
  selectedMismatches.value = rows
}

async function fixSelectedMismatches() {
  if (!selectedMismatches.value.length || !targetStationId.value) return
  fixingMismatch.value = true
  try {
    const r = await api.post('/lotw/mismatches/fix', {
      ids: selectedMismatches.value.map((x) => x.id),
      stationId: targetStationId.value
    })
    ElMessage.success(`已处理 ${r.fixed || 0} 条`)
    await loadMismatches()
    await loadStatus()
    if (!mismatches.value.length) mismatchVisible.value = false
  } finally {
    fixingMismatch.value = false
  }
}

async function doDownload() {  downloading.value = true
  downloadResult.value = null
  try {
    await api.post('/lotw/account', { login: account.login, password: account.password || null })
    const job = await api.post('/lotw/download', null, {
      params: downloadAll.value ? { all: true } : { sinceDays: sinceDays.value },
      timeout: 30000
    })
    const done = await pollJob(job.id)
    downloadResult.value = done.result || {}
    ElMessage.success(downloadResult.value.message)
    await loadMismatches()
    account.password = ''
    await loadAccount()
    await loadStatus()
    await loadRuns(1)
  } finally {
    downloading.value = false
  }
}

async function clearAccount() {
  await ElMessageBox.confirm('清除后需要重新填写 LoTW 账号才能下载。确认清除？', '清除账号', { type: 'warning' })
  await api.delete('/lotw/account')
  ElMessage.success('已清除')
  account.login = ''
  account.password = ''
  await loadAccount()
}

onMounted(async () => {
  // 需要 logbooks 判断写权限（账号级上传），与当前选中哪一本无关
  if (!app.logbooks.length) await app.loadLogbooks()
  await loadAll()
})
</script>

<style scoped>
.stat-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.stat-card {
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color-light);
  border-radius: 10px;
  padding: 14px 16px;
}
.stat-label { font-size: 12px; color: var(--el-text-color-secondary); }
.stat-value { font-size: 26px; font-weight: 600; line-height: 1.4; font-variant-numeric: tabular-nums; }
.stat-hint { font-size: 12px; color: var(--el-text-color-secondary); }
.section-title { margin: 0 0 10px; font-size: 15px; }
.notice {
  background: var(--el-color-primary-light-9);
  border-left: 3px solid var(--el-color-primary);
  padding: 12px 14px;
  border-radius: 6px;
  font-size: 13px;
  line-height: 1.7;
}
.steps { margin: 8px 0 0 18px; line-height: 2; font-size: 13px; }
.pre { white-space: pre-wrap; word-break: break-all; font-size: 12px; margin-top: 6px; }
.text-danger { color: var(--el-color-danger); }
.hint { font-size: 12px; margin: 8px 0 0; }
</style>
