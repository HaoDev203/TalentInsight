/**
 * `TraceIdFilter`：入站取 `X-Trace-Id`、无则生成，写 MDC 与响应头（plan 3.3 R4、8.2）。
 *
 * <p>依据：plan 2.6 工程目录结构（结构约束 S-01~S-06）。
 */
package com.njuit.ti.common.trace;
