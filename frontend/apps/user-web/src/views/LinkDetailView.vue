<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  daysUntil,
  deleteLink,
  errorMessage,
  EXPIRY_OPTIONS,
  fieldErrors,
  formatDate,
  formatDateTime,
  getLink,
  LINK_STATUS,
  makePermanent,
  renewLink,
  restoreLink,
  safeUrl,
  session,
  updateLink
} from '../api'

const route = useRoute()
const router = useRouter()
const toast = inject('toast', function () {})

const link = ref(null)
const loading = ref(true)
const viewState = ref('loading')
const errorText = ref('')
const targetUrl = ref('')
const remark = ref('')
const enabled = ref(true)
const fieldErrorMap = ref({})
const saving = ref(false)
const actionLoading = ref(false)
const showDelete = ref(false)
const deleting = ref(false)
const restoring = ref(false)
const restoreError = ref('')
const restoreExpiryOptions = EXPIRY_OPTIONS
const restoreForm = ref({ targetUrl: '', expiry: '3M' })

const isVip = computed(function () {
  return !!(session.user && session.user.vip && session.user.vip.isVip)
})
const statusInfo = computed(function () {
  return link.value ? (LINK_STATUS[link.value.status] || { label: link.value.status, badge: 'badge' }) : LINK_STATUS.ACTIVE
})
const remainingDays = computed(function () {
  if (!link.value || link.value.isPermanent) return null
  return daysUntil(link.value.expiresAt)
})
const renewHint = computed(function () {
  if (!link.value) return ''
  if (link.value.isPermanent) return '永久有效，无需续期；会员失效后会在 24 小时内暂停'
  if (link.value.canRenew) return '已进入续期窗口，续期后到期时间顺延 3 个月'
  if (link.value.renewCount >= link.value.maxRenewCount) {
    return '续期次数已用完（' + link.value.renewCount + ' / ' + link.value.maxRenewCount + '），可新建短链或转永久'
  }
  if (!link.value.renewWindowOpensAt) return '该有效期档位不支持续期（仅 3 月档可续期）'
  return '到期前 15 天开放续期（' + formatDate(link.value.renewWindowOpensAt) + ' 起）'
})

function syncFields(value) {
  targetUrl.value = value.targetUrl
  remark.value = value.remark || ''
  enabled.value = value.status !== 'PAUSED'
}

