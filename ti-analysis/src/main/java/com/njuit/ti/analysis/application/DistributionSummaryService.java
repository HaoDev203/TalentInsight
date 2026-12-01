package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 薪资 / 学历 / 经验分布汇总（tasks 3.3.10；SCN-03、REQ-12、AC-15、DC-07）。
 *
 * <p><b>「未标注」与「不限」是两个桶。</b>DC-07 为缺失规定了表达方式，是因为两者含义相反：
 * 「不限」是企业没有提要求，「未标注」是平台没采到。合并后「不限学历」的岗位会凭空变多，
 * 而且没人能从数字上看出被合并过。故本类按枚举逐值输出，不提供「合并同类项」的开关。
 *
 * <p><b>薪资取分位数，不取均值。</b>均值会被少数高薪岗位拉高，回答不了「一半岗位低于多少」。
 * 分位数取<b>最近秩</b>（nearest-rank）：{@code ceil(p × n)} 位置的值，不插值。
 * 理由是可复现——插值法在不同库里有多种变体（线性、中点、最近邻），同一个样本能给出不同结果，
 * 而界面上只看得到一个数。**该算法在 spec / plan 中未定义**（已登记 P-49），
 * 本类把它固定在用例里，将来裁决为插值法时只需改本类一处。
 *
 * <p><b>缺失值不进任何分位样本</b>：薪资为空的帖子既不计入 {@code sampleCount}，
 * 也不参与排序，只计入 {@code missingCount} 单独展示。把缺失当 0 放进样本会把 P50 直接拉垮。
 *
 * <p><b>本类不做分组统计</b>：分组由端口（SQL）负责，本类只做「枚举 → 有序桶」与分位数，
 * 避免同一口径在 Java 与 SQL 各写一遍（BI-11）。
 *
 * <p>对应 tasks 3.3.10。
 */
public final class DistributionSummaryService {

    /** 薪资无样本时的原因（BI-12：不可计算要显式）。 */
    static final String REASON_NO_SALARY_SAMPLE = "无薪资样本（全部缺失或未填写）";

    private final MetricQueryRepository repository;

    public DistributionSummaryService(MetricQueryRepository repository) {
        this.repository = Objects.requireNonNull(repository, "指标取数端口不能为空");
    }

    /**
     * 一个分布桶。
     *
     * @param label 展示名（枚举中文值）
     * @param count 岗位数
     */
    public record Bucket(String label, long count) {
    }

    /**
     * 薪资分布：分位数 + 样本量 + 缺失数。
     *
     * @param sampleCount  参与分位的样本量
     * @param missingCount 薪资缺失的岗位数
     * @param p50          中位数；无样本时为 {@code null}
     * @param p90          90 分位；无样本时为 {@code null}
     * @param reason       无样本时的原因；有样本时为 {@code null}
     */
    public record SalaryDistribution(int sampleCount, long missingCount,
                                     Double p50, Double p90, String reason) {
    }

    /**
     * 分布汇总。
     *
     * @param salary     薪资分位
     * @param education  学历分布（按枚举声明顺序，只含有数据的桶）
     * @param experience 经验分布（同上）
     */
    public record DistributionSummary(SalaryDistribution salary,
                                      List<Bucket> education,
                                      List<Bucket> experience) {

        public DistributionSummary {
            education = List.copyOf(education);
            experience = List.copyOf(experience);
        }
    }

    /**
     * 汇总三类分布。
     *
     * @throws BusinessException 40001：筛选条件为空
     */
    public DistributionSummary summarize(MetricFilter filter) {
        if (filter == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "筛选条件不能为空：时间窗必填（AC-13）");
        }
        MetricQueryRepository.DistributionData data = repository.loadDistribution(filter);
        return new DistributionSummary(salaryOf(data), educationOf(data.education()),
                experienceOf(data.experience()));
    }

    private static SalaryDistribution salaryOf(MetricQueryRepository.DistributionData data) {
        List<Integer> samples = new ArrayList<>(data.monthlySalaries());
        if (samples.isEmpty()) {
            return new SalaryDistribution(0, data.missingSalaryCount(), null, null,
                    REASON_NO_SALARY_SAMPLE);
        }
        samples.sort(Integer::compareTo);
        return new SalaryDistribution(samples.size(), data.missingSalaryCount(),
                nearestRank(samples, 0.50), nearestRank(samples, 0.90), null);
    }

    /**
     * 最近秩分位：第 {@code ceil(p × n)} 个（1 起）样本值。
     *
     * <p>不插值：插值法有多种变体，同一批数据能算出不同结果，而界面只有一个数字。
     */
    private static double nearestRank(List<Integer> sorted, double percentile) {
        int n = sorted.size();
        int rank = (int) Math.ceil(percentile * n);
        int index = Math.min(Math.max(rank, 1), n) - 1;
        return sorted.get(index);
    }

    private static List<Bucket> educationOf(Map<EducationLevel, Long> counts) {
        List<Bucket> buckets = new ArrayList<>();
        for (EducationLevel level : EducationLevel.values()) {
            Long count = counts.get(level);
            if (count != null && count > 0) {
                buckets.add(new Bucket(level.code(), count));
            }
        }
        return buckets;
    }

    private static List<Bucket> experienceOf(Map<ExperienceLevel, Long> counts) {
        List<Bucket> buckets = new ArrayList<>();
        for (ExperienceLevel level : ExperienceLevel.values()) {
            Long count = counts.get(level);
            if (count != null && count > 0) {
                buckets.add(new Bucket(level.code(), count));
            }
        }
        return buckets;
    }
}
