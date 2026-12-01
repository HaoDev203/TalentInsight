package com.njuit.ti.governance.interfaces.dto;

import java.time.LocalDateTime;

/**
 * 质量问题台账视图（`GET /dq-issues`；plan 6.2；tasks 3.10.2）。
 *
 * <p>ruleId 为 null 表示人工发现（db-design §6.2.5），不是「规则没配」——界面需据此区分。
 */
public record DqIssueVO(
        Long id,
        String issueType,
        String fieldName,
        String beforeValue,
        String afterValue,
        Long ruleId,
        String status,
        String handleRemark,
        LocalDateTime foundAt) {
}
