<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  adjustUserVip,
  banUser,
  errorText,
  fetchUsers,
  formatDate,
  formatDateTime,
  unbanUser
} from '../api'

const router = useRouter()

const filters = reactive({ keyword: '', status: '', vip: '' })
const page = ref(1)
const size = ref(20)
const total = ref(0)
const rows = ref([])
const loading = ref(false)
const loadError = ref('')

const statusOptions = [
  { value: 'ACTIVE', label: '正常' },
  { value: 'BANNED', label: '已封禁' }
]

const vipOptions = [
  { value: 'true', label: 'VIP' },
  { value: 'false', label: '免费' }
]

function requireNonBlank(message) {
  return (rule, value, callback) => {
    if (typeof value === 'string' && value.trim().length > 0) callback()
    else callback(new Error(message))
  }
}

function buildParams() {
  const vipFilter = filters.vip
  return {
    keyword: filters.keyword.trim(),
    status: filters.status,
    vip: vipFilter === '' || vipFilter === null || vipFilter === undefined ? undefined : vipFilter === 'true',
    page: page.value,
    size: size.value
  }
}

async function loadUsers() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await fetchUsers(buildParams())
    const list = data && Array.isArray(data.list) ? data.list : []
    rows.value = list
    total.value = Number(data && data.total) || 0
  } catch (err) {
    loadError.value = errorText(err, '用户列表加载失败，请稍后重试')
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  loadUsers()
}

function resetFilters() {
  filters.keyword = ''
  filters.status = ''
  filters.vip = ''
  page.value = 1
  loadUsers()
}

function handlePageChange(value) {
  page.value = value
  loadUsers()
}

function handleSizeChange(value) {
  size.value = value
  page.value = 1
  loadUsers()
}

function goDetail(row) {
  router.push('/admin/users/' + row.id)
}

/* ------------------------------ 封禁 / 解封 ------------------------------ */

const reasonFormRef = ref(null)
const reasonDialog = reactive({
  visible: false,
  mode: 'ban',
  row: null,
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

function openReason(row, mode) {
  reasonDialog.mode = mode
  reasonDialog.row = row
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

  const row = reasonDialog.row
  if (!row) return
  reasonDialog.submitting = true
  reasonDialog.error = ''
  try {
    if (reasonDialog.mode === 'ban') {
      await banUser(row.id, reasonDialog.reason.trim())
      ElMessage.success('已封禁该用户，名下短链已立即失效')
    } else {
      await unbanUser(row.id, reasonDialog.reason.trim())
      ElMessage.success('已解封该用户，短链已恢复跳转')
    }
    reasonDialog.visible = false
    await loadUsers()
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
  row: null,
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
  const row = vipDialog.row
  const current = row && row.vipExpireAt ? new Date(row.vipExpireAt) : null
  const now = new Date()
  if (current && !Number.isNaN(current.getTime()) && current.getTime() > now.getTime()) return current
  return now
})

const vipCurrentText = computed(() => {
  const row = vipDialog.row
  if (!row || !row.vipExpireAt) return '未开通 / 已过期'
  return formatDateTime(row.vipExpireAt) + (row.isVip ? '（VIP 生效中）' : '（已过期）')
})

/** 只禁用今天之前的日期；早于当前到期时间的提交由 submitVip 拦截并提示「只能延长」。 */
function disabledVipDate(date) {
  const now = new Date()
  const dayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime()
  return date.getTime() < dayStart
}

function openVip(row) {
  vipDialog.row = row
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

  const row = vipDialog.row
  if (!row) return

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
    await adjustUserVip(row.id, { expireAt: vipDialog.expireAt, reason: vipDialog.reason.trim() })
    ElMessage.success('会员到期时间已更新，并已写入审计日志')
    vipDialog.visible = false
    await loadUsers()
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

onMounted(loadUsers)
</script>

<template>
  <div class="page-stack">
    <section class="panel">
      <div class="panel-head">
        <h2 class="panel-title">用户列表</h2>
        <div class="toolbar">
          <el-input
            v-model="filters.keyword"
            class="filter-control"
            placeholder="搜索邮箱或用户 ID"
            clearable
            @keyup.enter="search"
          />
          <el-select v-model="filters.status" class="filter-control-sm" placeholder="全部状态" clearable>
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-select v-model="filters.vip" class="filter-control-sm" placeholder="全部会员" clearable>
            <el-option v-for="item in vipOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </div>
      </div>

      <div v-if="loadError && !loading" class="panel-body">
        <el-alert :title="loadError" type="error" :closable="false" show-icon />
        <el-button class="retry-button" type="primary" plain @click="loadUsers">重新加载</el-button>
      </div>

      <template v-else>
        <el-table v-if="rows.length > 0 || loading" v-loading="loading" :data="rows" row-key="id">
          <el-table-column label="用户" min-width="230">
            <template #default="{ row }">
              <div class="cell-stack">
                <span class="cell-title">{{ row.email }}</span>
                <span class="cell-sub mono">
                  ID {{ row.id }}
                  <template v-if="row.role === 'ADMIN'"> · 管理员</template>
                </span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="账号状态" width="110">
            <template #default="{ row }">
              <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'danger'" effect="light" size="small">
                {{ row.status === 'ACTIVE' ? '正常' : '已封禁' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="VIP 到期" width="185">
            <template #default="{ row }">
              <div v-if="row.isVip" class="vip-cell">
                <el-tag type="warning" effect="light" size="small">VIP</el-tag>
                <span class="text-xs muted">至 {{ formatDate(row.vipExpireAt) }}</span>
              </div>
              <el-tag v-else-if="row.vipExpireAt" type="info" effect="plain" size="small">已过期</el-tag>
              <el-tag v-else type="info" effect="plain" size="small">免费</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="短链数" width="90" align="right">
            <template #default="{ row }">
              <span class="num-cell">{{ row.linkCount ?? 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="注册时间" width="150">
            <template #default="{ row }">
              <span class="text-sm muted">{{ formatDate(row.createdAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="250" align="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="goDetail(row)">详情</el-button>
              <el-button
                v-if="row.status === 'ACTIVE'"
                link
                type="danger"
                size="small"
                :disabled="row.role === 'ADMIN'"
                @click="openReason(row, 'ban')"
              >
                封禁
              </el-button>
              <el-button v-else link type="success" size="small" @click="openReason(row, 'unban')">
                解封
              </el-button>
              <el-button link type="warning" size="small" @click="openVip(row)">调整 VIP</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div v-else class="empty-wrap">
          <el-empty description="没有匹配的用户，换个关键词或清空筛选条件后再试" />
        </div>

        <div v-if="rows.length > 0" class="pagination-row">
          <span>共 {{ total }} 位用户</span>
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
        <span class="mono">{{ reasonDialog.row?.email }}</span>
        <span class="text-xs muted">ID {{ reasonDialog.row?.id }}</span>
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
        <span class="mono">{{ vipDialog.row?.email }}</span>
        <span class="text-xs muted">ID {{ vipDialog.row?.id }}</span>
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
  </div>
</template>
