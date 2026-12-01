package com.njuit.ti.analysis.domain.metric;

import com.njuit.ti.common.enums.Track;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.10：MET-04 的赛道分布与目标企业占比（REQ-41 · AC-48 · BI-12）。
 *
 * <p><b>口径出处是 db-design §8.3 第 17 行，不是 D-35</b>：D-35 只把「是否 AI 协同类」定为
 * <b>标准岗位</b>级三态；赛道是 <b>企业</b>级属性（{@code ent_enterprise.track}），两者是同一套
 * 「NULL = 未判定」写法的两次应用，粒度不可互推——企业赛道不得由该企业下各岗位的判定结果投票聚合。
 *
 * <p><b>占比是一个数，不是四个</b>：spec :355 的「赛道属软件 / 数据 / 智能 / 云计算的企业数」
 * 用斜杠分隔，易读成四个独立占比；db-design :969 用 SQL 澄清——分子 {@code track IN (四类)}、
 * 分母 {@code track IS NOT NULL}。分母含「其他」（判过但不属四类），否则「其他」被隐藏、
 * 占比虚高（剔出后 928/928 = 100%，用例会钉住这一点）。
 *
 * <p><b>分布是六个数</b>：四类 + 其他 + 未判定。一个 {@link MetricValue} 只承载一个可展示数值，
 * 故分布走 {@code TrackBreakdown}，占比走 {@code MetricValue}——与 2.4.6 起「按可展示数值拆方法」一致。
 */
@DisplayName("2.4.10 MET-04 赛道分布与目标企业占比（REQ-41 · AC-48 · BI-12）")
class MetricCalculatorTrackTest {

    private final MetricCalculator calculator = new MetricCalculator();

    /**
     * AC-48/AC-57 的量级：已判定 1000 家（四类 928、其他 72），未判定 100 家，共 1100 家。
     */
    private static MetricCalculator.TrackCounts scenario() {
        Map<Track, Long> byTrack = new EnumMap<>(Track.class);
        byTrack.put(Track.SOFTWARE, 200L);
        byTrack.put(Track.DATA, 300L);
        byTrack.put(Track.INTELLIGENT, 100L);
        byTrack.put(Track.CLOUD, 328L);
        byTrack.put(Track.OTHER, 72L);
        return new MetricCalculator.TrackCounts(byTrack, 100, 1_100);
    }

    @Nested
    @DisplayName("赛道分布：六桶齐全、未判定单列、六桶之和等于企业总数")
    class TrackDistribution {

        @Test
        @DisplayName("只传存在的类，缺失的四类补 0——五类齐全才能对齐看板图例")
        void missingTracksFilledWithZero() {
            Map<Track, Long> byTrack = Map.of(Track.DATA, 27L);

            MetricCalculator.TrackBreakdown breakdown =
                    calculator.calcTrackDistribution(
                            new MetricCalculator.TrackCounts(byTrack, 3, 30));

            assertThat(breakdown.byTrack()).containsOnlyKeys(Track.values());
            assertThat(breakdown.countOf(Track.DATA)).isEqualTo(27);
            assertThat(breakdown.countOf(Track.SOFTWARE)).isZero();
            assertThat(breakdown.countOf(Track.OTHER)).isZero();
            assertThat(breakdown.undetermined()).isEqualTo(3);
        }

        @Test
        @DisplayName("AC-48：某企业 3 条数仓帖 → 该企业落在「数据」桶，计入分子")
        void dataWarehouseEnterpriseCountedInData() {
            MetricCalculator.TrackBreakdown breakdown = calculator.calcTrackDistribution(
                    new MetricCalculator.TrackCounts(Map.of(Track.DATA, 1L), 0, 1));

            assertThat(breakdown.countOf(Track.DATA)).isEqualTo(1);
            assertThat(calculator.calcTargetRate(
                    new MetricCalculator.TrackCounts(Map.of(Track.DATA, 1L), 0, 1)).value())
                    .isEqualTo(100.0);
        }

        @Test
        @DisplayName("正常场景：五类 + 未判定原样返回")
        void distributionKeepsEveryBucket() {
            MetricCalculator.TrackBreakdown breakdown = calculator.calcTrackDistribution(scenario());

            assertThat(breakdown.countOf(Track.SOFTWARE)).isEqualTo(200);
            assertThat(breakdown.countOf(Track.DATA)).isEqualTo(300);
            assertThat(breakdown.countOf(Track.INTELLIGENT)).isEqualTo(100);
            assertThat(breakdown.countOf(Track.CLOUD)).isEqualTo(328);
            assertThat(breakdown.countOf(Track.OTHER)).isEqualTo(72);
            assertThat(breakdown.undetermined()).isEqualTo(100);
        }

