package com.njuit.ti.governance.domain.detect;

import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.ConditionExpr;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.PostRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * 缺失检测器（AC-09、DC-07；tasks 3.2.4）。
 *
 * <p><b>「什么算缺失」来自 {@code dq_rule}，不内置在代码里</b>（人类裁决 2026-11-30，P-47 方案 A）：
 * 每条 {@code rule_type = 缺失} 的启用规则给出「一个字段 + 一个命中条件」，检测器只负责把帖子逐条
 * 代进条件求值。基线四条（人数、薪资下限、学历、经验）由 `R__seed.sql` §3 播出。
 *
 * <p><b>为什么改配置而不内置。</b>内置口径时 {@code dq_issue.rule_id} 恒为 NULL，而 NULL 在 DDL
 * 与 db-design 里的语义是「**人工发现**」——系统检出被记成人工发现，命中数又无法按规则统计
 * （AC-10）。代价是口径可被配置改掉（DC-07 从「硬约束」变成「可配置的基线」），这条代价在裁决时
 * 已明示接受；种子行就是 DC-07 的落地形态。
 *
 * <p><b>人数与薪资看 {@code IS NULL}、学历与经验看 {@code = '未标注'}：</b>这是 DC-07 按类型分治的
 * 原话——数值列装不下「未标注」只能落空值，枚举列 {@code NOT NULL DEFAULT '未标注'}。若统一判
 * {@code IS NULL}，学历永远不「缺」；若统一判「未标注」，人数永远不「缺」。两条形态只是同一条
 * DC-07 的两种列型，仍未离开「单字段三形态」的受控语法（P-44）。
 *
 * <p><b>一个问题一行、字段名写进 {@code field_name}：</b>AC-09 要求「逐条列出缺失字段名」。
 * 一条记录缺 3 个字段就是 3 行——台账要能按字段筛选，而 {@code dq_issue} 是单字段粒度
 * （与 {@code CleaningDiff} 同一理由）。下钻按记录去重（3.2.8 已钉），不会把 3 行数成 3 条记录。
 *
 * <p><b>{@code before_value} 留空。</b>它的语义是「清洗前值」，与 {@code after_value} 成对
 * （spec B.8）；缺失检测不改值，写一个前值只会让人以为这条问题被清洗过。
 *
 * <p>对应 tasks 3.2.4。
 */
public final class MissingDetector {

    private static final String TARGET_TABLE = "job_post";

    /**
     * 检测一批帖子。
     *
     * @param taskId 来源导入批次；写进台账，评分按任务汇总
     * @param posts  本批帖子（调用方已按 id 去重）
     * @param rules  **已启用**的缺失规则（`rule_type = 缺失`），按 id 升序；为空则不报任何缺失
     * @return 每个「记录 × 命中规则」一条问题；`record_id` 指向具体帖子，供下钻
     * @throws com.njuit.ti.common.exception.BusinessException 40001 当某条规则的条件不在受控形态内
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
            for (PreparedRule candidate : prepared) {
                if (!candidate.condition().matches(post.asRow())) {
                    continue;
                }
                CleaningRule rule = candidate.rule();
                String field = rule.targetField() != null
                        ? rule.targetField()
                        : candidate.condition().field();
                issues.add(new DqIssue(null, taskId, rule.id(), QualityIssueType.MISSING, TARGET_TABLE,
                        post.id(), field,
                        "命中缺失规则「" + rule.ruleName() + "」：" + rule.conditionExpr(),
                        null, null));
            }
        }
        return issues;
    }

    /** 规则与其已解析条件的配对：同一条件的解析只做一次，避免逐帖重复解析。 */
    private record PreparedRule(CleaningRule rule, ConditionExpr condition) {
    }
}
