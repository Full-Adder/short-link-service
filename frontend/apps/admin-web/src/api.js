import { request, ApiError, configureRefresh } from '@shortlink/ui/api'
import { getAccessToken, getRefreshToken, setTokens, clearTokens } from '@shortlink/ui/auth'

/**
 * 管理端接口封装（API #24–#33）。
 * 统一注入管理端 access token；access 过期自动用 refresh 续期（F-H1），
 * 刷新失败 / 2003 / 2005 时清理令牌并回登录页。
 */

// F-H1：管理端刷新走通用 /auth/refresh（管理端令牌允许访问 /api/v1/auth/*）
configureRefresh({
  getAccessToken,
  getRefreshToken,
  refresh: async () => {
    const data = await request('/api/v1/auth/refresh', {
      method: 'POST',
      body: { refreshToken: getRefreshToken() },
      skipRefresh: true
    })
    setTokens(data.accessToken, data.refreshToken)
    return data.accessToken
  },
  onRefreshFailed: () => redirectToLogin('expired')
})

const ADMIN_EMAIL_KEY = 'sl.adminEmail'

/** 业务上需要重新登录的错误码：2001 无令牌、2002 过期、2003 封禁、2005 非管理员。 */
const RELOGIN_CODES = new Set([2001, 2002, 2003, 2005])

export { ApiError }

export function saveAdminSession(auth) {
  const email = auth && auth.user && auth.user.email
  if (email) localStorage.setItem(ADMIN_EMAIL_KEY, email)
}

export function getAdminEmail() {
  return localStorage.getItem(ADMIN_EMAIL_KEY) || '管理员'
}

export function clearAdminSession() {
  clearTokens()
  localStorage.removeItem(ADMIN_EMAIL_KEY)
}

function redirectToLogin(reason) {
  if (typeof window === 'undefined') return
  if (window.location.pathname === '/admin/login') return
  clearAdminSession()
  const params = new URLSearchParams()
  const current = window.location.pathname + window.location.search
  if (current && current !== '/admin/login') params.set('redirect', current)
  if (reason) params.set('reason', reason)
  const query = params.toString()
  window.location.assign('/admin/login' + (query ? '?' + query : ''))
}

/**
 * 带管理端鉴权的请求。错误码 401/2005 会清空本地令牌并跳转登录页。
 */
export async function adminRequest(path, options = {}) {
  try {
    return await request(path, { ...options, token: getAccessToken() })
  } catch (error) {
    if (error instanceof ApiError) {
      const code = Number(error.code)
      if (error.status === 401 || RELOGIN_CODES.has(code)) {
        const reason = code === 2005 ? 'forbidden' : code === 2003 ? 'banned' : 'expired'
        redirectToLogin(reason)
      }
    }
    throw error
  }
}

function buildQuery(params) {
  const search = new URLSearchParams()
  Object.entries(params || {}).forEach(([key, value]) => {
    if (value === undefined || value === null || value === '') return
    search.set(key, String(value))
  })
  const query = search.toString()
  return query ? '?' + query : ''
}

/* ------------------------------ 认证 ------------------------------ */

export function adminLogin(email, password) {
  return request('/api/v1/admin/auth/login', {
    method: 'POST',
    body: { email, password }
  })
}

/* ------------------------------ 概览 ------------------------------ */

export function fetchOverview() {
  return adminRequest('/api/v1/admin/overview')
}

/* ------------------------------ 用户 ------------------------------ */

export function fetchUsers(params) {
  return adminRequest('/api/v1/admin/users' + buildQuery(params))
}

export function fetchUserDetail(id) {
  return adminRequest('/api/v1/admin/users/' + encodeURIComponent(id))
}

export function adjustUserVip(id, payload) {
  return adminRequest('/api/v1/admin/users/' + encodeURIComponent(id) + '/vip', {
    method: 'POST',
    body: payload
  })
}

export function banUser(id, reason) {
  return adminRequest('/api/v1/admin/users/' + encodeURIComponent(id) + '/ban', {
    method: 'POST',
    body: { reason }
  })
}

export function unbanUser(id, reason) {
  return adminRequest('/api/v1/admin/users/' + encodeURIComponent(id) + '/unban', {
    method: 'POST',
    body: { reason }
  })
}

/* ------------------------------ 订单 ------------------------------ */

export function fetchOrders(params) {
  return adminRequest('/api/v1/admin/orders' + buildQuery(params))
}

/* ------------------------------ 短链 ------------------------------ */

export function fetchLinks(params) {
  return adminRequest('/api/v1/admin/links' + buildQuery(params))
}

export function fetchLinkClickTrend(id, days = 7) {
  return adminRequest(
    '/api/v1/admin/links/' + encodeURIComponent(id) + '/click-trend' + buildQuery({ days })
  )
}

/* ------------------------------ 展示辅助 ------------------------------ */

function pad(value) {
  return String(value).padStart(2, '0')
}

/** 后端时间统一为带时区的 ISO 8601，这里按浏览器本地时区展示到分钟。 */
export function formatDateTime(value) {
  if (!value) return '—'
  const text = String(value)
  const date = new Date(text)
  if (Number.isNaN(date.getTime())) return text.replace('T', ' ').slice(0, 16)
  return (
    date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate()) +
    ' ' + pad(date.getHours()) + ':' + pad(date.getMinutes())
  )
}

export function formatDate(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value).slice(0, 10)
  return date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate())
}

/** 金额后端以字符串返回（DECIMAL），直接展示，避免浮点误差。 */
export function formatMoney(value) {
  if (value === null || value === undefined || value === '') return '—'
  return '¥' + value
}

/** 把接口异常转换为可直接展示的文案。 */
export function errorText(error, fallback = '加载失败，请稍后重试') {
  if (!error) return fallback
  const code = Number(error.code)
  if (code === 4001 && error.data && Array.isArray(error.data.errors) && error.data.errors.length) {
    return error.data.errors.map((item) => item.message).filter(Boolean).join('；') || '参数校验失败'
  }
  if (error.status === 401 || code === 2001 || code === 2002) return '登录状态已失效，请重新登录'
  if (code === 2003) return '账号已被封禁，请联系管理员'
  if (code === 2004) return '资源不存在或无权访问'
  if (code === 2005) return '当前账号没有管理员权限'
  if (code === 1002) return '请求过于频繁，请稍后再试'
  if (code === 1000 || code === 1001) return '服务暂时不可用，请稍后重试'
  if (error instanceof TypeError) return '网络异常，请检查后端服务是否已启动'
  if (error.message) return error.message
  return fallback
}
