<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Collection,
  EditPen,
  Lock,
  PieChart,
  Plus,
  Refresh,
  Search,
  User,
  Warning,
} from '@element-plus/icons-vue'
import { assignRoles, createUser, listRoles, listUsers, updateUserStatus } from '@/api/system'
import { BusinessError, CODE, type PageParams } from '@/api/request'
import type { RoleVO, UserPageVO, UserVO } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'
import { useUserStore } from '@/stores/user'
import { ROLE_LABELS } from '@/types'

/**
 * 账号与角色（tasks 6.11.2 / SCN-09 / REQ-33/34 / AC-40/AC-41 / BI-07 / D-27）。
 *
 * 只做界面重组，不改业务语义：建号仍由服务端校验口令与三员分立；角色分配仍是全量替换；
 * 40901 仍逐条回显服务端给出的约束码，前端不复制权限矩阵、不本地预判冲突。
 */

/** 与 `SeparationOfDutyValidator.Constraint` 的三个码逐字对齐。 */
const SOD_CONSTRAINTS: Record<string, string> = {
  'SOF-HOLD-01': '系统管理员与安全管理员的核心权限不得由同一账号同时持有',
  'SOF-HOLD-02': '系统管理员与审计员的核心权限不得由同一账号同时持有',
  'SOF-HOLD-03': '安全管理员与审计员的核心权限不得由同一账号同时持有',
}

interface ConflictInfo {
  message: string
  constraints: { code: string; detail: string }[]
  note: string
}

function toConflict(err: unknown): ConflictInfo | null {
  if (!(err instanceof BusinessError) || err.code !== CODE.STATE_CONFLICT) return null
  const codes = [...new Set(err.message.match(/SOF-HOLD-0[123]/g) ?? [])]
  return {
    message: err.message,
    constraints: codes.map((code) => ({ code, detail: SOD_CONSTRAINTS[code] ?? '未登记的约束码' })),
    note: codes.length
      ? '服务端点名了违反的三员分立约束（BI-07 / D-27），以下逐条列出：'
      : '服务端返回 40901 但未带约束码（可能是登录名重名 UK-33 等其它状态冲突）；此处只原样回显服务端文案，不臆造违反了哪条约束。',
  }
}

const page = ref(1)
const size = ref(20)
const users = useAsync<UserPageVO, PageParams>((signal, params) => listUsers(params ?? {}, signal))
const roles = useAsync<RoleVO[]>((signal) => listRoles(signal))
const userState = users.state
const roleState = roles.state

const userList = computed(() => userState.value.data?.list ?? [])
const roleList = computed(() => roleState.value.data ?? [])
const total = computed(() => Number(userState.value.data?.total ?? 0))
const activeTab = ref('accounts')

/** 当前登录账号 id：用于「不能停用自己」那一格的置灰，不做权限裁决。 */
const userStore = useUserStore()
const currentUserId = computed(() => userStore.userId)

const filters = reactive({ keyword: '', role: '', status: '' })

/** 列表接口只支持分页，筛选明确限定在当前页，避免让人误以为是全库搜索。 */
const filteredUsers = computed(() => {
  const keyword = filters.keyword.trim().toLowerCase()
  return userList.value.filter((user) => {
    const hitKeyword =
      !keyword ||
      user.username.toLowerCase().includes(keyword) ||
      user.displayName.toLowerCase().includes(keyword)
    const hitRole = !filters.role || (user.roles ?? []).includes(filters.role)
    const hitStatus = !filters.status || user.status === filters.status
    return hitKeyword && hitRole && hitStatus
  })
})

const enabledOnPage = computed(() => userList.value.filter(isEnabled).length)
const scopeCount = computed(() => new Set(roleList.value.map((role) => role.dataScope).filter(Boolean)).size)

const roleDistribution = computed(() => {
  const rows = roleList.value.map((role) => ({
    role,
    count: userList.value.filter((user) => (user.roles ?? []).includes(role.code)).length,
  }))
  return rows.filter((row) => row.count > 0).sort((a, b) => b.count - a.count)
})
const maxRoleCount = computed(() => Math.max(1, ...roleDistribution.value.map((row) => row.count)))

function loadUsers(): void {
  void users.run({ page: page.value, size: size.value })
}

function loadRoles(): void {
  void roles.run()
}

onMounted(() => {
  loadUsers()
  loadRoles()
})

function isEnabled(user: UserVO): boolean {
  return user.status === '启用' || user.status === '1' || user.status === 'ENABLED'
}

/**
 * 为什么这一行不能停用（空串＝可停用）。
 *
 * <p>与后端 `UserController#changeStatus` 的两条保护逐字对齐：超管不可停用（D-37）、
 * 不可停用当前登录账号。前端先置灰只是省掉一次必然被拒的请求——**真正的边界在服务端**，
 * 改一行 JS 绕不过去。
 */
function lockReason(user: UserVO): string {
  if ((user.roles ?? []).includes('SYS_ADMIN')) {
    return '系统管理员是超级管理员，不允许停用（D-37）'
  }
  if (currentUserId.value && user.id === currentUserId.value) {
    return '不能停用当前登录的账号'
  }
  return ''
}

