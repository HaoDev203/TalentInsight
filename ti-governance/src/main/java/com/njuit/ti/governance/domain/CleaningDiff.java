package com.njuit.ti.governance.domain;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 清洗前后对照（`dq_issue.before_value` / `after_value`；REQ-07、spec B.8）。
 *
 * <p><b>单字段</b>值对象：{@code dq_rule.target_field} 是单值、{@code dq_issue} 是一行一对前后值。
 * 一条规则若命中多个字段，那是多条 issue，不是一条 issue 里塞数组——回退时要能回答
 * 「这个字段该还原成什么」，塞了数组就只能整体回滚，把没被规则碰过的字段一起改回去。
 *
 * <p>{@link #changed()} 用来区分「执行了但值没变」（如标记类动作）：这类命中仍要留痕，
 * 但不该写出一条 before == after 的「已清洗」记录去冒充修复。
 *
 * <p>对应 tasks 2.3.8。
 */
public final class CleaningDiff {

    private final String field;
    private final String before;
    private final String after;

    public CleaningDiff(String field, String before, String after) {
        if (field == null || field.isBlank()) {
            throw new IllegalArgumentException("对照字段不能为空白");
        }
        this.field = field.trim();
        this.before = before;
        this.after = after;
    }

    /** 字段值是否真的变了（null 与空串视为不同——「清成 NULL」本身就是一次变化）。 */
    public boolean changed() {
        return !Objects.equals(before, after);
    }

    /**
     * 反向应用：把已清洗的行里本字段写回清洗前的值，返回**副本**。
     *
     * <p>回退只认这一对 {@code before / after}，所以一条对照只能回退一个字段——这正是
     * {@code dq_issue} 按「一条规则命中一个字段」落行的原因。整批回退由调用方按行号逐条
     * 应用本方法（见 `CleaningRuleService.CleaningOutcome#revertAll`）。
     *
     * @param cleaned 已清洗的行（也可以是没有被清洗过的行，结果仍是「该字段 = before」）
     * @return 回退后的副本，其余列原样
     * @throws IllegalArgumentException 入参为 {@code null}
     */
    public Map<String, String> revert(Map<String, String> cleaned) {
        if (cleaned == null) {
            throw new IllegalArgumentException("待回退的数据行不能为空");
        }
        Map<String, String> reverted = new LinkedHashMap<>(cleaned);
        reverted.put(field, before);
        return reverted;
    }

    public String field() {
        return field;
    }

    public String before() {
        return before;
    }

    public String after() {
        return after;
    }

    @Override
    public String toString() {
        return field + ": " + before + " → " + after;
    }
}
