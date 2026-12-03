<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { clearAdminSession, getAdminEmail } from './api'

const route = useRoute()
const router = useRouter()

const adminEmail = ref(getAdminEmail())
const THEME_KEY = 'sl-theme'
const theme = ref(document.documentElement.getAttribute('data-theme') || 'light')

function applyTheme(next) {
  theme.value = next
  document.documentElement.setAttribute('data-theme', next)
  document.documentElement.classList.toggle('dark', next === 'dark')
  document.documentElement.style.colorScheme = next
  try { localStorage.setItem(THEME_KEY, next) } catch (error) { /* ignore */ }
}

function toggleTheme() {
  applyTheme(theme.value === 'dark' ? 'light' : 'dark')
}
const isPublicPage = computed(() => route.meta.public === true)
const isReadonly = computed(() => route.meta.readonly === true)
const pageTitle = computed(() => route.meta.title || '管理后台')
const activeMenu = computed(() => {
  if (route.meta.activeMenu) return route.meta.activeMenu
  if (route.path.startsWith('/admin/users')) return '/admin/users'
  return route.path
})

watch(
  () => route.fullPath,
  () => {
    adminEmail.value = getAdminEmail()
  }
)

watch(
  () => route.meta.title,
  (title) => {
    document.title = title ? title + ' · 短链服务管理后台' : '短链服务 · 管理后台'
  },
  { immediate: true }
)

function handleLogout() {
  clearAdminSession()
  ElMessage.success('已退出登录')
  router.replace({ path: '/admin/login', query: { reason: 'logout' } })
}
</script>

<template>
  <router-view v-if="isPublicPage" />

  <div v-else class="admin-layout">
    <aside class="admin-sidebar">
      <div class="admin-brand">
        <span class="admin-brand-logo">短</span>
        <span class="admin-brand-text">
          <strong>短链服务</strong>
          <small>管理后台</small>
        </span>
      </div>

      <el-menu :default-active="activeMenu" class="admin-menu" router>
        <el-menu-item-group title="运营">
          <el-menu-item index="/admin/dashboard" title="概览">
            <svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <rect x="3" y="3" width="7" height="7" rx="1.5" />
              <rect x="14" y="3" width="7" height="7" rx="1.5" />
              <rect x="3" y="14" width="7" height="7" rx="1.5" />
              <rect x="14" y="14" width="7" height="7" rx="1.5" />
            </svg>
            <span class="nav-label">概览</span>
          </el-menu-item>
          <el-menu-item index="/admin/users" title="用户管理">
            <svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <circle cx="9" cy="8" r="3.2" />
              <path d="M3.5 19c0-3 2.5-5 5.5-5s5.5 2 5.5 5" />
              <path d="M16 5.2a3 3 0 0 1 0 5.6" />
              <path d="M17.5 14.3c1.8.6 3 2.4 3 4.7" />
            </svg>
            <span class="nav-label">用户管理</span>
          </el-menu-item>
          <el-menu-item index="/admin/orders" title="订单查询">
            <svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M6 3h12v18l-3-2-3 2-3-2-3 2V3z" />
              <path d="M9 8h6" />
              <path d="M9 12h6" />
            </svg>
            <span class="nav-label">订单查询</span>
          </el-menu-item>
          <el-menu-item index="/admin/links" title="短链监管（只读）">
            <svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M10 13a5 5 0 0 0 7.1 0l2-2a5 5 0 0 0-7.1-7.1l-1.1 1.1" />
              <path d="M14 11a5 5 0 0 0-7.1 0l-2 2a5 5 0 0 0 7.1 7.1l1.1-1.1" />
            </svg>
            <span class="nav-label">短链监管</span>
            <span class="nav-badge">只读</span>
          </el-menu-item>
        </el-menu-item-group>
      </el-menu>

      <div class="admin-sidebar-foot">
        <span class="admin-sidebar-foot-label">当前管理员</span>
        <span class="admin-sidebar-foot-email">{{ adminEmail }}</span>
      </div>
    </aside>

    <div class="admin-main">
      <header class="admin-topbar">
        <div class="admin-topbar-title">
          <h1>{{ pageTitle }}</h1>
          <el-tag v-if="isReadonly" type="info" effect="plain" size="small" round>只读</el-tag>
        </div>
        <div class="admin-topbar-actions">
          <div class="admin-user-chip">
            <span class="admin-user-avatar">管</span>
            <span class="admin-user-email">{{ adminEmail }}</span>
          </div>
          <el-button text @click="toggleTheme">{{ theme === 'dark' ? '浅色' : '深色' }}</el-button>
          <el-button text @click="handleLogout">退出登录</el-button>
        </div>
      </header>

      <main class="admin-content">
        <router-view />
      </main>
    </div>
  </div>
</template>
