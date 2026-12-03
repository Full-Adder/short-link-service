<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { errorText, fetchLinkClickTrend, fetchLinks, formatDate } from '../api'

const filters = reactive({ keyword: '', status: '' })
const page = ref(1)
const size = ref(20)
const total = ref(0)
const rows = ref([])
const loading = ref(false)
const loadError = ref('')

const statusOptions = [
  { value: 'ACTIVE', label: '使用中' },
  { value: 'PAUSED', label: '已暂停' },
  { value: 'DELETED', label: '已删除' }
]

const STATUS_LABELS = {
  ACTIVE: '使用中',
  PAUSED: '已暂停',
  EXPIRED: '已过期',
  DELETED: '已删除'
}

const STATUS_TYPES = {
  ACTIVE: 'success',
  PAUSED: 'info',
  EXPIRED: 'warning',
  DELETED: 'danger'
}

/** AdminLinkVO 返回存储态；“已过期”由到期时间在前端派生，仅用于展示。 */
function derivedStatus(row) {
  if (row.status === 'ACTIVE' && row.expiresAt && new Date(row.expiresAt).getTime() <= Date.now()) {
    return 'EXPIRED'
  }
  return row.status
}

function statusLabel(row) {
  const status = derivedStatus(row)
  return STATUS_LABELS[status] || status || '—'
}

function statusType(row) {
  return STATUS_TYPES[derivedStatus(row)] || 'info'
}

function buildParams() {
  return {
    keyword: filters.keyword.trim(),
    status: filters.status,
    page: page.value,
    size: size.value
  }
}

async function loadLinks() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await fetchLinks(buildParams())
    rows.value = data && Array.isArray(data.list) ? data.list : []
    total.value = Number(data && data.total) || 0
  } catch (err) {
    loadError.value = errorText(err, '短链列表加载失败，请稍后重试')
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  loadLinks()
}

function resetFilters() {
  filters.keyword = ''
  filters.status = ''
  page.value = 1
  loadLinks()
}

function handlePageChange(value) {
  page.value = value
  loadLinks()
}

function handleSizeChange(value) {
  size.value = value
  page.value = 1
  loadLinks()
}

/* ------------------------------ 点击趋势 ------------------------------ */

const trendDialog = reactive({
  visible: false,
  row: null,
  days: 7,
  loading: false,
  error: '',
  data: null
})

function pad(value) {
  return String(value).padStart(2, '0')
}

function dateKey(date) {
  return date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate())
}

/**
 * 后端承诺无数据的日期补 0；这里再做一次防御性归一化：
 * 以返回点位的最后一天为终点，回推 days 天，缺失日期一律显示 0。
 */
const trendSeries = computed(() => {
  const data = trendDialog.data
  if (!data) return []
  const days = Number(data.days) || trendDialog.days
  const points = Array.isArray(data.points) ? data.points : []
  const byDate = new Map()
  points.forEach((point) => {
    if (!point || !point.date) return
    byDate.set(String(point.date).slice(0, 10), Number(point.count) || 0)
  })

  let end
  if (points.length > 0) {
    const lastDate = String(points[points.length - 1].date).slice(0, 10)
    const parsed = new Date(lastDate + 'T00:00:00')
    end = Number.isNaN(parsed.getTime()) ? new Date() : parsed
  } else {
    end = new Date()
    end.setHours(0, 0, 0, 0)
  }

  const series = []
  for (let offset = days - 1; offset >= 0; offset -= 1) {
    const day = new Date(end.getFullYear(), end.getMonth(), end.getDate() - offset)
    const key = dateKey(day)
    series.push({ date: key, label: key.slice(5), count: byDate.get(key) || 0 })
  }
  return series
})

const trendTotal = computed(() => trendSeries.value.reduce((sum, item) => sum + item.count, 0))
const trendMax = computed(() => trendSeries.value.reduce((max, item) => Math.max(max, item.count), 0))

function barHeight(count) {
  if (!count) return '2px'
  const max = trendMax.value || 1
  return Math.max(6, Math.round((count / max) * 128)) + 'px'
}

async function loadTrend() {
  const row = trendDialog.row
  if (!row) return
  trendDialog.loading = true
  trendDialog.error = ''
  try {
    trendDialog.data = await fetchLinkClickTrend(row.id, trendDialog.days)
  } catch (err) {
    trendDialog.data = null
    trendDialog.error = errorText(err, '点击趋势加载失败，请稍后重试')
  } finally {
    trendDialog.loading = false
  }
}

function openTrend(row) {
  trendDialog.row = row
  trendDialog.data = null
  trendDialog.error = ''
  trendDialog.visible = true
  loadTrend()
}

