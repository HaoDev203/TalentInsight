package com.njuit.ti.governance.interfaces.dto;

/**
 * 确认岗位归一请求（`POST /job-titles/{id}/normalize`；plan 6.2；tasks 3.10.2）。
 *
 * @param stdPositionId 归一到的标准岗位 id
 * @param note          人工确认说明（归一依据留痕，plan 5.2）
 */
public record NormalizeRequest(Long stdPositionId, String note) {
}
