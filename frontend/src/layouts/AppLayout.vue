<template>
  <div class="layout" :class="{ collapsed }">
    <aside class="sidebar">
      <div class="brand" @click="$router.push('/dashboard')">
        <div class="brand-mark" :class="{ 'brand-has-icon': siteBrand.icon }">
          <img v-if="siteBrand.icon" :src="siteBrand.icon" alt="" />
          <template v-else>{{ (siteBrand.name || 'G').slice(0, 1) }}</template>
        </div>
        <div v-show="!collapsed" class="brand-text">
          <strong>{{ siteBrand.name || 'GBQlog' }}</strong>
          <span>{{ siteBrand.brandSubtitle || 'Amateur Radio Logbook' }}</span>
        </div>
      </div>

      <el-menu :default-active="activePath" :collapse="collapsed" router class="nav-menu">
        <el-menu-item index="/dashboard">
          <el-icon><Odometer /></el-icon>
          <template #title>{{ t('nav.dashboard') }}</template>
        </el-menu-item>
        <el-menu-item index="/qso">
          <el-icon><List /></el-icon>
          <template #title>{{ t('nav.qso') }}</template>
        </el-menu-item>
        <el-menu-item index="/logbooks">
          <el-icon><Collection /></el-icon>
          <template #title>{{ t('nav.logbooks') }}</template>
        </el-menu-item>
        <el-menu-item index="/resources">
          <el-icon><OfficeBuilding /></el-icon>
          <template #title>{{ t('nav.resources') }}</template>
        </el-menu-item>
        <el-sub-menu index="stats">
          <template #title>
            <el-icon><DataAnalysis /></el-icon>
            <span>{{ t('nav.stats') }}</span>
          </template>
          <el-menu-item index="/stats">通联概览</el-menu-item>
          <el-menu-item index="/map">地图视角</el-menu-item>
          <el-menu-item index="/globe">地球视角</el-menu-item>
        </el-sub-menu>
        <el-sub-menu index="qsl">
          <template #title>
            <el-icon><Postcard /></el-icon>
            <span>{{ t('nav.qsl') }}</span>
          </template>
          <el-menu-item index="/qsl">QSL 收发管理</el-menu-item>
          <el-menu-item index="/qsl-email">邮件发送电子 QSL</el-menu-item>
        </el-sub-menu>
        <el-sub-menu index="third-party">
          <template #title>
            <el-icon><Link /></el-icon>
            <span>第三方数据管理</span>
          </template>
          <el-menu-item v-if="auth.isAdmin || app.canManage" index="/lotw">LoTW 同步</el-menu-item>
          <el-menu-item index="/wavelog-compat">Wavelog 兼容</el-menu-item>
          <el-menu-item index="/qrz" disabled>QRZ（即将支持）</el-menu-item>
        </el-sub-menu>
        <el-menu-item index="/profile">
          <el-icon><User /></el-icon>
          <template #title>{{ t('nav.profile') }}</template>
        </el-menu-item>
        <el-menu-item v-if="auth.isAdmin" index="/admin">
          <el-icon><Setting /></el-icon>
          <template #title>{{ t('nav.admin') }}</template>
        </el-menu-item>
      </el-menu>

      <div class="sidebar-foot" v-show="!collapsed">
        <a class="author-link" href="https://github.com/liujitong" target="_blank" rel="noopener">
          作者刘纪彤（BG2GBQ）
        </a>
        <span class="dot"></span>
        <span>v{{ app.meta?.version || '1.0.0' }}</span>
      </div>
    </aside>

    <div class="body">
      <header class="topbar">
        <div class="left">
          <el-button text class="collapse-btn" @click="collapsed = !collapsed">
            <el-icon :size="18"><Fold v-if="!collapsed" /><Expand v-else /></el-icon>
          </el-button>
          <h1 class="top-title">{{ pageTitle }}</h1>
        </div>

        <div class="right">
          <el-select
            v-if="app.logbooks.length"
            :model-value="app.currentLogbook?.id"
            class="logbook-select"
            size="default"
            @change="changeLogbook"
          >
            <template #prefix><el-icon><Notebook /></el-icon></template>
            <el-option v-for="lb in app.logbooks" :key="lb.id" :value="lb.id"
                       :label="lb.name" />
          </el-select>

          <el-dropdown trigger="click" @command="onLang">
            <el-button text class="lang-btn">
              <el-icon><Switch /></el-icon>
              <span>{{ locale === 'en' ? 'EN' : '中文' }}</span>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="zh-CN">简体中文</el-dropdown-item>
                <el-dropdown-item command="en">English</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <el-dropdown trigger="click" @command="onUserCommand">
            <div class="user-chip">
              <div class="avatar">{{ initials }}</div>
              <div class="user-meta">
                <strong>{{ auth.user?.nickname || auth.user?.username }}</strong>
                <span>{{ auth.roleLabel }}</span>
              </div>
              <el-icon><ArrowDown /></el-icon>
            </div>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">个人中心</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="content">
        <el-alert
          v-if="auth.isVisitor && !app.loading && !app.logbooks.length"
          type="warning" :closable="false" show-icon
          title="账号等待管理员审批"
          description="公开查询、签收、确认仍可使用；管理员审批并授权日志簿后即可进入后台。"
          style="margin-bottom: 16px"
        />
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </main>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessageBox } from 'element-plus'
import { useAppStore } from '@/store/app'
import { useAuthStore } from '@/store/auth'
import api from '@/api'
import { applySiteFavicon } from '@/utils/favicon'

const app = useAppStore()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const { t, locale } = useI18n()
const collapsed = ref(window.innerWidth < 1100)
const siteBrand = ref({ name: 'GBQlog', brandSubtitle: 'Amateur Radio Logbook', icon: '' })

