import { createRouter, createWebHistory } from 'vue-router'
import { isLoggedIn } from '@shortlink/ui/auth'
import LoginView from './views/LoginView.vue'
import RegisterView from './views/RegisterView.vue'
import LinkListView from './views/LinkListView.vue'
import LinkCreateView from './views/LinkCreateView.vue'
import LinkDetailView from './views/LinkDetailView.vue'
import LinkRestoreView from './views/LinkRestoreView.vue'
import VipPlansView from './views/VipPlansView.vue'
import VipPayView from './views/VipPayView.vue'
import OrderListView from './views/OrderListView.vue'
import SettingsView from './views/SettingsView.vue'
import RedirectErrorView from './views/RedirectErrorView.vue'

const routes = [
  { path: '/', redirect: '/links' },
  { path: '/login', name: 'login', component: LoginView, meta: { public: true, bare: true, title: '登录' } },
  { path: '/register', name: 'register', component: RegisterView, meta: { public: true, bare: true, title: '注册' } },
  { path: '/links', name: 'link-list', component: LinkListView, meta: { title: '我的短链' } },
  { path: '/links/create', name: 'link-create', component: LinkCreateView, meta: { title: '创建短链' } },
  { path: '/links/restore', name: 'link-restore', component: LinkRestoreView, meta: { title: '恢复短链' } },
  // 放在 /links/:id 之前，避免 restorable / create 被解析成 id
  { path: '/links/:id', name: 'link-detail', component: LinkDetailView, meta: { title: '短链详情' } },
  { path: '/vip', name: 'vip-plans', component: VipPlansView, meta: { title: 'VIP 会员' } },
  { path: '/vip/pay', name: 'vip-pay', component: VipPayView, meta: { title: '收银台' } },
  { path: '/orders', name: 'orders', component: OrderListView, meta: { title: '我的订单' } },
  { path: '/settings', name: 'settings', component: SettingsView, meta: { title: '个人设置' } },
  // 访问者侧 410 / 404 / 429 展示页（原型 redirect-error.html，公开访问）
  { path: '/error', name: 'redirect-error', component: RedirectErrorView, meta: { public: true, bare: true, title: '链接无法访问' } },
  { path: '/:pathMatch(.*)*', redirect: '/links' }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: function () {
    return { top: 0 }
  }
})

// 路由守卫只负责前端导航控制；真正鉴权由后端接口承担（开发规范 2.8）
router.beforeEach(function (to) {
  const loggedIn = isLoggedIn()
  if (!to.meta.public && !loggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if ((to.path === '/login' || to.path === '/register') && loggedIn) {
    return { path: '/links' }
  }
  return true
})

router.afterEach(function (to) {
  document.title = (to.meta.title ? to.meta.title + ' · ' : '') + '短链服务'
})

export default router
