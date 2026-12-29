<template>
  <div class="setup-page">
    <div class="setup-card">
      <header class="setup-head">
        <div class="brand-mark"><img src="/favicon.svg" alt="GBQlog" /></div>
        <h1>GBQlog 首次安装</h1>
        <p class="sub">五步完成：环境检测 → 管理员 → 操作员账户 → 数据 → DXCC 检查</p>
      </header>

      <el-steps :active="step" align-center finish-status="success" simple>
        <el-step title="环境检测" />
        <el-step title="管理员" />
        <el-step title="账户" />
        <el-step title="数据" />
        <el-step title="完成" />
      </el-steps>

      <!-- 第一步：环境检测 -->
      <section v-if="step === 0" class="step-body">
        <el-alert v-if="!checks" type="info" :closable="false" show-icon title="正在检测部署环境…" />
        <template v-else>
          <ul class="check-list">
            <li v-for="c in checks.checks" :key="c.key" :class="{ bad: !c.ok && c.blocking, warn: !c.ok && !c.blocking }">
              <el-icon class="check-icon">
                <CircleCheckFilled v-if="c.ok" />
                <WarningFilled v-else />
              </el-icon>
              <div class="check-main">
                <b>{{ c.label }}</b>
                <span>{{ c.detail }}</span>
              </div>
              <el-tag size="small" :type="c.ok ? 'success' : (c.blocking ? 'danger' : 'warning')">
                {{ c.ok ? '正常' : (c.blocking ? '失败' : '提示') }}
              </el-tag>
            </li>
          </ul>
          <p class="meta-line">
            版本 {{ checks.version }} · 数据库正常 · 用户 {{ checks.userCount }}
          </p>
          <div class="btn-row">
            <el-button :loading="checking" @click="loadChecks">重新检测</el-button>
            <el-button type="primary" :disabled="blockingFailed" @click="step = 1">开始安装</el-button>
          </div>
        </template>
      </section>

      <!-- 第二步：管理员账户 -->
      <section v-else-if="step === 1" class="step-body">
        <el-alert type="warning" :closable="false" show-icon class="hint">
          <p>系统还没有可用的管理员账号，请现在设置（这是系统管理员，拥有全部权限）。</p>
          <p v-if="checks?.userCount > 0" class="hint-sub">
            当前库里有一个仍使用默认密码的内置账号，提交后它会被接管并改名，原有数据一并保留。
          </p>
        </el-alert>
        <el-form :model="form" label-position="top" @submit.prevent>
          <el-form-item label="用户名" required>
            <el-input v-model="form.username" placeholder="3-32 位字母、数字、下划线或中划线"
                      autocomplete="username" />
          </el-form-item>
          <el-form-item label="密码" required>
            <el-input v-model="form.password" type="password" show-password
                      placeholder="至少 8 位" autocomplete="new-password" />
          </el-form-item>
          <el-form-item label="确认密码" required>
            <el-input v-model="form.confirm" type="password" show-password
                      placeholder="再输一次" autocomplete="new-password" />
          </el-form-item>
          <el-form-item label="昵称（可选）">
            <el-input v-model="form.nickname" placeholder="页面上显示的名字，如呼号" />
          </el-form-item>
          <el-form-item label="邮箱（可选，用于找回密码）">
            <el-input v-model="form.email" placeholder="you@example.com" />
          </el-form-item>
          <el-button type="primary" class="wide" :loading="creating" @click="createAdmin">
            创建管理员并继续
          </el-button>
        </el-form>
      </section>

      <!-- 第三步：账户模式 -->
      <section v-else-if="step === 2" class="step-body">
        <el-alert type="info" :closable="false" show-icon class="hint">
          <p>这台站平时只有你一个人用吗？如果还有其他人要录入通联，可以现在把操作员账户一起建好。</p>
          <p class="hint-sub">操作员是普通用户：能登录、记通联，但进不了系统管理；之后可以在「日志簿 → 成员」里分配权限。</p>
        </el-alert>
        <el-radio-group v-model="accountMode" class="mode-group">
          <el-radio value="single">只需要这一个管理员账户</el-radio>
          <el-radio value="multi">还要创建若干实际操作员账户</el-radio>
        </el-radio-group>

        <template v-if="accountMode === 'multi'">
          <div v-for="(op, i) in operators" :key="i" class="op-row">
            <el-input v-model="op.username" placeholder="用户名（3-32 位）" />
            <el-input v-model="op.password" type="password" show-password placeholder="密码（至少 8 位）" />
            <el-input v-model="op.nickname" placeholder="昵称（可选）" />
            <el-button text type="danger" @click="operators.splice(i, 1)">删除</el-button>
          </div>
          <el-button text type="primary" @click="addOperator">+ 添加一个操作员</el-button>
        </template>

        <div class="btn-row">
          <el-button @click="step = 1">上一步</el-button>
          <el-button type="primary" :loading="savingOperators" @click="saveAccounts">继续</el-button>
        </div>
      </section>

      <!-- 第四步：数据 -->
      <section v-else-if="step === 3" class="step-body">
        <el-alert type="info" :closable="false" show-icon class="hint">
          <p>选择这台服务器的起点：从空库重新开始，或把旧系统的数据一并带进来。</p>
          <p class="hint-sub">
            导入会清空现有业务数据（此刻仍是空库），账号、呼号与 QSL 地址保留。
            文件较大时请耐心等待，中途失败会整体回滚，不会留下「导了一半」的库。
          </p>
        </el-alert>

        <el-radio-group v-model="dataMode" class="mode-group">
          <el-radio value="fresh">重新开始：空库，之后自己录入或用 ADIF / QLog 导入</el-radio>
          <el-radio value="import">导入旧库：把这个站已有的数据带进来</el-radio>
        </el-radio-group>

        <template v-if="dataMode === 'import'">
          <el-radio-group v-model="importKind" class="mode-group sub">
            <el-radio value="new">
              新版本数据包 / mysqldump（.sql，含 <code class="mono">SET @admin</code> 的仅数据脚本）
            </el-radio>
            <el-radio value="legacy">
              老版本 hamlogbook 整库备份（.sql，老的 <code class="mono">log</code> / <code class="mono">station</code> / <code class="mono">mail</code> 表）
            </el-radio>
          </el-radio-group>

          <el-upload class="sql-upload" drag :auto-upload="false" :limit="1" accept=".sql"
                     :on-change="onDataFile" :on-remove="() => (dataFile = null)">
            <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
            <div class="el-upload__text">把 .sql 文件拖到这里，或 <em>点击选择</em></div>
            <template #tip>
              <span class="file-tip">{{ dataFile ? dataFile.name : '未选择文件（最大 64MB）' }}</span>
            </template>
          </el-upload>

          <el-form v-if="importKind === 'legacy'" label-position="top" class="legacy-form" @submit.prevent>
            <el-form-item label="本台呼号（老库只存对方呼号，本台呼号要你补）" required>
              <el-input v-model="legacyCallsign" class="mono" placeholder="例如 BG2GBQ" />
            </el-form-item>
            <el-form-item label="需要记成 /5 的老台站 id（可选，默认 1,16）">
              <el-input v-model="legacySuffix" class="mono" placeholder="留空使用老系统约定" />
            </el-form-item>
            <p class="hint-sub">呼号还没登记也没关系，导入时会自动登记到当前管理员名下。</p>
          </el-form>

          <div class="btn-row">
            <el-button type="primary" :loading="importing" :disabled="!dataFile" @click="runImport">
              开始导入
            </el-button>
          </div>

          <el-alert v-if="importResult" :title="importResult" type="success" :closable="false" show-icon
                    class="hint" />
          <el-alert v-if="importError" :title="importError" type="error" :closable="false" show-icon
                    class="hint" />
        </template>

        <div class="btn-row">
          <el-button @click="step = 2">上一步</el-button>
          <el-button type="primary" @click="nextFromData">下一步</el-button>
        </div>
      </section>

      <!-- 第五步：DXCC -->
      <section v-else class="step-body">
        <el-alert type="info" :closable="false" show-icon class="hint">
          <p>DXCC 实体用于把对方呼号换算成国家或地区；可在这里手动核对一次。</p>
        </el-alert>
        <div v-if="dxcc" class="dxcc-grid">
          <div class="dxcc-item"><b>{{ dxcc.prefixCount ?? '—' }}</b><span>前缀条数</span></div>
          <div class="dxcc-item"><b>{{ dxcc.entityCount ?? '—' }}</b><span>实体数</span></div>
          <div class="dxcc-item"><b>{{ dxcc.lastCheckAt || '从未检查' }}</b><span>最后检查</span></div>
          <div class="dxcc-item"><b>{{ dxcc.lastUpdateAt || '从未更新' }}</b><span>最后更新</span></div>
        </div>
        <div class="btn-row">
          <el-button :loading="checkingDxcc" @click="checkDxcc(true)">立即检查更新</el-button>
          <el-button type="primary" @click="finish">完成，进入 GBQlog</el-button>
        </div>
        <p v-if="dxccNote" class="dxcc-note">{{ dxccNote }}</p>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheckFilled, WarningFilled, UploadFilled } from '@element-plus/icons-vue'
