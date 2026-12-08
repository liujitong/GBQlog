<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.logbooks') }}</h2>
        <p class="page-sub">
          日志簿按<strong>执照呼号</strong>建立，一个呼号一本。新增台站或呼号前后缀请到「台站与资源」配置。
        </p>
      </div>
      <div class="toolbar">
        <el-button v-if="auth.isAdmin" :icon="WarningFilled" @click="openOrphans">{{ t('logbooks.orphans') }}</el-button>
        <el-button :icon="Refresh" @click="load">{{ t('common.refresh') }}</el-button>
      </div>
    </div>

    <div v-loading="loading" class="lb-grid">
      <div
        v-for="lb in list"
        :key="lb.id"
        class="panel lb-card"
        :class="{ active: lb.id === app.currentId }"
      >
        <div class="lb-head">
          <div class="lb-title">
            <strong>{{ lb.name }}</strong>
            <div class="lb-sub">
              <span class="muted">台站</span>
              <span class="lb-station">{{ lb.stationCount ?? 0 }} 个台站</span>
              <span class="muted">·</span>
              <span class="mono lb-call">{{ lb.callsign || lb.stationCallsign || '—' }}</span>
            </div>
          </div>
          <el-tag size="small" :type="roleType(lb.role)" effect="plain">{{ roleText(lb.role) }}</el-tag>
        </div>

        <div class="lb-meta">
          <div><span class="muted">QSO</span><b>{{ lb.qsoCount ?? 0 }}</b></div>
          <div><span class="muted">{{ t('logbooks.operatorCount') }}</span><b>{{ lb.operatorCount ?? 0 }}</b></div>
          <div><span class="muted">可见性</span><b>{{ lb.visibility === 'PUBLIC' ? '公开' : '私有' }}</b></div>
        </div>

        <div class="lb-foot">
          <el-button size="small" :type="lb.id === app.currentId ? 'primary' : 'default'" @click="switchTo(lb)">
            {{ lb.id === app.currentId ? '当前日志簿' : '切换到此' }}
          </el-button>
          <el-button v-if="auth.isAdmin || lb.role === 'SUPER_ADMIN'" size="small" @click="openMembers(lb)">成员</el-button>
          <el-button v-if="lb.role === 'SUPER_ADMIN'" size="small" @click="openEdit(lb)">编辑</el-button>
          <el-tooltip
            v-if="lb.visibility === 'PUBLIC'"
            :content="lb.publicUrl || t('logbooks.publicLinkMissing')"
            placement="top"
          >
            <span class="btn-wrap">
              <el-button
                size="small"
                :icon="Link"
                :disabled="!lb.publicUrl"
                @click="copyPublicLink(lb)"
              >{{ t('logbooks.publicLink') }}</el-button>
            </span>
          </el-tooltip>
          <el-button v-if="lb.role === 'SUPER_ADMIN'" size="small" type="danger" plain @click="remove(lb)">删除</el-button>
        </div>
      </div>

      <div v-if="!loading && !list.length" class="panel empty-state" style="grid-column: 1 / -1">
        <h3>还没有日志簿</h3>
        <p>请先到「台站与资源 → 呼号」添加呼号，再到「台站」新建台站。</p>
        <el-button type="primary" :icon="Plus" @click="$router.push('/resources')">去配置呼号</el-button>
      </div>
    </div>

    <!-- 新建 / 编辑 -->
    <el-dialog v-model="editorVisible" :title="form.id ? '编辑日志簿' : '新建日志簿'" width="560px" destroy-on-close>
      <el-form :model="form" label-width="92px">
        <el-alert v-if="!form.id" type="info" :closable="false" show-icon style="margin-bottom: 12px"
          title="日志簿按执照呼号建立，一个呼号一本。新增台站或呼号前后缀请到「台站与资源」配置。" />
        <el-form-item label="名称" required>
          <el-input v-model="form.name" maxlength="64" show-word-limit placeholder="N0CALL 主日志" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-radio-group v-model="form.visibility">
            <el-radio value="PRIVATE">私有（仅成员可见）</el-radio>
            <el-radio value="PUBLIC">公开（访客免登录浏览通联列表）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.visibility === 'PUBLIC'">
          <span class="muted" style="font-size: 12px; line-height: 1.6">
            公开页展示呼号、时间、波段、模式、RST、网格与确认状态。
          </span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editorVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 成员管理 -->
    <el-drawer v-model="memberVisible" :title="`成员管理 · ${current?.name || ''}`" size="520px" destroy-on-close>
      <div class="member-add">
        <el-select
          v-model="newMember.userId"
          filterable
          remote
          clearable
          reserve-keyword
          :remote-method="searchUsers"
          :loading="searching"
          placeholder="搜索用户名 / 昵称 / 呼号"
          style="flex: 1"
        >
          <el-option
            v-for="u in candidates"
            :key="u.id"
            :value="u.id"
            :label="`${u.nickname || u.username} (${u.username})`"
          />
        </el-select>
        <el-select v-model="newMember.role" style="width: 130px">
          <el-option v-if="auth.isAdmin" label="超级管理员" value="SUPER_ADMIN" />
          <el-option label="操作员" value="OPERATOR" />
          <el-option label="只读/访客" value="VIEWER" />
        </el-select>
        <el-button type="primary" :loading="adding" @click="addMember">添加</el-button>
      </div>

      <el-table :data="members" style="width: 100%" size="small">
        <el-table-column label="成员" min-width="160">
          <template #default="{ row }">
            <div class="member-cell">
              <strong>{{ row.nickname || row.username || '未知用户' }}</strong>
              <span class="muted mono">{{ row.username }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="角色" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="roleType(row.role)" effect="plain">{{ roleText(row.role) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="86" align="right">
          <template #default="{ row }">
            <el-button
              v-if="row.role !== 'SUPER_ADMIN'"
              text
              type="danger"
              size="small"
              @click="dropMember(row)"
            >移除</el-button>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <!-- 无人归属的日志簿（仅系统管理员）：历史导入留下的、没有成员的簿 -->
    <el-dialog v-model="orphansVisible" :title="t('logbooks.orphansTitle')" width="760px" destroy-on-close>
      <div class="toolbar orphans-bar">
        <span class="muted count">{{ t('logbooks.orphansHint') }}</span>
        <div class="spacer"></div>
        <el-button :icon="Refresh" size="small" @click="loadOrphans">{{ t('common.refresh') }}</el-button>
      </div>
      <el-table :data="orphans" v-loading="orphansLoading" size="small" style="width: 100%">
        <el-table-column prop="name" :label="t('logbooks.colName')" min-width="170" show-overflow-tooltip />
        <el-table-column :label="t('logbooks.colCallsign')" width="120">
          <template #default="{ row }"><span class="mono">{{ row.callsign || '—' }}</span></template>
        </el-table-column>
        <el-table-column prop="qsoCount" :label="t('logbooks.colQsoCount')" width="100" />
        <el-table-column :label="t('logbooks.colCreatedBy')" min-width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.createdBy || '—' }}</template>
        </el-table-column>
        <el-table-column :label="t('common.actions')" width="120" align="right">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="openAssignOwner(row)">
              {{ t('logbooks.assignOwner') }}
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <span class="muted">{{ t('logbooks.orphansEmpty') }}</span>
        </template>
      </el-table>
      <template #footer>
        <el-button @click="orphansVisible = false">{{ t('common.close') }}</el-button>
      </template>
    </el-dialog>

    <!-- 给无人归属的簿指定 OWNER（后端保证一簿一 OWNER） -->
    <el-dialog v-model="ownerVisible" :title="t('logbooks.assignOwnerTitle')" width="460px" destroy-on-close>
      <p v-if="ownerTarget" class="assign-target">
        <strong>{{ ownerTarget.name }}</strong>
        <span class="mono muted"> · {{ ownerTarget.callsign || '—' }}</span>
        <span class="muted"> · {{ ownerTarget.qsoCount ?? 0 }} QSO</span>
      </p>
      <el-select
        v-model="ownerUserId"
        filterable
        remote
        clearable
        reserve-keyword
        :remote-method="searchOwnerUsers"
        :loading="ownerSearching"
        :placeholder="t('logbooks.selectUser')"
        style="width: 100%"
      >
        <el-option
          v-for="u in ownerCandidates"
          :key="u.id"
          :value="u.id"
          :label="`${u.nickname || u.username} (${u.username})`"
        />
      </el-select>
      <p class="muted tip">{{ t('logbooks.assignOwnerHint') }}</p>
      <template #footer>
        <el-button @click="ownerVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="ownerSaving" @click="doAssignOwner">{{ t('common.confirm') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Link, Plus, Refresh, WarningFilled } from '@element-plus/icons-vue'
import api from '@/api'
import { useAppStore } from '@/store/app'
import { useAuthStore } from '@/store/auth'

const { t } = useI18n()
const app = useAppStore()
const auth = useAuthStore()

const list = ref([])
const loading = ref(false)

const editorVisible = ref(false)
const saving = ref(false)
const form = reactive({ id: null, name: '', visibility: 'PRIVATE' })

const memberVisible = ref(false)
const current = ref(null)
const members = ref([])
const candidates = ref([])
const searching = ref(false)
const adding = ref(false)
const newMember = reactive({ userId: null, role: 'OPERATOR' })

// 无人归属的日志簿（管理员补救入口）
const orphansVisible = ref(false)
const orphansLoading = ref(false)
const orphans = ref([])
// 指定所有者
const ownerVisible = ref(false)
const ownerSaving = ref(false)
const ownerSearching = ref(false)
const ownerTarget = ref(null)
const ownerUserId = ref(null)
const ownerCandidates = ref([])

const roleText = (role) => ({ SUPER_ADMIN: '超级管理员', OPERATOR: '操作员', VIEWER: '访客只读', OWNER: '超级管理员' }[role] || role || '—')
const roleType = (role) => ({ SUPER_ADMIN: 'success', OPERATOR: 'primary', VIEWER: 'info', OWNER: 'success' }[role] || 'info')

onMounted(load)

async function load() {
  loading.value = true
  try {
    list.value = await api.get('/logbooks')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(form, { id: null, name: '', visibility: 'PRIVATE' })
  editorVisible.value = true
}

function openEdit(lb) {
  Object.assign(form, {
    id: lb.id,
    name: lb.name,
    visibility: lb.visibility || 'PRIVATE'
  })
  editorVisible.value = true
}

async function save() {
  if (!form.name.trim()) {
    ElMessage.warning('请填写日志簿名称')
    return
  }
  saving.value = true
  try {
    // 日志簿只保留名称与可见性，不再提交 stationId / description
    const payload = { name: form.name.trim(), visibility: form.visibility }
    if (form.id) {
      await api.put(`/logbooks/${form.id}`, payload)
      ElMessage.success('已保存')
    } else {
      const created = await api.post('/logbooks', payload)
      ElMessage.success('日志簿已创建')
      app.loadLogbooks()
      app.selectLogbook(created.id)
    }
    editorVisible.value = false
    await load()
    await app.loadLogbooks()
  } catch (e) {
    // 后端原因（如「该台站已有日志簿」）由拦截器原样提示，这里不覆盖、弹窗保持打开
  } finally {
    saving.value = false
  }
}

async function remove(lb) {
  const force = (lb.qsoCount || 0) > 0
  await ElMessageBox.confirm(
    force
      ? `日志簿「${lb.name}」下有 ${lb.qsoCount} 条通联记录，删除后这些记录将一并归档（软删除）。确认继续？`
      : `确认删除日志簿「${lb.name}」？`,
    '删除确认',
    { type: 'warning', confirmButtonText: '确认删除' }
  )
  await api.delete(`/logbooks/${lb.id}`, { params: force ? { force: true } : {} })
  ElMessage.success('已删除')
  await load()
  await app.loadLogbooks()
}

/**
 * 公开链接由后端按 gbqlog.public-base-url 拼好（Docker 下自己拼会得到 localhost），
 * 这里只负责复制；后端没配公开地址时不拼接、按钮保持禁用。
 */
async function copyPublicLink(lb) {
  const url = lb.publicUrl
  if (!url) {
    ElMessage.warning(t('logbooks.publicLinkMissing'))
    return
  }
  try {
    await navigator.clipboard.writeText(url)
    ElMessage.success(t('logbooks.publicLinkCopied', { url }))
  } catch (e) {
    ElMessageBox.alert(url, t('logbooks.publicLinkManualTitle'), { confirmButtonText: t('common.confirm') })
  }
}

function switchTo(lb) {
  app.selectLogbook(lb.id)
  ElMessage.success(`已切换到「${lb.name}」`)
}

async function openMembers(lb) {
  current.value = lb
  newMember.userId = null
  candidates.value = []
  memberVisible.value = true
  members.value = await api.get(`/logbooks/${lb.id}/members`)
}

async function searchUsers(keyword) {
  if (!keyword) return
  searching.value = true
  try {
    candidates.value = await api.get('/logbooks/user-search', { params: { keyword } })
  } finally {
    searching.value = false
  }
}

async function addMember() {
  if (!newMember.userId) {
    ElMessage.warning('请选择要添加的用户')
    return
  }
  adding.value = true
  try {
    await api.post(`/logbooks/${current.value.id}/members`, { ...newMember })
    ElMessage.success('成员已添加')
    newMember.userId = null
    members.value = await api.get(`/logbooks/${current.value.id}/members`)
  } finally {
    adding.value = false
  }
}

async function dropMember(row) {
  await ElMessageBox.confirm(`移除成员 ${row.nickname || row.username}？`, '提示', { type: 'warning' })
  await api.delete(`/logbooks/${current.value.id}/members/${row.userId}`)
  ElMessage.success('已移除')
  members.value = await api.get(`/logbooks/${current.value.id}/members`)
}

/** 管理员：列出没有成员行 / callsign 为空的孤儿簿（历史导入遗留）。 */
async function openOrphans() {
  orphansVisible.value = true
  await loadOrphans()
}

async function loadOrphans() {
  orphansLoading.value = true
  try {
    orphans.value = await api.get('/admin/logbooks/orphans')
  } finally {
    orphansLoading.value = false
  }
}

function openAssignOwner(row) {
  ownerTarget.value = row
  ownerUserId.value = null
  ownerCandidates.value = []
  ownerVisible.value = true
}

/** 复用日志簿成员的用户搜索接口，返回 [{id, username, nickname}]。 */
async function searchOwnerUsers(keyword) {
  const kw = (keyword || '').trim()
  if (!kw) return
  ownerSearching.value = true
  try {
    ownerCandidates.value = await api.get('/logbooks/user-search', { params: { keyword: kw } })
  } finally {
    ownerSearching.value = false
  }
}

async function doAssignOwner() {
  if (!ownerUserId.value) {
    ElMessage.warning(t('logbooks.pickUserFirst'))
    return
  }
  ownerSaving.value = true
  try {
    await api.post(`/admin/logbooks/${ownerTarget.value.id}/owner`, { userId: ownerUserId.value })
    ElMessage.success(t('logbooks.assignSuccess'))
    ownerVisible.value = false
    await loadOrphans()
    await load()
    await app.loadLogbooks()
  } catch (e) {
    // 拦截器已弹过的错误不再重复弹
    if (!e?._notified) ElMessage.error(e?.message || t('logbooks.assignFailed'))
  } finally {
    ownerSaving.value = false
  }
}
</script>

<style scoped>
.lb-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 14px;
}

.lb-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: box-shadow 0.16s ease, border-color 0.16s ease;
}

