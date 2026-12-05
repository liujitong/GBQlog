<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">Wavelog 兼容</h2>
        <p class="page-sub">
          第三方工具（WLGate、WSJT-X 插件、N1MM 等）可以把 GBQlog 当作 Wavelog 使用。
          令牌在个人中心的「接口令牌」里创建。
        </p>
      </div>
      <el-button type="primary" @click="$router.push('/profile')">管理 API 令牌</el-button>
    </div>

    <div class="panel panel-pad" v-loading="loading">
      <h3 class="section-title">接口地址</h3>
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="站点根地址">
          <span class="mono">{{ meta.siteBaseUrl }}</span>
          <el-button text size="small" @click="copy(meta.siteBaseUrl)">复制</el-button>
        </el-descriptions-item>
        <el-descriptions-item label="Wavelog v1">
          <span class="mono">{{ meta.v1BaseUrl }}</span>
          <el-button text size="small" @click="copy(meta.v1BaseUrl)">复制</el-button>
        </el-descriptions-item>
        <el-descriptions-item label="Wavelog v2">
          <span class="mono">{{ meta.v2BaseUrl }}</span>
          <el-button text size="small" @click="copy(meta.v2BaseUrl)">复制</el-button>
        </el-descriptions-item>
      </el-descriptions>
      <el-alert type="info" :closable="false" show-icon style="margin-top: 12px"
        title="客户端会自动追加 /index.php/api 或 /index.php/api/v2 时，请填「站点根地址」；只填 API 基址时再使用 v1/v2 地址。" />

      <h3 class="section-title" style="margin-top: 24px">兼容端点</h3>
      <el-table :data="rows" size="small" style="width: 100%">
        <el-table-column prop="method" label="方法" width="90" />
        <el-table-column prop="path" label="路径" min-width="360" />
        <el-table-column prop="desc" label="说明" min-width="220" />
      </el-table>

      <h3 class="section-title" style="margin-top: 24px">说明</h3>
      <ul class="notes">
        <li>认证头：<span class="mono">Authorization: Bearer &lt;令牌&gt;</span>，也接受 <span class="mono">X-API-Key</span>。</li>
        <li>v2 的 token 端点支持 GET 与 POST；返回当前令牌的作用域和归属。</li>
        <li>v1 兼容 WLGate 的 <span class="mono">/index.php/api/qso</span> 导入与增量导出。</li>
      </ul>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import api from '@/api'

const loading = ref(false)
const meta = ref({ siteBaseUrl: '', v1BaseUrl: '', v2BaseUrl: '' })
const rows = [
  { method: 'GET', path: '/api/v2/token', desc: '当前令牌元数据（whoami）' },
  { method: 'POST', path: '/api/v2/token', desc: '兼容部分客户端保存配置时调用' },
  { method: 'GET', path: '/api/v2/qso', desc: 'QSO 列表 / ADIF 导出' },
  { method: 'POST', path: '/api/v2/qso', desc: '新增 QSO' },
  { method: 'GET', path: '/api/v2/qso/{id}', desc: '单条 QSO' },
  { method: 'DELETE', path: '/api/v2/qso/{id}', desc: '删除 QSO' },
  { method: 'POST', path: '/index.php/api/qso', desc: 'v1 ADIF 导入（WLGate）' },
  { method: 'POST', path: '/index.php/api/get_contacts_adif', desc: 'v1 增量导出' },
  { method: 'GET', path: '/index.php/api/station_info/{key}', desc: 'v1 台站列表' },
  { method: 'GET', path: '/index.php/api/statistics/{key}', desc: 'v1 统计' }
]

async function copy(text) {
  await navigator.clipboard.writeText(text)
  ElMessage.success('已复制')
}

onMounted(async () => {
  loading.value = true
  try {
    meta.value = await api.get('/meta/wavelog-api')
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.notes { margin: 0; padding-left: 20px; line-height: 1.9; color: #475569; }
.notes .mono { font-size: 12px; }
</style>