import api from '@/api'
import { useAuthStore } from '@/store/auth'

const router = useRouter()
const auth = useAuthStore()

const step = ref(0)
const checks = ref(null)
const checking = ref(false)

const form = ref({ username: '', password: '', confirm: '', nickname: '', email: '' })
const creating = ref(false)

const accountMode = ref('single')
const operators = ref([])
const savingOperators = ref(false)

// 第四步：数据（重新开始 / 导入旧库）
const dataMode = ref('fresh')
const importKind = ref('new')
const dataFile = ref(null)
const legacyCallsign = ref('')
const legacySuffix = ref('')
const importing = ref(false)
const importResult = ref('')
const importError = ref('')
const imported = ref(false)


const dxcc = ref(null)
const checkingDxcc = ref(false)
const dxccNote = ref('')

const blockingFailed = computed(() =>
  (checks.value?.checks || []).some((c) => !c.ok && c.blocking)
)

async function loadChecks() {
  checking.value = true
  try {
    checks.value = await api.get('/setup/checks')
  } catch (e) {
    checks.value = null
  } finally {
    checking.value = false
  }
}

onMounted(async () => {
  await loadChecks()
  if (checks.value?.initialized) {
    router.replace('/login')
  }
})

async function createAdmin() {
  if (!form.value.username || !form.value.password) {
    ElMessage.warning('请填写用户名和密码')
    return
  }
  if (form.value.password !== form.value.confirm) {
    ElMessage.warning('两次输入的密码不一致')
    return
  }
  creating.value = true
  try {
    const { password: payload, encrypted } = await auth.encryptPassword(form.value.password)
    const data = await api.post('/setup/initialize', {
      username: form.value.username.trim(),
      password: payload,
      encrypted,
      nickname: form.value.nickname,
      email: form.value.email
    })
    auth.applySession(data)
    ElMessage.success('管理员已创建')
    step.value = 2
  } finally {
    creating.value = false
  }
}