function roleLabel(code: string): string {
  return ROLE_LABELS[code] ?? code
}

function roleTone(code: string): string {
  if (code === 'SYS_ADMIN') return 'primary'
  if (code === 'SEC_ADMIN') return 'danger'
  if (code === 'AUDITOR') return 'warning'
  if (code === 'TEACHER') return 'success'
  return 'info'
}

function initialOf(user: UserVO): string {
  const text = user.displayName || user.username || '?'
  return text.slice(0, 1).toUpperCase()
}

function resetFilters(): void {
  Object.assign(filters, { keyword: '', role: '', status: '' })
}

const form = reactive({
  username: '',
  displayName: '',
  password: '',
  dept: '',
  city: '',
  roles: [] as string[],
})

const createDialogVisible = ref(false)
const assignDialogVisible = ref(false)
const selectedUserId = ref('')
const selectedUser = computed(() => userList.value.find((user) => user.id === selectedUserId.value))
const assignSelection = ref<string[]>([])

/** 与后端 `UserRequest` 的 @NotBlank/@Size(min=8,max=64)/@NotEmpty 对齐。 */
const createMissing = computed(() => {
  const missing: string[] = []
  if (!form.username.trim()) missing.push('登录名')
  if (!form.displayName.trim()) missing.push('姓名')
  if (form.password.length < 8 || form.password.length > 64) missing.push('8~64 位初始口令')
  if (form.roles.length === 0) missing.push('至少一个角色')
  if (roleList.value.length === 0) missing.push('角色清单加载')
  return missing
})
const createValid = computed(() => createMissing.value.length === 0)

const assignMissing = computed(() => {
  const missing: string[] = []
  if (!selectedUserId.value) missing.push('目标账号')
  if (assignSelection.value.length === 0) missing.push('至少一个角色')
  if (roleList.value.length === 0) missing.push('角色清单加载')
  return missing
})
const assignValid = computed(() => assignMissing.value.length === 0)

const busy = ref(false)
const opError = ref('')
const conflict = ref<ConflictInfo | null>(null)
const retryAction = ref<(() => void) | null>(null)

function clearFeedback(): void {
  opError.value = ''
  conflict.value = null
  retryAction.value = null
}

function setFailure(err: unknown, retry: () => void): void {
  conflict.value = toConflict(err)
  opError.value = err instanceof Error ? err.message : '操作失败'
  retryAction.value = retry
}

function onRetry(): void {
  retryAction.value?.()
}

function resetCreateForm(): void {
  Object.assign(form, {
    username: '',
    displayName: '',
    password: '',
    dept: '',
    city: '',
    roles: [] as string[],
  })
}

function openCreate(): void {
  if (busy.value) return
  clearFeedback()
  resetCreateForm()
  createDialogVisible.value = true
}

function closeCreate(): void {
  if (busy.value) return
  createDialogVisible.value = false
  clearFeedback()
}

function openAssign(user: UserVO): void {
  if (busy.value) return
  clearFeedback()
  selectedUserId.value = user.id
  assignSelection.value = [...(user.roles ?? [])]
  assignDialogVisible.value = true
}

function closeAssign(): void {
  if (busy.value) return
  assignDialogVisible.value = false
  clearFeedback()
}

async function onCreate(): Promise<void> {
  if (!createValid.value || busy.value) return
  busy.value = true
  clearFeedback()
  try {
    const result = await createUser({
      username: form.username.trim(),
      displayName: form.displayName.trim(),
      password: form.password,
      dept: form.dept.trim(),
      city: form.city.trim(),
      roles: [...form.roles],
    })
    createDialogVisible.value = false
    resetCreateForm()
    page.value = 1
    loadUsers()
    ElMessage.success(`账号已创建，userId=${result.userId}`)
  } catch (err) {
    setFailure(err, () => void onCreate())
  } finally {
    busy.value = false
  }
}

async function onAssign(): Promise<void> {
  if (!assignValid.value || busy.value) return
  busy.value = true
  clearFeedback()
  try {
    await assignRoles(selectedUserId.value, { roles: [...assignSelection.value] })
    assignDialogVisible.value = false
    loadUsers()
    ElMessage.success('角色分配已保存（全量替换）')
  } catch (err) {
    setFailure(err, () => void onAssign())
  } finally {
    busy.value = false
  }
}

/** 正在提交启停的账号 id：只锁那一行，避免整页按钮同时变灰。 */
const statusBusyId = ref('')

/**
 * 启用 / 停用账号。
 *
 * <p>停用前二次确认：账号一旦停用，本人无法自助恢复（登录即被统一文案拒绝），
 * 只能由管理员再点一次「启用」。这一步不做「撤销」提示，因为撤销要另一套接口。
 */
