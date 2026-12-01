package com.njuit.ti.collection.interfaces.dto;

/**
 * 逐行结果视图（`GET /import-tasks/{id}/rows`；plan 6.2；tasks 3.10.1）。
 *
 * <p>字段与 plan 6.2 的 `{rowNo, status, errorField, reason}` 逐字对应——「逐条列出失败原因」
 * 是 AC-02 的验收项，reason 不可省。
 */
public record ImportRowResultVO(
        int rowNo,
        String status,
        String errorField,
        String reason) {
}
