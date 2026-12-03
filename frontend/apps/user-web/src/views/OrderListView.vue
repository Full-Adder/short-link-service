<script setup>
import { computed, onMounted, ref } from 'vue'
import {
  errorMessage,
  formatDateTime,
  formatMoney,
  listOrders,
  ORDER_STATUS,
  paginationItems,
  PROVIDER_LABELS
} from '../api'

const statusTabs = [
  { value: '', label: '全部' },
  { value: 'PENDING', label: '待支付' },
  { value: 'PAID', label: '已支付' },
  { value: 'TIMEOUT', label: '已超时' },
  { value: 'CLOSED', label: '已关闭' }
]
const status = ref('')
const page = ref(1)
const size = 20
const data = ref({ page: 1, size: size, total: 0, list: [] })
const loading = ref(true)
const errorText = ref('')

const totalPages = computed(function () {
  return Math.max(1, Math.ceil((data.value.total || 0) / (data.value.size || size)))
})
const pageItems = computed(function () {
  return paginationItems(data.value.page || page.value, totalPages.value)
})

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    data.value = await listOrders({ status: status.value, page: page.value, size: size })
  } catch (error) {
    errorText.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

function changeStatus(value) {
  if (status.value === value) return
  status.value = value
  page.value = 1
  load()
}

function goPage(target) {
  if (target < 1 || target > totalPages.value || target === page.value) return
  page.value = target
  load()
}

function statusOf(value) {
  return ORDER_STATUS[value] || { label: value, badge: 'badge' }
}

function providerLabel(value) {
  return PROVIDER_LABELS[value] || value || '—'
}

onMounted(load)
</script>

<template>
  <div>
    <section class="card">
      <div class="card-head" style="border-bottom: 0; padding-bottom: 8px;">
        <div class="tabs" style="margin-bottom: 0; border-bottom: 0;">
          <button
            v-for="tab in statusTabs"
            :key="tab.value"
            class="tab"
            :class="{ active: status === tab.value }"
            type="button"
            @click="changeStatus(tab.value)"
          >{{ tab.label }}</button>
        </div>
        <router-link class="btn btn-primary btn-sm" to="/vip">续费 VIP</router-link>
      </div>

      <div v-if="loading" style="padding: 18px;">
        <div class="sk-line skeleton" style="height: 44px; margin: 10px 0;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 10px 0;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 10px 0;"></div>
      </div>

      <div v-else-if="errorText" class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">订单加载失败</h3>
        <p class="text-muted text-sm">{{ errorText }}</p>
        <div class="mt-2">
          <button class="btn btn-primary" type="button" @click="load">重新加载</button>
        </div>
      </div>

      <div v-else-if="!data.list || data.list.length === 0" class="empty">
        <div class="art">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M6 3h12v18l-3-2-3 2-3-2-3 2V3z" />
            <path d="M9 8h6" />
            <path d="M9 12h6" />
          </svg>
        </div>
        <h3>{{ status ? '该状态下暂无订单' : '还没有订单' }}</h3>
        <p>开通 VIP 后，订单会显示在这里，可随时查看支付状态与会员到期时间。</p>
        <div class="actions">
          <router-link class="btn btn-primary" to="/vip">查看 VIP 套餐</router-link>
        </div>
      </div>

      <div v-else class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th style="width: 190px;">订单号</th>
              <th style="width: 150px;">套餐</th>
              <th class="num" style="width: 100px;">金额</th>
              <th style="width: 110px;">支付方式</th>
              <th style="width: 100px;">状态</th>
              <th style="width: 150px;">创建时间</th>
              <th class="col-actions" style="width: 120px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="order in data.list" :key="order.orderNo">
              <td class="mono text-sm">{{ order.orderNo }}</td>
              <td>{{ order.planName }}</td>
              <td class="num">{{ formatMoney(order.amount) }}</td>
              <td>{{ providerLabel(order.provider) }}</td>
              <td>
                <span class="badge" :class="statusOf(order.status).badge">{{ statusOf(order.status).label }}</span>
              </td>
              <td class="text-sm text-muted">
                <div>{{ formatDateTime(order.createdAt) }}</div>
                <div v-if="order.paidAt" class="text-xs">支付于 {{ formatDateTime(order.paidAt) }}</div>
                <div v-else-if="order.status === 'PENDING'" class="text-xs">请在 {{ formatDateTime(order.payExpireAt) }} 前支付</div>
              </td>
              <td class="col-actions">
                <router-link
                  v-if="order.status === 'PENDING'"
                  class="btn btn-sm btn-primary"
                  :to="{ path: '/vip/pay', query: { plan: order.planCode, orderNo: order.orderNo } }"
                >去支付</router-link>
                <span v-else class="text-sm text-muted">—</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-if="!loading && !errorText && data.total > 0" class="pager">
        <span>共 {{ data.total }} 条 · 每页 {{ data.size }} 条</span>
        <div class="pages">
          <button class="pg" type="button" :disabled="page <= 1" @click="goPage(page - 1)">‹</button>
          <button
            v-for="item in pageItems"
            :key="item"
            class="pg"
            :class="{ on: item === data.page }"
            type="button"
            @click="goPage(item)"
          >{{ item }}</button>
          <button class="pg" type="button" :disabled="page >= totalPages" @click="goPage(page + 1)">›</button>
        </div>
      </div>
    </section>

    <div class="alert mt-2">
      <div>本期不支持退款。若支付成功但权益未到账，请联系客服，由管理员在后台手动调整并留痕。</div>
    </div>
  </div>
</template>