function addOperator() {
  operators.value.push({ username: '', password: '', nickname: '' })
}

async function saveAccounts() {
  if (accountMode.value === 'single') {
    step.value = 3
    return
  }
  const rows = operators.value.filter((o) => o.username && o.password)
  if (!rows.length) {
    ElMessage.warning('请至少填写一个操作员账户')
    return
  }
  savingOperators.value = true
  try {
    const payload = []
    for (const o of rows) {
      const { password, encrypted } = await auth.encryptPassword(o.password)
      payload.push({
        username: o.username.trim(),
        password,
        encrypted,
        nickname: o.nickname
      })
    }
    const r = await api.post('/setup/operators', { operators: payload })
    if (r?.failures?.length) {
      ElMessage.warning(`创建 ${r.created} 个，${r.failures.length} 个失败：${r.failures.join('；')}`)
    } else {
      ElMessage.success(`已创建 ${r?.created ?? 0} 个操作员账户`)
    }
    step.value = 3
  } finally {
    savingOperators.value = false
  }
}

function onDataFile(file) {
  dataFile.value = file?.raw || null
  importResult.value = ''
  importError.value = ''
}


async function runImport() {
  if (!dataFile.value) {
    ElMessage.warning('请先选择 .sql 文件')
    return
  }
  if (importKind.value === 'legacy' && !legacyCallsign.value.trim()) {
    ElMessage.warning('请填写老数据对应的本台呼号')
    return
  }
  importing.value = true
  importResult.value = ''
  importError.value = ''
  try {
    const fd = new FormData()
    fd.append('file', dataFile.value)
    if (importKind.value === 'legacy') {
      fd.append('callsign', legacyCallsign.value.trim())
      if (legacySuffix.value.trim()) fd.append('suffixStations', legacySuffix.value.trim())
      const r = await api.post('/setup/import-legacy', fd, { timeout: 900000 })
      importResult.value = r?.message
        || `导入完成：台站 ${r?.stations ?? 0} 个，QSO ${r?.qsoCount ?? 0} 条，卡片 ${r?.qslCards ?? 0} 张`
    } else {
      const r = await api.post('/setup/import-sql', fd, { timeout: 900000 })
      importResult.value = r?.message || `导入完成（通联 ${r?.qsoCount ?? 0} 条）`
    }
    imported.value = true
    ElMessage.success('数据导入完成')
  } catch (e) {
    importError.value = e?.response?.data?.message || e.message || '导入失败'
  } finally {
    importing.value = false
  }
}


