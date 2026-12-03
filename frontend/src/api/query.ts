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
