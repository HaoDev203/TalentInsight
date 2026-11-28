import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import type { RoleCode } from '@/types'

/**
 * 路由骨架（tasks 1.5.4，依据 plan 6.3 的 20 行页面表）。
 *
 * <p><b>20 条路由 = 20 个视图</b>，一一对应（`/import/:taskId/rows` 与 `/import` 共用
 * `ImportView.vue`：它是导入四步流程的第 4 步，独立文件会让「同一任务」的状态被拆到两处）。
 *
 * <p><b>路由前缀按业务域，不按后端服务名</b>（plan 6.3 第 6 条）：
 * 缺口页的路由是 `/resource/curriculum-gap`，而它的接口在 `/api/v1/analysis/curriculum-gap`，
 * 两者前缀不同是刻意为之——前端回答「用户在侧栏哪一栏找到这一页」，
 * 后端回答「数据由哪个服务提供」。
 *
 * <p><b>`meta.roles` 只控制菜单可见性，不作安全边界</b>（plan 7.1）。
 * 真正的边界在网关鉴权与服务端的数据范围校验；前端隐藏只是为了不让用户点到必然失败的按钮。
 * 未登录访问受保护路由由全局守卫拦截。
 */
export interface RouteMeta {
  title: string
  /** 侧栏分组；`login` 与 `profile` 不入侧栏 */
  group?: '分析' | '治理' | '课程' | '系统' | '个人'
  /** 可访问角色；不写表示六角色均可 */
  roles?: RoleCode[]
  /** 是否在侧栏显示 */
  inMenu?: boolean
}

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: '登录', inMenu: false } satisfies RouteMeta,
  },
  {
    path: '/',
    component: () => import('@/layouts/AdminLayout.vue'),
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/DashboardView.vue'),
        meta: { title: '数据看板', group: '分析', inMenu: true } satisfies RouteMeta,
      },
      {
        path: 'import',
        name: 'import',
        component: () => import('@/views/ImportView.vue'),
        meta: {
          title: '数据导入',
          group: '治理',
          inMenu: true,
          roles: ['DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        // 与 /import 同视图：按路由参数渲染「逐行结果」态（plan 6.3 第 2 条）
        path: 'import/:taskId/rows',
        name: 'import-rows',
        component: () => import('@/views/ImportView.vue'),
        meta: {
          title: '导入逐行结果',
          group: '治理',
          inMenu: false,
          roles: ['DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'analysis/query',
        name: 'analysis-query',
        component: () => import('@/views/AnalysisView.vue'),
        meta: { title: '查询分析', group: '分析', inMenu: true } satisfies RouteMeta,
      },
      {
        path: 'analysis/skills',
        name: 'analysis-skills',
        component: () => import('@/views/SkillAnalysisView.vue'),
        meta: { title: '技能分析', group: '分析', inMenu: true } satisfies RouteMeta,
      },
      {
        path: 'analysis/shortage',
        name: 'analysis-shortage',
        component: () => import('@/views/ShortageView.vue'),
        meta: { title: '紧缺分析', group: '分析', inMenu: true } satisfies RouteMeta,
      },
      {
        path: 'governance/normalize',
        name: 'governance-normalize',
        component: () => import('@/views/NormalizeView.vue'),
        meta: {
          title: '待归一区',
          group: '治理',
          inMenu: true,
          roles: ['DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'governance/issues',
        name: 'governance-issues',
        component: () => import('@/views/GovernanceView.vue'),
        meta: {
          title: '质量台账',
          group: '治理',
          inMenu: true,
          roles: ['DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'governance/tags',
        name: 'governance-tags',
        component: () => import('@/views/TagMappingView.vue'),
        meta: {
          title: '标签映射',
          group: '治理',
          inMenu: true,
          roles: ['DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'resource/courses',
        name: 'resource-courses',
        component: () => import('@/views/CourseView.vue'),
        meta: { title: '课程与知识点', group: '课程', inMenu: true } satisfies RouteMeta,
      },
      {
        // 覆盖率做成页内 Tab，不单开路由（plan 6.3 第 3 条）
        path: 'resource/cases',
        name: 'resource-cases',
        component: () => import('@/views/ProjectCaseView.vue'),
        meta: {
          title: '项目案例',
          group: '课程',
          inMenu: true,
          roles: ['MAJOR_LEADER', 'TEACHER', 'DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'resource/course-suggestions',
        name: 'resource-course-suggestions',
        component: () => import('@/views/SuggestionView.vue'),
        meta: {
          title: '课程更新建议',
          group: '课程',
          inMenu: true,
          roles: ['MAJOR_LEADER', 'TEACHER', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        // 独立成页：缺口是「系统告诉你缺什么」，建议是「人提交、等审批」（plan 6.3 第 5 条）
        path: 'resource/curriculum-gap',
        name: 'resource-curriculum-gap',
        component: () => import('@/views/CurriculumGapView.vue'),
        meta: {
          title: '课程缺口分析',
          group: '课程',
          inMenu: true,
          roles: ['MAJOR_LEADER', 'TEACHER', 'DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'reports',
        name: 'reports',
        component: () => import('@/views/ReportView.vue'),
        meta: {
          title: '年度报告',
          group: '分析',
          inMenu: true,
          roles: ['MAJOR_LEADER', 'DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'system/users',
        name: 'system-users',
        component: () => import('@/views/UserRoleView.vue'),
        meta: { title: '账号与角色', group: '系统', inMenu: true, roles: ['SYS_ADMIN'] } satisfies RouteMeta,
      },
      {
        path: 'system/approvals',
        name: 'system-approvals',
        component: () => import('@/views/ApprovalView.vue'),
        meta: {
          title: '授权审批',
          group: '系统',
          inMenu: true,
          roles: ['SEC_ADMIN', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'system/params',
        name: 'system-params',
        component: () => import('@/views/ParamView.vue'),
        meta: { title: '参数与字典', group: '系统', inMenu: true, roles: ['SYS_ADMIN'] } satisfies RouteMeta,
      },
      {
        path: 'system/audit-logs',
        name: 'system-audit-logs',
        component: () => import('@/views/AuditLogView.vue'),
        meta: {
          title: '审计日志',
          group: '系统',
          inMenu: true,
          roles: ['AUDITOR', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        // 不在 /system/* 下：六角色均可达，菜单可见性 ≠ 安全边界（plan 6.3 第 1 条）
        path: 'profile',
        name: 'profile',
        component: () => import('@/views/ProfileView.vue'),
        meta: { title: '个人信息', group: '个人', inMenu: true } satisfies RouteMeta,
      },
    ],
  },
  {
    // 未匹配的路径回看板，避免白屏
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard',
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

/**
 * 全局守卫：只做「有没有令牌」这一件事。
 *
 * <p>角色不在这里拦：没权限的页面直接跳到 403 会让用户莫名其妙（他不知道发生了什么）。
 * 菜单已经按角色隐藏，剩余情况（手改 URL）由服务端返回 40301，走统一提示。
 */
router.beforeEach((to) => {
  const token = sessionStorage.getItem('ti.token')
  if (to.path !== '/login' && !token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && token) {
    return { path: '/dashboard' }
  }
  return true
})

export default router
