<script setup>
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  deleteLink,
  errorMessage,
  formatDate,
  getQuota,
  LINK_STATUS,
  listLinks,
  paginationItems,
  safeUrl
} from '../api'

const toast = inject('toast', function () {})

const statusTabs = [
  { value: 'ACTIVE', label: '使用中' },
  { value: 'PAUSED', label: '已暂停' },
  { value: 'EXPIRED', label: '已过期' },
  { value: 'DELETED', label: '已删除' }
]
const status = ref('ACTIVE')
const keyword = ref('')
const page = ref(1)
const size = 20
const data = ref({ page: 1, size: size, total: 0, list: [] })
const quota = ref(null)
const loading = ref(true)
const errorText = ref('')
const deleteTarget = ref(null)
const deleting = ref(false)

let keywordTimer = null

const totalPages = computed(function () {
  return Math.max(1, Math.ceil((data.value.total || 0) / (data.value.size || size)))
})
const pageItems = computed(function () {
  return paginationItems(data.value.page || page.value, totalPages.value)
})
const statusLabel = computed(function () {
  const tab = statusTabs.find(function (item) {
    return item.value === status.value
  })
  return tab ? tab.label : '全部'
})
const quotaPercent = computed(function () {
  if (!quota.value || !quota.value.capacity) return 0
  return Math.min(100, (quota.value.used / quota.value.capacity) * 100)
})
const quotaWidth = computed(function () {
  if (quotaPercent.value <= 0) return '0%'
  return Math.max(1, quotaPercent.value).toFixed(2) + '%'
})
const tierLabel = computed(function () {
  return quota.value && quota.value.tier === 'VIP' ? 'VIP' : '免费版'
})