async function onToggleStatus(user: UserVO): Promise<void> {
  if (busy.value || statusBusyId.value) return
  const next = !isEnabled(user)
  if (!next) {
    try {
      await ElMessageBox.confirm(
        `停用后 ${user.username} 将无法再登录（已签发的令牌在有效期内仍然可用）。确定停用？`,
        '停用账号',
        { type: 'warning', confirmButtonText: '停用', cancelButtonText: '取消' },
      )
    } catch {
      return
    }
  }
  statusBusyId.value = user.id
  try {
    await updateUserStatus(user.id, next)
    loadUsers()
    ElMessage.success(next ? '账号已启用' : '账号已停用')
  } catch (err) {
    // 40001 的文案是给人看的（超管不可停用 / 不能停自己），直接透出而不是折叠进对话框
    ElMessage.error(err instanceof Error ? err.message : '操作失败')
  } finally {
    statusBusyId.value = ''
  }
}

function onPageChange(value: number): void {
  page.value = value
  loadUsers()
}

function onSizeChange(value: number): void {
  size.value = value
  page.value = 1
  loadUsers()
}
</script>

<template>
  <section class="account-page">
    <header class="page-head">
      <div class="page-heading">
        <p class="eyebrow">系统管理</p>
        <h1>账号与角色</h1>
        <p class="page-desc">维护系统账号、分配角色、启用或停用账号，并核对三员分立约束；所有写入由服务端最终裁决。</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建账号</el-button>
    </header>

    <section class="stats-grid" aria-label="账号统计">
      <article class="stat-card">
        <div class="stat-icon stat-icon--primary"><User /></div>
        <div class="stat-body">
          <p class="stat-label">账号总数</p>
          <p class="stat-value">{{ userState.loading ? '—' : total }}<span>个</span></p>
          <p class="stat-hint">系统内全部账号</p>
        </div>
      </article>
      <article class="stat-card">
        <div class="stat-icon stat-icon--success"><Collection /></div>
        <div class="stat-body">
          <p class="stat-label">角色总数</p>
          <p class="stat-value">{{ roleState.loading ? '—' : roleList.length }}<span>个</span></p>
          <p class="stat-hint">系统可分配角色</p>
        </div>
      </article>
      <article class="stat-card">
        <div class="stat-icon stat-icon--warning"><Lock /></div>
        <div class="stat-body">
          <p class="stat-label">本页启用账号</p>
          <p class="stat-value">{{ userState.loading ? '—' : enabledOnPage }}<span>个</span></p>
          <p class="stat-hint">当前页共 {{ userList.length }} 个账号</p>
        </div>
      </article>
      <article class="stat-card">
        <div class="stat-icon stat-icon--info"><PieChart /></div>
        <div class="stat-body">
          <p class="stat-label">数据范围</p>
          <p class="stat-value">{{ roleState.loading ? '—' : scopeCount }}<span>种</span></p>
          <p class="stat-hint">按角色数据范围去重</p>
        </div>
      </article>
    </section>

    <el-tabs v-model="activeTab" class="page-tabs">
      <el-tab-pane label="账号管理" name="accounts" lazy>
        <div class="content-grid">
          <section class="panel account-panel">
            <div class="panel-head">
              <div>
                <h2>账号列表</h2>
                <p>共 {{ total }} 个账号；筛选仅作用于当前页。</p>
              </div>
              <el-button :icon="Refresh" size="small" :loading="userState.loading" @click="loadUsers">刷新</el-button>
            </div>

            <div class="filter-row">
              <label class="search-box">
                <Search />
                <input v-model="filters.keyword" type="search" placeholder="搜索登录名或姓名" aria-label="搜索登录名或姓名" />
              </label>
              <select v-model="filters.role" aria-label="按角色筛选">
                <option value="">全部角色</option>
                <option v-for="role in roleList" :key="role.code" :value="role.code">{{ role.name || roleLabel(role.code) }}</option>
              </select>
              <select v-model="filters.status" aria-label="按状态筛选">
                <option value="">全部状态</option>
                <option value="启用">启用</option>
                <option value="停用">停用</option>
              </select>
              <button type="button" class="text-button" @click="resetFilters">重置</button>
            </div>

            <p v-if="userState.error" class="inline-alert inline-alert--danger" role="alert">
              账号列表加载失败：{{ userState.error }}
              <button type="button" class="text-button" @click="loadUsers">重试</button>
            </p>

            <div class="table-scroll">
              <table class="user-table">
                <thead>
                  <tr>
                    <th>账号</th>
                    <th>部门 / 城市</th>
                    <th>角色</th>
                    <th>状态</th>
                    <th class="align-right">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-if="userState.loading">
                    <td colspan="5" class="table-state">正在读取账号列表…</td>
                  </tr>
                  <tr v-else-if="filteredUsers.length === 0">
                    <td colspan="5" class="table-state">
                      {{ userList.length === 0 ? '暂无账号数据' : '当前页没有符合筛选条件的账号' }}
                    </td>
                  </tr>
                  <template v-else>
                    <tr v-for="user in filteredUsers" :key="user.id">
                      <td>
                        <div class="identity">
                          <span class="avatar" aria-hidden="true">{{ initialOf(user) }}</span>
                          <span class="identity-text">
                            <strong>{{ user.username }}</strong>
                            <small>{{ user.displayName || '未提供姓名' }}</small>
                          </span>
                        </div>
                      </td>
                      <td>
                        <span class="cell-main">{{ user.dept || '—' }}</span>
                        <span class="cell-sub">{{ user.city || '未提供城市' }}</span>
                      </td>
                      <td>
                        <div class="role-tags">
                          <span v-for="code in user.roles" :key="code" class="role-tag" :class="`role-tag--${roleTone(code)}`">
                            {{ roleLabel(code) }}
                          </span>
                          <span v-if="!user.roles?.length" class="muted">未分配</span>
                        </div>
                      </td>
                      <td>
                        <span class="status" :class="isEnabled(user) ? 'status--enabled' : 'status--disabled'">
                          <i aria-hidden="true"></i>{{ user.status || '未知' }}
                        </span>
                      </td>
                      <td class="align-right">
                        <div class="row-actions">
                          <button type="button" class="link-button" @click="openAssign(user)">
                            <EditPen />改角色
                          </button>
                          <span v-if="lockReason(user)" class="op-locked" :title="lockReason(user)">
                            <Lock />不可停用
                          </span>
                          <button
                            v-else
                            type="button"
                            class="link-button"
                            :class="{ 'link-button--danger': isEnabled(user) }"
                            :disabled="statusBusyId === user.id"
                            @click="onToggleStatus(user)"
                          >
                            {{ statusBusyId === user.id ? '提交中…' : isEnabled(user) ? '停用' : '启用' }}
                          </button>
                        </div>
                      </td>
                    </tr>
                  </template>
                </tbody>
              </table>
            </div>

            <el-pagination
              class="pager"
              :current-page="page"
              :page-size="size"
              :page-sizes="[10, 20, 50, 100]"
              :total="total"
              layout="total, sizes, prev, pager, next"
              background
              @update:current-page="onPageChange"
              @update:page-size="onSizeChange"
            />
          </section>

          <aside class="side-column">
            <section class="panel">
              <div class="panel-head panel-head--compact">
                <div>
                  <h2>角色分布</h2>
                  <p>按当前页 {{ userList.length }} 个账号统计</p>
                </div>
                <PieChart class="panel-head-icon" />
              </div>
              <div v-if="roleDistribution.length" class="distribution">
                <div v-for="item in roleDistribution" :key="item.role.code" class="distribution-row">
                  <div class="distribution-label">
                    <span>{{ item.role.name || roleLabel(item.role.code) }}</span>
                    <strong>{{ item.count }} 人</strong>
                  </div>
                  <div class="distribution-track">
                    <span :style="{ width: `${(item.count / maxRoleCount) * 100}%` }"></span>
                  </div>
                </div>
              </div>
              <p v-else class="side-empty">当前页暂无角色分布数据</p>
            </section>

            <section class="panel constraint-panel">
              <div class="panel-head panel-head--compact">
                <div>
                  <h2>三员分立</h2>
                  <p>核心权限不得由同一账号同时持有</p>
                </div>
                <Warning class="panel-head-icon panel-head-icon--warning" />
              </div>
              <ul class="constraint-list">
                <li v-for="(detail, code) in SOD_CONSTRAINTS" :key="code">
                  <code>{{ code }}</code>
                  <span>{{ detail }}</span>
                </li>
              </ul>
              <button type="button" class="text-button constraint-link" @click="activeTab = 'permissions'">
                查看角色与权限说明
              </button>
            </section>
          </aside>
        </div>
      </el-tab-pane>

      <el-tab-pane label="角色与权限" name="permissions" lazy>
        <div class="content-grid">
          <section class="panel">
            <div class="panel-head">
              <div>
                <h2>角色清单</h2>
                <p>角色编码、类别与数据范围由服务端下发，本页只读展示。</p>
              </div>
              <el-button :icon="Refresh" size="small" :loading="roleState.loading" @click="loadRoles">刷新</el-button>
            </div>
            <p v-if="roleState.error" class="inline-alert inline-alert--danger" role="alert">
              角色清单加载失败：{{ roleState.error }}
              <button type="button" class="text-button" @click="loadRoles">重试</button>
            </p>
            <div class="table-scroll">
              <table class="role-table">
                <thead>
                  <tr><th>角色</th><th>编码</th><th>类别</th><th>数据范围</th></tr>
                </thead>
                <tbody>
                  <tr v-if="roleState.loading"><td colspan="4" class="table-state">正在读取角色清单…</td></tr>
                  <tr v-else-if="roleList.length === 0"><td colspan="4" class="table-state">暂无角色数据</td></tr>
                  <template v-else>
                    <tr v-for="role in roleList" :key="role.code">
                      <td><strong>{{ role.name || roleLabel(role.code) }}</strong></td>
                      <td><code>{{ role.code }}</code></td>
                      <td>{{ role.roleClass || '—' }}</td>
                      <td>{{ role.dataScope || '—' }}</td>
                    </tr>
                  </template>
                </tbody>
              </table>
            </div>
          </section>

          <aside class="side-column">
            <section class="panel">
              <div class="panel-head panel-head--compact">
                <div><h2>权限边界</h2><p>前端展示，服务端裁决</p></div>
                <Lock class="panel-head-icon" />
              </div>
              <div class="boundary-copy">
                <p>角色只是达成权限点的路径。三员分立按权限点全集校验，不按角色名本地预判。</p>
                <p>角色分配采用全量替换语义；空集合或冲突由服务端返回 40001 / 40901，不留下半个授权。</p>
              </div>
            </section>
            <section class="panel">
              <div class="panel-head panel-head--compact">
                <div><h2>约束码</h2><p>40901 响应中逐条点名</p></div>
                <Warning class="panel-head-icon panel-head-icon--warning" />
              </div>
              <ul class="constraint-list">
                <li v-for="(detail, code) in SOD_CONSTRAINTS" :key="code">
                  <code>{{ code }}</code><span>{{ detail }}</span>
                </li>
              </ul>
            </section>
          </aside>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog
      v-model="createDialogVisible"
      title="新建账号"
      width="720px"
      class="account-dialog"
      :close-on-click-modal="!busy"
      :close-on-press-escape="!busy"
      :show-close="!busy"
      destroy-on-close
    >
      <form class="dialog-form" @submit.prevent="onCreate">
        <div class="dialog-body">
          <div class="form-grid">
            <label class="form-field">
              <span>登录名 <b>*</b></span>
              <input v-model="form.username" type="text" autocomplete="off" placeholder="例如 zhangsan" />
            </label>
            <label class="form-field">
              <span>姓名 <b>*</b></span>
              <input v-model="form.displayName" type="text" autocomplete="off" placeholder="例如 张三" />
            </label>
            <label class="form-field">
              <span>初始口令 <b>*</b></span>
              <input v-model="form.password" type="password" autocomplete="new-password" placeholder="8~64 位" />
            </label>
            <label class="form-field">
              <span>部门</span>
              <input v-model="form.dept" type="text" autocomplete="off" placeholder="选填" />
            </label>
            <label class="form-field">
              <span>城市</span>
              <input v-model="form.city" type="text" autocomplete="off" placeholder="选填" />
            </label>
          </div>

          <fieldset class="role-fieldset">
            <legend>角色 <b>*</b><small>至少选择一项</small></legend>
            <div v-if="roleList.length" class="role-options">
              <label v-for="role in roleList" :key="role.code" class="role-option" :class="{ selected: form.roles.includes(role.code) }">
                <input v-model="form.roles" type="checkbox" :value="role.code" />
                <span>{{ role.name || roleLabel(role.code) }}</span>
                <code>{{ role.code }}</code>
              </label>
            </div>
            <p v-else class="side-empty">角色清单未加载，暂不可提交。</p>
          </fieldset>

          <p class="field-hint">口令长度 8~64 由服务端定义并再次校验；前端只拦截明显不合法输入。</p>
          <p v-if="createMissing.length" class="validation-hint">还需填写：{{ createMissing.join('、') }}</p>

          <div v-if="conflict" class="inline-alert inline-alert--danger" role="alert">
            <strong>角色冲突（40901）</strong>
            <p>{{ conflict.note }}</p>
            <ul v-if="conflict.constraints.length" class="constraint-list">
              <li v-for="item in conflict.constraints" :key="item.code"><code>{{ item.code }}</code>{{ item.detail }}</li>
            </ul>
            <p class="raw-error">服务端原文：{{ conflict.message }}</p>
            <button type="button" class="text-button" @click="onRetry">重试</button>
          </div>
          <p v-else-if="opError" class="inline-alert inline-alert--danger" role="alert">
            操作失败：{{ opError }}
            <button type="button" class="text-button" @click="onRetry">重试</button>
          </p>
        </div>
        <footer class="dialog-footer">
          <el-button :disabled="busy" @click="closeCreate">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="busy" :disabled="!createValid">创建账号</el-button>
        </footer>
      </form>
    </el-dialog>

    <el-dialog
      v-model="assignDialogVisible"
      title="分配角色"
      width="620px"
      class="account-dialog"
      :close-on-click-modal="!busy"
      :close-on-press-escape="!busy"
      :show-close="!busy"
      destroy-on-close
    >
      <form class="dialog-form" @submit.prevent="onAssign">
        <div class="dialog-body">
          <div v-if="selectedUser" class="assign-target">
            <span class="avatar" aria-hidden="true">{{ initialOf(selectedUser) }}</span>
            <span><strong>{{ selectedUser.username }}</strong><small>{{ selectedUser.displayName }}</small></span>
          </div>
          <fieldset class="role-fieldset">
            <legend>分配后的角色集合 <b>*</b><small>全量替换</small></legend>
            <div v-if="roleList.length" class="role-options">
              <label v-for="role in roleList" :key="role.code" class="role-option" :class="{ selected: assignSelection.includes(role.code) }">
                <input v-model="assignSelection" type="checkbox" :value="role.code" />
                <span>{{ role.name || roleLabel(role.code) }}</span>
                <code>{{ role.code }}</code>
              </label>
            </div>
            <p v-else class="side-empty">角色清单未加载，暂不可提交。</p>
          </fieldset>
          <p class="field-hint">空集合会被服务端按 40001 拒绝；提交后按权限点校验三员分立，冲突返回 40901。</p>
          <p v-if="assignMissing.length" class="validation-hint">还需：{{ assignMissing.join('、') }}</p>

          <div v-if="conflict" class="inline-alert inline-alert--danger" role="alert">
            <strong>角色冲突（40901）</strong>
            <p>{{ conflict.note }}</p>
            <ul v-if="conflict.constraints.length" class="constraint-list">
              <li v-for="item in conflict.constraints" :key="item.code"><code>{{ item.code }}</code>{{ item.detail }}</li>
            </ul>
            <p class="raw-error">服务端原文：{{ conflict.message }}</p>
            <button type="button" class="text-button" @click="onRetry">重试</button>
          </div>
          <p v-else-if="opError" class="inline-alert inline-alert--danger" role="alert">
            操作失败：{{ opError }}
            <button type="button" class="text-button" @click="onRetry">重试</button>
          </p>
        </div>
        <footer class="dialog-footer">
          <el-button :disabled="busy" @click="closeAssign">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="busy" :disabled="!assignValid">保存角色分配</el-button>
        </footer>
      </form>
    </el-dialog>
  </section>
