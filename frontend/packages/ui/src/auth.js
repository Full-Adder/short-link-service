/**
 * 令牌存储（F-H2）：按应用命名空间隔离，避免 user-web 与 admin-web 同源部署时互相覆盖令牌。
 * 命名空间由各 app 在入口处调用 configureAuthNamespace 声明；未声明时回退到旧 key（兼容已有登录态）。
 */
let namespace = ''

export function configureAuthNamespace(name) {
  namespace = name ? String(name) + '.' : ''
}

function accessKey() {
  return namespace ? 'sl.' + namespace + 'accessToken' : 'sl.accessToken'
}

function refreshKey() {
  return namespace ? 'sl.' + namespace + 'refreshToken' : 'sl.refreshToken'
}

/** 旧版共用 key：仅在迁移读取时使用 */
const LEGACY_ACCESS_KEY = 'sl.accessToken'
const LEGACY_REFRESH_KEY = 'sl.refreshToken'

export function getAccessToken() { return localStorage.getItem(accessKey()) }
export function getRefreshToken() { return localStorage.getItem(refreshKey()) }

export function setTokens(accessToken, refreshToken) {
  localStorage.setItem(accessKey(), accessToken)
  if (refreshToken) localStorage.setItem(refreshKey(), refreshToken)
}

export function clearTokens() {
  localStorage.removeItem(accessKey())
  localStorage.removeItem(refreshKey())
}

/**
 * 把旧版共用 key 下的令牌迁移到当前命名空间（首次升级时避免所有用户被登出）。
 * 管理端不迁移——旧 token 的 aud 一定是 user，迁过去只会被后端 401。
 */
export function migrateLegacyTokens(shouldMigrate) {
  if (!namespace || !shouldMigrate) return
  const legacyAccess = localStorage.getItem(LEGACY_ACCESS_KEY)
  const legacyRefresh = localStorage.getItem(LEGACY_REFRESH_KEY)
  if (legacyAccess && !getAccessToken()) {
    localStorage.setItem(accessKey(), legacyAccess)
    if (legacyRefresh) localStorage.setItem(refreshKey(), legacyRefresh)
  }
  localStorage.removeItem(LEGACY_ACCESS_KEY)
  localStorage.removeItem(LEGACY_REFRESH_KEY)
}

export function isLoggedIn() { return !!getAccessToken() }
