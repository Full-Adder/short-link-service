<script setup>
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  adjustUserVip,
  banUser,
  errorText,
  fetchUserDetail,
  formatDateTime,
  unbanUser
} from '../api'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const detail = ref(null)

const user = computed(() => (detail.value ? detail.value.user : null))
const audits = computed(() => (detail.value && Array.isArray(detail.value.recentAudits) ? detail.value.recentAudits : []))
const orderCount = computed(() => (detail.value && detail.value.orderCount != null ? detail.value.orderCount : 0))
const userInitial = computed(() => {
  const email = user.value && user.value.email ? user.value.email : '?'
  return email.slice(0, 1).toUpperCase()
})

const userId = computed(() => String(route.params.id || ''))

async function load() {
  if (!userId.value) return
  loading.value = true
  loadError.value = ''
  try {
    detail.value = await fetchUserDetail(userId.value)
  } catch (err) {
    detail.value = null
    loadError.value = errorText(err, '用户详情加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

function goBack() {
  router.push('/admin/users')
}

const ACTION_LABELS = {
  ADJUST_VIP: '调整会员',
  BAN_USER: '封禁账号',
  UNBAN_USER: '解封账号'
}

const STATUS_LABELS = {
  ACTIVE: '正常',
  BANNED: '已封禁'
}

function actionLabel(type) {
  return ACTION_LABELS[type] || type || '未知操作'
}

function statusLabel(status) {
  return STATUS_LABELS[status] || status || '—'
}

function auditType(type) {
  if (type === 'BAN_USER') return 'danger'
  if (type === 'UNBAN_USER') return 'success'
  if (type === 'ADJUST_VIP') return 'warning'
  return 'primary'
}

function auditChange(audit) {
  const parts = []
  if (audit.beforeExpireAt || audit.afterExpireAt) {
    parts.push('会员到期 ' + formatDateTime(audit.beforeExpireAt) + ' → ' + formatDateTime(audit.afterExpireAt))
  }
  if (audit.beforeStatus !== audit.afterStatus) {
    parts.push('账号状态 ' + statusLabel(audit.beforeStatus) + ' → ' + statusLabel(audit.afterStatus))
  }
  return parts.join('；')
}

function requireNonBlank(message) {
  return (rule, value, callback) => {
    if (typeof value === 'string' && value.trim().length > 0) callback()
    else callback(new Error(message))
  }
}

/* ------------------------------ 封禁 / 解封 ------------------------------ */

const reasonFormRef = ref(null)
const reasonDialog = reactive({
  visible: false,
  mode: 'ban',
  target: null,
  reason: '',
  submitting: false,
  error: ''
})

const reasonRules = {
  reason: [
    { required: true, message: '请填写原因（管理员操作必须留痕）', trigger: 'blur' },
    { validator: requireNonBlank('原因不能为空'), trigger: 'blur' },
    { max: 200, message: '原因不能超过 200 个字符', trigger: 'blur' }
  ]
}

const reasonTitle = computed(() => (reasonDialog.mode === 'ban' ? '封禁用户' : '解封用户'))
const reasonLabel = computed(() => (reasonDialog.mode === 'ban' ? '封禁原因' : '解封原因'))
const reasonPlaceholder = computed(() =>
  reasonDialog.mode === 'ban'
    ? '例如：批量创建指向钓鱼站的短链'
    : '例如：申诉通过，确认无违规内容'
)

function openReason(target, mode) {
  reasonDialog.mode = mode
  reasonDialog.target = target
  reasonDialog.reason = ''
  reasonDialog.error = ''
  reasonDialog.visible = true
  nextTick(() => {
    if (reasonFormRef.value) reasonFormRef.value.clearValidate()
  })
}

async function submitReason() {
  const formEl = reasonFormRef.value
  if (!formEl) return
  let valid = false
  try {
    valid = await formEl.validate()
  } catch {
    valid = false
  }
  if (!valid) return

  const target = reasonDialog.target
  if (!target) return
  reasonDialog.submitting = true
  reasonDialog.error = ''
  try {
    if (reasonDialog.mode === 'ban') {
      await banUser(target.id, reasonDialog.reason.trim())
      ElMessage.success('已封禁该用户，名下短链已立即失效')
    } else {
      await unbanUser(target.id, reasonDialog.reason.trim())
      ElMessage.success('已解封该用户，短链已恢复跳转')
    }
    reasonDialog.visible = false
    await load()
  } catch (err) {
    reasonDialog.error = errorText(err, '操作失败，请稍后重试')
  } finally {
    reasonDialog.submitting = false
  }
}

/* ------------------------------ 调整会员 ------------------------------ */

const vipFormRef = ref(null)
const vipDialog = reactive({
  visible: false,
  target: null,
  expireAt: '',
  reason: '',
  submitting: false,
  error: ''
})

const vipRules = {
  expireAt: [{ required: true, message: '请选择新的到期时间', trigger: 'change' }],
  reason: [
    { required: true, message: '请填写调整原因', trigger: 'blur' },
    { validator: requireNonBlank('调整原因不能为空'), trigger: 'blur' },
    { max: 200, message: '原因不能超过 200 个字符', trigger: 'blur' }
  ]
}

const vipBaseTime = computed(() => {
  const target = vipDialog.target
  const current = target && target.vipExpireAt ? new Date(target.vipExpireAt) : null
  const now = new Date()
  if (current && !Number.isNaN(current.getTime()) && current.getTime() > now.getTime()) return current
  return now
})

const vipCurrentText = computed(() => {
  const target = vipDialog.target
  if (!target || !target.vipExpireAt) return '未开通 / 已过期'
  return formatDateTime(target.vipExpireAt) + (target.isVip ? '（VIP 生效中）' : '（已过期）')
})

/** 只禁用今天之前的日期；早于当前到期时间的提交由 submitVip 拦截并提示「只能延长」。 */
function disabledVipDate(date) {
  const now = new Date()
  const dayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime()
  return date.getTime() < dayStart
}

function openVip() {
  vipDialog.target = user.value
  vipDialog.expireAt = ''
  vipDialog.reason = ''
  vipDialog.error = ''
  vipDialog.visible = true
  nextTick(() => {
    if (vipFormRef.value) vipFormRef.value.clearValidate()
  })
}

async function submitVip() {
  const formEl = vipFormRef.value
  if (!formEl) return
  let valid = false
  try {
    valid = await formEl.validate()
  } catch {
    valid = false
  }
  if (!valid) return

  const target = vipDialog.target
  if (!target) return

  const chosen = new Date(vipDialog.expireAt)
  if (Number.isNaN(chosen.getTime())) {
    vipDialog.error = '请选择有效的到期时间'
    return
  }
  if (!(chosen.getTime() > vipBaseTime.value.getTime())) {
    vipDialog.error = '只能延长：新的到期时间必须晚于当前到期时间'
    return
  }

  vipDialog.submitting = true
  vipDialog.error = ''
  try {
    await adjustUserVip(target.id, { expireAt: vipDialog.expireAt, reason: vipDialog.reason.trim() })
    ElMessage.success('会员到期时间已更新，并已写入审计日志')
    vipDialog.visible = false
    await load()
  } catch (err) {
    if (Number(err && err.code) === 3019) {
      vipDialog.error = '只能延长：新的到期时间必须晚于当前到期时间'
    } else {
      vipDialog.error = errorText(err, '调整失败，请稍后重试')
    }
  } finally {
    vipDialog.submitting = false
  }
}

onMounted(load)
watch(
  () => route.params.id,
  (value, previous) => {
    if (value && value !== previous) load()
  }
)
</script>

<template>
  <div class="page-stack">
    <section v-if="loading" class="panel">
      <div class="panel-body">
        <el-skeleton :rows="6" animated />
      </div>
    </section>

    <section v-else-if="loadError" class="panel">
      <div class="panel-body">
        <el-alert :title="loadError" type="error" :closable="false" show-icon />
        <div class="toolbar retry-row">
          <el-button type="primary" plain @click="load">重新加载</el-button>
          <el-button @click="goBack">返回用户列表</el-button>
        </div>
      </div>
    </section>

    <template v-else-if="user">
      <section class="panel">
        <div class="panel-body detail-header">
          <div class="detail-identity">
            <span class="detail-avatar">{{ userInitial }}</span>
            <div>
              <div class="identity-tags">
                <h2 class="detail-name">{{ user.email }}</h2>
                <el-tag v-if="user.isVip" type="warning" effect="light" size="small">VIP</el-tag>
                <el-tag v-else type="info" effect="plain" size="small">免费</el-tag>
                <el-tag :type="user.status === 'ACTIVE' ? 'success' : 'danger'" effect="light" size="small">
                  {{ user.status === 'ACTIVE' ? '账号正常' : '已封禁' }}
                </el-tag>
                <el-tag v-if="user.role === 'ADMIN'" type="primary" effect="plain" size="small">管理员</el-tag>
              </div>
              <div class="detail-meta">
                用户 ID <span class="mono">{{ user.id }}</span>
                · 注册于 {{ formatDateTime(user.createdAt) }}
                <template v-if="user.nickname"> · 昵称 {{ user.nickname }}</template>
              </div>
            </div>
          </div>
          <div class="detail-actions">
            <el-button @click="goBack">返回列表</el-button>
            <el-button type="primary" @click="openVip">调整 VIP</el-button>
            <el-button
              v-if="user.status === 'ACTIVE'"
              type="danger"
              plain
              :disabled="user.role === 'ADMIN'"
              @click="openReason(user, 'ban')"
            >
              封禁用户
            </el-button>
            <el-button v-else type="success" plain @click="openReason(user, 'unban')">解封用户</el-button>
          </div>
        </div>
      </section>

      <div class="detail-grid">
        <div class="detail-column">
          <section class="panel">
            <div class="panel-head">
              <h2 class="panel-title">基本信息</h2>
              <span class="panel-subtitle">只读</span>
            </div>
            <div class="panel-body">
              <el-descriptions :column="2" border>
                <el-descriptions-item label="用户 ID">{{ user.id }}</el-descriptions-item>
                <el-descriptions-item label="邮箱">{{ user.email }}</el-descriptions-item>
                <el-descriptions-item label="昵称">{{ user.nickname || '—' }}</el-descriptions-item>
                <el-descriptions-item label="角色">
                  {{ user.role === 'ADMIN' ? '管理员' : '普通用户' }}
                </el-descriptions-item>
                <el-descriptions-item label="账号状态">
                  <el-tag :type="user.status === 'ACTIVE' ? 'success' : 'danger'" effect="light" size="small">
                    {{ user.status === 'ACTIVE' ? '正常' : '已封禁' }}
                  </el-tag>
                </el-descriptions-item>
                <el-descriptions-item label="会员状态">
                  <el-tag :type="user.isVip ? 'warning' : 'info'" effect="light" size="small">
                    {{ user.isVip ? 'VIP 生效中' : '免费 / 已过期' }}
                  </el-tag>
                </el-descriptions-item>
                <el-descriptions-item label="会员到期">{{ formatDateTime(user.vipExpireAt) }}</el-descriptions-item>
                <el-descriptions-item label="注册时间">{{ formatDateTime(user.createdAt) }}</el-descriptions-item>
                <el-descriptions-item label="短链数">{{ user.linkCount ?? 0 }}</el-descriptions-item>
                <el-descriptions-item label="订单数">{{ orderCount }}</el-descriptions-item>
              </el-descriptions>
              <el-alert
                class="detail-tip"
                title="管理员只能调整会员到期时间与封禁/解封账号，不能修改或删除用户的短链。"
                type="info"
                :closable="false"
                show-icon
              />
            </div>
          </section>
        </div>

        <div class="detail-column">
          <section class="panel">
            <div class="panel-head">
              <h2 class="panel-title">最近变更记录</h2>
              <span class="panel-subtitle">审计日志 · 最近 10 条</span>
            </div>
            <div class="panel-body">
              <el-timeline v-if="audits.length > 0" class="audit-list">
                <el-timeline-item
                  v-for="audit in audits"
                  :key="audit.id"
                  :timestamp="formatDateTime(audit.createdAt)"
                  placement="top"
                  :type="auditType(audit.actionType)"
                >
                  <div class="audit-item-head">
                    <span class="audit-item-title">{{ actionLabel(audit.actionType) }}</span>
                    <span class="audit-item-meta">操作人 ID {{ audit.operatorId }}</span>
                  </div>
                  <div v-if="auditChange(audit)" class="audit-item-meta">{{ auditChange(audit) }}</div>
                  <div v-if="audit.reason" class="audit-item-reason">原因：{{ audit.reason }}</div>
                </el-timeline-item>
              </el-timeline>
              <el-empty v-else description="暂无管理员变更记录" />
            </div>
          </section>
        </div>
      </div>

      <el-dialog
        v-model="reasonDialog.visible"
        :title="reasonTitle"
        width="460px"
        :close-on-click-modal="false"
      >
        <el-alert
          v-if="reasonDialog.error"
          class="dialog-alert"
          :title="reasonDialog.error"
          type="error"
          :closable="false"
          show-icon
        />
        <div class="dialog-current">
          <span class="mono">{{ reasonDialog.target?.email }}</span>
          <span class="text-xs muted">ID {{ reasonDialog.target?.id }}</span>
        </div>
        <el-form
          ref="reasonFormRef"
          :model="reasonDialog"
          :rules="reasonRules"
          label-position="top"
          class="dialog-form"
        >
          <el-form-item :label="reasonLabel" prop="reason">
            <el-input
              v-model="reasonDialog.reason"
              type="textarea"
              :rows="3"
              maxlength="200"
              show-word-limit
              :placeholder="reasonPlaceholder"
            />
          </el-form-item>
        </el-form>
        <el-alert
          v-if="reasonDialog.mode === 'ban'"
          title="封禁后该用户立即无法登录，名下短链对外返回 404；解封后自动恢复。操作会写入审计日志。"
          type="warning"
          :closable="false"
          show-icon
        />
        <template #footer>
          <el-button @click="reasonDialog.visible = false">取消</el-button>
          <el-button
            :type="reasonDialog.mode === 'ban' ? 'danger' : 'primary'"
            :loading="reasonDialog.submitting"
            @click="submitReason"
          >
            {{ reasonDialog.mode === 'ban' ? '确认封禁' : '确认解封' }}
          </el-button>
        </template>
      </el-dialog>

      <el-dialog
        v-model="vipDialog.visible"
        title="调整会员"
        width="520px"
        :close-on-click-modal="false"
      >
        <el-alert
          v-if="vipDialog.error"
          class="dialog-alert"
          :title="vipDialog.error"
          type="error"
          :closable="false"
          show-icon
        />
        <div class="dialog-current">
          <span class="mono">{{ vipDialog.target?.email }}</span>
          <span class="text-xs muted">ID {{ vipDialog.target?.id }}</span>
        </div>
        <el-form
          ref="vipFormRef"
          :model="vipDialog"
          :rules="vipRules"
          label-position="top"
          class="dialog-form"
        >
          <el-form-item label="当前会员状态">
            <div class="dialog-current">{{ vipCurrentText }}</div>
          </el-form-item>
          <el-form-item label="新的到期时间" prop="expireAt">
            <el-date-picker
              v-model="vipDialog.expireAt"
              type="datetime"
              placeholder="选择新的到期时间"
              format="YYYY-MM-DD HH:mm"
              value-format="YYYY-MM-DDTHH:mm:ssZ"
              :disabled-date="disabledVipDate"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="调整原因" prop="reason">
            <el-input
              v-model="vipDialog.reason"
              type="textarea"
              :rows="3"
              maxlength="200"
              show-word-limit
              placeholder="例如：支付成功但回调丢失，人工补单 / 客服补偿 7 天"
            />
          </el-form-item>
        </el-form>
        <el-alert
          title="只能延长或开通，不能降级（BR-58）。若新时间早于当前到期时间，后端会返回 3019。"
          type="warning"
          :closable="false"
          show-icon
        />
        <template #footer>
          <el-button @click="vipDialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="vipDialog.submitting" @click="submitVip">确认延长</el-button>
        </template>
      </el-dialog>
    </template>
  </div>
</template>
