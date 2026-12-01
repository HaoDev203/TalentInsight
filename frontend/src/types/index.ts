/**
 * 前端共享类型（tasks 1.5.2 的 `types/` 落点，4.8.3 的类型来源）。
 *
 * <p><b>职责边界</b>：本文件放**手写**的展示侧类型（角色、数据范围、字典项、状态文案）；
 * 与后端 DTO 一一对应的接口类型**一律不在这里手抄**——它们由 `scripts/gen-types.mjs`
 * 从后端 record 生成到 `./api.generated.ts`，核对命令 `npm run check:types`
 * （不一致即非零退出，CI 用）。手抄一份的后果是后端加字段时前端静默少字段，
 * 而 TypeScript 只会报「对象字面量多了属性」，漏读的字段要到运行期才发现。
 *
 * <p>角色与数据范围的取值**不在前端自造**：编码取自 `db-design` §角色编码
 * （`sys_role.code`，spec 4.1 的六角色），数据范围文案取自 `R__seed.sql` 的种子数据。
 * 两边不一致时以数据库为准——前端只做展示与可见性判断，不做权限裁决（plan 7.1）。
 */

/** 六角色编码（spec 4.1 / db-design 角色编码）。 */
export type RoleCode =
  | 'SYS_ADMIN'
  | 'SEC_ADMIN'
  | 'AUDITOR'
  | 'MAJOR_LEADER'
  | 'TEACHER'
  | 'DATA_ANALYST'

/** 角色中文名，用于菜单与页头展示。 */
export const ROLE_LABELS: Record<RoleCode, string> = {
  SYS_ADMIN: '系统管理员',
  SEC_ADMIN: '安全管理员',
  AUDITOR: '审计员',
  MAJOR_LEADER: '专业负责人',
  TEACHER: '教师',
  DATA_ANALYST: '数据分析员',
}

/** 数据范围（plan 6.1「服务内仍要校验数据范围」；前端仅用于文案与默认筛选）。 */
export type DataScope =
  | 'SYSTEM_CONFIG'
  | 'AUTH_DATA'
  | 'LOG_READONLY'
  | 'SCHOOL_REGION'
  | 'SCHOOL_DETAIL'
  | 'GRANTED'

export const SCOPE_LABELS: Record<DataScope, string> = {
  SYSTEM_CONFIG: '系统配置数据',
  AUTH_DATA: '安全配置与授权数据',
  LOG_READONLY: '全量日志（只读）',
  SCHOOL_REGION: '本校及长三角区域数据',
  SCHOOL_DETAIL: '校内明细 + 校外聚合',
  GRANTED: '授权范围',
}

/** 登录成功返回（4.1.2 `AuthController` 的契约，字段以 OpenAPI 为准）。 */
export interface LoginResult {
  token: string
  roles: RoleCode[]
  dataScope: DataScope
  displayName: string
}

/** 字典项（参数与字典页、各下拉共用）。 */
export interface DictItem {
  code: string
  label: string
  /** 参数是否已确认；未确认项不得作为验收依据（plan 11.4） */
  isConfirmed: boolean
}

/** 跨页筛选态（`stores/filter.ts`）。时间窗默认空，禁止预填「全部时间」。 */
export interface FilterState {
  /** `YYYY-MM-DD` 起止；null 表示未选，**不是**「全部时间」 */
  startDate: string | null
  endDate: string | null
  regionCode: string | null
  topN: number
}