async function loadList() {
  loading.value = true
  errorText.value = ''
  try {
    data.value = await listLinks({
      status: status.value,
      keyword: keyword.value.trim(),
      page: page.value,
      size: size
    })
  } catch (error) {
    errorText.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function loadQuota() {
  try {
    quota.value = await getQuota()
  } catch (error) {
    /* 池位加载失败不阻断列表展示 */
  }
}

function changeStatus(value) {
  if (status.value === value) return
  status.value = value
  page.value = 1
  loadList()
}

function goPage(target) {
  if (target < 1 || target > totalPages.value || target === page.value) return
  page.value = target
  loadList()
}

function statusOf(value) {
  return LINK_STATUS[value] || { label: value, badge: 'badge' }
}

function expiryText(link) {
  return link.isPermanent ? '永久' : formatDate(link.expiresAt)
}

function fallbackCopy(text) {
  const input = document.createElement('textarea')
  input.value = text
  input.style.position = 'fixed'
  input.style.opacity = '0'
  document.body.appendChild(input)
  input.select()
  document.execCommand('copy')
  document.body.removeChild(input)
}

async function copy(text) {
  try {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      fallbackCopy(text)
    }
    toast('已复制短链地址', 'success')
  } catch (error) {
    toast('复制失败，请手动选择复制：' + text, 'warn')
  }
}

function openDelete(link) {
  deleteTarget.value = link
}

async function confirmDelete() {
  if (!deleteTarget.value || deleting.value) return
  deleting.value = true
  try {
    await deleteLink(deleteTarget.value.id)
    toast('已删除，短码仍保留在池位中', 'success')
    deleteTarget.value = null
    if (data.value.list.length === 1 && page.value > 1) page.value -= 1
    await Promise.all([loadList(), loadQuota()])
  } catch (error) {
    toast(errorMessage(error), 'error')
  } finally {
    deleting.value = false
  }
}

watch(keyword, function () {
  if (keywordTimer) clearTimeout(keywordTimer)
  keywordTimer = setTimeout(function () {
    page.value = 1
    loadList()
  }, 350)
})

onMounted(function () {
  loadList()
  loadQuota()
})

onBeforeUnmount(function () {
  if (keywordTimer) clearTimeout(keywordTimer)
})
</script>

<template>
  <div>
    <section class="card quota-card">
      <div class="card-body tight">
        <div v-if="quota">
          <div class="flex justify-between items-center" style="margin-bottom: 10px;">
            <div class="flex items-center gap-1">
              <span class="text-sm" style="font-weight: 600;">短码池</span>
              <span class="text-sm text-muted">{{ quota.used }} / {{ quota.capacity }} 已占用</span>
              <span class="badge badge-brand no-dot">{{ tierLabel }}</span>
            </div>
            <div class="text-sm text-muted">已删除与已过期同样占用池位</div>
          </div>
          <div
            class="usage-bar"
            role="progressbar"
            :aria-valuenow="quota.used"
            aria-valuemin="0"
            :aria-valuemax="quota.capacity"
            :class="{ warn: quotaPercent >= 80 && quotaPercent < 100, full: quotaPercent >= 100 }"
          >
            <i :style="{ width: quotaWidth }"></i>
          </div>
          <div class="flex justify-between items-center" style="margin-top: 8px;">
            <span class="text-xs text-muted">剩余 {{ Math.max(0, quota.capacity - quota.used) }} 个池位</span>
            <router-link v-if="quota.restorableCount > 0" class="text-sm" to="/links/restore">
              可恢复 {{ quota.restorableCount }} 条 →
            </router-link>
          </div>
        </div>
        <div v-else class="skeleton sk-line w60" style="height: 14px;"></div>
      </div>
    </section>

    <section class="card">
      <div class="card-head filter-head">
        <div class="tabs" style="margin-bottom: 0; border-bottom: 0;">
          <button
            v-for="tab in statusTabs"
            :key="tab.value"
            class="tab"
            :class="{ active: status === tab.value }"
            type="button"
            @click="changeStatus(tab.value)"
          >
            {{ tab.label }}
          </button>
        </div>
        <div class="search-box">
          <input v-model="keyword" class="input" placeholder="搜索短码或目标地址前缀" />
        </div>
      </div>

      <div class="text-xs text-muted" style="padding: 0 18px 12px;">
        关键词按短码前缀或目标地址前缀匹配；已删除的短链仍占用池位，可在
        <router-link to="/links/restore">恢复短链</router-link>
        中查看与恢复。
      </div>

      <div v-if="loading" style="padding: 18px;">
        <div class="sk-line w40 skeleton" style="height: 14px;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 14px 0;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 14px 0;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 14px 0;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 14px 0;"></div>
      </div>

      <div v-else-if="errorText" class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">短链列表加载失败</h3>
        <p class="text-muted text-sm">{{ errorText }}</p>
        <div class="mt-2">
          <button class="btn btn-primary" type="button" @click="loadList">重新加载</button>
        </div>
      </div>

      <div v-else-if="!data.list || data.list.length === 0" class="empty">
        <div class="art">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7" />
            <path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7" />
          </svg>
        </div>
        <h3>{{ keyword ? '没有匹配的短链' : (status === 'ACTIVE' ? '还没有短链' : '该状态下暂无短链') }}</h3>
        <p v-if="keyword">换个关键词试试，或清空搜索查看「{{ statusLabel }}」的短链。</p>
        <p v-else-if="status === 'ACTIVE'">把长链接粘进来，10 秒拥有一条短链。免费额度 100 个池位，够用很久。</p>
        <p v-else>「{{ statusLabel }}」下暂时没有短链，可切换其他状态查看。</p>
        <div class="actions">
          <template v-if="keyword">
            <button class="btn" type="button" @click="keyword = ''">清空搜索</button>
          </template>
          <router-link v-else class="btn btn-primary" to="/links/create">创建短链</router-link>
          <router-link class="btn" to="/vip">了解 VIP</router-link>
        </div>
      </div>

      <div v-else class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th style="width: 150px;">短码</th>
              <th>目标地址</th>
              <th style="width: 96px;">状态</th>
              <th style="width: 126px;">有效期</th>
              <th class="num" style="width: 76px;">点击</th>
              <th class="col-actions" style="width: 250px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="link in data.list" :key="link.id">
              <td><span class="code">{{ link.code }}</span></td>
              <td>
                <a
                  class="url"
                  :href="safeUrl(link.targetUrl)"
                  :title="link.targetUrl"
                  target="_blank"
                  rel="noopener noreferrer"
                >{{ link.targetUrl }}</a>
                <div v-if="link.remark" class="text-xs text-muted truncate">{{ link.remark }}</div>
              </td>
              <td>
                <span class="badge" :class="statusOf(link.status).badge">{{ statusOf(link.status).label }}</span>
              </td>
              <td class="nowrap text-sm" :class="{ 'text-warn': link.status === 'EXPIRED' }">
                {{ expiryText(link) }}
              </td>
              <td class="num">{{ link.clickCount }}</td>
              <td class="col-actions">
                <button class="btn btn-sm" type="button" @click="copy(link.shortUrl)">复制</button>
                <router-link
                  v-if="link.status !== 'DELETED'"
                  class="btn btn-sm"
                  :to="'/links/' + link.id"
                >详情</router-link>
                <button
                  v-else
                  class="btn btn-sm"
                  type="button"
                  disabled
                  title="已删除短链详情返回 410，请先恢复"
                >详情</button>
                <button
                  v-if="link.status !== 'DELETED'"
                  class="btn btn-sm btn-ghost text-danger"
                  type="button"
                  @click="openDelete(link)"
                >删除</button>
                <router-link
                  v-if="link.status === 'EXPIRED' || link.status === 'DELETED'"
                  class="btn btn-sm"
                  to="/links/restore"
                >恢复</router-link>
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

    <div v-if="deleteTarget" class="modal-mask" @click.self="deleteTarget = null">
      <div class="modal" role="dialog" aria-modal="true">
        <div class="modal-head">
          <h3>删除这条短链？</h3>
          <p class="sub">
            短码 <span class="code">{{ deleteTarget.code }}</span> 删除后立即失效（访问返回 410），但短码会永久保留在你的池子里。
          </p>
        </div>
        <div class="modal-body">
          <div class="alert alert-warn">
            <div>池位不会因此释放。删除后的短码可在「恢复短链」中重新启用。</div>
          </div>
        </div>
        <div class="modal-foot">
          <button class="btn" type="button" @click="deleteTarget = null">取消</button>
          <button class="btn btn-danger" type="button" :disabled="deleting" @click="confirmDelete">
            {{ deleting ? '删除中…' : '确认删除' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
