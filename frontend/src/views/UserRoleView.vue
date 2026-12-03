<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import DataTable from '@/components/DataTable.vue'
import { assignRoles, createUser, listRoles, listUsers } from '@/api/system'
import { BusinessError, CODE, type PageParams } from '@/api/request'
import type { RoleVO, UserPageVO } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'
import { ROLE_LABELS } from '@/types'

/**
 * 账号与角色（tasks 6.11.2 / SCN-09 / REQ-33/34 / AC-40/AC-41 / BI-07 / D-27）。
 *
 * <p><b>40901 必须点名约束。</b>后端 `SeparationOfDutyValidator` 按「权限点全集」校验三员分立，
 * 冲突时返回 `40901` 且 message 逐条带 `SOF-HOLD-01/02/03` 约束码。本页把码翻成具体约束
 * 展示，而不是一句「保存失败」；若 40901 来自别处（如登录名重名 UK-33）且不带约束码，
 * 只原样回显服务端文案并显式说明「无法定位具体约束」，绝不臆造一条分立规则。
 *
 * <p><b>不复制权限矩阵。</b>冲突由服务端 2.4.18 / 3.9.1 裁决，前端不按角色码本地预判「一定冲突」——
 * 角色只是达成权限点的路径，两边各判一次迟早分叉。角色分配是<b>全量替换</b>，被拒时不留半个授权。
 */

