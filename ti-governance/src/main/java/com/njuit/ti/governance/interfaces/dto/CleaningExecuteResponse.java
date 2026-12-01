package com.njuit.ti.governance.interfaces.dto;

import java.util.List;

/**
 * 执行清洗规则的结果（`POST /cleaning-rules/{id}/execute`；tasks 4.3.4 判据「返回命中数与 diff」）。
 *
 * <p>`hitCount` 与 `changedCount` 分开给：AC-10 的命中数是 `COUNT(*) by rule_id`，
 * 「标记」「脱敏为占位」这类动作命中但不改值；只回一个数会让运营以为「改了 30 行」，
 * 而实际只有 12 行的值变了，回退范围和留痕条数都对不上。
 *
 * <p>**不回清洗后的行**。契约只要能核对「改了哪几行、从什么变成什么」，回显整批数据
 * 会让「谁来落库」变成两个说法：调用方拿回显去写，服务端就再也无法保证「落库的一定是
 * 这次执行的结果」。落库由 Phase 5 的调用链在同一事务内完成。
 *
 * @param ruleId       执行的规则
 * @param hitCount     命中行数（含不改值的动作）
 * @param changedCount 真正改写了值的行数
 * @param diffs        逐行前后对照，按行号升序
 */
public record CleaningExecuteResponse(long ruleId, int hitCount, int changedCount, List<Diff> diffs) {

    public CleaningExecuteResponse {
        diffs = diffs == null ? List.of() : List.copyOf(diffs);
    }

    /**
     * 一行的前后对照。
     *
     * @param rowIndex 该行在请求 `rows` 中的下标（0 起）——回退时按它对齐，不用「第几条命中」
     * @param field    被改写的字段
     * @param before   清洗前的值；null 表示原为空（与「空串」不同，DC-07）
     * @param after    清洗后的值
     * @param changed  值是否真的变了（false = 命中但未改，如「标记」类动作）
     */
    public record Diff(int rowIndex, String field, String before, String after, boolean changed) {
    }
}
