import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import type { RoleCode } from '@/types'
import { useUserStore } from '@/stores/user'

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
  /**
   * 侧栏图标名，取值为 `@element-plus/icons-vue` 的导出名（PascalCase，如 `DataBoard`）。
   *
   * <p>写名字而不是直接写组件，是为了让路由表保持「纯数据」——`router` 层不必认识图标库，
   * 换图标库只改 `AdminLayout` 的映射表。名字打错时开发环境会告警（见 `AdminLayout`），
   * 不会静默渲染成空白。
   */
  icon?: string
  /**
   * 侧栏同组内的排序权重（小的在前）。
   *
   * <p><b>为什么不用 path 字母序</b>：字母序会把「数据看板」排到「查询分析」后面，
   * 而看板既是登录后的默认落地页（`/` 的 redirect 目标），也是每周最先打开的一页。
   * 菜单顺序要跟用户的使用顺序走，不跟 URL 的字典序走。
   */
  order?: number
}

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: '登录', inMenu: false } satisfies RouteMeta,
  },
  {
    // 6.1.3：手改 URL 越权时的落地页。独立于 AdminLayout，避免越权判断再被布局菜单干扰
    path: '/403',
    name: 'no-permission',
    component: () => import('@/views/NoPermissionView.vue'),
    meta: { title: '无权限', inMenu: false } satisfies RouteMeta,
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
        meta: { title: '数据看板', group: '分析', inMenu: true, icon: 'DataBoard', order: 10 } satisfies RouteMeta,
      },
      {
        path: 'import',
        name: 'import',
        component: () => import('@/views/ImportView.vue'),
        meta: {
          title: '数据导入',
          group: '治理',
          inMenu: true,
          icon: 'Upload',
          order: 10,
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
        // v4.80（2026-12-06 用户裁决「两个板块合成一个」）：查询分析已并入数据看板。
        // 二者在 spec 里同属 SCN-03，「岗位明细」本就是看板 MET-09（REQ-45），且两页共用
        // 同一个 `GET /analysis/query/summary` 与同一张 PositionDetailTable——两个入口
        // 各算一遍同一个数，正是 BI-11「同一指标口径唯一」要防的形态（plan 6.3 第 7 条）。
        // 留 redirect 而不是直接删路径：已分享的 URL 与用户书签不能变成 404。
        // 不写 meta，故不进侧栏（AdminLayout 以 meta.inMenu 过滤）。
        path: 'analysis/query',
        redirect: '/dashboard',
      },
      {
        // 2026-12-09 用户裁决「把这个功能页面隐藏」：从侧栏摘除，not 删除。
        // 该页只提供「手填技能标签 id + Top N」的单技能共现查询，不作为主入口展示。
        // 路由、组件、GET /analysis/skills/{tagId}/cooccurrence 全部保留，URL 可直达；
        // 需要恢复时把 inMenu 改回 true 即可（与质量台账 P-96 同一做法）。
        path: 'analysis/skills',
        name: 'analysis-skills',
        component: () => import('@/views/SkillAnalysisView.vue'),
        meta: { title: '技能分析', group: '分析', inMenu: false, icon: 'TrendCharts', order: 30 } satisfies RouteMeta,
      },
      {
        path: 'analysis/shortage',
        name: 'analysis-shortage',
        component: () => import('@/views/ShortageView.vue'),
        meta: { title: '紧缺分析', group: '分析', inMenu: true, icon: 'Aim', order: 40 } satisfies RouteMeta,
      },
      {
        path: 'governance/normalize',
        name: 'governance-normalize',
        component: () => import('@/views/NormalizeView.vue'),
        meta: {
          title: '待归一区',
          group: '治理',
          inMenu: true,
          icon: 'Collection',
          order: 20,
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
          // v4.92 / P-96：从侧栏摘除，not 删除。该页两块内容「有壳无数据」——
          // 后端无 /score 端点（P-27）、dq_issue 无写入方恒 0 条，空表会被读成「数据干净」。
          // 路由、组件、接口全部保留，URL 可直达；补 GET /governance/score 与
          // 导入终态触发 detect() 后，把 inMenu 改回 true 即恢复（plan v0.54）。
          inMenu: false,
          icon: 'Tickets',
          order: 40,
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
          icon: 'Connection',
          order: 30,
          roles: ['DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'resource/courses',
        name: 'resource-courses',
        component: () => import('@/views/CourseView.vue'),
        meta: { title: '课程与知识点', group: '课程', inMenu: true, icon: 'Reading', order: 10 } satisfies RouteMeta,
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
          icon: 'Folder',
          order: 20,
          roles: ['MAJOR_LEADER', 'TEACHER', 'DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'resource/course-suggestions',
        name: 'resource-course-suggestions',
        component: () => import('@/views/SuggestionView.vue'),
        meta: {
          title: '课程审批',
          group: '课程',
          inMenu: true,
          icon: 'EditPen',
          order: 40,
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
          icon: 'PieChart',
          order: 30,
          roles: ['MAJOR_LEADER', 'TEACHER', 'DATA_ANALYST', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        path: 'system/users',
        name: 'system-users',
        component: () => import('@/views/UserRoleView.vue'),
        meta: { title: '账号与角色', group: '系统', inMenu: true,
          icon: 'User',
          order: 10, roles: ['SYS_ADMIN'] } satisfies RouteMeta,
      },
      {
        // 只读页（v4.73 / D-39 v2.9）：接口在 /api/v1/analysis/ai-config，因为它读的是
        // ti-analysis 进程的 ti.llm.*。前端按业务域归「系统」，不按服务名（plan 6.3 第 6 条）。
        path: 'system/ai-config',
        name: 'system-ai-config',
        component: () => import('@/views/AiConfigView.vue'),
        meta: { title: 'AI 模型配置', group: '系统', inMenu: true,
          icon: 'Cpu',
          order: 20, roles: ['SYS_ADMIN'] } satisfies RouteMeta,
      },
      // 「参数与字典」页已于 v5.03 裁撤（spec v3.13）：页面、路由与
      // `GET /system/params` 一并删除，参数仍存 sys_param（ai.llm.* 走上面的模型配置页）。
      {
        path: 'system/audit-logs',
        name: 'system-audit-logs',
        component: () => import('@/views/AuditLogView.vue'),
        meta: {
          title: '审计日志',
          group: '系统',
          inMenu: true,
          icon: 'Notebook',
          order: 40,
          roles: ['AUDITOR', 'SYS_ADMIN'],
        } satisfies RouteMeta,
      },
      {
        // 不在 /system/* 下：六角色均可达，菜单可见性 ≠ 安全边界（plan 6.3 第 1 条）
        path: 'profile',
        name: 'profile',
        component: () => import('@/views/ProfileView.vue'),
        meta: { title: '个人信息', group: '个人', inMenu: true, icon: 'Avatar', order: 10 } satisfies RouteMeta,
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

/** 不需要令牌即可进入的页面（登录页与「无权限」提示页）。 */
const PUBLIC_PATHS = new Set(['/login', '/403'])

/**
 * 全局守卫（6.1.3）：三件事，按顺序。
 *
 * <p>1. **无令牌访问受保护路由 → 登录**，并带上原目标，登录后按角色决定要不要回去。
 * <p>2. 已登录再访问登录页 → 回看板。
 * <p>3. **手改 URL 越权 → `/403` 无权限页**。这里读的是 `meta.roles`，
 * 与 `AdminLayout` 的菜单过滤用的是同一份路由表；但两者都**只是可见性/提示**，
 * 不是安全边界（plan 7.1）：真正的裁决在网关鉴权与服务端数据范围校验，
 * 页面若真去取越权数据，服务端会返回 40301，由 `request.ts` 统一提示。
 *
 * <p>角色从 `useUserStore` 读；store 把整个会话（含 roles）落在 sessionStorage，
 * 刷新后仍能判断，否则刷新一次全站都会被判成越权。
 * 若会话不完整（有令牌但 roles 为空），不在这里臆造角色，直接放行交由服务端裁决。
 */
router.beforeEach((to) => {
  const user = useUserStore()

  if (!PUBLIC_PATHS.has(to.path) && !user.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && user.isLoggedIn) {
    return { path: '/dashboard' }
  }

  const roles = (to.meta as Partial<RouteMeta>).roles
  if (roles && roles.length > 0 && user.roles.length > 0 && !user.hasRole(...roles)) {
    return { path: '/403', query: { from: to.fullPath } }
  }
  return true
})

export default router
