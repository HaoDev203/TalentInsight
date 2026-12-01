package com.njuit.ti.collection.interfaces.dto;

/**
 * 接口接入的响应（tasks 4.2.4；AC-03 的「两方式结果反馈一致」）。
 *
 * <p>与 `GET /import-tasks/{id}/rows` 的统计口径同源（同一份 {@code imp_row_result}），
 * 故这里只回两个计数，逐行原因由任务的行结果接口查——两处各回一份原因必然漂移。
 *
 * @param success 入库成功行数
 * @param failed  拒收行数（行级拒收不影响其余行，AC-02）
 */
public record IngestResponse(int success, int failed) {
}
