import type { AiConfigVO, AiUsageVO } from '@/types/api.generated'
import service from './request'

/**
 * AI 模型配置读取与用量（tasks 6.11.8；plan 6.2、spec REQ-47/48、D-39 v3.0）。
 *
 * <p><b>为什么读在这里、写不在。</b>`sys_param` 的写权限只在 `ti-system`，配置的真实
 * 消费者是 `ti-analysis`。一读一写分属两个服务是权限边界决定的：
 * 读走本文件（`/analysis/ai-config*`），写走 `api/system.ts` 的 `putAiConfig`
 * （`/system/ai-config`）。页面把两者拼在一起，接口层保持各自归属。
 *
 * <p><b>为什么没有「测试连接」。</b>试调一次模型会把 D-38 已经消灭的同步长耗时调用
 * 重新引回来：网关 `response-timeout` 是 10 秒，一次慢响应就 504，而用户看到的是
 * 「配置页坏了」。要验连通性，正确做法是发起一次真实的异步任务。
 */
export function getAiConfig(signal?: AbortSignal): Promise<AiConfigVO> {
  return service.get<unknown, AiConfigVO>('/analysis/ai-config', { signal })
}

/**
 * 近 N 日调用用量。
 *
 * @param days 时间窗（1~90，缺省 7）；服务端对越界值返回 `40001`，不在前端截断
 */
export function getAiUsage(days = 7, signal?: AbortSignal): Promise<AiUsageVO> {
  return service.get<unknown, AiUsageVO>('/analysis/ai-config/usage', {
    params: { days },
    signal,
  })
}
