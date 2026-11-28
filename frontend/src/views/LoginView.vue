<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import type { DataScope, RoleCode } from '@/types'

/**
 * 登录页（tasks 1.5.4 / plan 6.3 第 1 行）。
 *
 * <p><b>真实登录接口在 Phase 4（tasks 4.1.1/4.1.2）才存在</b>，此前没有 `/auth/login`。
 * 这里保留表单结构与失败提示，另给一个**明确标注为开发期占位**的入口，
 * 否则骨架阶段根本进不去管理端，布局与菜单无从验证。
 * Phase 4 接入后，`devEnter` 必须删除——留着一个「不校验即可进入」的入口是安全事故。
 */
const router = useRouter()
const route = useRoute()
const user = useUserStore()

const form = reactive({ username: '', password: '' })
const submitting = ref(false)

/** 六角色各给一个可选的开发期身份，便于验证「菜单随角色变化」 */
const DEV_ROLES: Array<{ code: RoleCode; label: string; scope: DataScope }> = [
  { code: 'MAJOR_LEADER', label: '专业负责人', scope: 'SCHOOL_REGION' },
  { code: 'TEACHER', label: '教师', scope: 'SCHOOL_DETAIL' },
  { code: 'DATA_ANALYST', label: '数据分析员', scope: 'GRANTED' },
  { code: 'SYS_ADMIN', label: '系统管理员', scope: 'SYSTEM_CONFIG' },
  { code: 'SEC_ADMIN', label: '安全管理员', scope: 'AUTH_DATA' },
  { code: 'AUDITOR', label: '审计员', scope: 'LOG_READONLY' },
]

function onLogin(): void {
  if (!form.username || !form.password) {
    // 失败要说清是哪一项不成立，而不是笼统的「登录失败」（plan 6.3 第 1 行）
    ElMessage.warning('请填写账号与密码')
    return
  }
  submitting.value = true
  ElMessage.info('登录接口将在 Phase 4 接入（tasks 4.1.2）')
  submitting.value = false
}

function devEnter(role: (typeof DEV_ROLES)[number]): void {
  user.setSession({
    token: `dev-${role.code.toLowerCase()}-token`,
    roles: [role.code],
    dataScope: role.scope,
    displayName: `${role.label}（开发期占位）`,
  })
  const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/dashboard'
  void router.push(redirect)
}
</script>

<template>
  <div class="login">
    <div class="login-card">
      <header class="login-head">
        <span class="mark">TI</span>
        <div>
          <h1 class="title">TalentInsight</h1>
          <p class="subtitle">产业数据库与人才需求分析</p>
        </div>
      </header>

      <el-form label-position="top" class="login-form" @submit.prevent="onLogin">
        <el-form-item label="账号">
          <el-input v-model="form.username" placeholder="请输入账号" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            show-password
            autocomplete="current-password"
          />
        </el-form-item>
        <el-button type="primary" class="submit" :loading="submitting" @click="onLogin">登录</el-button>
      </el-form>

      <div class="dev-block">
        <p class="dev-title">开发期占位入口（Phase 4 前有效）</p>
        <p class="dev-note">用于验证菜单随角色变化；真实鉴权在网关，见 plan 7.1。</p>
        <div class="dev-roles">
          <el-button
            v-for="role in DEV_ROLES"
            :key="role.code"
            size="small"
            plain
            @click="devEnter(role)"
          >
            {{ role.label }}
          </el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.login {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  background: var(--ti-color-bg);
  padding: var(--ti-space-5);
}

.login-card {
  width: 400px;
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-lg);
  box-shadow: var(--ti-shadow-md);
  padding: var(--ti-space-6);
}

.login-head {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-5);
}

.mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: var(--ti-radius-md);
  background: var(--ti-color-primary);
  color: var(--ti-color-text-inverse);
  font-weight: 700;
  letter-spacing: 0.5px;
}

.title {
  font-size: var(--ti-font-xl);
}

.subtitle {
  margin: 2px 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-disabled);
}

.login-form {
  margin-bottom: var(--ti-space-4);
}

.submit {
  width: 100%;
}

.dev-block {
  border-top: 1px dashed var(--ti-color-border);
  padding-top: var(--ti-space-4);
}

.dev-title {
  margin: 0;
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

.dev-note {
  margin: 2px 0 var(--ti-space-2);
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
}

.dev-roles {
  display: flex;
  flex-wrap: wrap;
  gap: var(--ti-space-2);
}
</style>