onMounted(loadLinks)
</script>

<template>
  <div class="page-stack">
    <el-alert
      title="管理员对全站短链只有只读权限：可检索、查看归属与状态，不能修改目标地址或删除短链。处置违规内容请到用户管理封禁所属账号。"
      type="info"
      :closable="false"
      show-icon
    />

    <section class="panel">
      <div class="panel-head">
        <h2 class="panel-title">全站短链</h2>
        <div class="toolbar">
          <el-input
            v-model="filters.keyword"
            class="filter-control"
            placeholder="短码前缀 / 归属用户邮箱"
            clearable
            @keyup.enter="search"
          />
          <el-select v-model="filters.status" class="filter-control-sm" placeholder="全部状态" clearable>
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </div>
      </div>

      <div v-if="loadError && !loading" class="panel-body">
        <el-alert :title="loadError" type="error" :closable="false" show-icon />
        <el-button class="retry-button" type="primary" plain @click="loadLinks">重新加载</el-button>
      </div>

      <template v-else>
        <el-table v-if="rows.length > 0 || loading" v-loading="loading" :data="rows" row-key="id">
          <el-table-column label="短码" width="150">
            <template #default="{ row }">
              <span class="code-chip">{{ row.code }}</span>
            </template>
          </el-table-column>
          <el-table-column label="目标地址" min-width="240">
            <template #default="{ row }">
              <el-tooltip :content="row.targetUrl || '—'" placement="top" :show-after="300">
                <span class="url-cell">{{ row.targetUrl || '—' }}</span>
              </el-tooltip>
            </template>
          </el-table-column>
          <el-table-column label="归属用户" min-width="190">
            <template #default="{ row }">
              <span class="text-sm">{{ row.ownerEmail || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="statusType(row)" effect="light" size="small">{{ statusLabel(row) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="点击" width="90" align="right">
            <template #default="{ row }">
              <span class="num-cell">{{ row.clickCount ?? 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="150">
            <template #default="{ row }">
              <span class="text-sm muted">{{ formatDate(row.createdAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" align="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openTrend(row)">点击趋势</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div v-else class="empty-wrap">
          <el-empty description="没有匹配的短链，换个关键词或清空状态筛选后再试" />
        </div>

        <div v-if="rows.length > 0" class="pagination-row">
          <span>共 {{ total }} 条短链 · 按创建时间倒序</span>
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

    <el-dialog v-model="trendDialog.visible" width="640px" :close-on-click-modal="false">
      <template #header>
        <div>
          <h3 class="panel-title trend-dialog-title">点击趋势</h3>
          <div class="panel-subtitle">
            短码 <span class="code-chip">{{ trendDialog.row?.code || '—' }}</span>
            · 最近 {{ trendDialog.days }} 天按天聚合（数据来源：link_click_daily）
          </div>
        </div>
      </template>

      <div v-if="trendDialog.loading">
        <el-skeleton :rows="5" animated />
      </div>

      <template v-else-if="trendDialog.error">
        <el-alert :title="trendDialog.error" type="error" :closable="false" show-icon />
        <el-button class="retry-button" type="primary" plain @click="loadTrend">重新加载</el-button>
      </template>

      <template v-else-if="trendDialog.data">
        <div class="trend-chart">
          <div v-for="point in trendSeries" :key="point.date" class="trend-bar">
            <span class="trend-bar-value">{{ point.count }}</span>
            <div class="trend-bar-track">
              <div
                class="trend-bar-fill"
                :class="{ 'is-zero': point.count === 0 }"
                :style="{ height: barHeight(point.count) }"
              />
            </div>
            <span class="trend-bar-label">{{ point.label }}</span>
          </div>
        </div>
        <div class="trend-summary">
          <span>合计 <b>{{ trendTotal }}</b> 次</span>
          <span>单日峰值 <b>{{ trendMax }}</b> 次</span>
          <span>短码 <b class="mono">{{ trendDialog.data.code || trendDialog.row?.code }}</b></span>
        </div>
        <el-table class="trend-table" :data="trendSeries" size="small" max-height="190">
          <el-table-column prop="date" label="日期" width="150" />
          <el-table-column label="点击次数" align="right">
            <template #default="{ row }">
              <span class="num-cell">{{ row.count }}</span>
            </template>
          </el-table-column>
        </el-table>
        <p class="dialog-tip">
          无数据的日期按 0 补齐，保证趋势连续。该接口为只读，不提供任何写入能力。
        </p>
      </template>

      <template #footer>
        <el-button @click="trendDialog.visible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>