async function load() {
  loading.value = true
  viewState.value = 'loading'
  errorText.value = ''
  fieldErrorMap.value = {}
  try {
    const data = await getLink(route.params.id)
    link.value = data
    syncFields(data)
    restoreForm.value.targetUrl = data.targetUrl
    viewState.value = 'normal'
  } catch (error) {
    link.value = null
    errorText.value = errorMessage(error)
    const code = error && error.code ? error.code : null
    if (code === 3006) viewState.value = 'expired'
    else if (code === 3007) viewState.value = 'deleted'
    else if (code === 2004 || code === 3005) viewState.value = 'notfound'
    else viewState.value = 'error'
  } finally {
    loading.value = false
  }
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

async function save() {
  if (!link.value || saving.value) return
  fieldErrorMap.value = {}
  const payload = {}
  const nextUrl = targetUrl.value.trim()
  if (nextUrl !== link.value.targetUrl) {
    if (!/^https?:\/\//i.test(nextUrl)) {
      fieldErrorMap.value.targetUrl = '必须以 http:// 或 https:// 开头'
      return
    }
    payload.targetUrl = nextUrl
  }
  const nextRemark = remark.value.trim()
  if (nextRemark !== (link.value.remark || '')) payload.remark = nextRemark
  if (enabled.value !== (link.value.status !== 'PAUSED')) payload.enabled = enabled.value
  if (Object.keys(payload).length === 0) {
    toast('没有需要保存的修改', 'warn')
    return
  }
  saving.value = true
  try {
    const updated = await updateLink(link.value.id, payload)
    link.value = updated
    syncFields(updated)
    toast('已保存，缓存将在 1 秒内刷新', 'success')
  } catch (error) {
    fieldErrorMap.value = fieldErrors(error)
    if (error && error.code === 4002) fieldErrorMap.value.targetUrl = errorMessage(error)
    if (error && error.code === 3008) {
      toast('当前状态不允许修改，正在刷新…', 'warn')
      await load()
      return
    }
    toast(errorMessage(error), 'error')
  } finally {
    saving.value = false
  }
}

async function handleRenew() {
  if (!link.value || actionLoading.value) return
  actionLoading.value = true
  try {
    const updated = await renewLink(link.value.id)
    link.value = updated
    syncFields(updated)
    toast('已续期 3 个月，到期时间顺延至 ' + formatDateTime(updated.expiresAt), 'success')
  } catch (error) {
    const code = error && error.code ? error.code : null
    if (code === 3009) toast('尚未进入续期窗口（3 月档到期前 15 天开放）', 'warn')
    else if (code === 3010) toast('续期次数已用完（最多 2 次）', 'warn')
    else if (code === 3013) toast('该有效期档位不支持续期', 'warn')
    else if (code === 3008) {
      toast('当前状态不允许续期，正在刷新…', 'warn')
      await load()
    } else toast(errorMessage(error), 'error')
  } finally {
    actionLoading.value = false
  }
}

async function handlePermanent() {
  if (!link.value || actionLoading.value) return
  actionLoading.value = true
  try {
    const updated = await makePermanent(link.value.id)
    link.value = updated
    syncFields(updated)
    toast('已转为永久短链', 'success')
  } catch (error) {
    const code = error && error.code ? error.code : null
    if (code === 3011) toast('仅 VIP 用户可把短链转为永久', 'warn')
    else if (code === 3018) toast('仅随机短码可转为永久，自定义短码不支持', 'warn')
    else if (code === 3008) toast('当前状态不允许该操作', 'warn')
    else toast(errorMessage(error), 'error')
  } finally {
    actionLoading.value = false
  }
}

async function confirmDelete() {
  if (!link.value || deleting.value) return
  deleting.value = true
  try {
    await deleteLink(link.value.id)
    showDelete.value = false
    toast('已删除，可随时在「恢复短链」中恢复', 'success')
    router.push('/links')
  } catch (error) {
    toast(errorMessage(error), 'error')
  } finally {
    deleting.value = false
  }
}

async function submitDetailRestore() {
  if (restoring.value) return
  restoreError.value = ''
  const url = restoreForm.value.targetUrl.trim()
  if (!/^https?:\/\//i.test(url)) {
    restoreError.value = '目标地址必须以 http:// 或 https:// 开头'
    return
  }
  if (restoreForm.value.expiry === 'PERMANENT' && !isVip.value) {
    restoreError.value = '「不过期」为 VIP 专属能力，请先开通 VIP 或选择其他有效期'
    return
  }
  restoring.value = true
  try {
    await restoreLink(route.params.id, { targetUrl: url, expiry: restoreForm.value.expiry })
    toast('短链已恢复', 'success')
    await load()
  } catch (error) {
    restoreError.value = errorMessage(error)
  } finally {
    restoring.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <div v-if="loading || viewState === 'loading'" class="card">
      <div class="card-body">
        <div class="sk-line w40 skeleton" style="height: 20px;"></div>
        <div class="sk-line skeleton" style="height: 38px; margin-top: 18px;"></div>
        <div class="sk-line skeleton" style="height: 38px;"></div>
        <div class="sk-line skeleton" style="height: 38px;"></div>
      </div>
    </div>

    <div v-else-if="viewState === 'notfound' || viewState === 'error'" class="card">
      <div class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">
          {{ viewState === 'notfound' ? '短链不存在或无权访问' : '加载失败' }}
        </h3>
        <p class="text-muted text-sm">{{ errorText }}</p>
        <div class="mt-2 flex gap-1" style="justify-content: center;">
          <button v-if="viewState === 'error'" class="btn btn-primary" type="button" @click="load">重新加载</button>
          <router-link class="btn" to="/links">返回列表</router-link>
        </div>
      </div>
    </div>

    <div v-else-if="viewState === 'expired' || viewState === 'deleted'">
      <div class="alert mb-2" :class="viewState === 'expired' ? 'alert-warn' : 'alert-danger'">
        <div>
          <span class="alert-title">{{ viewState === 'expired' ? '这条短链已过期' : '这条短链已被删除' }}</span><br />
          {{ errorText }}（访问返回 410）。恢复时短码保持不变，但必须重新设置目标地址与有效期。
        </div>
      </div>

      <section class="card">
        <div class="card-head">
          <h2>恢复短链</h2>
          <router-link class="btn btn-sm" to="/links/restore">前往恢复短链页</router-link>
        </div>
        <div class="card-body">
          <div v-if="restoreError" class="alert alert-danger" style="margin-bottom: 16px;">
            <div>{{ restoreError }}</div>
          </div>
          <div class="field">
            <label for="detail-restore-url">新的目标地址<span class="req">*</span></label>
            <textarea
              id="detail-restore-url"
              v-model="restoreForm.targetUrl"
              class="textarea"
              rows="2"
              placeholder="https://example.com/new-target"
            ></textarea>
            <div class="hint">原目标地址不会自动沿用，避免恢复到已经失效的页面</div>
          </div>
          <div class="field" style="margin-bottom: 0;">
            <label for="detail-restore-expiry">有效期<span class="req">*</span></label>
            <select id="detail-restore-expiry" v-model="restoreForm.expiry" class="select">
              <option
                v-for="option in restoreExpiryOptions"
                :key="option.value"
                :value="option.value"
                :disabled="option.value === 'PERMANENT' && !isVip"
              >
                {{ option.label }}{{ option.value === 'PERMANENT' && !isVip ? '（VIP 专属）' : '' }}
              </option>
            </select>
            <div class="hint">有效期从恢复时刻重新计算，不是从原到期时间顺延</div>
          </div>
          <div class="mt-2">
            <button class="btn btn-primary" type="button" :disabled="restoring" @click="submitDetailRestore">
              {{ restoring ? '恢复中…' : '恢复短链' }}
            </button>
          </div>
        </div>
      </section>
    </div>

    <div v-else class="detail-layout">
      <section class="card">
        <div class="card-head">
          <h2 style="gap: 10px;">
            <span class="code" style="font-size: 15px; padding: 3px 10px;">{{ link.code }}</span>
            <span class="badge" :class="statusInfo.badge">{{ statusInfo.label }}</span>
          </h2>
          <div class="flex gap-1">
            <button class="btn btn-sm" type="button" @click="copy(link.shortUrl)">复制</button>
            <a class="btn btn-sm" :href="safeUrl(link.targetUrl)" target="_blank" rel="noopener noreferrer">打开目标</a>
          </div>
        </div>
        <div class="card-body">
          <div class="field">
            <label>短码</label>
            <div class="flex items-center gap-1">
              <span class="code" style="padding: 7px 11px;">{{ link.code }}</span>
              <span class="text-sm text-muted">短码创建后不可修改，避免已投放的物料失效</span>
            </div>
          </div>

          <div class="field">
            <label for="detail-url">目标地址<span class="req">*</span></label>
            <textarea
              id="detail-url"
              v-model="targetUrl"
              class="textarea"
              :class="{ invalid: fieldErrorMap.targetUrl }"
              rows="3"
            ></textarea>
            <div v-if="fieldErrorMap.targetUrl" class="err">{{ fieldErrorMap.targetUrl }}</div>
            <div class="hint">修改后立即生效，旧目标地址不会被保留；仅支持 http / https</div>
          </div>

          <div class="field">
            <label for="detail-remark">备注</label>
            <input
              id="detail-remark"
              v-model="remark"
              class="input"
              :class="{ invalid: fieldErrorMap.remark }"
              maxlength="50"
            />
            <div v-if="fieldErrorMap.remark" class="err">{{ fieldErrorMap.remark }}</div>
          </div>

          <div class="field">
            <label>有效期</label>
            <div class="expiry-box">
              <div>
                <div class="text-sm">
                  <b
                    class="mono"
                    :class="{ 'text-warn': !link.isPermanent && remainingDays !== null && remainingDays <= 15 }"
                  >{{ link.isPermanent ? '永久有效' : formatDateTime(link.expiresAt) + ' 到期' }}</b>
                </div>
                <div class="text-xs text-muted">{{ renewHint }}</div>
              </div>
              <div class="flex gap-1">
                <button
                  class="btn btn-sm btn-primary"
                  type="button"
                  :disabled="!link.canRenew || actionLoading"
                  :title="link.canRenew ? '续期 3 个月' : renewHint"
                  @click="handleRenew"
                >{{ actionLoading ? '处理中…' : '续期 3 个月' }}</button>
                <button
                  v-if="!link.isPermanent"
                  class="btn btn-sm"
                  type="button"
                  :disabled="!isVip || actionLoading"
                  :title="isVip ? '仅随机短码可转为永久' : '转永久为 VIP 专属能力'"
                  @click="handlePermanent"
                >转永久</button>
              </div>
            </div>
            <div class="hint">有效期不能手动修改，只能通过续期延长；续期不收费，也不会改变短码。</div>
          </div>

          <div class="field" style="margin-bottom: 0;">
            <label>启用状态</label>
            <label class="switch">
              <input v-model="enabled" type="checkbox" />
              <span class="track"></span>
              <span>{{ enabled ? '已启用，访问者正常跳转' : '已暂停，访问返回 404' }}</span>
            </label>
            <div class="hint">暂停后访问返回 404，不影响短码与数据</div>
          </div>
        </div>
        <div class="card-foot">
          <span class="text-sm text-muted">短码池位占用 1 个，删除后不释放</span>
          <div class="flex gap-1">
            <router-link class="btn" to="/links">取消</router-link>
            <button class="btn btn-primary" type="button" :disabled="saving" @click="save">
              {{ saving ? '保存中…' : '保存修改' }}
            </button>
          </div>
        </div>
      </section>

      <aside>
        <section class="card">
          <div class="card-head"><h3>数据概览</h3></div>
          <div class="card-body">
            <div class="flex justify-between">
              <div>
                <div class="text-xs text-muted">累计点击</div>
                <div class="mono-xl">{{ link.clickCount }}</div>
              </div>
              <div class="text-right">
                <div class="text-xs text-muted">续期次数</div>
                <div class="text-sm">{{ link.renewCount }} / {{ link.maxRenewCount }}</div>
              </div>
            </div>
            <div class="alert mt-2" style="padding: 9px 11px;">
              <div class="text-xs">本期仅统计总点击次数，不记录 IP / UA / 来源。</div>
            </div>
          </div>
        </section>

        <section class="card">
          <div class="card-head"><h3>时间信息</h3></div>
          <div class="card-body">
            <dl class="kv" style="grid-template-columns: auto 1fr; gap: 8px 16px;">
              <dt>创建时间</dt><dd class="mono">{{ formatDateTime(link.createdAt) }}</dd>
              <dt>最近修改</dt><dd class="mono">{{ formatDateTime(link.updatedAt) }}</dd>
              <template v-if="!link.isPermanent">
                <dt>续期窗口</dt>
                <dd class="mono">{{ link.renewWindowOpensAt ? formatDateTime(link.renewWindowOpensAt) : '该档位不支持续期' }}</dd>
              </template>
            </dl>
          </div>
        </section>

        <section class="card">
          <div class="card-head"><h3>危险操作</h3></div>
          <div class="card-body">
            <p class="text-sm text-muted mb-2">删除后短链立即失效（410），但短码永久保留在你的池位中，可随时恢复。</p>
            <button class="btn btn-danger btn-block" type="button" @click="showDelete = true">删除这条短链</button>
          </div>
        </section>
      </aside>
    </div>

    <div v-if="showDelete" class="modal-mask" @click.self="showDelete = false">
      <div class="modal" role="dialog" aria-modal="true">
        <div class="modal-head">
          <h3>删除短链 {{ link ? link.code : '' }}？</h3>
          <p class="sub">删除后访问将返回 410，链接立即失效。</p>
        </div>
        <div class="modal-body">
          <div class="alert alert-warn">
            <div>短码会保留在你的池位中（不释放名额），可随时在「恢复短链」里重新启用。</div>
          </div>
        </div>
        <div class="modal-foot">
          <button class="btn" type="button" @click="showDelete = false">取消</button>
          <button class="btn btn-danger" type="button" :disabled="deleting" @click="confirmDelete">
            {{ deleting ? '删除中…' : '确认删除' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
