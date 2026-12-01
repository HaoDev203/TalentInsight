package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.repository.InMemoryCleaningRuleRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基线检测规则夹具——与 `R__seed.sql` §3 的 5 行 {@code dq_rule} **逐条同值**。
 *
 * <p><b>为什么测试要自己造这 5 条，而不是让检测器内置口径。</b>人类裁决（2026-11-30，P-47 方案 A）
 * 把「缺什么算缺失」「哪些帖参与判重」从代码常量搬进 {@code dq_rule}：这样台账的 {@code rule_id}
 * 不再恒为 NULL（NULL 在 DDL 与 db-design 里的语义是「人工发现」），命中数也才能真正按
 * {@code rule_id} 统计。代价是口径可被配置改掉——这条代价是裁决时明示接受的。
 *
 * <p><b>与种子的漂移是真实风险</b>：两处任改一处而另一处未改，测试与生产的检测结果就会不一致，
 * 而两边都不会报错。故两处的名称与 {@code condition_expr} **必须逐字相同**，改一处必须同步另一处
 * （{@code R__seed.sql} §3 有反向指针）。
 *
 * <p>键取自「规则管哪个字段」，重复规则的 {@code target_field} 为空、键为 {@code DUPLICATE}。
 */
final class BaselineRules {

    /** 重复规则的键（它没有目标字段）。 */
    static final String DUPLICATE = "DUPLICATE";

    private record Def(String key, String name, RuleType type, String field, String condition) {
    }

    /**
     * 与 `R__seed.sql` §3 逐条对应。
     *
     * <p>{@code education}/{@code experience} 的条件是 {@code = '未标注'} 而不是 {@code IS NULL}：
     * DC-07 规定枚举列记「未标注」（NOT NULL DEFAULT），判 {@code IS NULL} 永远不命中。
     *
     * <p>重复规则的条件 {@code sourceUrl != ''} 表达「有链接的帖才参与判重」：{@code !=} 遇
     * {@code null} 不命中（SQL 三值逻辑），而 {@code PostRecord} 已把空串归一成 {@code null}，
     * 故它恰好等价于 P-18 的「无链接不判重」。
     */
    private static final List<Def> DEFS = List.of(
            new Def("headcount", "缺失检测·招聘人数", RuleType.MISSING, "headcount", "headcount IS NULL"),
            new Def("salaryMin", "缺失检测·薪资下限", RuleType.MISSING, "salaryMin", "salaryMin IS NULL"),
            new Def("education", "缺失检测·学历要求", RuleType.MISSING, "education", "education = '未标注'"),
            new Def("experience", "缺失检测·经验要求", RuleType.MISSING, "experience", "experience = '未标注'"),
            new Def(DUPLICATE, "重复检测·来源键", RuleType.DUPLICATE, null, "sourceUrl != ''"));

    private BaselineRules() {
    }

    /**
     * 把 5 条基线规则写进替身。
     *
     * @return 键 → 规则 id（{@code headcount}/{@code salaryMin}/{@code education}/{@code experience}/{@code DUPLICATE}）
     */
    static Map<String, Long> install(InMemoryCleaningRuleRepository rules) {
        Map<String, Long> ids = new LinkedHashMap<>();
        for (Def def : DEFS) {
            CleaningRule saved = rules.insert(new CleaningRule(null, def.name(), def.type(), "job_post",
                    def.field(), def.condition(), RuleAction.MARK, null, true, 1L));
            ids.put(def.key(), saved.id());
        }
        return ids;
    }

    /** 只装重复规则：用于「缺失规则缺失时不该报缺失」这类单点验证。 */
    static long installDuplicateOnly(InMemoryCleaningRuleRepository rules) {
        Def def = DEFS.get(DEFS.size() - 1);
        return rules.insert(new CleaningRule(null, def.name(), def.type(), "job_post",
                def.field(), def.condition(), RuleAction.MARK, null, true, 1L)).id();
    }
}
