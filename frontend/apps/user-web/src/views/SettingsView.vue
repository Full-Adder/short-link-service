<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import {
  changePassword,
  errorMessage,
  fieldErrors,
  formatDateTime,
  loadMe,
  session,
  updateProfile
} from '../api'

const toast = inject('toast', function () {})

const loading = ref(true)
const loadError = ref('')
const email = ref('')
const nickname = ref('')
const role = ref('USER')
const createdAt = ref('')

const savingProfile = ref(false)
const profileErrors = ref({})
const profileError = ref('')

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const pwdErrors = ref({})
const pwdError = ref('')
const changingPassword = ref(false)

const PASSWORD_PATTERN = /^(?=.*[A-Za-z])(?=.*\d).{8,64}$/

const vip = computed(function () {
  return session.user && session.user.vip ? session.user.vip : null
})
const pool = computed(function () {
  return session.user && session.user.pool ? session.user.pool : null
})
const isVip = computed(function () {
  return !!(vip.value && vip.value.isVip)
})
const poolPercent = computed(function () {
  if (!pool.value || !pool.value.capacity) return 0
  return Math.min(100, (pool.value.used / pool.value.capacity) * 100)
})
const poolWidth = computed(function () {
  if (poolPercent.value <= 0) return '0%'
  return Math.max(1, poolPercent.value).toFixed(2) + '%'
})

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const me = await loadMe()
    email.value = me.email || ''
    nickname.value = me.nickname || ''
    role.value = me.role || 'USER'
    createdAt.value = me.createdAt || ''
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  if (savingProfile.value) return
  profileErrors.value = {}
  profileError.value = ''
  const name = nickname.value.trim()
  if (!name) {
    profileErrors.value.nickname = '昵称不能为空'
    return
  }
  if (name.length > 20) {
    profileErrors.value.nickname = '昵称需为 1–20 个字符'
    return
  }
  savingProfile.value = true
  try {
    const me = await updateProfile(name)
    nickname.value = me.nickname || ''
    toast('资料已保存', 'success')
  } catch (error) {
    profileErrors.value = fieldErrors(error)
    if (error && error.code === 4001) profileErrors.value.nickname = profileErrors.value.nickname || '昵称需为 1–20 个字符'
    profileError.value = errorMessage(error)
  } finally {
    savingProfile.value = false
  }
}

