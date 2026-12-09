import type { DimensionSummaryVO } from '@/types/api.generated'
import service, { unavailable } from './request'

/**
 * 多维查询客户端（tasks 6.x）：`QueryController#summary` 的真实端点，以及
 * 「分布类取数」缺失能力的显式登记。
 *
 * <p>`getTrends` / `getRegionDrilldown` 与 `metrics.ts` 指向**同一批真实端点**
 * （`/analysis/trends`、`/analysis/query/regions/drilldown`），故直接重导出，
 * 不复制第二份 URL——两份清单必然漂移，而漂移表现为「同一块区域两个数字」。
 *
 * <p><b>五维参数用对象传递</b>：时间 / 区域 / 企业 / 岗位 / 技能全放在一个对象里，
 * 避免七个位置参数出现「把 region 传到 positionId」这类无声错位。
 */

/** 五维组合筛选（对应 `QueryController#summary` 的七个 `@RequestParam`）。 */
export interface SummaryParams {
  /** 时间窗 `YYYY-MM`；不传表示未选，前端不预填「全部时间」 */
  from?: string
  to?: string
  /** 区域 */
  region?: string
  /** 企业（后端 Long，按 string 下发/回传） */
  enterpriseId?: string
  /** 岗位 */
  positionId?: string
  /** 技能标签 */
  tagId?: string
  /** 明细条数；不传由服务端取默认 20 */
  topN?: number
}

/** 五维组合汇总：`GET /analysis/query/summary`。 */
export function getSummary(
  params: SummaryParams = {},
  signal?: AbortSignal,
): Promise<DimensionSummaryVO> {
  return service.get<unknown, DimensionSummaryVO>('/analysis/query/summary', { params, signal })
}

/* -------------------------------------------------------------------------- */
/* 筛选栏的三组下拉（tasks 6.2.8；plan v0.67 的 GET /analysis/filter-options）   */
/* -------------------------------------------------------------------------- */

/** 一个下拉项；`id` 是**字符串**（后端按字符串下发，与筛选态同型）。 */
export interface FilterOption {
  id: string
  name: string
  category: string
}

/** 企业项：字段名与后端脱敏集合一致（`enterpriseId` / `enterpriseName`）。 */
export interface EnterpriseOption {
  enterpriseId: string
  enterpriseName: string
}

/**
 * 三组筛选选项。
 *
 * <p>`enterpriseReason` 非空时表示企业组不可用（教师的数据范围是「校内明细 + 校外聚合」），
 * 界面应把企业下拉置灰并把这句话显示出来——空下拉与「没权限」在界面上同形，
 * 不给原因的话，用户会以为库里一家企业都没有。
 */
export interface FilterOptions {
  positions: FilterOption[]
  tags: FilterOption[]
  enterprises: EnterpriseOption[]
  enterpriseReason: string | null
}

/**
 * `GET /analysis/filter-options`：看板三个下拉的候选值。
 *
 * <p><b>不随时间窗变化</b>：它回答「系统里有哪些」，不是「这段时间有哪些」。
 * 首屏取一次即可，切时间/重新查询不必重取——否则下拉会在每次查询后换一批值。
 */
export function getFilterOptions(signal?: AbortSignal): Promise<FilterOptions> {
  return service.get<unknown, FilterOptions>('/analysis/filter-options', { signal })
}

export { getTrends, getRegionDrilldown } from './metrics'
export type { TrendParams, RegionDrilldownParams } from './metrics'

/** 后端未提供分布端点（AC-15 分布类取数未进端口，登记于 P-35）。 */
export const DISTRIBUTIONS_UNAVAILABLE = '后端未提供分布端点（P-35）'

/**
 * 分布类取数：显式不可用。调用即抛原因，**不返回空数组**——空数组会被页面读成
 * 「这段时间没有分布数据」，而真实情况是根本没有这个端点。
 */
export function getDistributions(): never {
  return unavailable(DISTRIBUTIONS_UNAVAILABLE)
}
