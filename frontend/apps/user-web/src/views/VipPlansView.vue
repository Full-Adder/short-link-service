<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ensureMe,
  errorMessage,
  formatDateTime,
  formatPrice,
  listPlans,
  session
} from '../api'

const router = useRouter()
const plans = ref([])
const loading = ref(true)
const errorText = ref('')

const planFeatures = [
  '短码池位 10000 个',
  '自定义品牌短码（8–20 位）',
  '随机短链可设为「不过期」',
  '随机短链一键转永久',
  '优先客服通道'
]

const hasUser = computed(function () {
  return !!session.user
})
const isVip = computed(function () {
  return !!(session.user && session.user.vip && session.user.vip.isVip)
})
const vipExpireAt = computed(function () {
  return session.user && session.user.vip ? session.user.vip.expireAt : null
})
const pool = computed(function () {
  return session.user && session.user.pool ? session.user.pool : null
})
const monthlyPlan = computed(function () {
  const found = plans.value.find(function (plan) {
    return plan.durationDays <= 31
  })
  return found || null
})
const yearlyPlan = computed(function () {
  const found = plans.value.find(function (plan) {
    return plan.durationDays > 31
  })
  return found || null
})
const yearlySave = computed(function () {
  if (!monthlyPlan.value || !yearlyPlan.value) return ''
  const save = Number(monthlyPlan.value.price) * 12 - Number(yearlyPlan.value.price)
  if (!Number.isFinite(save) || save <= 0) return ''
  return '省 ¥' + save.toFixed(2) + ' / 年'
})
const monthlyEquivalent = computed(function () {
  if (!yearlyPlan.value) return ''
  const price = Number(yearlyPlan.value.price)
  if (!Number.isFinite(price)) return ''
  return '相当于 ¥' + (price / 12).toFixed(1) + ' / 月'
})
const poolPercent = computed(function () {
  if (!pool.value || !pool.value.capacity) return 0
  return Math.min(100, (pool.value.used / pool.value.capacity) * 100)
})
const poolWidth = computed(function () {
  if (poolPercent.value <= 0) return '0%'
  return Math.max(1, poolPercent.value).toFixed(2) + '%'
})

function planTitle(plan) {
  return plan.durationDays >= 365 ? '年付会员' : '月付会员'
}

function planPeriod(plan) {
  return plan.durationDays >= 365 ? '/ 年' : '/ 月'
}

function planNote(plan) {
  return plan.durationDays >= 365 ? monthlyEquivalent.value : '按月续费，随时停止'
}

function selectPlan(plan) {
  router.push({ path: '/vip/pay', query: { plan: plan.code } })
}

