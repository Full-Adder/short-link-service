/**
 * 用户端 API 封装（T14）。
 * - 所有请求统一经 @shortlink/ui 的 request，accessToken 从 localStorage 读取
 * - access 过期时由 @shortlink/ui 自动用 refresh token 续期并重放（F-H1）；refresh 也失败才清空令牌跳登录
 * - 2001 / 2002（刷新失败）/ 2003（封禁）时清空令牌并通知路由跳转登录页
 * - 页面通过 errorMessage / fieldErrors 提取可直接展示的提示
 * - 同文件提供少量展示格式化与枚举常量，避免各页面重复实现
 */
import { reactive } from 'vue'
import { ApiError, configureRefresh, request } from '@shortlink/ui/api'
import { clearTokens, getAccessToken, getRefreshToken, setTokens } from '@shortlink/ui/auth'

export { ApiError }

// F-H1：把刷新能力注入统一请求层。刷新接口本身不带过期令牌、不再递归刷新。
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
  onRefreshFailed: () => {
    clearTokens()
    session.user = null
    if (authExpiredHandler) authExpiredHandler()
  }
})

/** 当前登录用户（GET /users/me 完整对象，含 vip / pool）；登录后、刷新页面时加载 */
export const session = reactive({ user: null })

let authExpiredHandler = null

/** 由 main.js 注册：登录失效时跳转登录页，api 层不直接依赖 router */
export function setAuthExpiredHandler(handler) {
  authExpiredHandler = handler
}

async function api(path, options = {}) {
  try {
    return await request(path, { ...options, token: getAccessToken() })
  } catch (error) {
    // F-M3：2003（封禁）也要清令牌，否则被封禁用户卡在错误页无法回登录
    if (error instanceof ApiError && (error.code === 2001 || error.code === 2002 || error.code === 2003)) {
      clearTokens()
      session.user = null
      if (authExpiredHandler) authExpiredHandler()
    }
    throw error
  }
}

function toQuery(params) {
  const search = new URLSearchParams()
  Object.keys(params || {}).forEach(function (key) {
    const value = params[key]
    if (value !== undefined && value !== null && value !== '') search.set(key, String(value))
  })
  const query = search.toString()
  return query ? '?' + query : ''
}

/** 提取可直接展示的错误文案（后端 message 均面向用户） */
export function errorMessage(error) {
  if (error instanceof ApiError) return error.message || '请求失败，请稍后重试'
  return '网络异常，请确认后端服务已启动后重试'
}

/** 把 4001 的字段级错误转成 { field: message }，用于表单内联提示 */
export function fieldErrors(error) {
  const result = {}
  const errors = error instanceof ApiError && error.data && Array.isArray(error.data.errors)
    ? error.data.errors
    : []
  errors.forEach(function (item) {
    if (item && item.field) result[item.field] = item.message
  })
  return result
}

/* ---------- 认证（API #1 ~ #4） ---------- */
export async function login(email, password) {
  const data = await api('/api/v1/auth/login', { method: 'POST', body: { email, password } })
  setTokens(data.accessToken, data.refreshToken)
  return data
}

export async function register(email, password) {
  const data = await api('/api/v1/auth/register', { method: 'POST', body: { email, password } })
  setTokens(data.accessToken, data.refreshToken)
  return data
}

export async function logout() {
  try {
    await api('/api/v1/auth/logout', {
      method: 'POST',
      body: { refreshToken: getRefreshToken() }
    })
  } finally {
    clearTokens()
    session.user = null
  }
}

/* ---------- 当前用户（API #5 ~ #7） ---------- */
export async function loadMe() {
  const user = await api('/api/v1/users/me')
  session.user = user
  return user
}

export function ensureMe() {
  return session.user ? Promise.resolve(session.user) : loadMe()
}

export async function updateProfile(nickname) {
  const user = await api('/api/v1/users/me', { method: 'PATCH', body: { nickname } })
  session.user = user
  return user
}

export function changePassword(oldPassword, newPassword) {
  return api('/api/v1/users/me/password', { method: 'PUT', body: { oldPassword, newPassword } })
}

/* ---------- 短链（API #8 ~ #17） ---------- */
export function listLinks(params) {
  return api('/api/v1/links' + toQuery(params))
}

export function listRestorable(params) {
  return api('/api/v1/links/restorable' + toQuery(params))
}

export function getQuota() {
  return api('/api/v1/links/quota')
}

export function getLink(id) {
  return api('/api/v1/links/' + id)
}