function nextFromData() {
  if (dataMode.value === 'import' && !imported.value) {
    ElMessage.warning('还没有完成导入；想跳过的话请改选「重新开始」')
    return
  }
  step.value = 4
}


async function loadDxcc() {
  try {
    dxcc.value = await api.get('/admin/dxcc')
  } catch (e) {
    dxcc.value = null
  }
  let tries = 0
  while (dxcc.value && !dxcc.value.prefixCount && tries < 10) {
    tries += 1
    await new Promise((resolve) => setTimeout(resolve, 3000))
    try {
      dxcc.value = await api.get('/admin/dxcc')
    } catch (e) {
      break
    }
  }
}

async function checkDxcc(force) {
  checkingDxcc.value = true
  dxccNote.value = ''
  try {
    const r = await api.post(`/admin/dxcc/update${force ? '?force=true' : ''}`)
    dxcc.value = r
    dxccNote.value = r?.message || '检查完成'
  } catch (e) {
    dxccNote.value = '检查失败（可能无法访问外网），本地内置数据仍然可用'
  } finally {
    checkingDxcc.value = false
  }
}

function finish() {
  window.location.href = '/dashboard'
}

watch(step, (s) => {
  if (s === 4) loadDxcc()
})
</script>

<style scoped>
.setup-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-bg-color-page, #f5f7fa);
  padding: 24px;
}
.setup-card {
  width: 680px;
  max-width: 100%;
  background: var(--el-bg-color, #fff);
  border-radius: 12px;
  box-shadow: var(--el-box-shadow-light);
  padding: 32px 36px;
}
.setup-head {
  text-align: center;
  margin-bottom: 20px;
}
.setup-head .brand-mark {
  width: 48px;
  height: 48px;
  margin: 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
  background: #eaf7fd;
  padding: 5px;
  box-sizing: border-box;
}
.setup-head .brand-mark img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  display: block;
}
.setup-head h1 {
  margin: 8px 0 4px;
  font-size: 22px;
}
.setup-head .sub {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.hint {
  margin-bottom: 16px;
}
.hint p {
  margin: 2px 0;
}
.hint-sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.step-body {
  margin-top: 24px;
}
.wide {
  width: 100%;
}
.btn-row {
  margin-top: 20px;
  display: flex;
  gap: 12px;
  justify-content: center;
}
.check-list {
  list-style: none;
  margin: 0;
  padding: 0;
}
.check-list li {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  margin-bottom: 8px;
}
.check-list li.bad {
  border-color: var(--el-color-danger-light-5);
  background: var(--el-color-danger-light-9);
}
.check-list li.warn {
  border-color: var(--el-color-warning-light-5);
  background: var(--el-color-warning-light-9);
}
.check-icon {
  font-size: 18px;
  margin-top: 2px;
  color: var(--el-color-success);
}
.check-list li.bad .check-icon {
  color: var(--el-color-danger);
}
.check-list li.warn .check-icon {
  color: var(--el-color-warning);
}
.check-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.check-main span {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  word-break: break-all;
}
.meta-line {
  text-align: center;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.mode-group {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 4px 0 16px;
}
.mode-group.sub {
  margin-left: 18px;
  padding-left: 12px;
  border-left: 2px solid var(--el-border-color-lighter);
  font-size: 13px;
}
.mode-group.sub .el-radio {
  height: auto;
  white-space: normal;
  align-items: flex-start;
}
.sql-upload {
  margin-bottom: 14px;
}
.file-tip {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.legacy-form {
  max-width: 420px;
  margin-bottom: 4px;
}
.op-row {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr auto;
  gap: 8px;
  margin-bottom: 8px;
}
.dxcc-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
  margin: 12px 0;
}
.dxcc-item {
  text-align: center;
  padding: 12px 4px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.dxcc-item b {
  display: block;
  font-size: 18px;
}
.dxcc-item span {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.dxcc-note {
  text-align: center;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.el-icon--upload-tip {
  color: var(--el-text-color-regular);
}
@media (max-width: 560px) {
  .dxcc-grid {
    grid-template-columns: repeat(2, 1fr);
  }
  .op-row {
    grid-template-columns: 1fr;
  }
}
</style>
