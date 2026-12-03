<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { setTokens } from '@shortlink/ui/auth'
import { adminLogin, clearAdminSession, errorText, saveAdminSession } from '../api'

const route = useRoute()
const router = useRouter()

const formRef = ref(null)
const loading = ref(false)
const banner = ref('')
const form = reactive({ email: '', password: '' })

const rules = {
  email: [
    { required: true, message: '请输入管理员邮箱', trigger: 'blur' },
    { type: 'email', message: '邮箱格式不正确', trigger: ['blur', 'change'] }
  ],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }]
}

const REASON_TIPS = {
  expired: '登录状态已失效，请重新登录',
  forbidden: '当前账号没有管理员权限，请使用管理员账号登录',
  banned: '该账号已被封禁，无法访问管理后台'
}

onMounted(() => {
  const reason = typeof route.query.reason === 'string' ? route.query.reason : ''
  if (reason === 'logout') {
    ElMessage.success('已退出登录')
    return
  }
  if (REASON_TIPS[reason]) banner.value = REASON_TIPS[reason]
})

function describeLoginError(error) {
  const code = Number(error && error.code)
  if (code === 2005) return '该账号没有管理员权限，请使用管理员账号登录'
  if (code === 4004) return '邮箱或密码不正确，请检查后重试'
  if (code === 2003) return '该账号已被封禁，无法登录管理后台'
  return errorText(error, '登录失败，请稍后重试')
}

async function handleSubmit() {
  if (loading.value) return
  banner.value = ''
  const formEl = formRef.value
  if (!formEl) return

  let valid = false
  try {
    valid = await formEl.validate()
  } catch {
    valid = false
  }
  if (!valid) return

  loading.value = true
  try {
    const auth = await adminLogin(form.email.trim(), form.password)
    setTokens(auth.accessToken, auth.refreshToken)
    saveAdminSession(auth)
    ElMessage.success('登录成功')
    const redirect =
      typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/admin/')
        ? route.query.redirect
        : '/admin/dashboard'
    await router.replace(redirect)
  } catch (error) {
    clearAdminSession()
    banner.value = describeLoginError(error)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="admin-login-page">
    <aside class="admin-login-side">
      <div class="admin-login-brand">
        <span class="admin-brand-logo">短</span>
        <span>短链服务 · 管理后台</span>
      </div>

      <div>
        <div class="admin-login-hero">
          <h1>治理、对账与监管<br />都在同一个后台</h1>
          <p>
            管理端与用户端使用相互独立的鉴权体系。所有人工干预都会写入审计日志，管理员对全站短链只有只读权限。
          </p>
          <div class="admin-login-features">
            <div class="admin-login-feature">
              <span class="feature-dot">1</span>
              <div>用户检索、封禁与解封，操作原因必填并留痕</div>
            </div>
            <div class="admin-login-feature">
              <span class="feature-dot">2</span>
              <div>会员调整只能延长，避免误操作造成降级</div>
            </div>
            <div class="admin-login-feature">
              <span class="feature-dot">3</span>
              <div>订单回调结果与全站短链点击趋势可追溯</div>
            </div>
          </div>
        </div>
      </div>

      <div class="admin-login-foot">© 2026 短链服务 · 管理后台</div>
    </aside>

    <main class="admin-login-main">
      <div class="admin-login-card">
        <div class="admin-login-mobile-brand">
          <span class="admin-brand-logo">短</span>
          <span>短链服务 · 管理后台</span>
        </div>

        <h1 class="admin-login-title">管理员登录</h1>
        <p class="admin-login-subtitle">仅管理员账号可访问管理接口，普通用户请前往用户端登录。</p>

        <el-alert
          v-if="banner"
          class="admin-login-alert"
          :title="banner"
          type="error"
          :closable="false"
          show-icon
        />

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          label-position="top"
          size="large"
          @submit.prevent="handleSubmit"
        >
          <el-form-item label="管理员邮箱" prop="email">
            <el-input
              v-model="form.email"
              placeholder="admin@example.com"
              autocomplete="username"
              clearable
            />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input
              v-model="form.password"
              type="password"
              placeholder="请输入登录密码"
              autocomplete="current-password"
              show-password
            />
          </el-form-item>
          <el-form-item>
            <el-button
              type="primary"
              native-type="submit"
              class="admin-login-submit"
              :loading="loading"
            >
              登录管理后台
            </el-button>
          </el-form-item>
        </el-form>

        <p class="admin-login-hint">
          提示：管理员令牌与用户令牌受众不同，普通用户账号登录管理后台会被拒绝（错误码 2005）。
        </p>
      </div>
    </main>
  </div>
</template>
