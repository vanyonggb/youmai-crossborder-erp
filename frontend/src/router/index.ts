import { createRouter, createWebHistory } from 'vue-router'
import AuthPortalView from '../views/AuthPortalView.vue'
import MainLayout from '../layout/MainLayout.vue'
import DashboardView from '../views/DashboardView.vue'
import BiDashboardView from '../views/BiDashboardView.vue'
import ScmView from '../views/ScmView.vue'
import ReplenishmentView from '../views/ReplenishmentView.vue'
import ChannelView from '../views/ChannelView.vue'
import InventoryView from '../views/InventoryView.vue'
import OmsView from '../views/OmsView.vue'
import RmaView from '../views/RmaView.vue'
import FmsView from '../views/FmsView.vue'
import AiAssistantView from '../views/AiAssistantView.vue'
import AuditLogView from '../views/AuditLogView.vue'
import { useUserStore } from '../stores/userStore'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: AuthPortalView,
      meta: { public: true, mode: 'login' }
    },
    {
      path: '/register',
      name: 'register',
      component: AuthPortalView,
      meta: { public: true, mode: 'register' }
    },
    {
      path: '/',
      component: MainLayout,
      children: [
        { path: '', name: 'dashboard', component: DashboardView, meta: { title: '跨境经营总览' } },
        { path: 'bi', name: 'bi', component: BiDashboardView, meta: { title: 'BI 经营分析大屏' } },
        { path: 'scm', name: 'scm', component: ScmView, meta: { title: '采购与头程入库' } },
        { path: 'replenishment', name: 'replenishment', component: ReplenishmentView, meta: { title: '智能补货预测' } },
        { path: 'channel', name: 'channel', component: ChannelView, meta: { title: '多平台渠道与授权' } },
        { path: 'inventory', name: 'inventory', component: InventoryView, meta: { title: '海外仓共享库存' } },
        { path: 'oms', name: 'oms', component: OmsView, meta: { title: '跨境订单与履约' } },
        { path: 'rma', name: 'rma', component: RmaView, meta: { title: '跨境售后退货 RMA' } },
        { path: 'fms', name: 'fms', component: FmsView, meta: { title: '多币种财务对账' } },
        { path: 'ai', name: 'ai', component: AiAssistantView, meta: { title: 'AI 跨境业务助手' } },
        { path: 'audit', name: 'audit', component: AuditLogView, meta: { title: '全局操作审计中心' } }
      ]
    }
  ]
})

router.beforeEach(async (to) => {
  const userStore = useUserStore()
  if (to.meta?.public) {
    if (userStore.isLoggedIn && (to.path === '/login' || to.path === '/register')) {
      return '/'
    }
    return true
  }
  if (!userStore.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (!userStore.currentUser) {
    const me = await userStore.fetchMe()
    if (!me) {
      return '/login'
    }
  }
  return true
})

export default router
