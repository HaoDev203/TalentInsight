package com.njuit.ti.governance.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.repository.CleaningRuleRepository;
import com.njuit.ti.governance.infra.mapper.CleaningRuleMapper;
import com.njuit.ti.governance.infra.po.CleaningRulePO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * {@link CleaningRuleRepository} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p>只查启用中的规则：停用规则仍留在库里（历史命中要能追溯），但不再参与检测与清洗。
 */
@Profile("!test")
@Repository
public class CleaningRuleRepositoryImpl implements CleaningRuleRepository {

    private final CleaningRuleMapper mapper;

    public CleaningRuleRepositoryImpl(CleaningRuleMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<CleaningRule> findEnabled(RuleType type) {
        var query = Wrappers.<CleaningRulePO>query().eq("is_enabled", 1);
        if (type != null) {
            query.eq("rule_type", type.code());
        }
        return mapper.selectList(query.orderByAsc("id")).stream()
                .map(CleaningRuleRepositoryImpl::toDomain).toList();
    }

    @Override
    public Optional<CleaningRule> findById(long ruleId) {
        return Optional.ofNullable(mapper.selectById(ruleId))
                .map(CleaningRuleRepositoryImpl::toDomain);
    }

    private static CleaningRule toDomain(CleaningRulePO po) {
        RuleType type = RuleType.of(po.ruleType)
                .orElseThrow(() -> new IllegalStateException("dq_rule.rule_type 取值非法：" + po.ruleType));
        RuleAction action = RuleAction.of(po.action)
                .orElseThrow(() -> new IllegalStateException("dq_rule.action 取值非法：" + po.action));
        return new CleaningRule(po.id, po.ruleName, type, po.targetTable, po.targetField,
                po.conditionExpr, action, po.replacement, po.isEnabled != null && po.isEnabled == 1, po.createdBy);
    }
}