</template>

<style scoped>
.account-page {
  max-width: var(--ti-content-max-width);
  margin: 0 auto;
}

.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--ti-space-5);
  margin-bottom: var(--ti-space-5);
}

.eyebrow {
  margin: 0 0 6px;
  font-size: var(--ti-font-xs);
  font-weight: 600;
  color: var(--ti-color-primary);
}

.page-head h1 {
  margin: 0;
  font-size: var(--ti-font-2xl);
  line-height: 1.25;
}

.page-desc {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text-secondary);
}

.stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--ti-space-4);
  margin-bottom: var(--ti-space-5);
}

.stat-card {
  display: flex;
  align-items: flex-start;
  gap: var(--ti-space-4);
  padding: var(--ti-space-5);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
}

.stat-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border-radius: var(--ti-radius-sm);
  font-size: 20px;
}

.stat-icon--primary { color: var(--ti-color-primary); background: var(--ti-color-primary-bg); }
.stat-icon--success { color: var(--ti-color-success-text); background: var(--ti-color-success-bg); }
.stat-icon--warning { color: var(--ti-color-warning-text); background: var(--ti-color-warning-bg); }
.stat-icon--info { color: var(--ti-color-info-text); background: var(--ti-color-info-bg); }

.stat-body { min-width: 0; }
.stat-label { margin: 0; font-size: var(--ti-font-sm); color: var(--ti-color-text-secondary); }
.stat-value { margin: 6px 0 4px; font-size: var(--ti-font-3xl); font-weight: 650; line-height: 1.1; letter-spacing: -0.5px; }
.stat-value span { margin-left: 6px; font-size: var(--ti-font-sm); font-weight: 400; color: var(--ti-color-text-secondary); }
.stat-hint { margin: 0; font-size: var(--ti-font-xs); color: var(--ti-color-text-disabled); }

