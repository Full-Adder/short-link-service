<script setup>
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import {
  createOrder,
  ensureMe,
  errorMessage,
  fieldErrors,
  formatDateTime,
  formatMoney,
  getOrder,
  listPlans,
  loadMe,
  paymentChannels,
  PROVIDER_LABELS,
  safeUrl,
  session,
  virtualCallback
} from '../api'

const route = useRoute()
const toast = inject('toast', function () {})

const plans = ref([])
const plan = ref(null)
const allProviders = [
  { value: 'VIRTUAL', label: '虚拟支付', desc: '开发环境模拟支付，不会真实扣款', logoClass: 'virtual', logoText: '虚' },
  { value: 'ALIPAY', label: '支付宝', desc: '沙箱扫码（需服务端启用）', logoClass: 'alipay', logoText: '支' },
  { value: 'WECHAT', label: '微信支付', desc: '沙箱扫码（需服务端启用）', logoClass: 'wechat', logoText: '微' }
]
const providers = ref(allProviders)
const provider = ref('VIRTUAL')
const stage = ref('loading')
const order = ref(null)
const paidOrder = ref(null)
const errorText = ref('')
const providerError = ref('')
const submitting = ref(false)
const paying = ref(false)
const remaining = ref(0)

let pollTimer = null
let countdownTimer = null
let pollCount = 0

const selectedProvider = computed(function () {
  const found = providers.value.find(function (item) {
    return item.value === provider.value
  })
  return found || providers.value[0]
})
const successOrder = computed(function () {
  return paidOrder.value || order.value
})
const planPriceText = computed(function () {
  if (order.value && order.value.amount) return formatMoney(order.value.amount)
  return plan.value ? formatMoney(plan.value.price) : '—'
})
const planDesc = computed(function () {
  if (!plan.value) return ''
  return plan.value.durationDays >= 365
    ? '有效期 1 年，到期后自动降为免费权益'
    : '有效期 1 个月，到期后自动降为免费权益'
})
const isVirtual = computed(function () {
  return !!(order.value && order.value.payParams && order.value.payParams.mode === 'virtual')
})
const qrCode = computed(function () {
  return order.value && order.value.payParams ? (order.value.payParams.qrCode || '') : ''
})
const payUrl = computed(function () {
  return order.value && order.value.payParams ? (order.value.payParams.payUrl || '') : ''
})
const vipExpireAt = computed(function () {
  return session.user && session.user.vip ? session.user.vip.expireAt : null
})
const countdownText = computed(function () {
  const total = Math.max(0, remaining.value)
  const minutes = String(Math.floor(total / 60)).padStart(2, '0')
  const seconds = String(total % 60).padStart(2, '0')
  return minutes + ':' + seconds
})
const payingPercent = computed(function () {
  if (remaining.value <= 0) return 0
  return Math.min(100, Math.max(0, Math.round(((1800 - remaining.value) / 1800) * 100)))
})

function providerLabel(value) {
  return PROVIDER_LABELS[value] || value || '—'
}

function stopPolling() {
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
}

function stopCountdown() {
  if (countdownTimer) {
    clearInterval(countdownTimer)
    countdownTimer = null
  }
}

function startCountdown(payExpireAt) {
  stopCountdown()
  const update = function () {
    const diff = payExpireAt ? Math.floor((new Date(payExpireAt).getTime() - Date.now()) / 1000) : 0
    remaining.value = Math.max(0, diff)
    if (remaining.value <= 0) {
      stopCountdown()
      if (stage.value === 'paying') {
        stopPolling()
        paying.value = false
        stage.value = 'timeout'
      }
    }
  }
  update()
  countdownTimer = setInterval(update, 1000)
}

async function handleOrderStatus(current) {
  if (!current) return
  if (current.status === 'PAID') {
    stopPolling()
    stopCountdown()
    paying.value = false
    paidOrder.value = current
    stage.value = 'success'
    try {
      await loadMe()
    } catch (error) {
      /* VIP 状态刷新失败不阻断支付成功页 */
    }
    toast('支付成功，VIP 已生效', 'success')
  } else if (current.status === 'TIMEOUT' || current.status === 'CLOSED') {
    stopPolling()
    stopCountdown()
    paying.value = false
    stage.value = 'timeout'
  }
}

function startPolling() {
  stopPolling()
  pollCount = 0
  const tick = async function () {
    if (!order.value) return
    try {
      const current = await getOrder(order.value.orderNo)
      if (current.status === 'PAID' || current.status === 'TIMEOUT' || current.status === 'CLOSED') {
        await handleOrderStatus(current)
        return
      }
    } catch (error) {
      /* 网络抖动时继续轮询 */
    }
    pollCount += 1
    if (pollCount >= 15) {
      paying.value = false
      toast('暂未查询到支付结果，请稍后在订单页刷新', 'warn')
      return
    }
    pollTimer = setTimeout(tick, 2000)
  }
  pollTimer = setTimeout(tick, 800)
}

