<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { errorText, fetchOverview } from '../api'

const router = useRouter()
const loading = ref(false)
const error = ref('')
const overview = ref(null)

function formatCount(value) {
  if (value === null || value === undefined || value === '') return '—'
  return Number(value).toLocaleString('zh-CN')
}

const cards = computed(() => {
  const data = overview.value
  if (!data) return []
  return [
    { key: 'userCount', label: '用户总数', value: formatCount(data.userCount), hint: '全站注册账号' },
    { key: 'vipUserCount', label: 'VIP 用户', value: formatCount(data.vipUserCount), hint: '当前有效会员' },
    { key: 'linkCount', label: '短链总数', value: formatCount(data.linkCount), hint: '全站短链' },
    { key: 'orderCount', label: '订单总数', value: formatCount(data.orderCount), hint: '全站订单' },
    {
      key: 'revenueThisMonth',
      label: '本月营收',
      value: data.revenueThisMonth === null || data.revenueThisMonth === undefined ? '—' : '¥' + data.revenueThisMonth,
      hint: '本月已支付订单'
    }
  ]
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    overview.value = await fetchOverview()
  } catch (err) {
    error.value = errorText(err, '概览加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function go(path) {
  router.push(path)
}

onMounted(load)
</script>

<template>
  <div class="page-stack">
    <el-alert
      title="管理端是只读监管视图：短链不可编辑；调整会员只能延长；所有人工干预都会写入审计日志。"
      type="info"
      :closable="false"
      show-icon
    />

    <div v-if="loading" class="stat-grid">
      <div v-for="index in 5" :key="index" class="stat-card">
        <el-skeleton :rows="2" animated />
      </div>
    </div>

    <section v-else-if="error" class="panel">
      <div class="panel-body">
        <el-alert :title="error" type="error" :closable="false" show-icon />
        <el-button class="retry-button" type="primary" plain @click="load">重新加载</el-button>
      </div>
    </section>

    <template v-else-if="overview">
      <div class="stat-grid">
        <div v-for="card in cards" :key="card.key" class="stat-card">
          <div class="stat-label">{{ card.label }}</div>
          <div class="stat-value">{{ card.value }}</div>
          <div class="stat-hint">{{ card.hint }}</div>
        </div>
      </div>

      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">快捷入口</h2>
          <span class="panel-subtitle">常用管理操作</span>
        </div>
        <div class="panel-body">
          <div class="toolbar">
            <el-button @click="go('/admin/users')">检索用户</el-button>
            <el-button @click="go('/admin/orders')">查订单</el-button>
            <el-button @click="go('/admin/links')">短链监管</el-button>
            <el-button @click="go('/admin/users')">调整 VIP</el-button>
          </div>
          <p class="dashboard-note">
            数据口径：用户 / VIP / 短链 / 订单为全站累计数，本月营收仅统计本月已支付订单；金额由服务端以字符串返回，前端直接展示。
          </p>
        </div>
      </section>
    </template>
  </div>
</template>
