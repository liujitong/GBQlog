<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.profile') }}</h2>
        <p class="page-sub">维护账号资料、QSL 通信地址、登录密码、开放接口令牌与界面偏好</p>
      </div>
    </div>

    <div class="profile-grid">
      <div class="panel panel-pad side-card">
        <div class="avatar-lg">{{ initials }}</div>
        <h3 class="side-name">{{ info.user?.nickname || info.user?.username }}</h3>
        <p class="muted side-account mono">@{{ info.user?.username }}</p>
        <div class="side-tags">
          <el-tag size="small" :type="auth.isAdmin ? 'danger' : 'primary'" effect="plain">
            {{ auth.isAdmin ? '系统管理员' : '普通操作员' }}
          </el-tag>
          <el-tag size="small" type="success" effect="plain">{{ info.user?.status || 'ACTIVE' }}</el-tag>
        </div>
        <el-divider />
        <div class="side-list">
          <div><span class="muted">邮箱</span><b>{{ info.user?.email || '未绑定' }}</b></div>
          <div><span class="muted">注册时间</span><b>{{ utcToLocal(info.user?.createdAt, 'YYYY-MM-DD') }}</b></div>
          <div><span class="muted">最近登录</span><b>{{ utcToLocal(info.user?.lastLoginAt) }}</b></div>
          <div>
            <span class="muted">绑定呼号</span>
            <b class="mono">{{ (info.callsigns || []).map((c) => c.callsign).join(' / ') || '无' }}</b>
          </div>
        </div>
      </div>

      <div class="panel panel-pad main-card">
        <el-tabs v-model="tab">
          <el-tab-pane label="基本资料" name="base">
            <el-form :model="profileForm" label-width="96px" class="form-narrow">
              <el-form-item label="用户名">
                <el-input :model-value="info.user?.username" disabled />
              </el-form-item>
              <el-form-item label="昵称" required>
                <el-input v-model="profileForm.nickname" maxlength="32" show-word-limit />
              </el-form-item>
              <el-form-item label="邮箱">
                <el-input v-model="profileForm.email" placeholder="用于找回密码与通知" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="savingProfile" @click="saveProfile">保存资料</el-button>
              </el-form-item>
            </el-form>
          </el-tab-pane>

          <el-tab-pane label="QSL 地址" name="address">
            <p class="muted hint">该地址用于 QSL 卡片回邮，可与台站地址不同。</p>
            <el-form :model="addressForm" label-width="96px" class="form-narrow">
              <el-form-item label="收件人">
                <el-input v-model="addressForm.name" />
              </el-form-item>
              <el-form-item label="详细地址">
                <el-input v-model="addressForm.address" type="textarea" :rows="2" />
              </el-form-item>
              <div class="grid-2">
                <el-form-item label="国家或地区">
                  <el-input v-model="addressForm.country" placeholder="China" />
                </el-form-item>
                <el-form-item label="省份">
                  <el-input v-model="addressForm.province" />
                </el-form-item>
                <el-form-item label="城市">
                  <el-input v-model="addressForm.city" />
                </el-form-item>
                <el-form-item label="邮编">
                  <el-input v-model="addressForm.zipCode" class="mono" />
                </el-form-item>
              </div>
              <el-form-item label="电话">
                <el-input v-model="addressForm.telephone" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="savingAddress" @click="saveAddress">保存地址</el-button>
              </el-form-item>
            </el-form>
          </el-tab-pane>

          <el-tab-pane label="修改密码" name="password">
            <el-form :model="passwordForm" label-width="96px" class="form-narrow">
              <el-form-item label="当前密码" required>
                <el-input v-model="passwordForm.oldPassword" type="password" show-password />
              </el-form-item>
              <el-form-item label="新密码" required>
                <el-input v-model="passwordForm.newPassword" type="password" show-password placeholder="至少 8 位" />
              </el-form-item>
              <el-form-item label="确认新密码" required>
                <el-input v-model="passwordForm.confirm" type="password" show-password />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="savingPassword" @click="savePassword">修改密码</el-button>
              </el-form-item>
            </el-form>
          </el-tab-pane>

          <el-tab-pane label="接口令牌" name="token">
            <p class="muted hint">
              用于 Wavelog 兼容接口及外部工具连接；密钥只在创建时显示一次。
            </p>

            <div class="endpoint-box">
              <div class="endpoint-row">
                <span class="endpoint-label">站点根地址</span>
                <code class="mono">{{ apiMeta.siteBaseUrl }}</code>
                <el-button text size="small" @click="copyText(apiMeta.siteBaseUrl)">复制</el-button>
              </div>
              <div class="endpoint-row">
                <span class="endpoint-label">Wavelog v1</span>
                <code class="mono">{{ apiMeta.v1BaseUrl }}</code>
                <el-button text size="small" @click="copyText(apiMeta.v1BaseUrl)">复制</el-button>
              </div>
              <div class="endpoint-row">
                <span class="endpoint-label">Wavelog v2</span>
                <code class="mono">{{ apiMeta.v2BaseUrl }}</code>
                <el-button text size="small" @click="copyText(apiMeta.v2BaseUrl)">复制</el-button>
              </div>
              <div class="endpoint-row">
                <span class="endpoint-label">路径别名</span>
                <code class="mono">{{ apiMeta.aliasBaseUrl }}</code>
                <el-button text size="small" @click="copyText(apiMeta.aliasBaseUrl)">复制</el-button>
              </div>
              <div class="muted small">
                上面地址取自系统配置的对外域名（GBQLOG_PUBLIC_BASE_URL），空则表示未配置，可用当前访问域名替换。<br />
                <b>客户端提示：</b>如果工具会自动追加 <code>/index.php/api/v2</code> 或
                <code>/index.php/api</code>，请把它的“Wavelog 地址”填成上面的
                <b>站点根地址</b>；如果工具要求直接填 API 基址，再填 v1/v2 地址。
              </div>
            </div>

            <div class="token-add">
              <el-input v-model="tokenName" placeholder="令牌名称，如 WLGate / N1MM 比赛台" style="width: 240px" />
              <el-select v-model="tokenRights" style="width: 150px">
                <el-option label="读写（导入+导出）" value="rw" />
                <el-option label="只读（仅导出）" value="r" />
              </el-select>
              <el-button type="primary" :loading="creatingToken" @click="createToken">生成令牌</el-button>
            </div>
            <el-table :data="tokens" size="small" style="width: 100%">
              <el-table-column prop="name" label="名称" min-width="150" />
              <el-table-column label="权限" width="130">
                <template #default="{ row }">
                  <el-tag :type="isWritable(row.scopes) ? 'success' : 'info'" size="small" effect="plain">
                    {{ isWritable(row.scopes) ? '读写' : '只读' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="最近使用" width="160">
                <template #default="{ row }">
                  <span class="muted">{{ row.lastUsedAt ? utcToLocal(row.lastUsedAt) : '从未使用' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="创建时间" width="160">
                <template #default="{ row }"><span class="muted">{{ utcToLocal(row.createdAt) }}</span></template>
              </el-table-column>
              <el-table-column label="操作" width="90" align="right">
                <template #default="{ row }">
                  <el-button text type="danger" size="small" @click="removeToken(row)">撤销</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane label="偏好设置" name="setting">
            <el-form :model="settingForm" label-width="120px" class="form-narrow">
              <el-form-item label="界面语言">
                <el-select v-model="settingForm.locale" style="width: 200px">
                  <el-option label="简体中文" value="zh-CN" />
                  <el-option label="English" value="en" />
                </el-select>
              </el-form-item>
              <el-form-item label="时区">
                <el-select v-model="settingForm.timezone" filterable style="width: 240px">
                  <el-option v-for="tz in timezones" :key="tz" :label="tz" :value="tz" />
                </el-select>
              </el-form-item>
              <el-form-item label="地图底图">
            <el-select v-model="settingForm.mapProvider" style="width: 260px">
              <el-option label="高德街道（免 key）" value="gaode" />
              <el-option label="高德卫星（免 key）" value="gaode-satellite" />
              <el-option label="腾讯街道（免 key）" value="tencent" />
              <el-option label="天地图（需管理员配置 key）" value="tianditu" />
            </el-select>
            <p class="muted small" style="margin: 4px 0 0">
              仅影响当前浏览器；保存后打开「地图」页生效。境内底图均来自持牌服务商。
            </p>
          </el-form-item>
          <el-form-item label="默认日志簿">
                <el-select v-model="settingForm.defaultLogbookId" clearable style="width: 280px">
                  <el-option v-for="lb in app.logbooks" :key="lb.id" :label="lb.callsign || lb.name" :value="lb.id" />
                </el-select>
              </el-form-item>
              <el-form-item label="公开 QSO 链接">
                <el-switch v-model="settingForm.publicQso" active-text="允许生成对外确认链接" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="savingSetting" @click="saveSetting">保存设置</el-button>
              </el-form-item>
            </el-form>
          </el-tab-pane>
        </el-tabs>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '@/api'
import { useAppStore } from '@/store/app'
import { useAuthStore } from '@/store/auth'
import { utcToLocal } from '@/utils/format'

const { t } = useI18n()
const app = useAppStore()
const auth = useAuthStore()

const tab = ref('base')
const info = ref({})
const tokens = ref([])
const tokenName = ref('')
const tokenRights = ref('rw')
const creatingToken = ref(false)
// Wavelog 兼容接口地址：来自 GET /meta/wavelog-api，供用户直接复制到 WLGate / N1MM
const apiMeta = ref({ siteBaseUrl: '', v1BaseUrl: '', v2BaseUrl: '', aliasBaseUrl: '' })

const savingProfile = ref(false)
const savingAddress = ref(false)
const savingPassword = ref(false)
const savingSetting = ref(false)

const profileForm = reactive({ nickname: '', email: '' })
const addressForm = reactive({ name: '', address: '', telephone: '', zipCode: '', country: '', province: '', city: '' })
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirm: '' })
const settingForm = reactive({ locale: 'zh-CN', theme: 'light', timezone: 'Asia/Shanghai', defaultLogbookId: null, publicQso: true,
  mapProvider: localStorage.getItem('gbq_map_provider') || 'gaode' })

const timezones = [
  'Asia/Shanghai', 'Asia/Taipei', 'Asia/Hong_Kong', 'Asia/Tokyo', 'Asia/Seoul',
  'UTC', 'Europe/London', 'Europe/Berlin', 'America/New_York', 'America/Los_Angeles'
]

const initials = computed(() => {
  const name = info.value.user?.nickname || info.value.user?.username || 'G'
  return name.slice(0, 1).toUpperCase()
})

onMounted(async () => {
  if (!app.logbooks.length) await app.loadLogbooks()
  await loadProfile()
  await loadTokens()
  await loadApiMeta()
})

async function loadProfile() {
  info.value = await api.get('/me')
  Object.assign(profileForm, {
    nickname: info.value.user?.nickname || '',
    email: info.value.user?.email || ''
  })
  Object.assign(addressForm, {
    name: '', address: '', telephone: '', zipCode: '', country: '', province: '', city: '',
    ...(info.value.address || {})
  })
  Object.assign(settingForm, {
    locale: 'zh-CN', theme: 'light', timezone: 'Asia/Shanghai', defaultLogbookId: null, publicQso: true,
    ...(info.value.setting || {})
  })
}

async function loadTokens() {
  tokens.value = await api.get('/me/tokens')
}

async function loadApiMeta() {
  try {
    apiMeta.value = await api.get('/meta/wavelog-api')
  } catch (e) {
    // 未配置对外域名时后端仍返回相对路径，取不到就保持空，页面会给出提示
  }
}

/** 后端 scopes 里含 write / rw / * 即可写（导入），否则是只读密钥。 */
function isWritable(scopes) {
  if (!scopes) return false
  return scopes.split(/[\s,]+/).some((s) => s === '*' || s === 'wavelog:rw' || s.endsWith(':write') || s === 'write')
}

async function copyText(text) {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch (e) {
    ElMessage.warning('浏览器拒绝了剪贴板访问，请手动选择复制')
  }
}

async function saveProfile() {
  if (!profileForm.nickname.trim()) {
    ElMessage.warning('昵称不能为空')
    return
  }
  savingProfile.value = true
  try {
    await api.put('/me', { nickname: profileForm.nickname.trim(), email: profileForm.email || null })
    ElMessage.success('资料已保存')
    await auth.fetchMe()
    await loadProfile()
  } finally {
    savingProfile.value = false
  }
}

async function saveAddress() {
  savingAddress.value = true
  try {
    await api.put('/me/address', { ...addressForm })
    ElMessage.success('地址已保存')
    await loadProfile()
  } finally {
    savingAddress.value = false
  }
}

async function savePassword() {
  if (!passwordForm.oldPassword || !passwordForm.newPassword) {
    ElMessage.warning('请填写当前密码与新密码')
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirm) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  if (passwordForm.newPassword.length < 8) {
    ElMessage.warning('新密码至少 8 位')
    return
  }
  savingPassword.value = true
  try {
    await auth.changePassword(passwordForm.oldPassword, passwordForm.newPassword)
    ElMessage.success('密码已修改')
    Object.assign(passwordForm, { oldPassword: '', newPassword: '', confirm: '' })
  } finally {
    savingPassword.value = false
  }
}

async function createToken() {
  if (!tokenName.value.trim()) {
    ElMessage.warning('请填写令牌名称')
    return
  }
  creatingToken.value = true
  try {
    const data = await api.post('/me/tokens', { name: tokenName.value.trim(), rights: tokenRights.value })
    tokenName.value = ''
    await loadTokens()
    await ElMessageBox.alert(
      `<div style="font-family:monospace;word-break:break-all;background:#f5f7fb;padding:10px;border-radius:8px">${data.token}</div>`
        + `<div style="margin-top:10px;color:#666;font-size:12px;line-height:1.6">`
        + `Wavelog 兼容接口：<code>${apiMeta.value.v1BaseUrl}</code><br>`
        + `密钥填在 JSON 的 <code>key</code> 字段（v1）或 <code>Authorization: Bearer</code>（v2）。`
        + `</div>`,
      '令牌已生成，请立即保存',
      { dangerouslyUseHTMLString: true, confirmButtonText: '我已保存' }
    )
  } finally {
    creatingToken.value = false
  }
}

async function removeToken(row) {
  await ElMessageBox.confirm(`撤销令牌「${row.name}」？使用该令牌的程序将立即失效。`, '撤销确认', { type: 'warning' })
  await api.delete(`/me/tokens/${row.id}`)
  ElMessage.success('已撤销')
  await loadTokens()
}

async function saveSetting() {
  savingSetting.value = true
  try {
    localStorage.setItem('gbq_map_provider', settingForm.mapProvider || 'gaode')
    await api.put('/me/settings', { ...settingForm })
    ElMessage.success('设置已保存')
    await loadProfile()
  } finally {
    savingSetting.value = false
  }
}
</script>

<style scoped>
.profile-grid {
  display: grid;
  grid-template-columns: 300px 1fr;
  gap: 14px;
  align-items: start;
}

.side-card {
  text-align: center;
}

.avatar-lg {
  width: 68px;
  height: 68px;
  border-radius: 50%;
  margin: 6px auto 12px;
  background: linear-gradient(135deg, #1f6feb, #0f9d94);
  color: #fff;
  font-size: 26px;
  font-weight: 700;
  display: grid;
  place-items: center;
  box-shadow: 0 10px 22px rgba(31, 111, 235, 0.28);
}

.side-name {
  margin: 0;
  font-size: 17px;
}

.side-account {
  margin: 4px 0 10px;
  font-size: 12px;
}

.side-tags {
  display: flex;
  gap: 6px;
  justify-content: center;
}

.side-list {
  display: flex;
  flex-direction: column;
  gap: 9px;
  text-align: left;
  font-size: 12.5px;
}

.side-list div {
  display: flex;
  justify-content: space-between;
  gap: 10px;
}

.side-list b {
  font-weight: 600;
  word-break: break-all;
  text-align: right;
}

.form-narrow {
  max-width: 560px;
}

.hint {
  font-size: 12.5px;
  margin: 0 0 14px;
  line-height: 1.6;
}

.token-add {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.endpoint-box {
  border: 1px solid var(--border, #e4e7ed);
  border-radius: 8px;
  padding: 10px 12px;
  margin-bottom: 14px;
  background: var(--panel-2, #fafbfd);
}

.endpoint-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 3px 0;
}

.endpoint-label {
  flex: 0 0 88px;
  color: var(--muted, #909399);
  font-size: 12px;
}

.endpoint-row code {
  flex: 1;
  font-size: 12px;
  word-break: break-all;
}

.endpoint-box .small {
  font-size: 12px;
  margin-top: 6px;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 12px;
}

@media (max-width: 1000px) {
  .profile-grid {
    grid-template-columns: 1fr;
  }
  .grid-2 {
    grid-template-columns: 1fr;
  }
  /* grid 子项默认 min-width:auto，长内容（接口地址、令牌）会把整列撑宽 */
  .profile-grid > * {
    min-width: 0;
  }
}

/* 手机竖屏：五个 tab 排不下，改为可横向滚动，别把整页撑出横向滚动条 */
@media (max-width: 620px) {
  :deep(.el-tabs__nav-wrap) {
    overflow-x: auto;
  }
  :deep(.el-tabs__nav) {
    white-space: nowrap;
  }
  :deep(.el-tabs__item) {
    padding: 0 12px;
    font-size: 13px;
  }
  :deep(.el-tabs__nav-next),
  :deep(.el-tabs__nav-prev) {
    display: none;
  }
}
</style>
