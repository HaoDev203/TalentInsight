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

import type { LoginResponse } from './api.generated'

/** 六角色编码（spec 4.1 / db-design 角色编码）。 */
export type RoleCode =
  | 'SYS_ADMIN'
  | 'SEC_ADMIN'
  | 'AUDITOR'
  | 'MAJOR_LEADER'
  | 'TEACHER'
  | 'DATA_ANALYST'

/**
 * 角色中文名，用于菜单与页头展示。
 *
 * <p>key 用 `string` 而不是 `Record<RoleCode, string>`：后端 `LoginResponse.roles`
 * 是 `string[]`，前端原样保存。若出现未登记的角色码，展示时原样回显而不是查表失败
 * 后静默丢掉——「少显示一个角色」会让用户以为自己没有那个权限。
 */
export const ROLE_LABELS: Record<string, string> = {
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

/**
 * 数据范围文案，key 覆盖**两套取值**：
 *
 * <p>后端 `LoginResponse.dataScope` 下发的是 `DataScope.code()`——**中文码**
 * （「全部 / 本校及区域 / 校内明细+校外聚合 / 授权范围 / 日志只读」，见
 * `ti-common/.../enums/DataScope.java`）；前端路由与菜单用的是 spec 4.1 的英文枚举。
 *
 * <p>前端**原样保存**后端值、只在展示时查表，不反向折算成英文再假装那是后端契约。
 * 故这里是 `Record<string, string>` 而不是 `Record<DataScope, string>`；
 * 未知/空值由展示侧兜底，不当作「未分配」之外的第三种结论。
 */
export const SCOPE_LABELS: Record<string, string> = {
  // 后端中文码（登录响应的原样值）
  '全部': '系统配置数据',
  '本校及区域': '本校及全国区域数据',
  '校内明细+校外聚合': '校内明细 + 校外聚合',
  '授权范围': '授权范围',
  '日志只读': '全量日志（只读）',
  // 前端英文枚举（菜单/路由展示侧沿用）
  SYSTEM_CONFIG: '系统配置数据',
  AUTH_DATA: '安全配置与授权数据',
  LOG_READONLY: '全量日志（只读）',
  SCHOOL_REGION: '本校及全国区域数据',
  SCHOOL_DETAIL: '校内明细 + 校外聚合',
  GRANTED: '授权范围',
}

/**
 * 登录成功返回：与生成的 `LoginResponse` **逐字段对齐**（P-68）。
 *
 * <p>`LoginResponse` 里没有 `displayName`，也没有 `username`（`UserVO` / `UserRequest`
 * 的 `displayName` 是账号维护字段，与登录响应无关）：这里绝不加字段去凑页头。
 * UI 需要展示名时用登录表单里的 `username` 兜底，作为 `stores/user` 的**可选** UI 态；
 * 契约里不伪造后端字段，否则 `check:types` 与 OpenAPI 都会对不上。
 */
export type LoginResult = LoginResponse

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
