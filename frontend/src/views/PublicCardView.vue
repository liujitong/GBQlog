<template>
  <div class="public-page">
    <div class="public-card">
      <header class="head">
        <div>
          <h1>QSL 卡片签收</h1>
          <p class="muted">使用卡片编号 {{ card.qslNo || '—' }} 签收，不需要登录</p>
        </div>
      </header>

      <el-skeleton v-if="loading" :rows="3" animated />

      <el-result v-else-if="error" icon="error" title="链接无效或已过期" :sub-title="error">
        <template #extra><el-button @click="load">重试</el-button></template>
      </el-result>

      <template v-else>
        <section class="block">
          <div class="row"><span class="muted">卡片编号</span><b class="mono">{{ card.qslNo }}</b></div>
          <div class="row"><span class="muted">收件呼号</span><b class="mono">{{ card.contactCallsign || '—' }}</b></div>
          <div class="row"><span class="muted">发卡台站</span><b class="mono">{{ card.stationCallsign || '—' }}</b></div>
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
          <el-form-item label="收卡方式">
            <el-input v-if="card.qslVia" :model-value="viaText(card.qslVia)" disabled />
            <el-select v-else v-model="form.qslVia" placeholder="选择收卡方式" style="width: 100%">
              <el-option label="卡片局 (Bureau)" value="B" />
              <el-option label="直邮 (Direct)" value="D" />
              <el-option label="电子 (Electronic)" value="E" />
              <el-option label="管理员 (Manager)" value="M" />
            </el-select>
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
import { onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { CircleCheckFilled } from '@element-plus/icons-vue'
import api from '@/api'

const route = useRoute()
const loading = ref(true)
const error = ref('')
const saving = ref(false)
const card = ref({})
const form = reactive({ callsign: '', qslVia: '', note: '' })

const viaText = (v) => ({ B: '卡片局', D: '直邮', H: '面交', E: '电子', M: '管理员' }[v] || v)

onMounted(load)

async function load() {
  loading.value = true
  error.value = ''
  try {
    card.value = await api.get(`/public/card/${route.params.token}`)
    form.callsign = card.value.contactCallsign || ''
    form.qslVia = card.value.qslVia || ''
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
  if (!card.value.qslVia && !form.qslVia) {
    ElMessage.warning('请选择收卡方式')
    return
  }
  saving.value = true
  try {
    await api.post(`/public/card/${route.params.token}/sign`, {
      callsign: form.callsign.trim(),
      qslVia: card.value.qslVia || form.qslVia,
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
.public-page { min-height: 100vh; display: flex; align-items: flex-start; justify-content: center; padding: 48px 16px; background: #f1f5f9; }
.public-card { width: min(680px, 100%); background: #fff; border: 1px solid #e2e8f0; border-radius: 16px; padding: 28px; box-shadow: 0 10px 30px rgba(15, 23, 42, .06); }
.head h1 { margin: 0 0 4px; font-size: 22px; }
.block { border: 1px solid #e2e8f0; border-radius: 12px; padding: 14px 16px; margin: 18px 0; }
.row { display: flex; justify-content: space-between; gap: 16px; padding: 5px 0; }
.done { display: flex; gap: 12px; align-items: center; margin-top: 16px; color: #15803d; }
.done .el-icon { font-size: 30px; }
.sign-form { margin-top: 16px; }
</style>