async function refreshOrderOnce() {
  if (!order.value) return
  try {
    const current = await getOrder(order.value.orderNo)
    await handleOrderStatus(current)
    if (current.status === 'PENDING') toast('订单仍为待支付状态', 'warn')
  } catch (error) {
    toast(errorMessage(error), 'error')
  }
}

function createNotificationId() {
  if (window.crypto && typeof window.crypto.randomUUID === 'function') return window.crypto.randomUUID()
  return 'virtual-' + Date.now() + '-' + Math.random().toString(16).slice(2)
}

async function startPay() {
  if (submitting.value || !plan.value) return
  submitting.value = true
  errorText.value = ''
  providerError.value = ''
  try {
    const created = await createOrder(plan.value.code, provider.value)
    order.value = created
    paidOrder.value = null
    if (created.status === 'PAID') {
      await handleOrderStatus(created)
      return
    }
    if (created.status === 'TIMEOUT' || created.status === 'CLOSED') {
      stage.value = 'timeout'
      return
    }
    errorText.value = ''
    stage.value = 'paying'
    startCountdown(created.payExpireAt)
    if (!(created.payParams && created.payParams.mode === 'virtual')) startPolling()
  } catch (error) {
    const fields = fieldErrors(error)
    providerError.value = fields.provider || ''
    errorText.value = errorMessage(error)
    toast(errorText.value, 'error')
  } finally {
    submitting.value = false
  }
}

async function payVirtual() {
  if (!order.value || paying.value) return
  paying.value = true
  errorText.value = ''
  try {
    await virtualCallback({
      orderNo: order.value.orderNo,
      result: 'SUCCESS',
      notificationId: createNotificationId(),
      amount: order.value.amount
    })
    toast('已提交模拟支付，正在确认订单状态…', 'success')
    startPolling()
  } catch (error) {
    paying.value = false
    errorText.value = errorMessage(error)
    toast(errorText.value, 'error')
  }
}

async function payVirtualFail() {
  if (!order.value || paying.value) return
  paying.value = true
  try {
    await virtualCallback({
      orderNo: order.value.orderNo,
      result: 'FAIL',
      notificationId: createNotificationId(),
      amount: order.value.amount
    })
    stopPolling()
    stopCountdown()
    errorText.value = '支付被取消或渠道返回失败，订单仍处于待支付状态，你可以重新发起支付。'
    stage.value = 'failed'
  } catch (error) {
    errorText.value = errorMessage(error)
    toast(errorText.value, 'error')
  } finally {
    paying.value = false
  }
}

function retryPay() {
  stopPolling()
  stopCountdown()
  paying.value = false
  errorText.value = ''
  providerError.value = ''
  stage.value = 'confirm'
}

async function init() {
  stage.value = 'loading'
  try {
    const results = await Promise.all([
      listPlans(),
      ensureMe().catch(function () {
        return null
      })
    ])
    plans.value = Array.isArray(results[0]) ? results[0] : []
    const requested = typeof route.query.plan === 'string' ? route.query.plan : ''
    plan.value = plans.value.find(function (item) {
      return item.code === requested
    }) || plans.value[0] || null
    if (!plan.value) {
      stage.value = 'error'
      errorText.value = '暂无可购买的套餐，请稍后重试'
      return
    }

    const orderNo = typeof route.query.orderNo === 'string' ? route.query.orderNo : ''
    if (orderNo) {
      try {
        const existing = await getOrder(orderNo)
        order.value = existing
        if (existing.provider) provider.value = existing.provider
        const matched = plans.value.find(function (item) {
          return item.code === existing.planCode
        })
        if (matched) plan.value = matched
        if (existing.status === 'PAID') {
          paidOrder.value = existing
          stage.value = 'success'
          loadMe().catch(function () {})
          return
        }
        if (existing.status === 'TIMEOUT' || existing.status === 'CLOSED') {
          stage.value = 'timeout'
          return
        }
      } catch (error) {
        toast(errorMessage(error), 'warn')
      }
    }
    stage.value = 'confirm'
  } catch (error) {
    stage.value = 'error'
    errorText.value = errorMessage(error)
  }
}

async function loadPayChannels() {
  try {
    const channels = await paymentChannels()
    if (channels && channels.length) {
      const enabled = new Set(channels.map(function (item) { return item.provider }))
      providers.value = allProviders.filter(function (item) { return enabled.has(item.value) })
      if (!providers.value.some(function (item) { return item.value === provider.value })) {
        provider.value = providers.value[0].value
      }
    }
  } catch (error) {
    // 渠道状态接口失败时保留默认列表，下单仍由后端 4001 校验
  }
}