/** 与 `SeparationOfDutyValidator.Constraint` 的三个码逐字对齐。 */
const SOD_CONSTRAINTS: Record<string, string> = {
  'SOF-HOLD-01': '系统管理员（SYS_ADMIN）与安全管理员（SEC_ADMIN）的核心权限不得由同一账号同时持有',
  'SOF-HOLD-02': '系统管理员（SYS_ADMIN）与审计员（AUDITOR）的核心权限不得由同一账号同时持有',
  'SOF-HOLD-03': '安全管理员（SEC_ADMIN）与审计员（AUDITOR）的核心权限不得由同一账号同时持有',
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

const userColumns = [
  { key: 'username', label: '登录名' },
  { key: 'displayName', label: '姓名' },
  { key: 'dept', label: '部门' },
  { key: 'city', label: '城市' },
  { key: 'status', label: '状态' },
  { key: 'roles', label: '角色' },
]

const userRows = computed<Record<string, unknown>[]>(() =>
  userList.value.map((user) => ({
    username: user.username || '未提供',
    displayName: user.displayName || '未提供',
    dept: user.dept || '—',
    city: user.city || '—',
    status: user.status || '未提供',
    roles: (user.roles ?? []).map((code) => ROLE_LABELS[code] ?? code).join('、') || '未提供',
  })),
)

const form = reactive({
  username: '',
  displayName: '',
  password: '',
  dept: '',
  city: '',
  roles: [] as string[],
})

/** 与后端 `UserRequest` 的 @NotBlank/@Size(min=8,max=64)/@NotEmpty 对齐，只拦明显不合法输入。 */
const createValid = computed(
  () =>
    form.username.trim() !== '' &&
    form.displayName.trim() !== '' &&
    form.password.length >= 8 &&
    form.password.length <= 64 &&
    form.roles.length > 0 &&
    roleList.value.length > 0,
)

const selectedUserId = ref('')
const assignSelection = ref<string[]>([])

watch(selectedUserId, (id) => {
  const user = userList.value.find((item) => item.id === id)
  // 全量替换语义：选中账号后预填它当前持有的角色，避免误把「没勾」当成「不取消」
  assignSelection.value = user ? [...(user.roles ?? [])] : []
})

const assignValid = computed(
  () => selectedUserId.value !== '' && assignSelection.value.length > 0 && roleList.value.length > 0,
)

const busy = ref(false)
const opError = ref('')
const opSuccess = ref('')
const conflict = ref<ConflictInfo | null>(null)
const retryAction = ref<(() => void) | null>(null)

function setFailure(err: unknown, retry: () => void): void {
  opSuccess.value = ''
  conflict.value = toConflict(err)
  opError.value = err instanceof Error ? err.message : '操作失败'
  retryAction.value = retry
}

function onRetry(): void {
  retryAction.value?.()
}

async function onCreate(): Promise<void> {
  if (!createValid.value || busy.value) return
  busy.value = true
  opError.value = ''
  opSuccess.value = ''
  conflict.value = null
  try {
    const result = await createUser({
      username: form.username.trim(),
      displayName: form.displayName.trim(),
      password: form.password,
      dept: form.dept,
      city: form.city,
      roles: [...form.roles],
    })
    opSuccess.value = `账号已创建，userId=${result.userId}；角色由服务端校验后生效。`
    Object.assign(form, {
      username: '',
      displayName: '',
      password: '',
      dept: '',
      city: '',
      roles: [] as string[],
    })
    loadUsers()
  } catch (err) {
    setFailure(err, () => void onCreate())
  } finally {
    busy.value = false
  }
}

async function onAssign(): Promise<void> {
  if (!assignValid.value || busy.value) return
  busy.value = true
  opError.value = ''
  opSuccess.value = ''
  conflict.value = null
  try {
    await assignRoles(selectedUserId.value, { roles: [...assignSelection.value] })
    opSuccess.value = '角色分配已保存（全量替换）；如被拒，服务端不会留下半个授权。'
    loadUsers()
  } catch (err) {
    setFailure(err, () => void onAssign())
  } finally {
    busy.value = false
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
  <section class="page">
    <header class="head">
      <h2 class="title">账号与角色</h2>
      <p class="subtitle">
        账号与角色维护；三员分立冲突由服务端裁决，40901 时逐条点名违反的约束，不用「保存失败」搪塞。
      </p>
    </header>

    <!-- 冲突约束清单：让 40901 的约束码可核对 -->
    <section class="section">
      <h3 class="section-title">三员分立约束（BI-07 / D-27）</h3>
      <p class="hint">
        任一账号不得同时持有系统管理员、安全管理员、审计员三类核心权限中的任意两类；校验对象是权限点全集，不是角色名。
      </p>
      <ul class="constraint-list">
        <li v-for="(detail, code) in SOD_CONSTRAINTS" :key="code">
          <code>{{ code }}</code>：{{ detail }}
        </li>
      </ul>
    </section>

    <!-- 操作反馈：冲突时显示具体约束 -->
    <div v-if="conflict" class="conflict" role="alert">
      <p class="conflict-title">角色冲突（40901 · 状态冲突）</p>
      <p class="conflict-note">{{ conflict.note }}</p>
      <ul v-if="conflict.constraints.length" class="constraint-list">
        <li v-for="item in conflict.constraints" :key="item.code">
          <code>{{ item.code }}</code>：{{ item.detail }}
        </li>
      </ul>
      <p class="conflict-raw">服务端原文：{{ conflict.message }}</p>
      <button type="button" class="btn-link" @click="onRetry">重试</button>
    </div>
    <p v-else-if="opError" class="state state--error">
      操作失败：{{ opError }}
      <button type="button" class="btn-link" @click="onRetry">重试</button>
    </p>
    <p v-else-if="opSuccess" class="state state--ok">{{ opSuccess }}</p>
    <p v-else class="state state--empty">尚未提交账号或角色变更。</p>

    <!-- 角色清单 -->
    <section class="section">
      <div class="section-head">
        <h3 class="section-title">六角色清单（只读）</h3>
        <button type="button" class="btn" :disabled="roleState.loading" @click="loadRoles">刷新</button>
      </div>
      <p v-if="roleState.loading" class="state">正在读取角色清单…</p>
      <p v-else-if="roleState.error" class="state state--error">
        角色清单加载失败：{{ roleState.error }}
        <button type="button" class="btn-link" @click="loadRoles">重试</button>
      </p>
      <p v-else-if="roleList.length === 0" class="state state--empty">
        未返回任何角色；不预填角色码，新建与分配表单保持禁用。
      </p>
      <table v-else class="role-table">
        <thead>
          <tr>
            <th scope="col">编码</th><th scope="col">名称</th>
            <th scope="col">类别</th><th scope="col">数据范围</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="role in roleList" :key="role.code">
            <td><code>{{ role.code }}</code></td>
            <td>{{ role.name || ROLE_LABELS[role.code] || '未提供' }}</td>
            <td>{{ role.roleClass || '未提供' }}</td>
            <td>{{ role.dataScope || '未提供' }}</td>
          </tr>
        </tbody>
      </table>
    </section>

    <!-- 新建账号 -->
    <section class="section">
      <h3 class="section-title">新建账号</h3>
      <div class="form-grid">
        <label class="field">登录名 <input v-model="form.username" class="control" type="text" /></label>
        <label class="field">姓名 <input v-model="form.displayName" class="control" type="text" /></label>
        <label class="field">初始口令 <input v-model="form.password" class="control" type="password" /></label>
        <label class="field">部门 <input v-model="form.dept" class="control" type="text" /></label>
        <label class="field">城市 <input v-model="form.city" class="control" type="text" /></label>
      </div>
      <p class="hint">
        口令长度 8~64 由服务端 5.2.7 定义并再次校验；前端只拦截明显不合法输入，不复制口令策略实现。
      </p>
      <fieldset class="role-picker">
        <legend>角色（至少一项）</legend>
        <p v-if="roleList.length === 0" class="state state--empty">角色清单未加载，不提供可勾选的角色码。</p>
        <label v-for="role in roleList" :key="role.code" class="check">
          <input v-model="form.roles" type="checkbox" :value="role.code" />
          {{ role.name || ROLE_LABELS[role.code] || role.code }}（{{ role.code }}）
        </label>
      </fieldset>
      <button
        type="button"
        class="btn btn--primary"
        :disabled="!createValid || busy"
        @click="onCreate"
      >
        {{ busy ? '正在提交…' : '创建账号' }}
      </button>
    </section>

    <!-- 角色分配 -->
    <section class="section">
      <h3 class="section-title">角色分配（全量替换）</h3>
      <label class="field">
        目标账号
        <select v-model="selectedUserId" class="control control--wide">
          <option value="">请选择账号</option>
          <option v-for="user in userList" :key="user.id" :value="user.id">
            {{ user.username || user.id }}（{{ user.displayName || '未提供姓名' }}）
          </option>
        </select>
      </label>
      <fieldset class="role-picker">
        <legend>分配后的角色集合</legend>
        <p v-if="roleList.length === 0" class="state state--empty">角色清单未加载，不提供可勾选的角色码。</p>
        <label v-for="role in roleList" :key="role.code" class="check">
          <input v-model="assignSelection" type="checkbox" :value="role.code" />
          {{ role.name || ROLE_LABELS[role.code] || role.code }}（{{ role.code }}）
        </label>
      </fieldset>
      <p class="hint">
        空集合会被服务端按 40001 拒绝（REQ-33 至少一个角色）；提交后由 2.4.18 按权限点校验三员分立，
        冲突返回 40901 并在本页点名约束码。前端不本地复制权限矩阵。
      </p>
      <button
        type="button"
        class="btn btn--primary"
        :disabled="!assignValid || busy"
        @click="onAssign"
      >
        {{ busy ? '正在提交…' : '保存角色分配' }}
      </button>
    </section>

    <!-- 账号列表 -->
    <section class="section">
      <div class="section-head">
        <h3 class="section-title">账号列表</h3>
        <button type="button" class="btn" :disabled="userState.loading" @click="loadUsers">刷新</button>
      </div>
      <p v-if="userState.loading" class="state">正在读取账号列表…</p>
      <p v-else-if="userState.error" class="state state--error">
        账号列表加载失败：{{ userState.error }}
        <button type="button" class="btn-link" @click="loadUsers">重试</button>
      </p>
      <template v-else>
        <DataTable
          :columns="userColumns"
          :rows="userRows"
          :total="userState.data?.total"
          :page="page"
          :size="size"
          :loading="userState.loading"
          empty-text="无账号数据"
          @update:page="onPageChange"
          @update:size="onSizeChange"
        >
          <template #actions><span class="toolbar-note">只读列表，账号角色变更在上方表单提交</span></template>
        </DataTable>
        <p v-if="userList.length === 0" class="state state--empty">
          空列表只表示本次分页没有账号，不以占位行补齐。
        </p>
      </template>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.section {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.section-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.constraint-list {
  margin: var(--ti-space-2) 0 0;
  padding-left: 18px;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.constraint-list li {
  margin-bottom: var(--ti-space-1);
}

.conflict {
  margin-bottom: var(--ti-space-4);
  padding: var(--ti-space-3);
  border-left: 3px solid var(--ti-color-danger);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
}

.conflict-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.conflict-note,
.conflict-raw {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
}

.conflict-raw {
  word-break: break-all;
}

.state {
  margin: var(--ti-space-3) 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.state--error {
  color: var(--ti-color-danger-text);
}

.state--empty {
  color: var(--ti-color-text-disabled);
}

.state--ok {
  color: var(--ti-color-success-text);
}

.btn {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.btn--primary {
  margin-top: var(--ti-space-3);
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
  color: var(--ti-color-text-inverse);
  font-weight: 600;
}

.btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
  cursor: pointer;
}

.form-grid {
  display: flex;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  margin-top: var(--ti-space-3);
}

.field {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.control {
  font: inherit;
  font-size: var(--ti-font-sm);
  width: 160px;
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-elevated);
  color: var(--ti-color-text);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.control--wide {
  width: 240px;
}

.role-picker {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-3);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  display: flex;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.role-picker legend {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.check {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
}

.role-table {
  width: 100%;
  border-collapse: collapse;
  margin-top: var(--ti-space-3);
  font-size: var(--ti-font-sm);
}

.role-table th,
.role-table td {
  padding: var(--ti-space-2) var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
  text-align: left;
  color: var(--ti-color-text);
}

.role-table th {
  background: var(--ti-color-bg-hover);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

.toolbar-note {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-disabled);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
