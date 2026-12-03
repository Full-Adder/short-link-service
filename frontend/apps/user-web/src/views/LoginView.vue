<script setup>
import { inject, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { errorMessage, fieldErrors, loadMe, login } from '../api'

const route = useRoute()
const router = useRouter()
const toast = inject('toast', function () {})

const form = reactive({ email: '', password: '' })
const errors = ref({})
const errorText = ref('')
const submitting = ref(false)
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

function validate() {
  const next = {}
  const email = form.email.trim()
  if (!email) next.email = '请输入邮箱'
  else if (!EMAIL_PATTERN.test(email)) next.email = '请输入有效的邮箱地址'
  if (!form.password) next.password = '请输入密码'
  errors.value = next
  return Object.keys(next).length === 0
}

function redirectTarget() {
  const target = route.query.redirect
  if (typeof target === 'string' && target.startsWith('/') && !target.startsWith('//')) return target
  return '/links'
}

async function submit() {
  if (submitting.value) return
  errorText.value = ''
  if (!validate()) return
  submitting.value = true
  try {
    await login(form.email.trim().toLowerCase(), form.password)
    try {
      await loadMe()
    } catch (error) {
      /* 登录成功但资料加载失败时仍进入列表页 */
    }
    toast('登录成功', 'success')
    router.replace(redirectTarget())
  } catch (error) {
    errors.value = fieldErrors(error)
    if (error && error.code === 4004) {
      errorText.value = '邮箱或密码不正确，请检查后重试。'
    } else if (error && error.code === 2003) {
      errorText.value = '账号已被封禁，名下短链已全部失效。如有疑问请联系客服。'
    } else if (error && error.code === 1002) {
      errorText.value = '登录尝试过于频繁，请稍后再试。'
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <aside class="auth-side">
      <div class="hero">
        <div class="brand" style="color: #fff; padding-left: 0; padding-bottom: 0;">
          <span class="logo">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7" />
              <path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7" />
            </svg>
          </span>
          短链服务
        </div>
        <h1 style="margin-top: 40px;">把长链接，<br />变成一句好记的话。</h1>
        <p>稳定跳转、可控有效期、品牌化短码。你的链接，归你自己管。</p>
        <div class="feats">
          <div class="feat"><span class="dot">1</span><div>短码全局唯一，永不被他人占用</div></div>
          <div class="feat"><span class="dot">2</span><div>跳转走缓存，高并发下依然稳定</div></div>
          <div class="feat"><span class="dot">3</span><div>VIP 可自定义品牌短码，长期有效</div></div>
        </div>
      </div>
      <div class="foot">© 2026 短链服务</div>
    </aside>

    <main class="auth-main">
      <div class="auth-card">
        <h1>欢迎回来</h1>
        <p class="sub">登录后即可创建与管理你的短链</p>

        <div v-if="errorText" class="alert alert-danger" style="margin-bottom: 16px;">
          <div>
            <span class="alert-title">{{ errorText }}</span>
          </div>
        </div>

        <form novalidate @submit.prevent="submit">
          <div class="field">
            <label for="login-email">邮箱</label>
            <input
              id="login-email"
              v-model="form.email"
              class="input"
              :class="{ invalid: errors.email }"
              type="email"
              placeholder="you@example.com"
              autocomplete="username"
            />
            <div v-if="errors.email" class="err">{{ errors.email }}</div>
          </div>

          <div class="field">
            <label for="login-password">密码</label>
            <input
              id="login-password"
              v-model="form.password"
              class="input"
              :class="{ invalid: errors.password }"
              type="password"
              placeholder="请输入密码"
              autocomplete="current-password"
            />
            <div v-if="errors.password" class="err">{{ errors.password }}</div>
          </div>

          <button class="btn btn-primary btn-lg btn-block" type="submit" :disabled="submitting">
            {{ submitting ? '登录中…' : '登录' }}
          </button>
        </form>

        <div class="auth-alt">
          还没有账号？<router-link to="/register">免费注册</router-link>
        </div>
      </div>
    </main>
  </div>
</template>
