package com.njuit.ti.governance.domain.detect;

import com.njuit.ti.common.dedup.SourceKey;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.ConditionExpr;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.PostRecord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 重复检测器（AC-07 / AC-08；tasks 3.2.4）。
 *
 * <p><b>判重口径不在这里。</b>按 {@code (来源渠道, 原始链接)} 成键与链接归一都在
 * {@link SourceKey}（{@code ti-common}），与采集侧 {@code DuplicateJudge} 是同一份实现——
 * 采集侧判过一次「不重复」，治理侧却判「重复」，是最难查的一类不一致（两边都不报错）。
 *
 * <p><b>「哪些帖参与判重」与「谁发现的」来自 {@code dq_rule}</b>（P-47 方案 A）：一条
 * {@code rule_type = 重复} 的启用规则，条件选出候选集（基线为 {@code sourceUrl != ''}，
 * 即 P-18 的「无链接不判重」），本类在这个候选集内成键分组。规则缺席或停用即**不做判重**——
 * 与异常检测同一契约：口径来自配置，代码不内置、不兜底。
 *
 * <p><b>三条守住的口径：</b>
 * <ol>
 *   <li><b>AC-07 不合并同月同岗的不同帖。</b>判重键里没有企业、岗位、月份：这些是聚合维度
 *       （BI-03），一旦进键，「某企业某月同岗位 3 个不同帖」就会被合并成 1 个，需求人数直接少算；</li>
 *   <li><b>AC-08 同一帖多采只算一条。</b>先按记录 id 去重再分组——同一条记录出现 5 次是
 *       「采了 5 次」（{@code snapshot_version} 1→5），不是 5 个重复帖，也不该被数成 5 条记录；</li>
 *   <li><b>重复问题的 {@code record_id} 为空。</b>db-design §6.2.5 的约定是「重复问题指向保留帖时为
 *       NULL」。这不只是写法：3.2.8 的评分分子只统计有 {@code record_id} 的问题，
 *       若重复问题也能落 id，同一条数据会同时被算进「重复度」与「异常度」，得分偏低且无从解释。</li>
 * </ol>
 *
 * <p><b>不判「同标题同企业」之类的相似重复。</b>那是模糊匹配，不是判重。判重只回答
 * 「这是不是同一个发布帖」，相似度问题属 AI 抽取与标签映射（plan 5.2/5.3），不在此处扩口径。
 *
 * <p>对应 tasks 3.2.4。
 */
public final class DuplicateDetector {

    private static final String TARGET_TABLE = "job_post";

    /**
     * 检测一批帖子。
     *
     * @param taskId 来源导入批次
     * @param posts  本批帖子；同 id 重复出现按一条计（AC-08）
     * @param rules  **已启用**的重复规则（`rule_type = 重复`）；为空则不做判重
     * @return 每条规则下每个「撞键」分组一条问题；无链接的帖子不参与判重（P-18，唯一索引兜底）
     * @throws com.njuit.ti.common.exception.BusinessException 40001 当某条规则的条件不在受控形态内
     */
    public List<DqIssue> detect(long taskId, List<PostRecord> posts, List<CleaningRule> rules) {
        if (posts == null) {
            throw new IllegalArgumentException("待检测的帖子列表不能为空");
        }
        if (rules == null || rules.isEmpty()) {
            return List.of();
        }

        List<DqIssue> issues = new ArrayList<>();
        for (CleaningRule rule : rules) {
            ConditionExpr condition = ConditionExpr.parse(rule.conditionExpr());
            Map<SourceKey, Set<Long>> byKey = new LinkedHashMap<>();
            for (PostRecord post : posts) {
                if (!condition.matches(post.asRow())) {
                    continue;
                }
                SourceKey.of(post.sourceChannel(), post.sourceUrl())
                        .ifPresent(key -> byKey.computeIfAbsent(key, ignored -> new LinkedHashSet<>())
                                .add(post.id()));
            }
            for (Map.Entry<SourceKey, Set<Long>> entry : byKey.entrySet()) {
                List<Long> ids = new ArrayList<>(entry.getValue());
                if (ids.size() < 2) {
                    continue;
                }
                long kept = ids.get(0);
                List<Long> duplicated = ids.subList(1, ids.size());
                String description = "命中重复规则「" + rule.ruleName() + "」：来源键相同，保留帖 #"
                        + kept + "，应合并 " + duplicated.stream().map(id -> "#" + id).toList()
                        + "（渠道 " + entry.getKey().channel().code()
                        + "，链接 " + entry.getKey().value() + "）";
                issues.add(new DqIssue(null, taskId, rule.id(), QualityIssueType.DUPLICATE, TARGET_TABLE,
                        null, null, description, null, null));
            }
        }
        return issues;
    }
}
