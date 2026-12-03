<script setup>
import { inject, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { errorMessage, fieldErrors, loadMe, register } from '../api'

const router = useRouter()
const toast = inject('toast', function () {})

const form = reactive({ email: '', password: '', confirm: '', agree: false })
const errors = ref({})
const errorText = ref('')
const submitting = ref(false)
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const PASSWORD_PATTERN = /^(?=.*[A-Za-z])(?=.*\d).{8,64}$/

function validate() {
  const next = {}
  const email = form.email.trim()
  if (!email) next.email = '请输入邮箱'
  else if (!EMAIL_PATTERN.test(email)) next.email = '请输入有效的邮箱地址'
  if (!form.password) next.password = '请输入密码'
  else if (!PASSWORD_PATTERN.test(form.password)) next.password = '需 8–64 位，且同时包含字母与数字'
  if (form.confirm !== form.password) next.confirm = '两次输入的密码不一致'
  if (!form.agree) next.agree = '请先同意服务条款与隐私政策'
  errors.value = next
  return Object.keys(next).length === 0
}

async function submit() {
  if (submitting.value) return
  errorText.value = ''
  if (!validate()) return
  submitting.value = true
  try {
    // 注册接口直接返回令牌：注册即自动登录
    await register(form.email.trim().toLowerCase(), form.password)
    try {
      await loadMe()
    } catch (error) {
      /* 资料加载失败不阻断进入列表页 */
    }
    toast('注册成功，已自动登录', 'success')
    router.replace('/links')
  } catch (error) {
    errors.value = fieldErrors(error)
    if (error && error.code === 4003) {
      errorText.value = '该邮箱已被注册，请直接登录或使用其他邮箱。'
    } else if (error && error.code === 1002) {
      errorText.value = '注册请求过于频繁，请稍后再试。'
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
        <h1 style="margin-top: 40px;">注册只要 10 秒，<br />不需要收验证码。</h1>
        <p>免费用户可拥有 100 个短码池位，够你把常用链接全部收敛到一个域名下。</p>
        <div class="feats">
          <div class="feat"><span class="dot">1</span><div>邮箱 + 密码即可注册，不发送验证邮件</div></div>
          <div class="feat"><span class="dot">2</span><div>免费 100 个池位，VIP 10000 个</div></div>
          <div class="feat"><span class="dot">3</span><div>AI 不需要，短链只需要稳</div></div>
        </div>
      </div>
      <div class="foot">© 2026 短链服务</div>
    </aside>

    <main class="auth-main">
      <div class="auth-card">
        <h1>创建账号</h1>
        <p class="sub">已有账号？<router-link to="/login">直接登录</router-link></p>

        <div v-if="errorText" class="alert alert-danger" style="margin-bottom: 16px;">
          <div><span class="alert-title">{{ errorText }}</span></div>
        </div>

        <form novalidate @submit.prevent="submit">
          <div class="field">
            <label for="register-email">邮箱<span class="req">*</span></label>
            <input
              id="register-email"
              v-model="form.email"
              class="input"
              :class="{ invalid: errors.email }"
              type="email"
              placeholder="you@example.com"
              autocomplete="username"
            />
            <div v-if="errors.email" class="err">{{ errors.email }}</div>
            <div class="hint">不需要邮箱验证，仅用于登录与找回账号</div>
          </div>

          <div class="field">
            <label for="register-password">密码<span class="req">*</span></label>
            <input
              id="register-password"
              v-model="form.password"
              class="input"
              :class="{ invalid: errors.password }"
              type="password"
              placeholder="至少 8 位，含字母与数字"
              autocomplete="new-password"
            />
            <div v-if="errors.password" class="err">{{ errors.password }}</div>
          </div>

          <div class="field">
            <label for="register-confirm">确认密码<span class="req">*</span></label>
            <input
              id="register-confirm"
              v-model="form.confirm"
              class="input"
              :class="{ invalid: errors.confirm }"
              type="password"
              placeholder="再次输入密码"
              autocomplete="new-password"
            />
            <div v-if="errors.confirm" class="err">{{ errors.confirm }}</div>
          </div>

          <label class="switch" style="margin-bottom: 18px;">
            <input v-model="form.agree" type="checkbox" />
            <span class="track"></span>
            <span>我已阅读并同意服务条款与隐私政策</span>
          </label>
          <div v-if="errors.agree" class="err" style="margin-top: -10px; margin-bottom: 12px;">{{ errors.agree }}</div>

          <button class="btn btn-primary btn-lg btn-block" type="submit" :disabled="submitting">
            {{ submitting ? '创建中…' : '注册并登录' }}
          </button>
        </form>

        <p class="text-xs text-muted mt-2" style="text-align: center;">
          注册即获得免费额度：100 个短码池位 · 1 周 / 1 月 / 3 月有效期
        </p>
      </div>
    </main>
  </div>
</template>
