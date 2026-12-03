import { createRouter, createWebHistory } from 'vue-router'
import { isLoggedIn } from '@shortlink/ui/auth'
import AdminLogin from './views/AdminLogin.vue'
import AdminDashboard from './views/AdminDashboard.vue'
import AdminUsers from './views/AdminUsers.vue'
import AdminUserDetail from './views/AdminUserDetail.vue'
import AdminOrders from './views/AdminOrders.vue'
import AdminLinks from './views/AdminLinks.vue'

const routes = [
  {
    path: '/admin/login',
    name: 'admin-login',
    component: AdminLogin,
    meta: { public: true, title: '管理员登录' }
  },
  { path: '/', redirect: '/admin/dashboard' },
  { path: '/admin', redirect: '/admin/dashboard' },
  {
    path: '/admin/dashboard',
    name: 'admin-dashboard',
    component: AdminDashboard,
    meta: { title: '概览' }
  },
  {
    path: '/admin/users',
    name: 'admin-users',
    component: AdminUsers,
    meta: { title: '用户管理' }
  },
  {
    path: '/admin/users/:id',
    name: 'admin-user-detail',
    component: AdminUserDetail,
    meta: { title: '用户详情', activeMenu: '/admin/users' }
  },
  {
    path: '/admin/orders',
    name: 'admin-orders',
    component: AdminOrders,
    meta: { title: '订单查询' }
  },
  {
    path: '/admin/links',
    name: 'admin-links',
    component: AdminLinks,
    meta: { title: '短链监管', readonly: true }
  },
  { path: '/:pathMatch(.*)*', redirect: '/admin/dashboard' }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

/**
 * 路由守卫只负责前端导航；真正的身份与权限校验仍由后端接口执行。
 */
router.beforeEach((to) => {
  const loggedIn = isLoggedIn()
  if (to.meta.public) {
    if (loggedIn && to.name === 'admin-login') return { path: '/admin/dashboard' }
    return true
  }
  if (!loggedIn) {
    return { path: '/admin/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
