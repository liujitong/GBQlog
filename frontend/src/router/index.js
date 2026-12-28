import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/store/auth'
import api from '@/api'

const routes = [
  {
    path: '/',
    name: 'home',
    component: () => import('@/views/HomeView.vue'),
    meta: { public: true, title: '主页' }
  },
  {
    path: '/setup',
    name: 'setup',
    component: () => import('@/views/SetupView.vue'),
    meta: { public: true, title: '首次安装' }
  },
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { public: true, title: '登录' }
  },
  {
    path: '/public/qso/:token',
    name: 'public-qso',
    component: () => import('@/views/PublicQsoView.vue'),
    meta: { public: true, title: '通联确认' }
  },
  {
    path: '/public/card/:token',
    name: 'public-card',
    component: () => import('@/views/PublicCardView.vue'),
    meta: { public: true, title: 'QSL 卡片签收' }
  },
  {
    // 卡片签收是独立的第二步：确认通联与签收卡片各一个链接，互不影响
    path: '/public/qso/:token/card',
    name: 'public-qso-card',
    component: () => import('@/views/PublicQsoView.vue'),
    meta: { public: true, title: '卡片签收' }
  },
  {
    // 老版本印在卡片上的二维码路径，仍指向签收页
    path: '/public/sign/:token',
    name: 'public-sign',
    component: () => import('@/views/PublicQsoView.vue'),
    meta: { public: true, title: '卡片签收' }
  },
  {
    path: '/public/log/:id?',
    name: 'public-log',
    component: () => import('@/views/PublicLogView.vue'),
    meta: { public: true, title: '公开通联日志' }
  },
  {
    path: '/',
    component: () => import('@/layouts/AppLayout.vue'),
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/DashboardView.vue'),
        meta: { title: '仪表盘' }
      },
      {
        path: 'qso',
        name: 'qso',
        component: () => import('@/views/QsoListView.vue'),
        meta: { title: '通联日志' }
      },
      {
        path: 'logbooks',
        name: 'logbooks',
        component: () => import('@/views/LogbooksView.vue'),
        meta: { title: '日志簿' }
      },
      {
        path: 'stats',
        name: 'stats',
        component: () => import('@/views/StatsView.vue'),
        meta: { title: '统计分析' }
      },
      {
        path: 'map',
        name: 'map',
        component: () => import('@/views/MapView.vue'),
        meta: { title: '地图' }
      },
      {
        path: 'globe',
        name: 'globe',
        component: () => import('@/views/GlobeView.vue'),
        meta: { title: '地球视角' }
      },
      {
        path: 'lab',
        name: 'lab',
        component: () => import('@/views/LabView.vue'),
        meta: { title: '通联实验室' }
      },
      {
        path: 'resources',
        name: 'resources',
        component: () => import('@/views/ResourcesView.vue'),
        meta: { title: '台站与资源' }
      },
      {
        path: 'qsl',
        name: 'qsl',
        component: () => import('@/views/QslView.vue'),
        meta: { title: 'QSL 卡片' }
      },
      {
        path: 'qsl-email',
        name: 'qsl-email',
        component: () => import('@/views/QslEmailView.vue'),
        meta: { title: '邮件发送电子 QSL' }
      },
      {
        path: 'lotw',
        name: 'lotw',
        component: () => import('@/views/LotwView.vue'),
        meta: { title: 'LoTW 同步' }
      },
      {
        path: 'wavelog-compat',
        name: 'wavelog',
        component: () => import('@/views/WavelogView.vue'),
        meta: { title: 'Wavelog 兼容' }
      },
      {
        path: 'import-export',
        name: 'import-export',
        component: () => import('@/views/ImportExportView.vue'),
        meta: { title: '导入/导出' }
      },
      {
        path: 'profile',
        name: 'profile',
        component: () => import('@/views/ProfileView.vue'),
        meta: { title: '个人中心' }
      },
      {
        path: 'admin',
        name: 'admin',
        component: () => import('@/views/AdminView.vue'),
        meta: { title: '系统管理', admin: true }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/NotFoundView.vue'),
    meta: { public: true }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

// 首次安装状态：拿到一次就缓存；探测失败按已初始化处理，避免后端不可用时整个前端被卡在向导。
let setupState = null
async function setupStatus() {
  if (!setupState) {
    try {
      setupState = await api.get('/setup/status')
    } catch (e) {
      setupState = { initialized: true }
    }
  }
  return setupState
}

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.name === 'setup') {
    const status = await setupStatus()
    return status?.initialized ? { path: '/login' } : true
  }
  if (to.meta.public) {
    return true
  }
  const status = await setupStatus()
  if (!status?.initialized) {
    return { path: '/setup' }
  }
  if (!auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (!auth.user) {
    try {
      await auth.fetchMe()
    } catch (e) {
      auth.logout()
      return { path: '/login' }
    }
  }
  if (to.meta.admin && !auth.isAdmin) {
    return { path: '/dashboard' }
  }
  return true
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} · GBQlog` : 'GBQlog'
})

export default router
