<script setup>
import { computed, onMounted, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { isLoggedIn } from '@shortlink/ui/auth'
import { loadMe, logout, session } from './api'

const route = useRoute()
const router = useRouter()

const isBare = computed(function () {
  return route.meta.bare === true
})
const pageTitle = computed(function () {
  return route.meta.title || '短链服务'
})
const email = computed(function () {
  return (session.user && session.user.email) || '未登录'
})
const avatarText = computed(function () {
  return email.value.slice(0, 1).toUpperCase()
})
const isVip = computed(function () {
  return !!(session.user && session.user.vip && session.user.vip.isVip)
})

const mobileOpen = ref(false)
const loggingOut = ref(false)
const theme = ref(document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light')

const navGroups = [
  {
    title: '工作台',
    items: [
      {
        path: '/links',
        label: '我的短链',
        paths: [
          'M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7',
          'M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7'
        ]
      },
      {
        path: '/links/create',
        label: '创建短链',
        paths: ['M12 5v14', 'M5 12h14']
      },
      {
        path: '/links/restore',
        label: '恢复短链',
        paths: ['M3 12a9 9 0 1 0 3-6.7', 'M3 4v5h5']
      }
    ]
  },
  {
    title: '会员',
    items: [
      {
        path: '/vip',
        label: 'VIP 会员',
        paths: ['M3 8l4.5 3.5L12 5l4.5 6.5L21 8l-2 11H5L3 8z']
      },
      {
        path: '/orders',
        label: '我的订单',
        paths: ['M6 3h12v18l-3-2-3 2-3-2-3 2V3z', 'M9 8h6', 'M9 12h6']
      },
      {
        path: '/settings',
        label: '个人设置',
        paths: ['M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8z', 'M4.5 21a7.5 7.5 0 0 1 15 0']
      }
    ]
  }
]

function isActive(path) {
  if (path === '/links') {
    return route.path === '/links' || /^\/links\/\d+$/.test(route.path)
  }
  if (path === '/vip') {
    return route.path === '/vip' || route.path === '/vip/pay'
  }
  return route.path === path
}

const toasts = ref([])
let toastSeq = 0

function showToast(message, type) {
  const id = (toastSeq += 1)
  toasts.value.push({ id: id, message: message, type: type || 'success' })
  setTimeout(function () {
    toasts.value = toasts.value.filter(function (item) {
      return item.id !== id
    })
  }, 3200)
}
provide('toast', showToast)

function toggleTheme() {
  const next = theme.value === 'dark' ? 'light' : 'dark'
  theme.value = next
  document.documentElement.setAttribute('data-theme', next)
  document.documentElement.style.colorScheme = next
  try {
    localStorage.setItem('sl-theme', next)
  } catch (error) {
    /* 隐私模式写入失败时忽略 */
  }
}

function closeMobile() {
  mobileOpen.value = false
}

async function handleLogout() {
  if (loggingOut.value) return
  loggingOut.value = true
  try {
    await logout()
  } catch (error) {
    /* 会话已失效时也照常清理本地状态 */
  } finally {
    loggingOut.value = false
    router.push('/login')
  }
}

onMounted(async function () {
  if (isLoggedIn() && !session.user) {
    try {
      await loadMe()
    } catch (error) {
      /* 2001 / 2002 已由 api.js 统一处理跳登录 */
    }
  }
})

watch(function () {
  return route.fullPath
}, function () {
  mobileOpen.value = false
})
</script>

<template>
  <div v-if="isBare" class="app-bare">
    <router-view />
  </div>

  <div v-else class="layout">
    <div v-if="mobileOpen" class="sidebar-mask" @click="closeMobile"></div>

    <aside class="sidebar" :class="{ open: mobileOpen }">
      <router-link class="brand" to="/links" @click="closeMobile">
        <span class="logo">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7" />
            <path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7" />
          </svg>
        </span>
        短链服务
      </router-link>

      <template v-for="group in navGroups" :key="group.title">
        <div class="nav-group">{{ group.title }}</div>
        <router-link
          v-for="item in group.items"
          :key="item.path"
          class="nav-item"
          :class="{ active: isActive(item.path) }"
          :to="item.path"
          @click="closeMobile"
        >
          <svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
            <path v-for="(d, index) in item.paths" :key="index" :d="d" />
          </svg>
          {{ item.label }}
        </router-link>
      </template>

      <div class="sidebar-foot">
        <div v-if="isVip" class="badge badge-vip" style="margin-bottom: 8px;">VIP 会员</div>
        <div>© 2026 短链服务</div>
      </div>
    </aside>

    <div class="main">
      <header class="topbar">
        <div class="topbar-title">
          <button
            class="btn btn-sm btn-icon mobile-nav-toggle"
            type="button"
            aria-label="打开导航"
            @click="mobileOpen = !mobileOpen"
          >
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
              <path d="M4 6h16" />
              <path d="M4 12h16" />
              <path d="M4 18h16" />
            </svg>
          </button>
          <h2>{{ pageTitle }}</h2>
          <span v-if="isVip" class="badge badge-vip">VIP</span>
        </div>

        <div class="topbar-actions">
          <router-link v-if="route.path === '/links/create'" class="btn" to="/links">返回列表</router-link>
          <router-link v-else class="btn btn-primary" to="/links/create">新建短链</router-link>

          <button
            class="btn btn-icon"
            type="button"
            :title="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
            :aria-label="theme === 'dark' ? '切换到浅色模式' : '切换到深色模式'"
            @click="toggleTheme"
          >
            <svg v-if="theme === 'dark'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
              <circle cx="12" cy="12" r="4" />
              <path d="M12 2v2" />
              <path d="M12 20v2" />
              <path d="M4.9 4.9l1.4 1.4" />
              <path d="M17.7 17.7l1.4 1.4" />
              <path d="M2 12h2" />
              <path d="M20 12h2" />
              <path d="M4.9 19.1l1.4-1.4" />
              <path d="M17.7 6.3l1.4-1.4" />
            </svg>
            <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z" />
            </svg>
          </button>

          <div class="user-chip" :title="email">
            <span class="avatar">{{ avatarText }}</span>
            <span class="text-sm topbar-user-email">{{ email }}</span>
          </div>

          <button class="btn btn-sm" type="button" :disabled="loggingOut" @click="handleLogout">
            {{ loggingOut ? '退出中…' : '退出' }}
          </button>
        </div>
      </header>

      <main class="content">
        <router-view />
      </main>
    </div>
  </div>

  <div id="toasts">
    <div v-for="item in toasts" :key="item.id" class="toast" :class="item.type">{{ item.message }}</div>
  </div>
</template>
