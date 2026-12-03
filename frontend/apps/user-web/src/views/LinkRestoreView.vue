<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import {
  ensureMe,
  errorMessage,
  EXPIRY_OPTIONS,
  formatDateTime,
  getQuota,
  LINK_STATUS,
  listRestorable,
  paginationItems,
  restoreLink,
  session
} from '../api'

const toast = inject('toast', function () {})
const expiryOptions = EXPIRY_OPTIONS

const page = ref(1)
const size = 20
const data = ref({ page: 1, size: size, total: 0, list: [] })
const quota = ref(null)
const loading = ref(true)
const errorText = ref('')

const restoreItem = ref(null)
const restoreTargetUrl = ref('')
const restoreExpiry = ref('1M')
const restoreError = ref('')
const restoring = ref(false)

const isVip = computed(function () {
  return !!(session.user && session.user.vip && session.user.vip.isVip)
})
const totalPages = computed(function () {
  return Math.max(1, Math.ceil((data.value.total || 0) / (data.value.size || size)))
})
const tierLabel = computed(function () {
  return quota.value && quota.value.tier === 'VIP' ? 'VIP' : '免费版'
})
const pageItems = computed(function () {
  return paginationItems(data.value.page || page.value, totalPages.value)
})

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    data.value = await listRestorable({ page: page.value, size: size })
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
    /* 池位加载失败不阻断列表 */
  }
}

function goPage(target) {
  if (target < 1 || target > totalPages.value || target === page.value) return
  page.value = target
  load()
}

function statusOf(value) {
  return LINK_STATUS[value] || { label: value, badge: 'badge' }
}

function openRestore(item) {
  restoreItem.value = item
  restoreTargetUrl.value = item.targetUrl
  restoreExpiry.value = '1M'
  restoreError.value = ''
}

function closeRestore() {
  if (restoring.value) return
  restoreItem.value = null
  restoreError.value = ''
}

async function submitRestore() {
  if (!restoreItem.value || restoring.value) return
  restoreError.value = ''
  const url = restoreTargetUrl.value.trim()
  if (!/^https?:\/\//i.test(url)) {
    restoreError.value = '目标地址必须以 http:// 或 https:// 开头'
    return
  }
  if (restoreExpiry.value === 'PERMANENT' && !isVip.value) {
    restoreError.value = '「不过期」为 VIP 专属能力，请先开通 VIP 或选择其他有效期'
    return
  }
  restoring.value = true
  try {
    await restoreLink(restoreItem.value.id, { targetUrl: url, expiry: restoreExpiry.value })
    toast('短链 ' + restoreItem.value.code + ' 已恢复', 'success')
    restoreItem.value = null
    if (data.value.list.length === 1 && page.value > 1) page.value -= 1
    await Promise.all([load(), loadQuota()])
  } catch (error) {
    restoreError.value = errorMessage(error)
  } finally {
    restoring.value = false
  }
}

onMounted(function () {
  ensureMe().catch(function () {
    /* 登录失效由 api.js 统一处理 */
  })
  load()
  loadQuota()
})
</script>

<template>
  <div>
    <div class="alert mb-2">
      <div>
        <span class="alert-title">删除或过期的短链不会释放池位</span><br />
        它们始终占用你的短码池。恢复时短码不变，但<b>必须重新设置目标地址与有效期</b>，旧目标地址不会自动沿用。
      </div>
    </div>

    <section class="card">
      <div class="card-head">
        <h2>可恢复的短链</h2>
        <div class="flex gap-1 items-center">
          <span v-if="quota" class="text-sm text-muted">池位 {{ quota.used }} / {{ quota.capacity }}</span>
          <span v-if="quota" class="badge badge-brand no-dot">{{ tierLabel }}</span>
        </div>
      </div>

      <div v-if="loading" style="padding: 18px;">
        <div class="sk-line skeleton" style="height: 44px; margin: 10px 0;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 10px 0;"></div>
        <div class="sk-line skeleton" style="height: 44px; margin: 10px 0;"></div>
      </div>

      <div v-else-if="errorText" class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">加载失败</h3>
        <p class="text-muted text-sm">{{ errorText }}</p>
        <div class="mt-2">
          <button class="btn btn-primary" type="button" @click="load">重新加载</button>
        </div>
      </div>

      <div v-else-if="!data.list || data.list.length === 0" class="empty">
        <div class="art">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M3 12a9 9 0 1 0 3-6.7" />
            <path d="M3 4v5h5" />
          </svg>
        </div>
        <h3>没有可恢复的短链</h3>
        <p>你目前没有已删除或已过期的短链。删除的短链会出现在这里，随时可以恢复。</p>
        <div class="actions">
          <router-link class="btn btn-primary" to="/links">回到短链列表</router-link>
        </div>
      </div>

      <div v-else class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th style="width: 150px;">短码</th>
              <th>原目标地址</th>
              <th style="width: 110px;">失效原因</th>
              <th style="width: 150px;">失效时间</th>
              <th class="col-actions" style="width: 120px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in data.list" :key="item.id">
              <td><span class="code">{{ item.code }}</span></td>
              <td>
                <span class="url" :title="item.targetUrl">{{ item.targetUrl }}</span>
                <div v-if="item.remark" class="text-xs text-muted truncate">{{ item.remark }}</div>
              </td>
              <td>
                <span class="badge" :class="statusOf(item.status).badge">{{ statusOf(item.status).label }}</span>
              </td>
              <td class="text-sm text-muted nowrap">{{ formatDateTime(item.invalidatedAt) }}</td>
              <td class="col-actions">
                <button class="btn btn-sm btn-primary" type="button" @click="openRestore(item)">恢复</button>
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

    <div v-if="restoreItem" class="modal-mask" @click.self="closeRestore">
      <div class="modal modal-lg" role="dialog" aria-modal="true">
        <div class="modal-head">
          <h3>恢复短链 <span class="code">{{ restoreItem.code }}</span></h3>
          <p class="sub">短码保持不变，请重新设置目标地址与有效期。</p>
        </div>
        <div class="modal-body">
          <div v-if="restoreError" class="alert alert-danger" style="margin-bottom: 16px;">
            <div>{{ restoreError }}</div>
          </div>
          <div class="field">
            <label for="restore-url">新的目标地址<span class="req">*</span></label>
            <textarea
              id="restore-url"
              v-model="restoreTargetUrl"
              class="textarea"
              rows="2"
              placeholder="https://example.com/new-target"
            ></textarea>
            <div class="hint">原目标地址不会自动沿用，避免恢复到已经失效的页面</div>
          </div>
          <div class="field" style="margin-bottom: 0;">
            <label for="restore-expiry">有效期<span class="req">*</span></label>
            <select id="restore-expiry" v-model="restoreExpiry" class="select">
              <option
                v-for="option in expiryOptions"
                :key="option.value"
                :value="option.value"
                :disabled="option.value === 'PERMANENT' && !isVip"
              >
                {{ option.label }}{{ option.value === 'PERMANENT' && !isVip ? '（VIP 专属）' : '' }}
              </option>
            </select>
            <div class="hint">有效期从恢复时刻重新计算，不是从原到期时间顺延</div>
          </div>
          <div class="alert alert-warn mt-2">
            <div>恢复不新增池位，仍占用原短码；恢复后立即恢复跳转。</div>
          </div>
        </div>
        <div class="modal-foot">
          <button class="btn" type="button" @click="closeRestore">取消</button>
          <button class="btn btn-primary" type="button" :disabled="restoring" @click="submitRestore">
            {{ restoring ? '恢复中…' : '确认恢复' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
