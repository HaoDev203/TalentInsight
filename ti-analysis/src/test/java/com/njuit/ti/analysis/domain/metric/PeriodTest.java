package com.njuit.ti.analysis.domain.metric;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 2.1.9 计数单位与月份值对象测试。
 *
 * <p>依据：{@code spec.md} MET-01（:352）「折线时间粒度：选季度则按天、选年度则按月」；
 * {@code plan.md} :1305 OI-10「接口已按 posts/positions/demands 区分返回」；
 * {@code spec.md} :810 OI-10 建议口径「计数单位取发布帖」。</p>
 */
class PeriodTest {

    @Test
    @DisplayName("MonthPeriod 只接受 YYYY-MM，非法月份与格式被拒")
    void monthPeriodRejectsInvalidInput() {
        assertThatThrownBy(() -> MonthPeriod.parse("2026-13")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MonthPeriod.parse("2026-00")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MonthPeriod.parse("26-07")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MonthPeriod.parse("2026/07")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MonthPeriod.parse("2026-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MonthPeriod.parse(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("月份起止日期与该月天数精确")
    void monthStartEndAndDayCount() {
        MonthPeriod period = MonthPeriod.parse("2026-07");
        assertThat(period.startDate()).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(period.endDate()).isEqualTo(LocalDate.of(2026, 7, 31));
        assertThat(period.days()).hasSize(31);
        assertThat(period.text()).isEqualTo("2026-07");
    }

    @Test
    @DisplayName("平年 2 月 28 天、闰年 29 天（按日历推导，不写死）")
    void februaryLengthFollowsCalendar() {
        assertThat(MonthPeriod.parse("2026-02").days()).hasSize(28);
        assertThat(MonthPeriod.parse("2028-02").days()).hasSize(29);
    }

    @Test
    @DisplayName("选年度 → 拆 12 个月")
    void yearGranularityExpandsToTwelveMonths() {
        List<MonthPeriod> months = MonthPeriod.parse("2026-07").expandBy(TimeGranularity.YEAR);
        assertThat(months).hasSize(12);
        assertThat(months.get(0).text()).isEqualTo("2026-01");
        assertThat(months.get(11).text()).isEqualTo("2026-12");
    }

    @Test
    @DisplayName("选季度 → 拆 3 个月（按天展开共 92 天）")
    void quarterGranularityExpandsToThreeMonths() {
        List<MonthPeriod> months = MonthPeriod.parse("2026-07").expandBy(TimeGranularity.QUARTER);
        assertThat(months).extracting(MonthPeriod::text)
                .containsExactly("2026-07", "2026-08", "2026-09");
        assertThat(months.stream().mapToInt(m -> m.days().size()).sum()).isEqualTo(31 + 31 + 30);
    }

    @Test
    @DisplayName("跨年边界：1 月属 Q1，12 月属 Q4")
    void quarterBoundaries() {
        assertThat(MonthPeriod.parse("2026-01").expandBy(TimeGranularity.QUARTER))
                .extracting(MonthPeriod::text)
                .containsExactly("2026-01", "2026-02", "2026-03");
        assertThat(MonthPeriod.parse("2026-12").expandBy(TimeGranularity.QUARTER))
                .extracting(MonthPeriod::text)
                .containsExactly("2026-10", "2026-11", "2026-12");
    }

    @Test
    @DisplayName("CountUnit 恰 3 值：posts / positions / demands")
    void countUnitHasThreeValues() {
        assertThat(Arrays.stream(CountUnit.values()).map(CountUnit::code).toList())
                .containsExactly("posts", "positions", "demands");
    }

    @Test
    @DisplayName("TimeGranularity 恰 2 值：季度 / 年度")
    void timeGranularityHasTwoValues() {
        assertThat(Arrays.stream(TimeGranularity.values()).map(TimeGranularity::code).toList())
                .containsExactly("季度", "年度");
    }
}
