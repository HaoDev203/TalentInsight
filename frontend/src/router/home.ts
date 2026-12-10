/**
 * 登录后的落地页（6.1.3、spec 4.4 权限矩阵）。
 *
 * <p><b>为什么要按角色算，而不是固定 `/dashboard`。</b>一旦按矩阵给路由补上 `meta.roles`，
 * 落地页就成了一个新问题：`/` 的 redirect 与「已登录再访问登录页」都写死 `/dashboard`，
 * 而没有业务数据权限的角色（审计员）会被自己的落地页挡住——先跳 `/dashboard`、
 * 被守卫判越权、再跳 `/403`，点「返回」又回到 `/dashboard`，形成死循环。
 *
 * <p><b>为什么不遍历路由表找第一个有权限的页面</b>：菜单顺序会随 `order` 调整，
 * 落地页应当稳定可预期，而不是「今天侧栏第一项是谁就落哪」。
 * 这张表故意写死，改权限矩阵时同步改它，比隐式推导更好审。
 *
 * <p><b>为什么 `SYS_ADMIN` 也在表里</b>：矩阵对系统管理员多数格是 `—`，
 * 但 `requireAnyRole` 对它短路放行（spec 4.4 第 4 条），实际可访问全部页面；
 * 落地页按「能访问且最有信息量」取看板。
 *
 * <p>表里没有的角色回落到 `/profile`：个人信息对所有登录用户开放（无 `meta.roles`），
 * 是唯一保证不会再次触发越权的落点。**v3.22 起 `SEC_ADMIN` 已从本表移除**（该角色随
 * spec 4.1 用户裁决裁撤）——它原本就是靠这条兜底落 `/profile`，现在连角色码都不存在了。
 */
const HOME_BY_ROLE: Record<string, string> = {
  SYS_ADMIN: '/dashboard',
  MAJOR_LEADER: '/dashboard',
  TEACHER: '/dashboard',
  DATA_ANALYST: '/dashboard',
  AUDITOR: '/system/audit-logs',
}

/** 所有角色的兜底落点：无 `meta.roles`，任何登录用户都能进。 */
export const FALLBACK_HOME = '/profile'

/**
 * 按角色优先级取落地页；传入的是会话里的角色码（英文枚举名）。
 *
 * <p>顺序取第一个命中的角色：一个账号可能持有多个角色（`sys_user_role` 是一对多），
 * 排在前面的是权限更强的那个（登录响应按 `sys_role.id` 升序下发，系统管理员最先）。
 */
export function homePath(roles: readonly string[]): string {
  for (const role of roles) {
    const path = HOME_BY_ROLE[role]
    if (path) {
      return path
    }
  }
  return FALLBACK_HOME
}
