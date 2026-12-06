import { createApp } from 'vue'
import '@shortlink/ui/tokens.css'
import '@shortlink/ui/styles.css'
import './style.css'
import App from './App.vue'
import router from './router'
import { setAuthExpiredHandler, session } from './api'
import { configureAuthNamespace, migrateLegacyTokens } from '@shortlink/ui/auth'

// F-H2：用户端与管理端分离令牌命名空间；首次升级把旧共用 key 迁移过来避免全员登出
configureAuthNamespace('user')
migrateLegacyTokens(true)

const THEME_KEY = 'sl-theme'

function resolveTheme() {
  try {
    const stored = localStorage.getItem(THEME_KEY)
    if (stored === 'dark' || stored === 'light') return stored
    return window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
  } catch (error) {
    return 'light'
  }
}

// 首屏主题：与 @shortlink/ui/tokens.css 的 [data-theme='dark'] 共用同一属性
const initialTheme = resolveTheme()
document.documentElement.setAttribute('data-theme', initialTheme)
document.documentElement.style.colorScheme = initialTheme

// 登录失效：清空会话并回到登录页（保留原地址便于登录后跳回）
setAuthExpiredHandler(function () {
  session.user = null
  const current = router.currentRoute.value
  if (current.path !== '/login') {
    router.replace({ path: '/login', query: { redirect: current.fullPath } })
  }
})

createApp(App).use(router).mount('#app')
