<template>
  <div class="login-page">
    <section class="hero">
      <div class="hero-inner">
        <div class="logo-row">
          <div class="logo-mark"><img src="/favicon.svg" alt="GBQlog" /></div>
          <div>
            <strong>GBQlog</strong>
            <span>Amateur Radio Logbook</span>
          </div>
        </div>
        <h1>让每一次通联<br />都有迹可循</h1>
        <p class="lead">
          面向个人与多操作员台站的通联日志管理系统：ADIF 全程兼容、QSL 卡片闭环、
          DXCC 与波段统计、公开确认链接，一条 QSO 从记录到确认都在这里完成。
        </p>
        <ul class="features">
          <li><el-icon><CircleCheck /></el-icon> 多操作员 / 多台站 / 多日志簿，权限分级</li>
          <li><el-icon><CircleCheck /></el-icon> ADIF 3.1.4 导入导出，兼容 WSJT-X / N1MM / QLog</li>
          <li><el-icon><CircleCheck /></el-icon> 老版本数据库一键迁移，数据不丢</li>
          <li><el-icon><CircleCheck /></el-icon> 开箱即用，支持自动升级</li>
        </ul>
      </div>
      <div class="hero-foot">GBQlog · Amateur Radio Logbook · © 2026 GBQlog contributors<span v-if="version"> · v{{ version }}</span></div>
    </section>

    <section class="form-side">
      <div class="form-card">
        <h2>{{ tab === 'login' ? t('auth.loginTitle') : t('auth.registerTitle') }}</h2>
        <p class="sub">{{ t('auth.welcome') }}</p>

        <el-tabs v-model="tab" class="auth-tabs">
          <el-tab-pane :label="t('auth.login')" name="login">
            <el-form :model="loginForm" label-position="top" @submit.prevent="doLogin">
              <el-form-item :label="t('auth.username')">
                <el-input v-model="loginForm.username" size="large" autocomplete="username" placeholder="N0CALL" />
              </el-form-item>
              <el-form-item :label="t('auth.password')">
                <el-input v-model="loginForm.password" type="password" show-password size="large"
                          autocomplete="current-password" @keyup.enter="doLogin" />
              </el-form-item>
              <el-button type="primary" size="large" class="submit" :loading="loading" @click="doLogin">
                {{ t('auth.login') }}
              </el-button>
            </el-form>
          </el-tab-pane>

          <el-tab-pane :label="t('auth.register')" name="register">
            <el-form :model="registerForm" label-position="top" @submit.prevent="doRegister">
              <div class="two-col">
                <el-form-item :label="t('auth.username')">
                  <el-input v-model="registerForm.username" size="large" placeholder="字母数字，3-32 位" />
                </el-form-item>
                <el-form-item :label="t('auth.nickname')">
                  <el-input v-model="registerForm.nickname" size="large" placeholder="显示名称" />
                </el-form-item>
              </div>
              <el-form-item :label="t('auth.email')">
                <el-input v-model="registerForm.email" size="large" placeholder="用于找回密码与通联确认" />
              </el-form-item>
              <el-form-item v-if="emailVerification" :label="t('auth.code')">
                <div class="code-row">
                  <el-input v-model="registerForm.code" size="large" maxlength="6" />
                  <el-button size="large" :disabled="countdown > 0" @click="sendCode">
                    {{ countdown > 0 ? `${countdown}s` : t('auth.sendCode') }}
                  </el-button>
                </div>
              </el-form-item>
              <el-form-item :label="t('auth.password')">
                <el-input v-model="registerForm.password" type="password" show-password size="large"
                          placeholder="至少 8 位" />
              </el-form-item>
              <el-button type="primary" size="large" class="submit" :loading="loading" @click="doRegister">
                {{ t('auth.register') }}
              </el-button>
            </el-form>
          </el-tab-pane>
        </el-tabs>

        <p class="hint">忘记密码请联系系统管理员重置。</p>
      </div>
    </section>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import api from '@/api'
import { useAuthStore } from '@/store/auth'

const { t, locale } = useI18n()
const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const tab = ref('login')
const loading = ref(false)
const emailVerification = ref(false)
const version = ref('1.0.0')
const countdown = ref(0)
const loginForm = reactive({ username: '', password: '' })
const registerForm = reactive({ username: '', nickname: '', email: '', password: '', code: '' })

