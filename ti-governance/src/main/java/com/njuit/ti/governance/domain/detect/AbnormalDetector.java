package com.njuit.ti.governance.domain.detect;

import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.ConditionExpr;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.PostRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 异常检测器（规则驱动；REQ-06、AC-10 的规则侧；tasks 3.2.4）。
 *
 * <p><b>三类检测现在都读配置，但读的是各自的 {@code rule_type}。</b>本类只认 `异常` 规则：
 * 「什么算异常」是业务可调的（某城市是否有效、某学历是否合理），必须来自 {@code dq_rule}（REQ-07）。
 * 缺失与重复的**判定方式**是确定的（DC-07 的缺失表达、plan 5.1 的来源键判重），但它们的**基线规则行**
 * 也由 `R__seed.sql` §3 播出（P-47 裁决 A，理由见 {@code MissingDetector}）——三者共用
 * 「规则缺席即不检测、代码不内置兜底」这一条契约，区别只在基线是否随部署播种。
 *
 * <p><b>规则表达式解析失败直接抛 40001，不跳过。</b>跳过等于「规则配好了、永远不命中」：
 * 命中数 0 看上去像数据很干净，实际是规则压根没跑。让它在检测时报错，配置人当场能看到。
 *
 * <p><b>检测不改值。</b>{@code after_value} 留空：检测只回答「这行有问题」，改值属清洗
 * （3.2.6 由 {@code CleaningRule} 的 action 决定）。若检测顺手改值，`before_value` 与
 * `after_value` 就会在同一行里表达两次修改，回退时分不清哪次是谁做的。
 *
 * <p>{@code rule_id} 指向命中的规则（FK-32）：台账由此可按规则统计命中数（AC-10）。
 *
 * <p>对应 tasks 3.2.4。
 */
public final class AbnormalDetector {

    private static final String TARGET_TABLE = "job_post";

    /**
     * 按给定规则检测一批帖子。
     *
     * @param taskId 来源导入批次
     * @param posts  本批帖子
     * @param rules  **已启用**的异常规则（`rule_type = 异常`），按 id 升序
     * @return 每条「记录 × 命中规则」一条问题
     * @throws com.njuit.ti.common.exception.BusinessException 40001 当某条规则的表达式不在受控形态内
     */
    public List<DqIssue> detect(long taskId, List<PostRecord> posts, List<CleaningRule> rules) {
        if (posts == null) {
            throw new IllegalArgumentException("待检测的帖子列表不能为空");
        }
        if (rules == null || rules.isEmpty()) {
            return List.of();
        }

        List<PreparedRule> prepared = new ArrayList<>(rules.size());
        for (CleaningRule rule : rules) {
            prepared.add(new PreparedRule(rule, ConditionExpr.parse(rule.conditionExpr())));
        }

        List<DqIssue> issues = new ArrayList<>();
        for (PostRecord post : posts) {
            Map<String, String> row = post.asRow();
            for (PreparedRule candidate : prepared) {
                if (!candidate.condition().matches(row)) {
                    continue;
                }
                CleaningRule rule = candidate.rule();
                String before = rule.targetField() == null ? null : row.get(rule.targetField());
                issues.add(new DqIssue(null, taskId, rule.id(), QualityIssueType.ABNORMAL, TARGET_TABLE,
                        post.id(), rule.targetField(),
                        "命中异常规则「" + rule.ruleName() + "」：" + rule.conditionExpr(),
                        before, null));
            }
        }
        return issues;
    }

    /** 规则与其已解析条件的配对：同一条件的解析只做一次，避免逐帖重复解析。 */
    private record PreparedRule(CleaningRule rule, ConditionExpr condition) {
    }
}
