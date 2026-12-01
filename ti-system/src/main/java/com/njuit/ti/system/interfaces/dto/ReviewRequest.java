package com.njuit.ti.system.interfaces.dto;

/**
 * 复核/二级审批请求（`POST /perm-requests/{id}/approve` 等；plan 6.2；tasks 3.10.6）。
 *
 * <p>decision 取「通过/驳回」之一；自审由领域层拒（40301），不在这里判。
 */
public record ReviewRequest(String decision, String reason) {
}
