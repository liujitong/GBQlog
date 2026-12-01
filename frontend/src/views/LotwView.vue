<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.lotw') }}</h2>
        <p class="page-sub">
          LoTW 按账号全局同步，按每条通联的台站呼号自动选择证书 ·
          本地签名直传 ARRL LoTW，无需安装 TQSL
        </p>
      </div>
      <div class="toolbar">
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
        <div class="stat-hint">已成功提交，等待对方确认</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">已确认</div>
        <div class="stat-value">{{ status.confirmed ?? '—' }}</div>
        <div class="stat-hint">对方已在 LoTW 确认（LoTW QSL）</div>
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
          <div class="notice">
            <strong>LoTW 按账号全局同步。</strong>
            一次上传会把你账号下所有日志簿中尚未同步的通联一起处理；
            每条通联按它自己的「台站呼号」自动选择对应证书，
            没有证书的呼号会单独报错，不影响其它呼号已成功的部分。
          </div>
          <div class="notice" style="margin-top: 10px">
            <strong>上传不需要 LoTW 账号密码。</strong>
            服务端用你导入的证书私钥在本地完成签名（SHA1withRSA），把签名后的 tQ8
            直接提交给 ARRL —— 与 TQSL 桌面程序做的事完全一样，所以本机不需要安装 TQSL。
          </div>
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
          <h3 class="section-title">证书</h3>
          <p class="muted" style="margin-top: -6px">
            在 TQSL 中 <span class="mono">Certificate → Save Certificates</span> 导出 .p12（通常不设密码），
            或直接用 LoTW 网站下发的 .p12。私钥会以 AES-GCM 加密后保存，不会出现在任何接口里。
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
          <div class="notice">
            下载走 ARRL 的 <span class="mono">lotwreport.adi</span> 接口，需要你的
            <strong>LoTW 网站账号</strong>（不是证书密码）。密码以 AES-GCM 加密保存，可随时清除。
            下载后按「呼号 + 波段 + 模式 + UTC 时间」匹配本地 QSO，
            只回写 LoTW 确认（<span class="mono">lotw_rcvd</span> + 确认时间），
            不会改变「纸质 QSL 收到」状态。
          </div>

          <el-form label-width="120px" style="max-width: 520px; margin-top: 18px">
            <el-form-item label="LoTW 用户名">
              <el-input v-model="account.login" placeholder="LoTW 登录名（呼号）" class="mono" />
            </el-form-item>
            <el-form-item label="密码">
              <el-input v-model="account.password" type="password" show-password
                        :placeholder="account.configured ? '已保存，留空则不修改' : 'LoTW 网站密码'" />
            </el-form-item>
            <el-form-item label="回溯天数">
              <el-input-number v-model="sinceDays" :min="1" :max="3650" />
              <span class="muted" style="margin-left: 10px">默认 30 天</span>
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
          </el-form>

          <div v-if="account.configured" class="muted" style="margin-top: 6px">
            上次下载：{{ utcToLocal(account.lastDownload) || '从未' }}
            <span v-if="account.lastDownloadStatus"> · {{ account.lastDownloadStatus }}</span>
          </div>
          <el-alert v-if="downloadResult" :title="downloadResult.message" type="success"
                    :closable="false" show-icon style="margin-top: 16px" />
        </div>
      </el-tab-pane>

      <!-- ============ 说明 ============ -->
      <el-tab-pane label="工作原理" name="about">
        <div class="panel panel-pad">
          <h3 class="section-title">为什么不用装 TQSL</h3>
          <p class="muted">
            ARRL 的 TQSL 桌面程序本质上只做三件事：把通联记录拼成固定顺序的「签名串」、
            用证书私钥做 <span class="mono">SHA1withRSA</span> 签名、把结果 gzip 成
            <span class="mono">.tq8</span>。这些 JDK 原生能力都具备，wavelog 等开源日志软件
            也是这么实现的。因此本系统把这段算法实现在服务端：
          </p>
          <ol class="steps">
            <li>导入 <span class="mono">.p12</span> → 解出证书与私钥，私钥 AES-GCM 加密入库；</li>
            <li>挑选未上传的 QSO → 按 TQSL 约定拼接签名串（字段顺序不能变）；</li>
            <li>私钥签名 → Base64 每 64 字符断行 → 连同 <span class="mono">SIGNDATA</span> 写入 tCONTACT 记录；</li>
            <li>整体 gzip → 以 multipart 字段 <span class="mono">upfile</span> POST 到
              <span class="mono">lotw.arrl.org/lotw/upload</span>；</li>
            <li>返回内容含 <span class="mono">&lt;!-- .UPL. accepted --&gt;</span> 即视为接收成功，回写
              <span class="mono">lotw_sent=Y</span>。</li>
          </ol>
          <p class="muted">
            没有外部依赖，Docker 镜像无需安装任何 ARRL 组件；换机器也不用重新配置 TQSL 的证书路径。
          </p>
        </div>
      </el-tab-pane>
    </el-tabs>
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
const account = reactive({ configured: false, login: '', password: '', lastDownload: null, lastDownloadStatus: '' })
const sinceDays = ref(30)

const certFile = ref(null)
const certPassword = ref('')
const importing = ref(false)
const uploading = ref(false)
const downloading = ref(false)
const uploadResult = ref(null)
const downloadResult = ref(null)

/** 后端按呼号分组返回 groups；老版本后端没有该字段时按空数组处理 */
const uploadGroups = computed(() => (Array.isArray(uploadResult.value?.groups) ? uploadResult.value.groups : []))
const groupCount = (g) => g.count ?? g.total ?? g.qsoCount ?? 0
const groupSuccess = (g) => g.success ?? g.uploaded ?? g.sent ?? 0
const groupFailed = (g) => !!g.error || groupSuccess(g) < groupCount(g)
const uploadHasFailure = computed(() => uploadGroups.value.some(groupFailed))

async function loadAll() {
  await Promise.all([loadStatus(), loadCerts(), loadAccount()])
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

async function doUpload() {
  uploading.value = true
  uploadResult.value = null
  try {
    uploadResult.value = await api.post('/lotw/upload', null, { timeout: 300000 })
    if (uploadResult.value.uploaded > 0) {
      ElMessage.success(uploadResult.value.message)
    } else {
      ElMessage.warning(uploadResult.value.message)
    }
    await loadStatus()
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

async function doDownload() {  downloading.value = true
  downloadResult.value = null
  try {
    await api.post('/lotw/account', { login: account.login, password: account.password || null })
    downloadResult.value = await api.post('/lotw/download', null, {
      params: { sinceDays: sinceDays.value },
      timeout: 300000
    })
    ElMessage.success(downloadResult.value.message)
    account.password = ''
    await loadAccount()
    await loadStatus()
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