.page-tabs :deep(.el-tabs__header) { margin-bottom: var(--ti-space-4); }
.page-tabs :deep(.el-tabs__item) { font-size: var(--ti-font-md); font-weight: 500; }
.page-tabs :deep(.el-tabs__nav-wrap::after) { height: 1px; background: var(--ti-color-border); }

.content-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: var(--ti-space-4);
  align-items: start;
}

.panel {
  min-width: 0;
  padding: var(--ti-space-5);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.panel-head--compact { align-items: center; margin-bottom: var(--ti-space-4); }
.panel-head h2 { margin: 0; font-size: var(--ti-font-lg); }
.panel-head p { margin: 5px 0 0; font-size: var(--ti-font-xs); color: var(--ti-color-text-secondary); }
.panel-head-icon { font-size: 20px; color: var(--ti-color-text-disabled); }
.panel-head-icon--warning { color: var(--ti-color-warning); }

.filter-row {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  margin-bottom: var(--ti-space-4);
}

.search-box {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  flex: 1 1 220px;
  min-width: 180px;
  height: var(--ti-control-height);
  padding: 0 var(--ti-space-3);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-elevated);
}

.search-box:focus-within { border-color: var(--ti-color-primary); box-shadow: 0 0 0 3px var(--ti-color-primary-bg); }
.search-box svg { width: 16px; height: 16px; flex: 0 0 16px; }
.search-box input { width: 100%; min-width: 0; border: 0; outline: 0; font: inherit; font-size: var(--ti-font-sm); color: var(--ti-color-text); background: transparent; }
.search-box input::placeholder { color: var(--ti-color-text-disabled); }

