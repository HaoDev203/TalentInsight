import type {
  BatchMetricVO,
  MetricCatalogVO,
  MetricQuery,
  MetricVO,
  RebuildRequest,
  RebuildVO,
  RegionDrilldownVO,
  TrendVO,
} from '@/types/api.generated'
import service from './request'

/**
 * 指标 / 趋势 / 运维客户端（tasks 6.x）：`MetricController`、`TrendController`、
 * `QueryController#drilldown`、`AdminOpsController` 的真实端点。
 *
 * <p>所有路径挂在 `/api/v1/analysis` 下（baseURL 已含 `/api/v1`）。
 * <b>batch 是单次调用</b>：服务端内部共享一次取数缓存，外层若循环调单项接口，
 * 会把缓存打散成 N 次全量扫描，且同屏数字不再来自同一个取数时点。
 */

/** 批量/单项指标共用的筛选参数（后端 `MetricQuery`，全部可选）。 */
export type BatchMetricParams = Partial<MetricQuery>

/** 单项指标筛选：不带 `metricCodes`（编码在路径里）。 */
export type MetricFilterParams = Partial<Omit<MetricQuery, 'metricCodes'>>

/** 趋势参数：`granularity` 必填由服务端判，前端不预判、不塞默认值。 */
export interface TrendParams {
  region?: string
  positionId?: string
  tagId?: string
  from?: string
  to?: string
  granularity?: string
  anchor?: string
}

/** 区域下钻参数：`region` 必须给「省」，给市或缺失由服务端 40001（不在此处预判）。 */
export interface RegionDrilldownParams {
  region?: string
  positionId?: string
  tagId?: string
  from?: string
  to?: string
}

/** 看板首屏批量取：`GET /analysis/metrics/batch`。一次请求，不在前端循环。 */
export function batchMetrics(
  params: BatchMetricParams = {},
  signal?: AbortSignal,
): Promise<BatchMetricVO> {
  return service.get<unknown, BatchMetricVO>('/analysis/metrics/batch', { params, signal })
}

/** 单项指标：`GET /analysis/metrics/{metricCode}`；编码不存在由服务端 40401。 */
export function getMetric(
  metricCode: string,
  params: MetricFilterParams = {},
  signal?: AbortSignal,
): Promise<MetricVO> {
  return service.get<unknown, MetricVO>(`/analysis/metrics/${encodeURIComponent(metricCode)}`, {
    params,
    signal,
  })
}

/** 趋势折线：`GET /analysis/trends`（本端点固定画 MET-01）。 */
export function getTrends(params: TrendParams = {}, signal?: AbortSignal): Promise<TrendVO> {
  return service.get<unknown, TrendVO>('/analysis/trends', { params, signal })
}

/** 区域两级下钻：`GET /analysis/query/regions/drilldown`（省 → 市）。 */
export function getRegionDrilldown(
  params: RegionDrilldownParams = {},
  signal?: AbortSignal,
): Promise<RegionDrilldownVO> {
  return service.get<unknown, RegionDrilldownVO>('/analysis/query/regions/drilldown', {
    params,
    signal,
  })
}

/** `regions` 别名：后端路径用的是复数 `/query/regions/drilldown`，供按域命名的调用方导入。 */
export const regions = getRegionDrilldown

/** 指标口径目录：`GET /analysis/metric-catalog`，返回的是纯数组（不是分页对象）。 */
export function getMetricCatalog(signal?: AbortSignal): Promise<MetricCatalogVO[]> {
  return service.get<unknown, MetricCatalogVO[]>('/analysis/metric-catalog', { signal })
}

/** 手动触发月度需求重算：`POST /analysis/monthly-demands:rebuild`（区间上限 24 个月由服务端判）。 */
export function rebuildMonthlyDemands(request: RebuildRequest): Promise<RebuildVO> {
  return service.post<unknown, RebuildVO>('/analysis/monthly-demands:rebuild', request)
}
