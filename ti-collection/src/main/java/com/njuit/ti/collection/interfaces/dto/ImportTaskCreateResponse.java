package com.njuit.ti.collection.interfaces.dto;

/**
 * 创建导入任务的响应（`POST /import-tasks`；plan 6.2 的 `{taskId, status}`；tasks 4.2.2）。
 *
 * <p><b>只有两个字段是刻意的</b>：受理是异步的，若这里带上 {@code success/failed/progress}，
 * 前端会把它当同步接口用——于是「点一下等结果」的交互重新出现，而一万条的同步耗时
 * 必然撞网关 60s 超时（plan 5.1 的取舍）。进度走 `GET /import-tasks/{id}` 轮询。
 *
 * @param taskId 任务标识（自增主键的字符串形式，与后续 {@code /{id}} 路径参数同一口径）
 * @param status 受理后的初始状态，恒为「待校验」
 */
public record ImportTaskCreateResponse(String taskId, String status) {
}