.filter-row select {
  height: var(--ti-control-height);
  min-width: 120px;
  padding: 0 var(--ti-space-3);
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
}

.table-scroll { overflow-x: auto; }
.user-table, .role-table { width: 100%; border-collapse: collapse; font-size: var(--ti-font-sm); }
.user-table { min-width: 720px; }
.user-table th, .user-table td, .role-table th, .role-table td { padding: var(--ti-space-3); border-bottom: 1px solid var(--ti-color-border); text-align: left; vertical-align: middle; }
.user-table th, .role-table th { font-size: var(--ti-font-xs); font-weight: 600; letter-spacing: 0.3px; color: var(--ti-color-text-secondary); background: var(--ti-color-bg-subtle); white-space: nowrap; }
.user-table th:first-child, .role-table th:first-child { border-radius: var(--ti-radius-sm) 0 0 var(--ti-radius-sm); }
.user-table th:last-child, .role-table th:last-child { border-radius: 0 var(--ti-radius-sm) var(--ti-radius-sm) 0; }
.user-table tbody tr:hover td, .role-table tbody tr:hover td { background: var(--ti-color-bg-hover); }
.user-table tbody tr:last-child td, .role-table tbody tr:last-child td { border-bottom: 0; }
.align-right { text-align: right; }

.identity { display: flex; align-items: center; gap: var(--ti-space-3); }
.avatar { display: inline-flex; align-items: center; justify-content: center; width: 34px; height: 34px; flex: 0 0 34px; border-radius: 50%; background: var(--ti-color-primary-bg); color: var(--ti-color-primary); font-size: var(--ti-font-md); font-weight: 600; }
.identity-text { display: flex; flex-direction: column; gap: 2px; }
.identity-text strong { font-size: var(--ti-font-md); font-weight: 600; }
.identity-text small, .cell-sub { display: block; font-size: var(--ti-font-xs); color: var(--ti-color-text-secondary); }
.cell-main { display: block; }
.cell-sub { margin-top: 3px; }

