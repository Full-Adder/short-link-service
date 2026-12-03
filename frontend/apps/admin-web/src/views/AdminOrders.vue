<script setup>
import { onMounted, reactive, ref } from 'vue'
import { errorText, fetchOrders, formatDateTime, formatMoney } from '../api'

const filters = reactive({ orderNo: '', userEmail: '', status: '', provider: '' })
const page = ref(1)
const size = ref(20)
const total = ref(0)
const rows = ref([])
const loading = ref(false)
const loadError = ref('')

const statusOptions = [
  { value: 'PENDING', label: '待支付' },
  { value: 'PAID', label: '已支付' },
  { value: 'TIMEOUT', label: '已超时' },
  { value: 'CLOSED', label: '已关闭' }
]

const providerOptions = [
  { value: 'VIRTUAL', label: '虚拟支付' },
  { value: 'ALIPAY', label: '支付宝' },
  { value: 'WECHAT', label: '微信支付' }
]

const STATUS_META = {
  PENDING: { label: '待支付', type: 'warning' },
  PAID: { label: '已支付', type: 'success' },
  TIMEOUT: { label: '已超时', type: 'info' },
  CLOSED: { label: '已关闭', type: 'info' }
}

const PROVIDER_LABELS = {
  VIRTUAL: '虚拟支付',
  ALIPAY: '支付宝',
  WECHAT: '微信支付'
}

const CALLBACK_META = {
  SUCCESS: { label: '回调成功', type: 'success' },
  DUPLICATE: { label: '重复通知', type: 'warning' },
  REJECTED: { label: '回调拒绝', type: 'danger' }
}

function statusMeta(status) {
  return STATUS_META[status] || { label: status || '—', type: 'info' }
}

function callbackMeta(result) {
  if (!result) return { label: '无回调', type: 'info' }
  return CALLBACK_META[result] || { label: result, type: 'info' }
}

function providerLabel(provider) {
  return PROVIDER_LABELS[provider] || provider || '—'
}

function buildParams() {
  return {
    orderNo: filters.orderNo.trim(),
    userEmail: filters.userEmail.trim(),
    status: filters.status,
    provider: filters.provider,
    page: page.value,
    size: size.value
  }
}

async function loadOrders() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await fetchOrders(buildParams())
    rows.value = data && Array.isArray(data.list) ? data.list : []
    total.value = Number(data && data.total) || 0
  } catch (err) {
    loadError.value = errorText(err, '订单列表加载失败，请稍后重试')
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  loadOrders()
}

function resetFilters() {
  filters.orderNo = ''
  filters.userEmail = ''
  filters.status = ''
  filters.provider = ''
  page.value = 1
  loadOrders()
}

function handlePageChange(value) {
  page.value = value
  loadOrders()
}

function handleSizeChange(value) {
  size.value = value
  page.value = 1
  loadOrders()
}

onMounted(loadOrders)
</script>

<template>
  <div class="page-stack">
    <section class="panel">
      <div class="panel-head">
        <h2 class="panel-title">全部订单</h2>
        <div class="toolbar">
          <el-input
            v-model="filters.orderNo"
            class="filter-control"
            placeholder="订单号（前缀匹配）"
            clearable
            @keyup.enter="search"
          />
          <el-input
            v-model="filters.userEmail"
            class="filter-control"
            placeholder="用户邮箱（前缀匹配）"
            clearable
            @keyup.enter="search"
          />
          <el-select v-model="filters.status" class="filter-control-sm" placeholder="全部状态" clearable>
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-select v-model="filters.provider" class="filter-control-sm" placeholder="全部渠道" clearable>
            <el-option v-for="item in providerOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </div>
      </div>

      <div v-if="loadError && !loading" class="panel-body">
        <el-alert :title="loadError" type="error" :closable="false" show-icon />
        <el-button class="retry-button" type="primary" plain @click="loadOrders">重新加载</el-button>
      </div>

      <template v-else>
        <el-table v-if="rows.length > 0 || loading" v-loading="loading" :data="rows" row-key="orderNo">
          <el-table-column label="订单号" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.orderNo }}</span>
            </template>
          </el-table-column>
          <el-table-column label="用户邮箱" min-width="180">
            <template #default="{ row }">
              <span class="text-sm">{{ row.userEmail || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="套餐" width="110">
            <template #default="{ row }">
              <div class="cell-stack">
                <span class="cell-title">{{ row.planName || row.planCode || '—' }}</span>
                <span v-if="row.planCode" class="cell-sub mono">{{ row.planCode }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="100" align="right">
            <template #default="{ row }">
              <span class="num-cell">{{ formatMoney(row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="渠道" width="100">
            <template #default="{ row }">
              <span class="text-sm">{{ providerLabel(row.provider) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="statusMeta(row.status).type" effect="light" size="small">
                {{ statusMeta(row.status).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="回调结果" width="110">
            <template #default="{ row }">
              <el-tag :type="callbackMeta(row.callbackResult).type" effect="plain" size="small">
                {{ callbackMeta(row.callbackResult).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="145">
            <template #default="{ row }">
              <span class="text-sm muted">{{ formatDateTime(row.createdAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="支付时间" width="145">
            <template #default="{ row }">
              <span class="text-sm muted">{{ formatDateTime(row.paidAt) }}</span>
            </template>
          </el-table-column>
        </el-table>

        <div v-else class="empty-wrap">
          <el-empty description="没有匹配的订单，换个订单号或清空筛选条件后再试" />
        </div>

        <div v-if="rows.length > 0" class="pagination-row">
          <span>共 {{ total }} 条订单</span>
          <el-pagination
            v-model:current-page="page"
            v-model:page-size="size"
            :page-sizes="[10, 20, 50, 100]"
            :total="total"
            layout="sizes, prev, pager, next"
            background
            @current-change="handlePageChange"
            @size-change="handleSizeChange"
          />
        </div>
      </template>
    </section>
  </div>
</template>