.lb-card.active {
  border-color: var(--primary);
  box-shadow: 0 10px 26px rgba(31, 111, 235, 0.14);
}

.lb-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.lb-title {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.lb-sub {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}

.lb-station {
  font-size: 12.5px;
  color: var(--text);
}

.lb-call {
  font-size: 12px;
  color: var(--primary);
  letter-spacing: 0.06em;
}

.lb-title strong {
  font-size: 15.5px;
}

.lb-meta {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(110px, 1fr));
  gap: 8px 12px;
  padding: 10px 12px;
  background: var(--panel-soft);
  border-radius: 10px;
  font-size: 12.5px;
}

.lb-meta div {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.lb-foot {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 2px;
}

.member-add {
  display: flex;
  gap: 8px;
  margin-bottom: 14px;
}

.member-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.member-cell span {
  font-size: 11.5px;
}

/* el-tooltip 需要子元素能接收事件，禁用的 button 本身不触发，套一层 span */
.btn-wrap {
  display: inline-block;
}

.orphans-bar {
  margin-bottom: 10px;
}

.orphans-bar .count {
  font-size: 12px;
  line-height: 1.6;
}

.assign-target {
  margin: 0 0 12px;
  font-size: 13px;
}

.tip {
  font-size: 12px;
  line-height: 1.6;
  margin: 10px 0 0;
}

@media (max-width: 760px) {
  .lb-grid {
    grid-template-columns: 1fr;
  }
}
</style>
