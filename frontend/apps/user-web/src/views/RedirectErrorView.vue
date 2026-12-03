<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()
const STATES = ['expired', 'deleted', 'paused', 'notfound', 'ratelimit']

// 访问者侧错误页：由网关 / 前端在 410 / 404 / 429 时承载（Q-07）
const state = computed(function () {
  const value = typeof route.query.state === 'string' ? route.query.state : ''
  return STATES.indexOf(value) >= 0 ? value : 'expired'
})

function goBack() {
  if (window.history.length > 1) window.history.back()
  else window.location.assign('/login')
}

function reloadPage() {
  window.location.reload()
}
</script>

<template>
  <div class="redirect-page">
    <div class="redirect-brand">
      <span class="logo">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
          <path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7" />
          <path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7" />
        </svg>
      </span>
      短链服务
    </div>

    <div v-if="state === 'expired'" class="redirect-card">
      <div class="status-icon ic-warn">
        <svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
          <circle cx="12" cy="12" r="9" />
          <path d="M12 7v5l3 2" />
        </svg>
      </div>
      <div class="status">410</div>
      <h1>这条短链已过期</h1>
      <p>链接的有效期已结束。<br />如果你认识这条链接的创建者，可以请对方续期后再访问。</p>
      <div class="actions">
        <button class="btn btn-primary" type="button" @click="goBack">返回上一页</button>
      </div>
    </div>

    <div v-else-if="state === 'deleted'" class="redirect-card">
      <div class="status-icon ic-danger">
        <svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
          <path d="M3 6h18" />
          <path d="M8 6V4h8v2" />
          <path d="M6 6l1 14h10l1-14" />
        </svg>
      </div>
      <div class="status">410</div>
      <h1>这条短链已被删除</h1>
      <p>创建者已主动删除该短链。短码不会被其他人重新使用，因此这里不会跳转到其他站点。</p>
      <div class="actions">
        <button class="btn btn-primary" type="button" @click="goBack">返回上一页</button>
      </div>
    </div>

    <div v-else-if="state === 'paused'" class="redirect-card">
      <div class="status-icon ic-muted">
        <svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
          <path d="M12 3l9 16H3z" />
          <path d="M12 9v4" />
          <path d="M12 16h.01" />
        </svg>
      </div>
      <div class="status">404</div>
      <h1>这条短链暂时不可用</h1>
      <p>链接已被创建者暂停，或因账号状态变化而暂停。<br />如果是你本人创建的，请登录后台检查会员状态。</p>
      <div class="actions">
        <router-link class="btn btn-primary" to="/login">登录我的后台</router-link>
      </div>
    </div>

    <div v-else-if="state === 'notfound'" class="redirect-card">
      <div class="status-icon ic-muted">
        <svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
          <circle cx="11" cy="11" r="7" />
          <path d="M20 20l-4-4" />
        </svg>
      </div>
      <div class="status">404</div>
      <h1>找不到这条短链</h1>
      <p>地址可能输入有误，或这条短链从未被创建。<br />短码区分大小写，请检查是否复制完整。</p>
      <div class="actions">
        <router-link class="btn btn-primary" to="/login">了解短链服务</router-link>
      </div>
    </div>

    <div v-else class="redirect-card">
      <div class="status-icon ic-warn">
        <svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
          <path d="M12 3l8 4v5c0 5-3.5 8-8 9-4.5-1-8-4-8-9V7z" />
          <path d="M12 9v4" />
          <path d="M12 16h.01" />
        </svg>
      </div>
      <div class="status">429</div>
      <h1>请求过于频繁</h1>
      <p>你的访问频率触发了限流保护。请稍等 1 分钟后重试。</p>
      <div class="actions">
        <button class="btn btn-primary" type="button" @click="reloadPage">重试</button>
      </div>
    </div>

    <p class="redirect-foot">
      这是访问者看到的页面：使用中 → 302 跳转；已过期 / 逻辑删除 → 410；已暂停 / 不存在 → 404；触发限流 → 429。
    </p>
  </div>
</template>