.role-tags { display: flex; flex-wrap: wrap; gap: var(--ti-space-1); }
.role-tag { display: inline-flex; align-items: center; padding: 2px 7px; border-radius: var(--ti-radius-md); font-size: var(--ti-font-xs); line-height: 18px; white-space: nowrap; }
.role-tag--primary { color: var(--ti-color-primary); background: var(--ti-color-primary-bg); }
.role-tag--danger { color: var(--ti-color-danger-text); background: var(--ti-color-danger-bg); }
.role-tag--warning { color: var(--ti-color-warning-text); background: var(--ti-color-warning-bg); }
.role-tag--success { color: var(--ti-color-success-text); background: var(--ti-color-success-bg); }
.role-tag--info { color: var(--ti-color-info-text); background: var(--ti-color-info-bg); }

.status { display: inline-flex; align-items: center; gap: 6px; font-size: var(--ti-font-sm); white-space: nowrap; }
.status i { width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.status--enabled { color: var(--ti-color-success-text); }
.status--disabled { color: var(--ti-color-text-disabled); }

.link-button, .text-button { display: inline-flex; align-items: center; gap: 4px; padding: 0; border: 0; font: inherit; font-size: var(--ti-font-sm); color: var(--ti-color-primary); background: transparent; cursor: pointer; white-space: nowrap; }
.link-button:hover, .text-button:hover { text-decoration: underline; }
.link-button:disabled, .text-button:disabled { color: var(--ti-color-text-disabled); cursor: not-allowed; text-decoration: none; }

/* 操作列：两个动作并排，锁定态与可点态在同一行内对齐 */
.row-actions { display: inline-flex; align-items: center; gap: var(--ti-space-4); }
.link-button--danger { color: var(--ti-color-danger-text); }
.op-locked { display: inline-flex; align-items: center; gap: 4px; font-size: var(--ti-font-sm); color: var(--ti-color-text-disabled); white-space: nowrap; cursor: help; }
.op-locked svg { width: 13px; height: 13px; }
.table-state { padding: var(--ti-space-6) var(--ti-space-3); text-align: center; color: var(--ti-color-text-secondary); }
.muted { color: var(--ti-color-text-disabled); }

.pager { margin-top: var(--ti-space-4); justify-content: flex-end; }
.side-column { display: grid; gap: var(--ti-space-4); }
.distribution { display: grid; gap: var(--ti-space-4); }
.distribution-label { display: flex; justify-content: space-between; gap: var(--ti-space-3); margin-bottom: var(--ti-space-2); font-size: var(--ti-font-sm); }
.distribution-label strong { font-weight: 600; color: var(--ti-color-text-secondary); }
.distribution-track { height: 6px; overflow: hidden; border-radius: 999px; background: var(--ti-color-bg-hover); }
.distribution-track span { display: block; height: 100%; border-radius: inherit; background: var(--ti-color-primary); transition: width var(--ti-motion-fast) ease; }
.side-empty { margin: 0; padding: var(--ti-space-4) 0; font-size: var(--ti-font-sm); color: var(--ti-color-text-disabled); text-align: center; }

.constraint-list { display: grid; gap: var(--ti-space-3); margin: 0; padding: 0; list-style: none; }
.constraint-list li { display: grid; grid-template-columns: auto 1fr; gap: var(--ti-space-2); font-size: var(--ti-font-xs); line-height: 1.6; color: var(--ti-color-text-secondary); }
.constraint-list code { align-self: start; padding: 1px var(--ti-space-1); font-size: var(--ti-font-xs); color: var(--ti-color-primary); background: var(--ti-color-primary-bg); border-radius: var(--ti-radius-md); white-space: nowrap; }
.constraint-link { margin-top: var(--ti-space-4); }

.boundary-copy { display: grid; gap: var(--ti-space-3); font-size: var(--ti-font-sm); line-height: 1.7; color: var(--ti-color-text-secondary); }
.boundary-copy p { margin: 0; }

.inline-alert { margin: 0 0 var(--ti-space-4); padding: var(--ti-space-3) var(--ti-space-4); border-radius: var(--ti-radius-sm); font-size: var(--ti-font-sm); line-height: 1.6; }
.inline-alert--danger { color: var(--ti-color-danger-text); background: var(--ti-color-danger-bg); border-left: 3px solid var(--ti-color-danger); }
.inline-alert p { margin: 6px 0; }
.raw-error { word-break: break-all; color: var(--ti-color-text-secondary); }

.dialog-form { margin: 0; }
.dialog-body { display: grid; gap: var(--ti-space-4); }
.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--ti-space-4); }
.form-field { display: flex; flex-direction: column; gap: var(--ti-space-2); font-size: var(--ti-font-sm); color: var(--ti-color-text-secondary); }
.form-field b, .role-fieldset b { color: var(--ti-color-danger); font-weight: 600; }
.form-field input { width: 100%; height: var(--ti-control-height); padding: 0 var(--ti-space-3); font: inherit; color: var(--ti-color-text); background: var(--ti-color-bg-elevated); border: 1px solid var(--ti-color-border-strong); border-radius: var(--ti-radius-sm); outline: 0; transition: border-color var(--ti-motion-fast) ease, box-shadow var(--ti-motion-fast) ease; }
.form-field input:focus { border-color: var(--ti-color-primary); box-shadow: 0 0 0 3px var(--ti-color-primary-bg); }
.form-field input::placeholder { color: var(--ti-color-text-disabled); }

