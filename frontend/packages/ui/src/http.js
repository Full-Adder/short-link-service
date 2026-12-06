/**
 * 统一请求封装（F-H1 / F-M2）：
 * - 401 / 2001 / 2002 时用 refresh token 换新 access 并重放原请求；并发失效共享同一个刷新 Promise
 * - 请求超时（默认 15s）；非 JSON 响应（网关 502/504 HTML）不再抛 SyntaxError，而是构造带状态码的 ApiError
 * - refresh 失败才通知上层清理令牌
 */
const BASE_URL = (import.meta.env && import.meta.env.VITE_API_BASE) || ''

const DEFAULT_TIMEOUT_MS = 15000

/** 失效类业务码：无令牌 / 令牌非法 / 已过期。2003（封禁）不在此列，由上层处理。 */
const EXPIRED_CODES = new Set([2001, 2002])

export class ApiError extends Error {
  constructor(code, message, data, status) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.data = data
    this.status = status
  }
}

/** 由各 app 注入：读 refresh token、发起刷新、保存新令牌、刷新失败后的清理 */
const refreshAdapter = {
  getRefreshToken: () => null,
  refresh: async () => { throw new ApiError(2001, '未配置刷新', null, 401) },
  onRefreshFailed: () => {}
}

export function configureRefresh(adapter) {
  Object.assign(refreshAdapter, adapter || {})
}

let inflightRefresh = null

async function refreshOnce() {
  if (!inflightRefresh) {
    inflightRefresh = (async () => {
      try {
        return await refreshAdapter.refresh()
      } finally {
        // 无论成功失败，下一次失效都需要新的刷新尝试
        inflightRefresh = null
      }
    })()
  }
  return inflightRefresh
}

function isExpired(error) {
  return error instanceof ApiError && (error.status === 401 || EXPIRED_CODES.has(Number(error.code)))
}

async function doFetch(path, options) {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), options.timeoutMs || DEFAULT_TIMEOUT_MS)
  try {
    const response = await fetch(BASE_URL + path, {
      method: options.method,
      headers: options.headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal: controller.signal
    })
    const text = await response.text()
    let payload = null
    if (text) {
      try {
        payload = JSON.parse(text)
      } catch (parseError) {
        // 非 JSON（网关错误页 / 空响应）：保留 HTTP 状态码，不要伪装成"后端未启动"
        payload = null
      }
    }
    if (!response.ok || (payload && payload.code !== 0)) {
      const code = payload && payload.code !== undefined ? payload.code : response.status
      const message = payload && payload.message
        ? payload.message
        : (response.status >= 500 ? '服务异常（' + response.status + '），请稍后重试' : '请求失败（' + response.status + '）')
      throw new ApiError(code, message, payload ? payload.data : null, response.status)
    }
    return payload ? payload.data : null
  } catch (error) {
    if (error instanceof ApiError) throw error
    if (error && error.name === 'AbortError') {
      throw new ApiError(-1, '请求超时，请稍后重试', null, 0)
    }
    throw new ApiError(-1, '网络异常，请检查网络连接后重试', null, 0)
  } finally {
    clearTimeout(timer)
  }
}

export async function request(path, { method = 'GET', body, token, headers = {}, skipRefresh = false, timeoutMs } = {}) {
  const finalHeaders = { ...headers }
  if (body !== undefined) finalHeaders['Content-Type'] = 'application/json'
  const currentToken = token !== undefined ? token : refreshAdapter.getAccessToken ? refreshAdapter.getAccessToken() : undefined
  if (currentToken) finalHeaders.Authorization = 'Bearer ' + currentToken
  const options = { method, headers: finalHeaders, body, timeoutMs }

  try {
    return await doFetch(path, options)
  } catch (error) {
    if (skipRefresh || !isExpired(error) || !refreshAdapter.getRefreshToken()) {
      throw error
    }
    // 并发失效：共享同一个 refresh；refresh 自身不再递归刷新
    let newAccess
    try {
      newAccess = await refreshOnce()
    } catch (refreshError) {
      refreshAdapter.onRefreshFailed(refreshError)
      throw error
    }
    options.headers.Authorization = 'Bearer ' + newAccess
    return doFetch(path, options)
  }
}

/** 暴露给测试 / 调试：当前是否正在进行刷新 */
export function isRefreshing() {
  return inflightRefresh !== null
}