const activePath = computed(() => route.path)
const titleKeys = {
  dashboard: 'nav.dashboard',
  qso: 'nav.qso',
  logbooks: 'nav.logbooks',
  resources: 'nav.resources',
  stats: 'nav.stats',
  qsl: 'nav.qsl',
  profile: 'nav.profile',
  admin: 'nav.admin'
}
const pageTitle = computed(() => (titleKeys[route.name] ? t(titleKeys[route.name]) : route.meta.title || 'GBQlog'))
const initials = computed(() => {
  const name = auth.user?.nickname || auth.user?.username || 'G'
  return name.slice(0, 1).toUpperCase()
})

onMounted(async () => {
  try {
    await Promise.all([app.loadMeta(), app.loadLogbooks(), auth.fetchMe().catch(() => null)])
    siteBrand.value = { ...siteBrand.value, ...(await api.get('/meta/site').catch(() => ({}))) }
    applySiteFavicon(siteBrand.value.icon)
  } catch (e) {
    /* 错误已由拦截器提示 */
  }
})

function changeLogbook(id) {
  app.selectLogbook(id)
  router.go(0)
}

function onLang(lang) {
  locale.value = lang
  localStorage.setItem('gbq_locale', lang)
}

async function onUserCommand(cmd) {
  if (cmd === 'profile') {
    router.push('/profile')
    return
  }
  await ElMessageBox.confirm('确定退出登录吗？', '提示', { type: 'warning' })
  auth.logout()
  router.push('/login')
}
</script>

<style scoped>
.layout {
  display: flex;
  min-height: 100vh;
}

.sidebar {
  width: 232px;
  flex-shrink: 0;
  background: var(--panel);
  border-right: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  position: sticky;
  top: 0;
  height: 100vh;
  transition: width 0.18s ease;
  z-index: 10;
}

.layout.collapsed .sidebar {
  width: 68px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 18px 16px 14px;
  cursor: pointer;
}

.brand-mark img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 11px;
}
.brand-mark {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: linear-gradient(135deg, #1f6feb, #0f9d94);
  color: #fff;
  font-weight: 800;
  font-size: 18px;
  display: grid;
  place-items: center;
  flex-shrink: 0;
  box-shadow: 0 6px 14px rgba(31, 111, 235, 0.28);
}
.brand-mark.brand-has-icon {
  background: transparent;
  box-shadow: none;
  border-radius: 0;
}
.brand-mark.brand-has-icon img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  border-radius: 9px;
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
  overflow: hidden;
}

.brand-text strong {
  font-size: 17px;
  letter-spacing: -0.02em;
}

.brand-text span {
  font-size: 10.5px;
  color: var(--muted);
  white-space: nowrap;
}

.nav-menu {
  border-right: none;
  padding: 6px 8px;
  flex: 1;
  overflow-y: auto;
  --el-menu-item-height: 46px;
  --el-menu-bg-color: transparent;
  --el-menu-hover-bg-color: #f2f6fd;
  --el-menu-active-color: var(--primary);
}

.nav-menu :deep(.el-menu-item) {
  border-radius: 10px;
  margin-bottom: 4px;
  font-weight: 500;
}

.nav-menu :deep(.el-menu-item.is-active) {
  background: var(--primary-soft);
  font-weight: 650;
}

.author-link {
  color: inherit;
  text-decoration: none;
}
.author-link:hover {
  color: var(--primary);
}
.sidebar-foot {
  padding: 14px 18px;
  color: var(--muted);
  font-size: 11.5px;
  display: flex;
  align-items: center;
  gap: 8px;
  border-top: 1px solid var(--line);
}

.dot {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: var(--muted);
}

.body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.topbar {
  height: 64px;
  background: rgba(255, 255, 255, 0.86);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--line);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px 0 10px;
  position: sticky;
  top: 0;
  z-index: 9;
}

.left {
  display: flex;
  align-items: center;
  gap: 4px;
}

.collapse-btn {
  color: var(--muted);
}

.top-title {
  font-size: 16px;
  font-weight: 650;
  margin: 0;
  letter-spacing: -0.01em;
}

.right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.logbook-select {
  width: 268px;
}

.lang-btn {
  color: var(--muted);
  gap: 4px;
}

.user-chip {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 5px 8px 5px 5px;
  border-radius: 999px;
  cursor: pointer;
  border: 1px solid transparent;
}

.user-chip:hover {
  background: var(--panel-soft);
  border-color: var(--line);
}

.avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 700;
  display: grid;
  place-items: center;
}

.user-meta {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}

.user-meta strong {
  font-size: 13px;
}

.user-meta span {
  font-size: 11px;
  color: var(--muted);
}

.content {
  flex: 1;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.14s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

@media (max-width: 900px) {
  .sidebar {
    position: fixed;
    left: 0;
    bottom: 0;
  }
  .layout.collapsed .sidebar {
    width: 0;
    border: none;
    overflow: hidden;
  }
  .logbook-select {
    width: 180px;
  }
  .user-meta {
    display: none;
  }
  .content {
    margin-left: 0;
  }
}

/* 手机竖屏（<620px）：顶栏放不下日志簿下拉，收到「日志簿」页切换，
   标题与用户区一起压缩，保证 390px 宽度下没有横向滚动 */
@media (max-width: 620px) {
  .topbar {
    padding: 0 10px;
    gap: 6px;
  }
  .left {
    min-width: 0;
    gap: 4px;
  }
  .top-title {
    font-size: 15px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .right {
    gap: 4px;
    flex-shrink: 0;
  }
  .logbook-select {
    display: none;
  }
  .user-chip {
    padding: 4px;
  }
}
</style>