loadPayChannels()
onMounted(init)
onBeforeUnmount(function () {
  stopPolling()
  stopCountdown()
})
</script>

<template>
  <div>
    <div v-if="stage === 'loading'" class="card">
      <div class="card-body">
        <div class="sk-line w40 skeleton" style="height: 18px;"></div>
        <div class="sk-line skeleton" style="height: 90px; margin-top: 18px;"></div>
        <div class="sk-line skeleton" style="height: 38px;"></div>
      </div>
    </div>

    <div v-else-if="stage === 'error'" class="card">
      <div class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">收银台加载失败</h3>
        <p class="text-muted text-sm">{{ errorText }}</p>
        <div class="mt-2 flex gap-1" style="justify-content: center;">
          <button class="btn btn-primary" type="button" @click="init">重新加载</button>
          <router-link class="btn" to="/vip">返回套餐</router-link>
        </div>
      </div>
    </div>

    <template v-else-if="stage === 'confirm' && plan">
      <section class="card">
        <div class="card-head">
          <h2>确认订单</h2>
          <span v-if="order && order.orderNo" class="text-sm text-muted">
            订单号 <span class="mono">{{ order.orderNo }}</span>
          </span>
        </div>
        <div class="card-body">
          <div class="flex justify-between items-center" style="padding-bottom: 14px; border-bottom: 1px solid var(--border);">
            <div>
              <div style="font-weight: 650; font-size: 15px;">{{ plan.name }}</div>
              <div class="text-sm text-muted">{{ planDesc }}</div>
            </div>
            <div style="font-size: 26px; font-weight: 700; letter-spacing: -.02em;">{{ planPriceText }}</div>
          </div>

          <div class="mt-2">
            <label style="display: block; font-size: 13px; font-weight: 600; margin-bottom: 9px;">选择支付方式</label>
            <div class="pay-methods">
              <div
                v-for="item in providers"
                :key="item.value"
                class="pay-method"
                :class="{ active: provider === item.value }"
                @click="provider = item.value"
              >
                <span class="logo-sq" :class="item.logoClass">{{ item.logoText }}</span>
                <div>
                  <div class="t">{{ item.label }}</div>
                  <div class="d">{{ item.desc }}</div>
                </div>
              </div>
            </div>
            <div v-if="providerError" class="err">{{ providerError }}</div>
            <div class="hint" style="margin-top: 8px;">
              当前开发环境默认启用虚拟支付；选择未启用的渠道时下单会提示参数校验失败。
            </div>
          </div>

          <div v-if="errorText" class="alert alert-danger mt-2"><div>{{ errorText }}</div></div>
          <div class="alert alert-warn mt-2">
            <div>订单创建后 30 分钟内需完成支付，超时订单将自动关闭（可重新下单）。</div>
          </div>
        </div>
        <div class="card-foot">
          <router-link class="btn" to="/vip">返回套餐</router-link>
          <button class="btn btn-primary btn-lg" type="button" :disabled="submitting" @click="startPay">
            {{ submitting ? '下单中…' : ((order && order.status === 'PENDING' ? '继续支付 ' : '立即支付 ') + planPriceText) }}
          </button>
        </div>
      </section>
    </template>

    <template v-else-if="stage === 'paying' && order">
      <section class="card">
        <div class="card-head">
          <h2>请完成支付</h2>
          <span class="badge badge-beta">{{ isVirtual ? '虚拟支付' : providerLabel(order.provider) }}</span>
        </div>
        <div class="card-body">
          <div v-if="isVirtual" class="mockpay">
            <span class="tag">虚拟支付 · 不会产生真实扣款</span>
            <div class="qr">
              <svg viewBox="0 0 24 24" width="34" height="34" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
                <rect x="3" y="3" width="7" height="7" rx="1" />
                <rect x="14" y="3" width="7" height="7" rx="1" />
                <rect x="3" y="14" width="7" height="7" rx="1" />
                <path d="M14 14h3v3h-3z" />
                <path d="M20 20h1" />
              </svg>
            </div>
            <div class="text-sm text-muted">点击下方按钮模拟支付成功，系统会通过回调把订单置为已支付</div>
            <div class="mono mt-1" style="font-size: 13px;">
              订单 {{ order.orderNo }} · 金额 <b>{{ formatMoney(order.amount) }}</b>
            </div>
            <div class="mt-2 flex gap-1" style="justify-content: center;">
              <button class="btn btn-primary" type="button" :disabled="paying" @click="payVirtual">
                {{ paying ? '确认中…' : '模拟支付成功' }}
              </button>
              <button class="btn btn-danger" type="button" :disabled="paying" @click="payVirtualFail">模拟支付失败</button>
            </div>
          </div>

          <div v-else class="mockpay">
            <span class="tag">沙箱渠道 · 不会产生真实扣款</span>
            <div class="qr">
              <svg viewBox="0 0 24 24" width="34" height="34" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
                <rect x="3" y="3" width="7" height="7" rx="1" />
                <rect x="14" y="3" width="7" height="7" rx="1" />
                <rect x="3" y="14" width="7" height="7" rx="1" />
                <path d="M14 14h3v3h-3z" />
                <path d="M20 20h1" />
              </svg>
            </div>
            <div class="text-sm text-muted">请使用 {{ providerLabel(order.provider) }} 扫码完成支付</div>
            <div v-if="qrCode" class="mono mt-1" style="font-size: 12px; word-break: break-all;">{{ qrCode }}</div>
            <div v-if="payUrl" class="mt-2">
              <a class="btn" :href="safeUrl(payUrl)" target="_blank" rel="noopener noreferrer">打开支付页</a>
            </div>
          </div>

          <div v-if="errorText" class="alert alert-danger mt-2"><div>{{ errorText }}</div></div>

          <div class="progress mt-2"><i :style="{ width: payingPercent + '%' }"></i></div>
          <p class="text-xs text-muted mt-1" style="text-align: center;">
            正在等待支付回调…（剩余 <b class="mono">{{ countdownText }}</b>，每 2 秒轮询一次订单状态）
          </p>
          <div class="flex gap-1 mt-2" style="justify-content: center;">
            <button class="btn" type="button" @click="refreshOrderOnce">立即查询支付结果</button>
            <router-link class="btn" to="/orders">查看我的订单</router-link>
          </div>
        </div>
      </section>
    </template>

    <template v-else-if="stage === 'success' && successOrder">
      <section class="card">
        <div class="card-body" style="text-align: center; padding: 40px 24px;">
          <div style="width: 56px; height: 56px; border-radius: 50%; background: var(--success-bg); color: var(--success); display: grid; place-items: center; margin: 0 auto 16px;">
            <span style="font-size: 26px;">✓</span>
          </div>
          <h2>支付成功，VIP 已生效</h2>
          <p class="text-sm text-muted mt-1">有效期已累加，你现在拥有 10000 个短码池位与自定义短码能力。</p>

          <div class="card mt-3" style="text-align: left; max-width: 440px; margin-left: auto; margin-right: auto;">
            <div class="card-body">
              <dl class="kv" style="grid-template-columns: auto 1fr; gap: 8px 16px;">
                <dt>订单号</dt>
                <dd class="mono">{{ successOrder.orderNo }}</dd>
                <dt>支付方式</dt>
                <dd>{{ providerLabel(successOrder.provider) }}</dd>
                <dt>支付金额</dt>
                <dd>{{ formatMoney(successOrder.amount) }}</dd>
                <dt>支付时间</dt>
                <dd class="mono">{{ formatDateTime(successOrder.paidAt) }}</dd>
                <dt>会员到期</dt>
                <dd class="mono">{{ vipExpireAt ? formatDateTime(vipExpireAt) : '—' }}</dd>
              </dl>
            </div>
          </div>

          <div class="flex gap-1 mt-3" style="justify-content: center;">
            <router-link class="btn" to="/orders">查看订单</router-link>
            <router-link class="btn btn-primary" to="/links">返回我的短链</router-link>
          </div>
        </div>
      </section>
    </template>

    <template v-else-if="stage === 'failed'">
      <section class="card">
        <div class="error-box">
          <div class="code-big" style="color: #fecaca;">×</div>
          <h3 style="margin: 10px 0 6px;">支付未完成</h3>
          <p class="text-muted text-sm">{{ errorText || '支付被取消或渠道返回失败，订单仍处于待支付状态。' }}</p>
          <div class="mt-2 flex gap-1" style="justify-content: center;">
            <button class="btn btn-primary" type="button" @click="retryPay">重新支付</button>
            <router-link class="btn" to="/orders">查看订单</router-link>
          </div>
        </div>
      </section>
    </template>

    <template v-else-if="stage === 'timeout'">
      <section class="card">
        <div class="error-box">
          <div class="code-big" style="color: #fde68a;">⌛</div>
          <h3 style="margin: 10px 0 6px;">支付超时</h3>
          <p class="text-muted text-sm">订单创建后 30 分钟未支付，已自动关闭。若已扣款请联系客服并提供订单号。</p>
          <div class="mt-2 flex gap-1" style="justify-content: center;">
            <router-link class="btn btn-primary" to="/vip">重新下单</router-link>
            <router-link class="btn" to="/orders">查看订单</router-link>
          </div>
        </div>
      </section>
    </template>
  </div>
</template>