async function changePwd() {
  if (changingPassword.value) return
  pwdErrors.value = {}
  pwdError.value = ''
  if (!oldPassword.value) {
    pwdErrors.value.oldPassword = '请输入当前密码'
    return
  }
  if (!PASSWORD_PATTERN.test(newPassword.value)) {
    pwdErrors.value.newPassword = '需 8–64 位，且同时包含字母与数字'
    return
  }
  if (newPassword.value === oldPassword.value) {
    pwdErrors.value.newPassword = '新密码不能与当前密码相同'
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    pwdErrors.value.confirmPassword = '两次输入的新密码不一致'
    return
  }
  changingPassword.value = true
  try {
    await changePassword(oldPassword.value, newPassword.value)
    oldPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
    toast('密码已修改，其他设备需重新登录', 'success')
  } catch (error) {
    pwdErrors.value = fieldErrors(error)
    if (error && error.code === 4004) {
      pwdErrors.value.oldPassword = '当前密码不正确'
      pwdError.value = '当前密码不正确，请重新输入。'
    } else {
      pwdError.value = errorMessage(error)
    }
  } finally {
    changingPassword.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <div v-if="loading" class="card">
      <div class="card-body">
        <div class="sk-line w40 skeleton" style="height: 18px;"></div>
        <div class="sk-line skeleton" style="height: 38px; margin-top: 16px;"></div>
        <div class="sk-line skeleton" style="height: 38px;"></div>
      </div>
    </div>

    <div v-else-if="loadError" class="card">
      <div class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">加载失败</h3>
        <p class="text-muted text-sm">{{ loadError }}</p>
        <div class="mt-2">
          <button class="btn btn-primary" type="button" @click="load">重新加载</button>
        </div>
      </div>
    </div>

    <div v-else>
      <section class="card">
        <div class="card-head"><h2>基本信息</h2></div>
        <div class="card-body">
          <div class="field">
            <label for="settings-email">登录邮箱</label>
            <input id="settings-email" class="input" :value="email" disabled />
            <div class="hint">邮箱用于登录，本期不支持修改</div>
          </div>
          <div class="field">
            <label for="settings-nickname">昵称</label>
            <input
              id="settings-nickname"
              v-model="nickname"
              class="input"
              :class="{ invalid: profileErrors.nickname }"
              maxlength="20"
            />
            <div v-if="profileErrors.nickname" class="err">{{ profileErrors.nickname }}</div>
            <div class="hint">1–20 个字符，可留空；用于个人识别</div>
          </div>
          <div class="field" style="margin-bottom: 0;">
            <label>当前版本</label>
            <div class="flex items-center gap-1">
              <span v-if="isVip" class="badge badge-vip">VIP</span>
              <span v-else class="badge badge-paused">免费版</span>
              <span v-if="isVip" class="text-sm text-muted">有效期至 <span class="mono">{{ formatDateTime(vip.expireAt) }}</span></span>
              <span v-else class="text-sm text-muted">升级 VIP 可获得 10000 个池位与自定义短码</span>
            </div>
          </div>
          <div v-if="profileError" class="alert alert-danger mt-2"><div>{{ profileError }}</div></div>
        </div>
        <div class="card-foot">
          <span class="text-sm text-muted">注册于 {{ formatDateTime(createdAt) }}</span>
          <button class="btn btn-primary" type="button" :disabled="savingProfile" @click="saveProfile">
            {{ savingProfile ? '保存中…' : '保存资料' }}
          </button>
        </div>
      </section>

      <section class="card">
        <div class="card-head">
          <h2>会员与池位</h2>
          <span class="badge badge-brand no-dot">{{ pool ? (pool.tier === 'VIP' ? 'VIP' : '免费版') : '—' }}</span>
        </div>
        <div class="card-body">
          <div v-if="pool" class="flex justify-between items-center" style="margin-bottom: 10px;">
            <div class="text-sm">
              已用 <b>{{ pool.used }}</b> / {{ pool.capacity }} 个池位
              <span class="text-muted">（含已删除与已过期）</span>
            </div>
            <router-link class="text-sm" to="/links/restore">可恢复 {{ pool.restorableCount }} 条 →</router-link>
          </div>
          <div v-if="pool" class="usage-bar" :class="{ warn: poolPercent >= 80 && poolPercent < 100, full: poolPercent >= 100 }">
            <i :style="{ width: poolWidth }"></i>
          </div>
          <div class="flex justify-between items-center mt-2">
            <router-link class="btn btn-sm" to="/vip">{{ isVip ? '续费 VIP' : '开通 VIP' }}</router-link>
            <span class="text-xs text-muted">角色：{{ role === 'USER' ? '普通用户' : role }}</span>
          </div>
        </div>
      </section>

      <section class="card">
        <div class="card-head">
          <h2>修改密码</h2>
          <span class="badge badge-beta no-dot">安全</span>
        </div>
        <div class="card-body">
          <div v-if="pwdError" class="alert alert-danger" style="margin-bottom: 16px;"><div>{{ pwdError }}</div></div>
          <div class="field">
            <label for="settings-old-password">当前密码<span class="req">*</span></label>
            <input
              id="settings-old-password"
              v-model="oldPassword"
              class="input"
              :class="{ invalid: pwdErrors.oldPassword }"
              type="password"
              placeholder="请输入当前密码"
              autocomplete="current-password"
            />
            <div v-if="pwdErrors.oldPassword" class="err">{{ pwdErrors.oldPassword }}</div>
          </div>
          <div class="field">
            <label for="settings-new-password">新密码<span class="req">*</span></label>
            <input
              id="settings-new-password"
              v-model="newPassword"
              class="input"
              :class="{ invalid: pwdErrors.newPassword }"
              type="password"
              placeholder="8–64 位，含字母与数字"
              autocomplete="new-password"
            />
            <div v-if="pwdErrors.newPassword" class="err">{{ pwdErrors.newPassword }}</div>
            <div class="hint">修改成功后，其他设备的登录状态会立即失效</div>
          </div>
          <div class="field" style="margin-bottom: 0;">
            <label for="settings-confirm-password">确认新密码<span class="req">*</span></label>
            <input
              id="settings-confirm-password"
              v-model="confirmPassword"
              class="input"
              :class="{ invalid: pwdErrors.confirmPassword }"
              type="password"
              placeholder="再次输入新密码"
              autocomplete="new-password"
            />
            <div v-if="pwdErrors.confirmPassword" class="err">{{ pwdErrors.confirmPassword }}</div>
          </div>
        </div>
        <div class="card-foot">
          <span class="text-sm text-muted">改密会递增令牌版本，旧令牌立即失效</span>
          <button class="btn btn-primary" type="button" :disabled="changingPassword" @click="changePwd">
            {{ changingPassword ? '修改中…' : '修改密码' }}
          </button>
        </div>
      </section>
    </div>
  </div>
</template>
