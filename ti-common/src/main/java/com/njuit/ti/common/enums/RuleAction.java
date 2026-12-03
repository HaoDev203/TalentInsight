package com.njuit.ti.common.enums;

/**
 * 规则动作（`db-design` §6.2.6 {@code dq_rule.action}，约束 {@code ck_dqr_45}）。
 *
 * <p>四值与 {@code ck_dqr_45} 逐字同值。只有「替换」需要目标值（{@code replacement} 非空），
 * 其余三种由动作本身定义结果：
 * <ul>
 *   <li>标记——不改值，只把问题行标出来等人处理（清洗不掉的先留痕）；</li>
 *   <li>置空——把越界值清成 NULL（DB 侧区分「空」与「0」由 DC-07 决定，此处只负责置空）；</li>
 *   <li>合并——重复项并到保留帖，被并的一侧不再计需求（人数按帖去重，D-14）。</li>
 * </ul>
 *
 * <p>对应 tasks 2.3.8。
 */
public enum RuleAction {

    MARK("标记"),
    BLANK("置空"),
    REPLACE("替换"),
    MERGE("合并");

    private final String code;

    RuleAction(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_dqr_45} 逐字一致。 */
    public String code() {
        return code;
    }

    /** 是否必须携带替换目标值（只有替换需要）。 */
    public boolean requiresReplacement() {
        return this == REPLACE;
    }
    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<RuleAction> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (RuleAction value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
