package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 薪资 / 学历 / 经验分布（tasks 3.3.9；SCN-03、REQ-12、AC-15、DC-07）。
 *
 * <p>判据：
 * <ol>
 *   <li><b>三类分布齐备</b>——需求量之外，汇总还要给薪资、学历、经验；</li>
 *   <li><b>「未标注」与「不限」是两个独立桶</b>——DC-07 规定缺失要能表达，
 *       把「未标注」并进「不限」会让「不限学历」的岗位凭空变多，而这两个含义相反
 *       （一个是企业没要求，一个是平台没提供）；</li>
 *   <li><b>薪资取分位数而非均值</b>——均值会被少数高薪岗位拉高，P50 才回答
 *       「一半岗位低于多少」；</li>
 *   <li><b>缺失值不进任何桶</b>——薪资为空的帖子不计入分位样本，单列缺失数。</li>
 * </ol>
 */
class DistributionSummaryServiceTest {

    private static final MonthPeriod FROM = MonthPeriod.of(2026, 7);
    private static final MonthPeriod TO = MonthPeriod.of(2026, 9);

    private InMemoryMetricQueryRepository repository;
    private DistributionSummaryService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMetricQueryRepository();
        service = new DistributionSummaryService(repository);
    }

    private static MetricFilter filter() {
        return MetricFilter.within(FROM, TO);
    }

    @Nested
    @DisplayName("学历与经验分布")
    class CategoryDistribution {

        @Test
        @DisplayName("「未标注」与「不限」各占一桶，不被合并")
        void unmarkedIsSeparateFromUnlimited() {
            Map<EducationLevel, Long> education = new LinkedHashMap<>();
            education.put(EducationLevel.UNLIMITED, 50L);
            education.put(EducationLevel.BACHELOR, 30L);
            education.put(EducationLevel.UNMARKED, 20L);
            repository.withDistribution(new MetricQueryRepository.DistributionData(
                    List.of(), education, Map.of(), 0L));

            DistributionSummaryService.DistributionSummary summary = service.summarize(filter());

            assertThat(summary.education()).extracting(DistributionSummaryService.Bucket::label)
                    .contains("不限", "未标注", "本科");
            assertThat(summary.education())
                    .filteredOn(b -> b.label().equals("不限"))
                    .extracting(DistributionSummaryService.Bucket::count)
                    .containsExactly(50L);
            assertThat(summary.education())
                    .filteredOn(b -> b.label().equals("未标注"))
                    .extracting(DistributionSummaryService.Bucket::count)
                    .containsExactly(20L);
        }

        @Test
        @DisplayName("经验分布同样保留「未标注」独立桶，且按枚举顺序输出")
        void experienceKeepsUnmarked() {
            Map<ExperienceLevel, Long> experience = new LinkedHashMap<>();
            experience.put(ExperienceLevel.UNMARKED, 7L);
            experience.put(ExperienceLevel.ONE_TO_THREE_YEARS, 40L);
            repository.withDistribution(new MetricQueryRepository.DistributionData(
                    List.of(), Map.of(), experience, 0L));

            DistributionSummaryService.DistributionSummary summary = service.summarize(filter());

            assertThat(summary.experience()).extracting(DistributionSummaryService.Bucket::label)
                    .containsExactly("1–3 年", "未标注");
        }
    }

    @Nested
    @DisplayName("薪资分位数")
    class SalaryQuantiles {

        @Test
        @DisplayName("P50/P90 取最近秩，不等同于均值")
        void quantilesAreNotMean() {
            repository.withDistribution(new MetricQueryRepository.DistributionData(
                    List.of(10_000, 20_000, 30_000, 40_000), Map.of(), Map.of(), 0L));

            DistributionSummaryService.DistributionSummary summary = service.summarize(filter());

            assertThat(summary.salary().sampleCount()).isEqualTo(4);
            assertThat(summary.salary().p50()).isEqualTo(20_000.0);
            assertThat(summary.salary().p90()).isEqualTo(40_000.0);
            assertThat(summary.salary().p50())
                    .as("均值 25000 会高估「一半岗位低于多少」")
                    .isNotEqualTo(25_000.0);
        }

        @Test
        @DisplayName("薪资缺失不进分位样本，单列缺失数")
        void missingSalaryExcludedFromQuantiles() {
            repository.withDistribution(new MetricQueryRepository.DistributionData(
                    List.of(20_000, 40_000), Map.of(), Map.of(), 5L));

            DistributionSummaryService.DistributionSummary summary = service.summarize(filter());

            assertThat(summary.salary().sampleCount()).isEqualTo(2);
            assertThat(summary.salary().missingCount()).isEqualTo(5);
            assertThat(summary.salary().p50()).isEqualTo(20_000.0);
        }

        @Test
        @DisplayName("无薪资样本时不可计算并给原因，不落 0")
        void noSamplesIsUncomputable() {
            repository.withDistribution(new MetricQueryRepository.DistributionData(
                    List.of(), Map.of(), Map.of(), 3L));

            DistributionSummaryService.DistributionSummary summary = service.summarize(filter());

            assertThat(summary.salary().p50()).isNull();
            assertThat(summary.salary().p90()).isNull();
            assertThat(summary.salary().reason()).isNotBlank();
        }
    }

    @Nested
    @DisplayName("入口守卫")
    class Guards {

        @Test
        @DisplayName("筛选条件为空 40001")
        void rejectsNullFilter() {
            assertThatThrownBy(() -> service.summarize(null))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }
    }
}