async function loadPlans() {
  loading.value = true
  errorText.value = ''
  try {
    const list = await listPlans()
    plans.value = Array.isArray(list) ? list : []
  } catch (error) {
    errorText.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

onMounted(function () {
  loadPlans()
  ensureMe().catch(function () {
    /* 登录失效由 api.js 统一处理 */
  })
})
</script>

<template>
  <div>
    <section v-if="!hasUser" class="card" style="margin-bottom: 18px;">
      <div class="card-body">
        <div class="sk-line w40 skeleton" style="height: 14px;"></div>
        <div class="sk-line w60 skeleton" style="height: 22px; margin-top: 10px;"></div>
      </div>
    </section>

    <section v-else-if="!isVip" class="card" style="margin-bottom: 18px;">
      <div class="card-body">
        <div class="flex justify-between items-center">
          <div>
            <div class="text-sm text-muted">当前版本</div>
            <div class="flex items-center gap-1 mt-1">
              <h2>免费版</h2>
              <span class="badge badge-paused">未开通 VIP</span>
            </div>
            <p v-if="pool" class="text-sm text-muted mt-1">
              已用池位 {{ pool.used }} / {{ pool.capacity }}，升级后提升至 10000 个并解锁自定义短码。
            </p>
          </div>
          <div class="text-right">
            <div class="text-sm text-muted">升级后立即生效</div>
            <div class="text-sm mt-1">池位提升至 <b>10000</b></div>
          </div>
        </div>
        <div
          v-if="pool"
          class="usage-bar"
          :class="{ warn: poolPercent >= 80 && poolPercent < 100, full: poolPercent >= 100 }"
          style="margin-top: 12px;"
        >
          <i :style="{ width: poolWidth }"></i>
        </div>
      </div>
    </section>

    <section v-else class="card" style="margin-bottom: 18px;">
      <div class="card-body">
        <div class="flex justify-between items-center">
          <div>
            <div class="text-sm text-muted">当前版本</div>
            <div class="flex items-center gap-1 mt-1">
              <h2>VIP</h2>
              <span class="badge badge-vip">有效</span>
            </div>
            <p class="text-sm text-muted mt-1">
              有效期至 <b class="mono">{{ formatDateTime(vipExpireAt) }}</b>
            </p>
          </div>
          <div v-if="pool" class="text-right">
            <div class="text-sm text-muted">池位</div>
            <div class="text-sm mt-1">{{ pool.used }} / <b>{{ pool.capacity }}</b></div>
          </div>
        </div>
        <div class="alert mt-2" style="margin-top: 14px;">
          <div>续费会<b>从当前到期时间往后累加</b>，不会从今天重新计算，不会造成时长损失。</div>
        </div>
      </div>
    </section>

    <div v-if="loading">
      <div class="grid grid-2">
        <div class="card"><div class="card-body">
          <div class="sk-line w60 skeleton" style="height: 18px;"></div>
          <div class="sk-line skeleton" style="height: 90px; margin-top: 16px;"></div>
          <div class="sk-line skeleton" style="height: 36px;"></div>
        </div></div>
        <div class="card"><div class="card-body">
          <div class="sk-line w60 skeleton" style="height: 18px;"></div>
          <div class="sk-line skeleton" style="height: 90px; margin-top: 16px;"></div>
          <div class="sk-line skeleton" style="height: 36px;"></div>
        </div></div>
      </div>
    </div>

    <div v-else-if="errorText" class="card">
      <div class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">套餐加载失败</h3>
        <p class="text-muted text-sm">{{ errorText }}</p>
        <div class="mt-2">
          <button class="btn btn-primary" type="button" @click="loadPlans">重试</button>
        </div>
      </div>
    </div>

    <div v-else-if="plans.length === 0" class="card">
      <div class="empty">
        <div class="art">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M3 8l4.5 3.5L12 5l4.5 6.5L21 8l-2 11H5L3 8z" />
          </svg>
        </div>
        <h3>暂无可购买的套餐</h3>
        <p>套餐信息暂未配置，请稍后重试或联系管理员。</p>
      </div>
    </div>

    <div v-else class="plan-grid">
      <div
        v-for="plan in plans"
        :key="plan.code"
        class="plan"
        :class="{ featured: yearlySave && plan.durationDays >= 365 }"
      >
        <span v-if="yearlySave && plan.durationDays >= 365" class="tag">{{ yearlySave }}</span>
        <h3>{{ planTitle(plan) }}</h3>
        <div class="price">
          <span class="cur">¥</span>
          <span class="amt">{{ formatPrice(plan.price) }}</span>
          <span class="per">{{ planPeriod(plan) }}</span>
        </div>
        <div class="save" :style="plan.durationDays >= 365 ? '' : 'color: var(--muted-2);'">{{ planNote(plan) }}</div>
        <ul>
          <li v-for="feature in planFeatures" :key="feature">
            <span class="ok">✓</span> {{ feature }}
          </li>
          <li v-if="plan.durationDays >= 365">
            <span class="ok">✓</span> 年付仅折扣，不附加额外权益
          </li>
        </ul>
        <button
          class="btn btn-block"
          :class="yearlySave && plan.durationDays >= 365 ? 'btn-primary' : ''"
          type="button"
          @click="selectPlan(plan)"
        >选择{{ plan.durationDays >= 365 ? '年付' : '月付' }}</button>
      </div>
    </div>

    <section class="card mt-3">
      <div class="card-head"><h2>权益对比</h2></div>
      <div class="table-wrap">
        <table class="table">
          <thead>
            <tr><th>能力</th><th style="width: 160px;">免费版</th><th style="width: 160px;">VIP</th></tr>
          </thead>
          <tbody>
            <tr><td>短码池位</td><td>100 个</td><td><b>10000 个</b></td></tr>
            <tr><td>随机短链</td><td>1 周 / 1 月 / 3 月</td><td>1 周 / 1 月 / 3 月 / 不过期</td></tr>
            <tr><td>自定义短码</td><td class="text-muted">—</td><td><b>8–20 位，支持品牌化</b></td></tr>
            <tr><td>短链续期</td><td>仅 3 月档，最多 2 次</td><td>3 月档可续期，随机短链可一键转永久</td></tr>
            <tr><td>永久短链</td><td class="text-muted">—</td><td>有，需保持 VIP 有效</td></tr>
            <tr><td>点击统计</td><td>总次数</td><td>总次数</td></tr>
          </tbody>
        </table>
      </div>
    </section>

    <p class="text-xs text-muted mt-2" style="text-align: center;">
      本期为虚拟支付演示：下单后会进入模拟收银台，可一键模拟支付成功。切换真实支付只需改服务端配置，页面不变。
    </p>
  </div>
</template>