onMounted(async () => {
  try {
    const config = await api.get('/meta/config')
    emailVerification.value = !!config.emailVerification
    version.value = config.version || '1.0.0'
  } catch (e) {
    /* ignore */
  }
})

async function doLogin() {
  if (!loginForm.username || !loginForm.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    await auth.login(loginForm.username.trim(), loginForm.password)
    ElMessage.success('登录成功')
    router.push(route.query.redirect || '/dashboard')
  } finally {
    loading.value = false
  }
}

async function doRegister() {
  if (!registerForm.username || !registerForm.password || !registerForm.nickname) {
    ElMessage.warning('请填写用户名、昵称和密码')
    return
  }
  if (emailVerification.value && !registerForm.code) {
    ElMessage.warning('请输入邮箱验证码')
    return
  }
  loading.value = true
  try {
    await auth.register(registerForm)
    ElMessage.success('注册成功，欢迎使用 GBQlog')
    router.push('/dashboard')
  } finally {
    loading.value = false
  }
}

async function sendCode() {
  if (!registerForm.email) {
    ElMessage.warning('请先填写邮箱')
    return
  }
  const result = await api.post('/auth/email-code', { email: registerForm.email, purpose: 'REGISTER', lang: locale.value.startsWith('en') ? 'en' : 'zh' })
  if (result?.devCode) {
    ElMessage.success(`开发模式验证码：${result.devCode}`)
    registerForm.code = result.devCode
  } else {
    ElMessage.success('验证码已发送')
  }
  countdown.value = 60
  const timer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) clearInterval(timer)
  }, 1000)
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: grid;
  grid-template-columns: 1.08fr 0.92fr;
}

.hero {
  background: linear-gradient(155deg, #0d1b2f 0%, #123a5c 52%, #0f766e 100%);
  color: #fff;
  padding: 56px 62px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  position: relative;
  overflow: hidden;
}

.hero::before {
  content: '';
  position: absolute;
  width: 480px;
  height: 480px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.12);
  right: -140px;
  top: -120px;
}

.hero::after {
  content: '';
  position: absolute;
  width: 320px;
  height: 320px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.1);
  right: -40px;
  bottom: -120px;
}

.hero-inner {
  position: relative;
  z-index: 1;
  max-width: 520px;
}

.logo-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 64px;
}

.logo-mark {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  background: rgba(234, 247, 253, 0.96);
  border: 1px solid rgba(255, 255, 255, 0.34);
  display: grid;
  place-items: center;
  padding: 5px;
  box-sizing: border-box;
}
.logo-mark img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  display: block;
}

.logo-row strong {
  display: block;
  font-size: 18px;
}

.logo-row span {
  font-size: 11px;
  opacity: 0.7;
}

h1 {
  font-size: 44px;
  line-height: 1.16;
  font-weight: 750;
  letter-spacing: -0.03em;
  margin: 0 0 18px;
}

.lead {
  font-size: 14.5px;
  line-height: 1.75;
  color: rgba(255, 255, 255, 0.72);
  margin: 0 0 32px;
}

.features {
  list-style: none;
  padding: 0;
  margin: 0;
  display: grid;
  gap: 13px;
}

.features li {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13.5px;
  color: rgba(255, 255, 255, 0.86);
}

.features .el-icon {
  color: #5eead4;
}

.hero-foot {
  position: relative;
  z-index: 1;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.5);
}

.form-side {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px;
  background: var(--bg);
}

.form-card {
  width: 100%;
  max-width: 420px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: 18px;
  padding: 34px 34px 26px;
  box-shadow: 0 24px 60px rgba(20, 40, 80, 0.1);
}

h2 {
  margin: 0 0 6px;
  font-size: 24px;
  letter-spacing: -0.02em;
}

.sub {
  margin: 0 0 18px;
  color: var(--muted);
  font-size: 13px;
}

.auth-tabs :deep(.el-tabs__header) {
  margin-bottom: 18px;
}

.submit {
  width: 100%;
  margin-top: 6px;
  height: 44px;
  font-weight: 600;
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.code-row {
  display: flex;
  gap: 8px;
  width: 100%;
}

.hint {
  margin: 18px 0 0;
  font-size: 11.5px;
  line-height: 1.6;
  color: var(--muted);
}

@media (max-width: 980px) {
  .login-page {
    grid-template-columns: 1fr;
  }
  .hero {
    display: none;
  }
}
</style>
