<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  createLink,
  ensureMe,
  errorMessage,
  EXPIRY_OPTIONS,
  fieldErrors,
  getQuota,
  session
} from '../api'

const router = useRouter()
const toast = inject('toast', function () {})

const targetUrl = ref('')
const codeType = ref('random')
const code = ref('')
const expiry = ref('1M')
const remark = ref('')
const quota = ref(null)
const loading = ref(true)
const loadError = ref('')
const submitting = ref(false)
const errors = ref({})
const errorText = ref('')
const errorCode = ref(null)
const result = ref(null)
const showSuccess = ref(false)

const expiryOptions = EXPIRY_OPTIONS
const CODE_PATTERN = /^[A-Za-z0-9_-]{8,20}$/
const TARGET_URL_PATTERN = /^https?:\/\//i

const isVip = computed(function () {
  return !!(session.user && session.user.vip && session.user.vip.isVip)
})
const poolFull = computed(function () {
  return !!(quota.value && quota.value.used >= quota.value.capacity)
})
const quotaText = computed(function () {
  if (!quota.value) return '池位加载中…'
  return '当前池位：' + quota.value.used + ' / ' + quota.value.capacity
})
const previewCode = computed(function () {
  if (codeType.value === 'custom') return code.value.trim() || '自定义短码'
  return '随机生成'
})
const previewUrl = computed(function () {
  return targetUrl.value.trim() || '（尚未填写目标地址）'
})
const previewExpiry = computed(function () {
  if (expiry.value === 'PERMANENT') return '不过期（依赖 VIP 状态）'
  const date = new Date()
  if (expiry.value === '7D') date.setDate(date.getDate() + 7)
  else if (expiry.value === '1M') date.setMonth(date.getMonth() + 1)
  else if (expiry.value === '3M') date.setMonth(date.getMonth() + 3)
  const pad = function (value) {
    return String(value).padStart(2, '0')
  }
  return date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate())
})

