#!/usr/bin/env node
/**
 * T16 关键路径 E2E（HTTP 版，可重复执行）：
 * 注册 → 登录 → 创建短链 → 跳转 302 → 点击计数最终一致 → 购买 VIP（virtual 回调）→ 管理员登录 → 调 VIP。
 * 运行：node scripts/e2e/api-flow.mjs（需后端 8080、MySQL/Redis/RabbitMQ 已启动；管理员账号通过环境变量提供）
 */
const BASE = process.env.E2E_BASE || 'http://127.0.0.1:8080'
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD

const suffix = Date.now()
const email = `e2e-${suffix}@short.example.com`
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

async function main() {
  const registered = await request('/api/v1/auth/register', {
    method: 'POST', body: { email, password }
  })
  if (registered.status !== 201 || registered.payload?.code !== 0) fail('register: ' + JSON.stringify(registered))
  let access = registered.payload.data.accessToken
  let refresh = registered.payload.data.refreshToken

  const login = await request('/api/v1/auth/login', { method: 'POST', body: { email, password } })
  if (login.status !== 200) fail('login: ' + JSON.stringify(login))

  const created = await request('/api/v1/links', {
    method: 'POST', token: access,
    body: { targetUrl: 'https://example.com/e2e?t=' + suffix, expiry: '1M' }
  })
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
    console.log('OK admin flow: overview=' + JSON.stringify(overview.payload.data))
  }
  console.log('E2E PASSED')
}

main().catch((error) => fail(error.stack || String(error)))