export function createLink(payload) {
  return api('/api/v1/links', { method: 'POST', body: payload })
}

export function updateLink(id, payload) {
  return api('/api/v1/links/' + id, { method: 'PATCH', body: payload })
}

export function deleteLink(id) {
  return api('/api/v1/links/' + id, { method: 'DELETE' })
}

export function renewLink(id) {
  return api('/api/v1/links/' + id + '/renew', { method: 'POST' })
}

export function makePermanent(id) {
  return api('/api/v1/links/' + id + '/permanent', { method: 'POST' })
}

export function restoreLink(id, payload) {
  return api('/api/v1/links/' + id + '/restore', { method: 'POST', body: payload })
}

/* ---------- 套餐 / 订单 / 支付（API #19 ~ #23） ---------- */
export function listPlans() {
  return api('/api/v1/plans')
}

export function paymentChannels() {
  return api('/api/v1/payment/channels')
}

export function createOrder(planCode, provider) {
  return api('/api/v1/orders', { method: 'POST', body: { planCode, provider } })
}

export function listOrders(params) {
  return api('/api/v1/orders' + toQuery(params))
}

export function getOrder(orderNo) {
  return api('/api/v1/orders/' + encodeURIComponent(orderNo))
}

/** 虚拟支付回调（开发期渠道，服务端不走 JWT 鉴权） */
export function virtualCallback(payload) {
  return api('/api/v1/payment/callback/virtual', { method: 'POST', body: payload })
}

/* ---------- 展示格式化与枚举 ---------- */

/** 后端时间为带偏移 ISO 8601，这里按服务端本地时间展示，避免浏览器时区造成偏移 */
export function formatDateTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

export function formatDate(value) {
  if (!value) return '—'
  return String(value).slice(0, 10)
}

export function formatMoney(value) {
  const amount = Number(value)
  return '¥' + (Number.isFinite(amount) ? amount.toFixed(2) : '0.00')
}

/** 套餐价展示：19.90 -> 19.9，199.00 -> 199 */
export function formatPrice(value) {
  const amount = Number(value)
  if (!Number.isFinite(amount)) return '0'
  return amount.toFixed(2).replace(/\.00$/, '').replace(/(\.\d)0$/, '$1')
}

/**
 * F-M5：只允许 http(s) 地址进入 href / window.open，杜绝 javascript: / data: 等协议注入。
 * 后端 4002 是唯一的服务端防线，前端渲染时再做一次白名单兜底。
 */
export function safeUrl(value) {
  if (!value || typeof value !== 'string') return '#'
  return /^https?:\/\//i.test(value.trim()) ? value.trim() : '#'
}

/** 距到期天数（向上取整），失败返回 null */
export function daysUntil(value) {
  if (!value) return null
  const diff = new Date(value).getTime() - Date.now()
  if (!Number.isFinite(diff)) return null
  return Math.ceil(diff / 86400000)
}

/** 分页页码窗口（当前页前后各 2 页） */
export function paginationItems(page, totalPages) {
  const total = Math.max(1, Number(totalPages) || 1)
  const current = Math.min(Math.max(1, Number(page) || 1), total)
  const start = Math.max(1, current - 2)
  const end = Math.min(total, current + 2)
  const items = []
  for (let index = start; index <= end; index += 1) items.push(index)
  return items
}

export const LINK_STATUS = {
  ACTIVE: { label: '使用中', badge: 'badge-active' },
  PAUSED: { label: '已暂停', badge: 'badge-paused' },
  EXPIRED: { label: '已过期', badge: 'badge-expired' },
  DELETED: { label: '已删除', badge: 'badge-deleted' }
}

export const ORDER_STATUS = {
  PENDING: { label: '待支付', badge: 'badge-expired' },
  PAID: { label: '已支付', badge: 'badge-active' },
  TIMEOUT: { label: '已超时', badge: 'badge-deleted' },
  CLOSED: { label: '已关闭', badge: 'badge-paused' }
}

export const PROVIDER_LABELS = {
  VIRTUAL: '虚拟支付',
  ALIPAY: '支付宝',
  WECHAT: '微信支付'
}

export const EXPIRY_OPTIONS = [
  { value: '7D', label: '1 周', desc: '短期分享' },
  { value: '1M', label: '1 个月', desc: '常用' },
  { value: '3M', label: '3 个月', desc: '免费可续期' },
  { value: 'PERMANENT', label: '不过期', desc: '需保持 VIP' }
]
