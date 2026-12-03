#!/usr/bin/env node
/**
 * T16 浏览器级 E2E（Playwright + 本机 Chrome channel，不需要下载 Chromium）：
 * 用户端注册 → 创建短链 → 短链 302；管理端登录 → 概览渲染。
 * 前置：后端 8080 + 用户端 5173 + 管理端 5174 已启动。
 * 运行：NODE_PATH=/tmp/sl-e2e/node_modules node scripts/e2e/browser-flow.mjs
 */
import { createRequire } from 'node:module'
const require = createRequire(import.meta.url)
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')

const USER_BASE = process.env.E2E_USER_BASE || 'http://localhost:5173'
const ADMIN_BASE = process.env.E2E_ADMIN_BASE || 'http://localhost:5174'
const API_BASE = process.env.E2E_API_BASE || 'http://127.0.0.1:8080'
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL || 'admin@short.example.com'
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD || 'AdminPass123!'
const email = 'browser-' + Date.now() + '@short.example.com'
const password = 'Str0ngPass1'

function fail(message) { console.error('FAIL:', message); process.exit(1) }

async function main() {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  const context = await browser.newContext()
  const page = await context.newPage()
  const errors = []
  page.on('console', (msg) => { if (msg.type() === 'error') errors.push(msg.text()) })

  await page.goto(USER_BASE + '/register')
  await page.locator('input[type=email]').first().fill(email)
  await page.locator('input[type=password]').nth(0).fill(password)
  await page.locator('input[type=password]').nth(1).fill(password)
  await page.locator('input[type=checkbox]').check({ force: true })
  await page.getByRole('button', { name: /注册/ }).click()
  await page.waitForURL(/\/links/, { timeout: 15000 })
  if (!(await page.locator('body').innerText()).includes('我的短链')) fail('user list did not render')

  await page.goto(USER_BASE + '/links/create')
  await page.locator('textarea').first().fill('https://example.com/browser-e2e?t=' + Date.now())
  await page.getByRole('button', { name: '创建短链' }).click()
  await page.getByText('短链已创建').waitFor({ timeout: 10000 })
  const code = (await page.locator('.modal .code').first().innerText()).trim()
  if (!code) fail('short code not displayed')

  const redirect = await context.request.get(API_BASE + '/' + code, { maxRedirects: 0 })
  if (redirect.status() !== 302) fail('redirect expected 302, got ' + redirect.status())

  await page.goto(ADMIN_BASE + '/admin/login')
  await page.locator('input').nth(0).fill(ADMIN_EMAIL)
  await page.locator('input[type=password]').first().fill(ADMIN_PASSWORD)
  await page.getByRole('button', { name: /登录/ }).click()
  await page.waitForURL(/\/admin\/dashboard/, { timeout: 15000 })
  await page.getByText('用户总数').waitFor({ timeout: 10000 })

  await page.getByRole('button', { name: '深色' }).click()
  const theme = await page.evaluate(() => document.documentElement.getAttribute('data-theme'))
  if (theme !== 'dark') fail('admin dark theme not applied: ' + theme)
  await page.getByRole('button', { name: '浅色' }).click()

  const errorPage = await context.newPage()
  await errorPage.goto(API_BASE + '/notexistsbrowser')
  await errorPage.waitForURL(/\/error\?state=notfound/, { timeout: 10000 })
  if (!(await errorPage.locator('body').innerText()).match(/404|不存在|失效/)) fail('error page did not render')

  if (errors.length > 0) fail('console errors: ' + errors.join(' | '))
  await browser.close()
  console.log('BROWSER E2E PASSED: user=' + email + ', code=' + code)
}

main().catch((error) => fail(error.stack || String(error)))