        @Test
        @DisplayName("六桶之和 ≠ 企业总数 → IAE（抓 SQL 漏算某一类或未判定重复计数）")
        void bucketsMustAddUpToTotal() {
            assertThatThrownBy(() -> new MetricCalculator.TrackCounts(
                    Map.of(Track.DATA, 27L), 3, 31))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("不一致");
        }

        @Test
        @DisplayName("拿 null 查未判定 → IAE：未判定不是赛道，必须走 undetermined()")
        void nullTrackRejected() {
            assertThatThrownBy(() -> calculator.calcTrackDistribution(scenario()).countOf(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("负数与 null 分桶 → IAE")
        void negativeOrNullBucketRejected() {
            assertThatThrownBy(() -> new MetricCalculator.TrackCounts(
                    Map.of(Track.DATA, -1L), 1, 0))
                    .isInstanceOf(IllegalArgumentException.class);

            Map<Track, Long> withNullValue = new HashMap<>();
            withNullValue.put(Track.DATA, null);
            assertThatThrownBy(() -> new MetricCalculator.TrackCounts(withNullValue, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("防御性复制：传入 Map 之后再改动，不影响已算出的分布")
        void inputMapIsCopied() {
            Map<Track, Long> mutable = new HashMap<>();
            mutable.put(Track.DATA, 10L);
            MetricCalculator.TrackCounts counts = new MetricCalculator.TrackCounts(mutable, 0, 10);

            mutable.put(Track.DATA, 999L);
            mutable.put(Track.SOFTWARE, 1L);

            assertThat(calculator.calcTrackDistribution(counts).countOf(Track.DATA)).isEqualTo(10);
            assertThat(calculator.calcTrackDistribution(counts).countOf(Track.SOFTWARE)).isZero();
        }
    }

    @Nested
    @DisplayName("目标企业占比：分子四类之和、分母 track IS NOT NULL（含「其他」）")
    class TargetRate {

        @Test
        @DisplayName("928 / 1000 = 92.8%（分母含「其他」72 家）")
        void targetRateIsNinetyTwoPointEight() {
            MetricValue value = calculator.calcTargetRate(scenario());

            assertThat(value.value()).isEqualTo(92.8);
            assertThat(value.delta()).isNull();
            assertThat(value.deltaType()).isNull();
            assertThat(value.reason()).isNull();
            assertThat(value.calculatorVersion()).isNotBlank();
        }

        @Test
        @DisplayName("未判定不进分母：不是 928/1100 = 84.36%（AC-48「既不计入分子也不计入分母」）")
        void undeterminedNotInDenominator() {
            assertThat(calculator.calcTargetRate(scenario()).value())
                    .isNotEqualTo(84.36);
        }

        @Test
        @DisplayName("「其他」留在分母：不是 928/928 = 100%（否则占比虚高）")
        void otherStaysInDenominator() {
            assertThat(calculator.calcTargetRate(scenario()).value())
                    .isNotEqualTo(100.0);
        }

        @Test
        @DisplayName("全部判成「其他」→ 0.0，是真实的 0%，不是不可计算")
        void allOtherIsRealZero() {
            MetricValue value = calculator.calcTargetRate(
                    new MetricCalculator.TrackCounts(Map.of(Track.OTHER, 40L), 0, 40));

            assertThat(value.value()).isEqualTo(0.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("有企业但赛道全未判定 → value=null +「赛道无已判定企业」")
        void allUndeterminedIsUncomputable() {
            MetricValue value = calculator.calcTargetRate(
                    new MetricCalculator.TrackCounts(Map.of(), 100, 100));

            assertThat(value.value()).isNull();
            assertThat(value.reason()).isNotBlank();
        }

        @Test
        @DisplayName("「全未判定」与「一个企业都没有」原因不同：前者查 T-04 判定是否跑，后者查数据是否到")
        void noEnterpriseDiffersFromAllUndetermined() {
            MetricValue none = calculator.calcTargetRate(
                    new MetricCalculator.TrackCounts(Map.of(), 0, 0));
            MetricValue undetermined = calculator.calcTargetRate(
                    new MetricCalculator.TrackCounts(Map.of(), 100, 100));

            assertThat(none.value()).isNull();
            assertThat(none.reason()).isNotEqualTo(undetermined.reason());
        }

        @Test
        @DisplayName("1/3 → 33.33（两位小数，不出现浮点尾噪）")
        void roundsToTwoDecimals() {
            Map<Track, Long> byTrack = new EnumMap<>(Track.class);
            byTrack.put(Track.SOFTWARE, 1L);
            byTrack.put(Track.OTHER, 2L);

            assertThat(calculator.calcTargetRate(
                    new MetricCalculator.TrackCounts(byTrack, 0, 3)).value())
                    .isEqualTo(33.33);
        }

        @Test
        @DisplayName("null 入参 → IAE（业务数据缺失不抛 NPE）")
        void nullCountsRejected() {
            assertThatThrownBy(() -> calculator.calcTrackDistribution(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcTargetRate(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
