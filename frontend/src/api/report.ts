import type {
  ReportDetailVO,
  ReportGenerateRequest,
  ReportGenerateVO,
} from '@/types/api.generated'
import service, { unavailable } from './request'

/**
 * 年度报告客户端：`ReportController` 的三个真实端点。
 *
 * <p><b>路径参数是年度 `reportYear`，不是行 id</b>（D-17 / UK-31，P-65）：
 * 一年一份，仓储也只有 `findByYear`；不要按 id 去拼别的路径。
 *
 * <p><b>没有独立的状态端点</b>：状态在 `GET /report/{reportYear}` 的 `meta.status` 里，
 * 用 `deriveReportStatus` 从详情派生即可，不额外发一次请求、也不轮询一个不存在的端点。
 *
 * <p><b>没有归档端点</b>（REQ-32 的归档动作在领域已备，接口归后续阶段）：
 * 显式登记为不可用，**不拼 `/report/{year}/archive` 直链**去碰运气。
 */

/** 后端 `ReportExporter.Format` 的三值（大小写不敏感，服务端统一转大写）。 */
export type ReportFormat = 'docx' | 'pdf' | 'xlsx'

/** 生成年度报告：`POST /report/generate`，返回受理号与状态，不返回文件内容。 */
export function generateReport(request: ReportGenerateRequest): Promise<ReportGenerateVO> {
  return service.post<unknown, ReportGenerateVO>('/report/generate', request)
}

/** 报告详情：`GET /report/{reportYear}` → `{ meta, snapshot }`。 */
export function getReportDetail(reportYear: number, signal?: AbortSignal): Promise<ReportDetailVO> {
  return service.get<unknown, ReportDetailVO>(`/report/${reportYear}`, { signal })
}

/** 下载：`GET /report/{reportYear}/download?format=...`，非信封响应，`responseType: 'blob'`。 */
export function downloadReport(
  reportYear: number,
  format: ReportFormat,
  signal?: AbortSignal,
): Promise<Blob> {
  return service.get<unknown, Blob>(`/report/${reportYear}/download`, {
    params: { format },
    responseType: 'blob',
    signal,
  })
}

/** 状态由详情派生：没有独立 status 端点，这里直接从 `meta.status` 取。 */
export function deriveReportStatus(detail: ReportDetailVO): string {
  return detail.meta.status
}

/** 后端未提供报告归档独立端点。 */
export const ARCHIVE_UNAVAILABLE = '后端未提供报告归档独立端点（不拼接 /report/{year}/archive 直链）'

/** 归档报告：显式不可用，不发请求、不返回假成功。 */
export function archiveReport(): never {
  return unavailable(ARCHIVE_UNAVAILABLE)
}
