package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.governance.domain.CleaningRule;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link CleaningRuleRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>`findEnabled` 的过滤与排序按 SQL 语义复刻：`WHERE is_enabled = 1 AND rule_type = ? ORDER BY id`。
 * 停用规则仍可按 id 取到——「停用」是执行时的判断，不是「查不到」。
 */
public final class InMemoryCleaningRuleRepository implements CleaningRuleRepository {

    private final Map<Long, CleaningRule> rows = new LinkedHashMap<>();
    private long sequence = 0;

    /** 供用例准备数据：id 为空时自动补号。 */
    public CleaningRule insert(CleaningRule rule) {
        if (rule == null) {
            throw new IllegalArgumentException("待插入的规则不能为空");
        }
        CleaningRule saved = rule;
        if (rule.id() == null) {
            saved = new CleaningRule(++sequence, rule.ruleName(), rule.ruleType(), rule.targetTable(),
                    rule.targetField(), rule.conditionExpr(), rule.action(), rule.replacement(),
                    rule.enabled(), rule.createdBy());
        }
        rows.put(saved.id(), saved);
        return saved;
    }

    @Override
    public List<CleaningRule> findEnabled(RuleType type) {
        if (type == null) {
            throw new IllegalArgumentException("规则类型不能为空");
        }
        List<CleaningRule> enabled = new ArrayList<>();
        for (CleaningRule rule : rows.values()) {
            if (rule.enabled() && rule.ruleType() == type) {
                enabled.add(rule);
            }
        }
        enabled.sort(Comparator.comparing(CleaningRule::id));
        return enabled;
    }

    @Override
    public Optional<CleaningRule> findById(long ruleId) {
        return Optional.ofNullable(rows.get(ruleId));
    }

    /** 清空并复位编号：`@SpringBootTest` 的上下文跨用例复用，不重置会让上一条用例的规则漏进来。 */
    public void clear() {
        rows.clear();
        sequence = 0;
    }
}