.role-fieldset { margin: 0; padding: 0; border: 0; }
.role-fieldset legend { width: 100%; margin-bottom: var(--ti-space-3); font-size: var(--ti-font-sm); color: var(--ti-color-text-secondary); }
.role-fieldset legend small { margin-left: var(--ti-space-2); color: var(--ti-color-text-disabled); }
.role-options { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--ti-space-2); }
.role-option { display: grid; grid-template-columns: auto 1fr; gap: 2px var(--ti-space-2); align-items: center; padding: var(--ti-space-3); border: 1px solid var(--ti-color-border); border-radius: var(--ti-radius-sm); cursor: pointer; transition: border-color var(--ti-motion-fast) ease, background var(--ti-motion-fast) ease; }
.role-option:hover { border-color: var(--ti-color-primary-light); background: var(--ti-color-bg-subtle); }
.role-option.selected { border-color: var(--ti-color-primary); background: var(--ti-color-primary-bg); }
.role-option input { grid-row: span 2; width: 15px; height: 15px; margin: 0; accent-color: var(--ti-color-primary); }
.role-option span { font-size: var(--ti-font-sm); color: var(--ti-color-text); }
.role-option code { font-size: var(--ti-font-xs); color: var(--ti-color-text-secondary); }

.field-hint, .validation-hint { margin: 0; font-size: var(--ti-font-sm); line-height: 1.6; }
.field-hint { color: var(--ti-color-text-secondary); }
.validation-hint { color: var(--ti-color-warning-text); }
.dialog-footer { display: flex; justify-content: flex-end; gap: var(--ti-space-3); margin-top: var(--ti-space-5); padding-top: var(--ti-space-4); border-top: 1px solid var(--ti-color-border); }
.assign-target { display: flex; align-items: center; gap: var(--ti-space-3); padding: var(--ti-space-3); border-radius: var(--ti-radius-sm); background: var(--ti-color-bg-subtle); }
.assign-target > span:last-child { display: flex; flex-direction: column; gap: 2px; }
.assign-target strong { font-size: var(--ti-font-md); }
.assign-target small { font-size: var(--ti-font-xs); color: var(--ti-color-text-secondary); }

@media (max-width: 1180px) {
  .stats-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .content-grid { grid-template-columns: minmax(0, 1fr); }
  .side-column { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}

@media (max-width: 720px) {
  .page-head { align-items: flex-start; flex-direction: column; gap: var(--ti-space-4); }
  .stats-grid, .side-column, .form-grid, .role-options { grid-template-columns: minmax(0, 1fr); }
  .panel { padding: var(--ti-space-4); }
  .stat-card { padding: var(--ti-space-4); }
}
</style>
