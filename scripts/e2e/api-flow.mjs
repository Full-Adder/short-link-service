#!/usr/bin/env node
/**
 * T16 关键路径 E2E（HTTP 版，可重复执行）：
 * 注册 → 登录 → 建链 → 302 → 点击计数 → virtual 支付 → VIP
 * 管理端：登录 → 概览 → 调 VIP → 趋势补 0 → 封禁 404 → 解封 302
 * 回归链：恢复（删除 404 → 恢复 302）、创建限流 429。
 * 运行：E2E_ADMIN_EMAIL=... E2E_ADMIN_PASSWORD=... node scripts/e2e/api-flow.mjs
 */
const BASE = process.env.E2E_BASE || 'http://127.0.0.1:8080'
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD

const suffix = Date.now()
const email = 'e2e-' + suffix + '@short.example.com'
const password = 'Str0ngPass1'

function fail(message) {
  console.error('FAIL:', message)
  process.exit(1)
}

async function request(path, { method = 'GET', body, token, redirect = 'follow' } = {}) {
  const headers = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (token) headers.Authorization = 'Bearer ' + token
  const response = await fetch(BASE + path, {
    method, headers, redirect,
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const text = await response.text()
  let payload = null
  try { payload = text ? JSON.parse(text) : null } catch (e) { /* non-json */ }
  return { status: response.status, payload, headers: response.headers, text }
}

async function createLink(token, targetUrl) {
  return request('/api/v1/links', {
    method: 'POST', token, body: { targetUrl, expiry: '1M' }
  })
}

async function main() {
  const registered = await request('/api/v1/auth/register', {
    method: 'POST', body: { email, password }
  })
  if (registered.status !== 201 || registered.payload?.code !== 0) fail('register: ' + JSON.stringify(registered))
  let access = registered.payload.data.accessToken
  const userId = registered.payload.data.user.id

  const login = await request('/api/v1/auth/login', { method: 'POST', body: { email, password } })
  if (login.status !== 200) fail('login: ' + JSON.stringify(login))

  const created = await createLink(access, 'https://example.com/e2e?t=' + suffix)
  if (created.status !== 201) fail('create link: ' + JSON.stringify(created))
  const link = created.payload.data.link

  const redirectResponse = await request('/' + link.code, { redirect: 'manual' })
  if (redirectResponse.status !== 302) fail('redirect expected 302, got ' + redirectResponse.status)
  const location = redirectResponse.headers.get('location')
  if (location !== 'https://example.com/e2e?t=' + suffix) fail('redirect location mismatch: ' + location)

  let clickCount = 0
  for (let i = 0; i < 50; i++) {
    const detail = await request('/api/v1/links/' + link.id, { token: access })
    clickCount = detail.payload?.data?.clickCount ?? 0
    if (clickCount >= 1) break
    await new Promise((resolve) => setTimeout(resolve, 100))
  }
  if (clickCount < 1) fail('click count did not converge')

  const order = await request('/api/v1/orders', {
    method: 'POST', token: access, body: { planCode: 'VIP_MONTHLY', provider: 'VIRTUAL' }
  })
  if (order.status !== 201) fail('create order: ' + JSON.stringify(order))
  const orderNo = order.payload.data.orderNo

  const callback = await request('/api/v1/payment/callback/virtual', {
    method: 'POST',
    body: { orderNo, result: 'SUCCESS', notificationId: 'e2e-' + suffix, amount: '19.90' }
  })
  if (callback.status !== 200) fail('virtual callback: ' + JSON.stringify(callback))

  const profile = await request('/api/v1/users/me', { token: access })
  if (!profile.payload?.data?.vip?.isVip) fail('vip not activated: ' + JSON.stringify(profile.payload))
  console.log('OK user flow: link=' + link.code + ', clicks=' + clickCount + ', order=' + orderNo)

  if (ADMIN_EMAIL && ADMIN_PASSWORD) {
    const adminLogin = await request('/api/v1/admin/auth/login', {
      method: 'POST', body: { email: ADMIN_EMAIL, password: ADMIN_PASSWORD }
    })
    if (adminLogin.status !== 200) fail('admin login: ' + JSON.stringify(adminLogin))
    const adminToken = adminLogin.payload.data.accessToken

    const overview = await request('/api/v1/admin/overview', { token: adminToken })
    if (overview.status !== 200) fail('admin overview: ' + JSON.stringify(overview))

    const future = new Date(Date.now() + 40 * 86400000).toISOString().slice(0, 19)
    const vipAdjust = await request('/api/v1/admin/users/' + userId + '/vip', {
      method: 'POST', token: adminToken, body: { expireAt: future, reason: 'E2E 调 VIP' }
    })
    if (vipAdjust.status !== 200) fail('admin adjust vip: ' + JSON.stringify(vipAdjust))

    const trend = await request('/api/v1/admin/links/' + link.id + '/click-trend?days=7', { token: adminToken })
    if (trend.status !== 200) fail('admin trend: ' + JSON.stringify(trend))
    const points = trend.payload.data.points || []
    if (points.length !== 7 || !points.some((point) => point.count === 0)) {
      fail('trend should have 7 points with zero-filled days: ' + JSON.stringify(points))
    }

    const ban = await request('/api/v1/admin/users/' + userId + '/ban', {
      method: 'POST', token: adminToken, body: { reason: 'E2E 封禁' }
    })
    if (ban.status !== 200) fail('admin ban: ' + JSON.stringify(ban))
    const bannedRedirect = await request('/' + link.code, { redirect: 'manual' })
    if (bannedRedirect.status !== 404) fail('banned link expected 404, got ' + bannedRedirect.status)
    const bannedMe = await request('/api/v1/users/me', { token: access })
    if (bannedMe.status !== 401 || bannedMe.payload?.code !== 2001) {
      fail('banned user token should be invalid: ' + JSON.stringify(bannedMe))
    }

    const unban = await request('/api/v1/admin/users/' + userId + '/unban', {
      method: 'POST', token: adminToken, body: { reason: 'E2E 解封' }
    })
    if (unban.status !== 200) fail('admin unban: ' + JSON.stringify(unban))
    const restoredRedirect = await request('/' + link.code, { redirect: 'manual' })
    if (restoredRedirect.status !== 302) fail('unbanned link expected 302, got ' + restoredRedirect.status)
    console.log('OK admin flow: overview, adjust vip, trend zero-fill, ban 404 / unban 302')

    const relogin = await request('/api/v1/auth/login', { method: 'POST', body: { email, password } })
    if (relogin.status !== 200) fail('relogin: ' + JSON.stringify(relogin))
    access = relogin.payload.data.accessToken

    const restoreLink = await createLink(access, 'https://example.com/restore-before?t=' + suffix)
    const restoreId = restoreLink.payload.data.link.id
    const restoreCode = restoreLink.payload.data.link.code
    const deleted = await request('/api/v1/links/' + restoreId, { method: 'DELETE', token: access })
    if (deleted.status !== 200) fail('delete link: ' + JSON.stringify(deleted))
    const deletedRedirect = await request('/' + restoreCode, { redirect: 'manual' })
    if (deletedRedirect.status !== 410) fail('deleted link expected 410, got ' + deletedRedirect.status)
    const restorable = await request('/api/v1/links/restorable', { token: access })
    if (!(restorable.payload?.data?.list || []).some((item) => item.id === restoreId)) {
      fail('deleted link missing from restorable list')
    }
    const restored = await request('/api/v1/links/' + restoreId + '/restore', {
      method: 'POST', token: access,
      body: { targetUrl: 'https://example.com/restore-after?t=' + suffix, expiry: '1M' }
    })
    if (restored.status !== 200) fail('restore: ' + JSON.stringify(restored))
    const restoreRedirect = await request('/' + restoreCode, { redirect: 'manual' })
    if (restoreRedirect.status !== 302) fail('restored link expected 302, got ' + restoreRedirect.status)
    console.log('OK restore regression: delete 410 -> restore 302')

    let rateLimited = false
    for (let i = 0; i < 12; i++) {
      const result = await createLink(access, 'https://example.com/rate-' + suffix + '-' + i)
      if (result.status === 429) {
        if (result.payload?.code !== 1002) fail('rate limit code expected 1002, got ' + JSON.stringify(result.payload))
        rateLimited = true
        break
      }
      if (result.status !== 201) fail('rate limit create unexpected: ' + JSON.stringify(result))
    }
    if (!rateLimited) fail('create rate limit did not return 429 within 12 requests')
    console.log('OK rate limit regression: 429 / 1002')
  } else {
    console.log('SKIP admin/regression flows (set E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD)')
  }
  console.log('E2E PASSED')
}

main().catch((error) => fail(error.stack || String(error)))
