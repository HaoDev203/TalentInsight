package com.njuit.ti.governance.interfaces.dto;

/**
 * 清洗规则请求（tasks 3.10.2；SCN-02）。
 *
 * <p>conditionExpr 只接受单字段三形态（P-44 裁决），语法外由 application 层报 40001。
 */
public record CleaningRuleRequest(
        String ruleName,
        String ruleType,
        String targetTable,
        String targetField,
        String conditionExpr,
        String action,
        boolean enabled) {
}
