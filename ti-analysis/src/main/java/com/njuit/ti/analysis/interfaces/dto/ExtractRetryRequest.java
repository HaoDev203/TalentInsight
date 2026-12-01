package com.njuit.ti.analysis.interfaces.dto;

/**
 * 补抽触发请求（`POST /extract/retry`；tasks 4.4.6、AC-58）。
 *
 * <p>只有一个可选上限，**没有 `postIds`**：补抽对象由视图按「未抽取 且 到期」筛出，
 * 让前端指定 id 等于把「该不该重抽」的判断交给调用方，而判断依据（`extract_retry_count`
 * 与 `extract_next_retry_at`）在库里，前端拿不到也没法维护。
 *
 * @param limit 本次最多处理的到期行数；缺省 100，夹到 1~500（上限与回写单批一致）
 */
public record ExtractRetryRequest(Integer limit) {
}
