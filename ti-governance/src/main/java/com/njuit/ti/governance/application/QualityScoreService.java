package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.QualityScorer;
import com.njuit.ti.governance.domain.repository.DqIssueRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 数据质量评分服务（tasks 3.2.8；SCN-02、REQ-08、AC-11、BI-12）。
 *
 * <p><b>本类不含口径。</b>三要素怎么算、权重怎么加、分母 0 怎么表达，全部在
 * {@link QualityScorer}（2.4.16）里实现一次（BI-11）。这里只做两件事：向仓储要四个数、
 * 把结果原样交回去。若在这里「顺手」重算一遍合格率，两处口径迟早分叉，而分叉只表现为
 * 「看板上的分比导出的分低一点」，没有任何异常可查。
 *
 * <p><b>下钻与分子同源。</b>下钻不查问题行，查的是**去重后的记录 id**
 * （{@link DqIssueRepository#findAffectedRecordIds}），因此「得分说 4 条有问题」时
 * 清单恰好 4 行。按问题条数下钻会把「一条记录缺 3 个字段」列成 3 行，用户数出来的
 * 条数永远对不上分子。
 *
 * <p><b>权重由调用方注入。</b>本类不读 {@code sys_param}：读库属于适配层，
 * 且权重未配置时 {@link QualityScorer} 已能给出「综合分 null + 原因」，
 * 在这里补默认值等于替业务定口径。
 *
 * <p>对应 tasks 3.2.8。
 */
@Service
public final class QualityScoreService {

    private final DqIssueRepository issues;
    private final QualityScorer scorer;

    public QualityScoreService(DqIssueRepository issues, QualityScorer scorer) {
        if (issues == null) {
            throw new IllegalArgumentException("质量问题仓储不能为空");
        }
        if (scorer == null) {
            throw new IllegalArgumentException("质量评分器不能为空");
        }
        this.issues = issues;
        this.scorer = scorer;
    }

    /**
     * 按当前数据与给定权重新算评分。
     *
     * @param weight 三要素权重；{@code null} 表示未配置（综合分为 null + 原因，三要素照算）
     * @throws BusinessException 40001 当 taskId 非正
     */
    public QualityScorer.QualityReport score(long taskId, QualityScorer.QualityWeight weight) {
        requireTaskId(taskId);
        return scorer.score(issues.countQuality(taskId), weight);
    }

    /**
     * 下钻到某一要素涉及的具体记录。
     *
     * @return 去重后的记录 id，条数等于该要素的分子
     * @throws IllegalArgumentException 维度为空（编程错误）
     * @throws BusinessException        40001 当 taskId 非正
     */
    public List<Long> drillDown(long taskId, QualityScorer.QualityDimension dimension) {
        if (dimension == null) {
            throw new IllegalArgumentException("质量要素不能为空");
        }
        requireTaskId(taskId);
        return issues.findAffectedRecordIds(taskId, issueTypeOf(dimension));
    }

    /** 要素 → 问题类型。三值逐一映射、不写 default：新增要素时在编译期暴露。 */
    private static QualityIssueType issueTypeOf(QualityScorer.QualityDimension dimension) {
        return switch (dimension) {
            case COMPLETENESS -> QualityIssueType.MISSING;
            case DUPLICATE -> QualityIssueType.DUPLICATE;
            case ANOMALY -> QualityIssueType.ABNORMAL;
        };
    }

    private static void requireTaskId(long taskId) {
        if (taskId <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "导入任务 id 必须为正：" + taskId);
        }
    }
}