async function init() {
  loading.value = true
  loadError.value = ''
  try {
    const loaded = await Promise.all([ensureMe(), getQuota()])
    quota.value = loaded[1]
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

function selectCodeType(value) {
  if (value === 'custom' && !isVip.value) {
    toast('自定义短码是 VIP 专属能力，升级后可用', 'warn')
    return
  }
  codeType.value = value
}

function selectExpiry(value) {
  if (value === 'PERMANENT' && !isVip.value) {
    toast('「不过期」为 VIP 专属能力，升级后可用', 'warn')
    return
  }
  expiry.value = value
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

async function submit() {
  if (submitting.value) return
  errors.value = {}
  errorText.value = ''
  errorCode.value = null

  const url = targetUrl.value.trim()
  if (!url) {
    errors.value.targetUrl = '目标地址不能为空'
    return
  }
  if (!TARGET_URL_PATTERN.test(url)) {
    errors.value.targetUrl = '必须以 http:// 或 https:// 开头'
    return
  }
  if (url.length > 2048) {
    errors.value.targetUrl = '目标地址不能超过 2048 字符'
    return
  }
  if (codeType.value === 'custom' && !CODE_PATTERN.test(code.value.trim())) {
    errors.value.code = '需 8–20 位，且只能包含字母、数字、下划线、连字符'
    return
  }
  if (remark.value.trim().length > 50) {
    errors.value.remark = '备注不能超过 50 个字符'
    return
  }

  submitting.value = true
  try {
    const payload = {
      targetUrl: url,
      expiry: expiry.value,
      code: codeType.value === 'custom' ? code.value.trim() : null,
      remark: remark.value.trim() || null
    }
    const data = await createLink(payload)
    result.value = data
    showSuccess.value = true
    getQuota().then(function (value) {
      quota.value = value
    }).catch(function () {
      /* 刷新池位失败不影响创建结果 */
    })
    if (data.reused) toast('池位已满，已复用旧短码 ' + data.reusedCode, 'warn')
    else if (data.deduplicated) toast('相同目标地址 5 秒内重复提交，已返回首次创建的短链', 'warn')
    else toast('短链创建成功', 'success')
  } catch (error) {
    errors.value = fieldErrors(error)
    errorCode.value = error && error.code ? error.code : null
    if (errorCode.value === 3011) {
      errorText.value = '自定义短码是 VIP 专属能力，请开通 VIP 或改用随机短码。'
    } else if (errorCode.value === 3012) {
      errorText.value = '「不过期」是 VIP 专属能力，请开通 VIP 或选择其他有效期。'
    } else if (errorCode.value === 3004) {
      errorText.value = '短码池已满，且没有可复用的失效槽位。可开通 VIP 扩容，或先恢复/清理短链。'
    } else if (errorCode.value === 4002 || errorCode.value === 4001) {
      errorText.value = errorMessage(error)
      if (errorCode.value === 4002) errors.value.targetUrl = errorMessage(error)
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    submitting.value = false
  }
}

function closeSuccess() {
  showSuccess.value = false
  result.value = null
  targetUrl.value = ''
  code.value = ''
  remark.value = ''
  codeType.value = 'random'
  expiry.value = '1M'
  errors.value = {}
  errorText.value = ''
  errorCode.value = null
}

function goList() {
  showSuccess.value = false
  router.push('/links')
}

onMounted(init)
</script>

<template>
  <div>
    <div v-if="loading" class="card">
      <div class="card-body">
        <div class="sk-line w40 skeleton" style="height: 18px;"></div>
        <div class="sk-line skeleton" style="height: 90px; margin-top: 18px;"></div>
        <div class="sk-line skeleton" style="height: 38px;"></div>
        <div class="sk-line skeleton" style="height: 38px;"></div>
      </div>
    </div>

    <div v-else-if="loadError" class="card">
      <div class="error-box">
        <div class="code-big">!</div>
        <h3 style="margin: 10px 0 6px;">页面加载失败</h3>
        <p class="text-muted text-sm">{{ loadError }}</p>
        <div class="mt-2">
          <button class="btn btn-primary" type="button" @click="init">重新加载</button>
        </div>
      </div>
    </div>

    <div v-else class="create-layout">
      <section class="card">
        <div class="card-head">
          <h2>链接信息</h2>
          <span class="badge" :class="isVip ? 'badge-vip' : 'badge-beta'">{{ isVip ? 'VIP 用户' : '免费用户' }}</span>
        </div>
        <div class="card-body">
          <div v-if="errorText" class="alert alert-danger" style="margin-bottom: 18px;">
            <div>{{ errorText }}</div>
            <div v-if="errorCode === 3004 || errorCode === 3011 || errorCode === 3012" class="alert-actions">
              <router-link class="btn btn-sm" to="/vip">开通 VIP</router-link>
            </div>
          </div>

          <div v-if="poolFull && !errorText" class="alert alert-warn" style="margin-bottom: 18px;">
            <div>
              <span class="alert-title">池位已满，本次将复用你最早失效的短码</span><br />
              你的 {{ quota.capacity }} 个池位已被占满（含已删除与已过期）。系统会取最早失效的一条复用于本次新建，
              <b>原目标地址将被覆盖且不可恢复</b>。可在「恢复短链」中查看失效短链。
            </div>
          </div>

          <div class="field">
            <label for="create-url">目标地址<span class="req">*</span></label>
            <textarea
              id="create-url"
              v-model="targetUrl"
              class="textarea"
              :class="{ invalid: errors.targetUrl }"
              rows="3"
              placeholder="https://example.com/very/long/path?utm_source=..."
            ></textarea>
            <div v-if="errors.targetUrl" class="err">{{ errors.targetUrl }}</div>
            <div class="flex justify-between items-center">
              <div class="hint">仅支持 http / https，最长 2048 字符；系统不会预先探测目标是否可访问</div>
              <div class="hint mono">{{ targetUrl.length }} / 2048</div>
            </div>
          </div>

          <div class="field">
            <label>短码类型</label>
            <div class="radio-cards">
              <label class="radio-card" :class="{ active: codeType === 'random' }">
                <input v-model="codeType" type="radio" name="codeType" value="random" />
                <span class="t">随机短码</span>
                <span class="d">系统生成 7 位</span>
              </label>
              <label
                class="radio-card"
                :class="{ active: codeType === 'custom', locked: !isVip }"
                @click="selectCodeType('custom')"
              >
                <input v-model="codeType" type="radio" name="codeType" value="custom" :disabled="!isVip" />
                <span class="t">自定义短码 <span class="badge badge-vip no-dot" style="height: 17px; font-size: 10px;">VIP</span></span>
                <span class="d">8–20 位可读短码</span>
              </label>
            </div>
            <div v-if="!isVip" class="hint">自定义短码是 VIP 专属能力，<router-link to="/vip">升级后可解锁</router-link>。</div>
          </div>

          <div v-if="codeType === 'custom'" class="field">
            <label for="create-code">自定义短码<span class="req">*</span></label>
            <div class="input-group">
              <span class="addon">/</span>
              <input
                id="create-code"
                v-model="code"
                class="input only-suffix"
                :class="{ invalid: errors.code }"
                placeholder="spring-2026"
                maxlength="20"
                autocomplete="off"
              />
            </div>
            <div v-if="errors.code" class="err">{{ errors.code }}</div>
            <div class="hint">8–20 位，仅允许字母、数字、下划线、连字符；<b>区分大小写</b>，创建后不可修改</div>
          </div>

          <div class="field">
            <label>有效期</label>
            <div class="radio-cards">
              <label
                v-for="option in expiryOptions"
                :key="option.value"
                class="radio-card"
                :class="{ active: expiry === option.value, locked: option.value === 'PERMANENT' && !isVip }"
                @click="selectExpiry(option.value)"
              >
                <input
                  v-model="expiry"
                  type="radio"
                  name="expiry"
                  :value="option.value"
                  :disabled="option.value === 'PERMANENT' && !isVip"
                />
                <span class="t">
                  {{ option.label }}
                  <span v-if="option.value === 'PERMANENT'" class="badge badge-vip no-dot" style="height: 17px; font-size: 10px;">VIP</span>
                </span>
                <span class="d">{{ option.desc }}</span>
              </label>
            </div>
            <div class="hint">「不过期」并非一劳永逸：会员失效后短链会暂停，续费后自动恢复。</div>
          </div>

          <div class="field" style="margin-bottom: 0;">
            <label for="create-remark">备注</label>
            <input
              id="create-remark"
              v-model="remark"
              class="input"
              :class="{ invalid: errors.remark }"
              placeholder="例如：春季活动主会场（仅自己可见）"
              maxlength="50"
            />
            <div v-if="errors.remark" class="err">{{ errors.remark }}</div>
          </div>
        </div>
        <div class="card-foot">
          <span class="text-sm text-muted">{{ quotaText }}</span>
          <div class="flex gap-1">
            <router-link class="btn" to="/links">取消</router-link>
            <button class="btn btn-primary" type="button" :disabled="submitting" @click="submit">
              {{ submitting ? '创建中…' : '创建短链' }}
            </button>
          </div>
        </div>
      </section>

      <aside>
        <section class="card">
          <div class="card-head"><h3>实时预览</h3></div>
          <div class="card-body">
            <div class="text-xs text-muted mb-1">短链地址</div>
            <div class="code" style="display: block; padding: 9px 11px; font-size: 13px;">
              短域名 / {{ previewCode }}
            </div>
            <div class="text-xs text-muted mt-2 mb-1">将跳转到</div>
            <div class="url url-wrap" style="max-width: 100%;">{{ previewUrl }}</div>
            <div class="divider">有效期</div>
            <div class="flex justify-between text-sm">
              <span class="text-muted">到期时间</span>
              <span class="mono">{{ previewExpiry }}</span>
            </div>
            <div class="hint mt-1">实际到期时间以创建成功的返回结果为准。</div>
          </div>
        </section>

        <section class="card">
          <div class="card-head"><h3>规则速查</h3></div>
          <div class="card-body" style="padding-top: 8px;">
            <ul class="text-sm text-muted" style="padding-left: 16px; margin: 0; line-height: 2;">
              <li>短码全局唯一，永不分配给别人</li>
              <li>短码创建后不可修改</li>
              <li>删除不释放池位，可随时恢复</li>
              <li>到期后返回 410，仅 3 月档可续期（到期前 15 天）</li>
              <li>免费用户 3 月档最多续期 2 次</li>
            </ul>
          </div>
        </section>
      </aside>
    </div>

    <div v-if="showSuccess && result" class="modal-mask" @click.self="showSuccess = false">
      <div class="modal" role="dialog" aria-modal="true">
        <div class="modal-head">
          <h3>短链已创建</h3>
          <p class="sub">访问者会被 302 跳转到你设置的目标地址。</p>
        </div>
        <div class="modal-body">
          <div class="input-group">
            <span class="addon">地址</span>
            <input class="input mono" :value="result.link.shortUrl" readonly />
          </div>
          <div class="flex gap-1 mt-2">
            <button class="btn" type="button" @click="copy(result.link.shortUrl)">复制短链</button>
            <router-link class="btn" :to="'/links/' + result.link.id">查看详情</router-link>
          </div>

          <div v-if="result.reused" class="alert alert-warn mt-2">
            <div>
              <span class="alert-title">池位已满，已复用旧短码</span><br />
              {{ result.notice || ('已复用 ' + result.reusedCode + '，原目标地址已被覆盖。') }}
            </div>
          </div>
          <div v-else-if="result.deduplicated" class="alert mt-2">
            <div>相同目标地址在 5 秒内重复提交，已返回首次创建的短链（未重复消耗池位）。</div>
          </div>
          <div v-else class="alert mt-2">
            <div>新建的短链会立即生效，缓存通常在 1 秒内可访问。</div>
          </div>

          <dl class="kv mt-2">
            <dt>短码</dt>
            <dd><span class="code">{{ result.link.code }}</span></dd>
            <dt>目标地址</dt>
            <dd class="url-wrap">{{ result.link.targetUrl }}</dd>
            <dt>有效期</dt>
            <dd>{{ result.link.isPermanent ? '永久' : (result.link.expiresAt || '—') }}</dd>
          </dl>
        </div>
        <div class="modal-foot">
          <button class="btn" type="button" @click="closeSuccess">继续创建</button>
          <button class="btn btn-primary" type="button" @click="goList">查看列表</button>
        </div>
      </div>
    </div>
  </div>
</template>
