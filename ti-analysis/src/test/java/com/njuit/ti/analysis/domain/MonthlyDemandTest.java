package com.njuit.ti.analysis.domain;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.common.enums.HeadcountState;
import com.njuit.ti.common.enums.ValidityState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.9：唯一键 {@code (企业, 标准岗位, 月份)}、{@code validPostCount ≥ 1}、
 * 人数全缺时记「不可计算」不记 0。
 *
 * <p>人数与状态的联动由 {@code ck_mth_22} 守住：{@code headcount IS NULL} **当且仅当**
 * {@code headcount_state = '不可计算'}。只判其一都会漏——只判 null 会让「0 人」与
 * 「没算出来」混为一谈，只判状态会让「不可计算却有数」通过。
 *
 * <p>注意 {@code headcount_state} 是**两值**（已计算 / 不可计算），不是三态：
 * 「未标注」不是它的取值，人数缺失靠 {@code headcount = NULL} 表达。
 */
@DisplayName("2.2.9 月度需求（spec B.5 · BI-03）")
class MonthlyDemandTest {

    private static final LocalDateTime COMPUTED_AT = LocalDateTime.of(2026, 11, 30, 2, 0);

    @Test
    @DisplayName("唯一键由 (企业, 标准岗位, 月份) 组成")
    void uniqueKeyIsEnterprisePositionMonth() {
        MonthlyDemand demand = demand(null, HeadcountState.NOT_COMPUTABLE, 3);

        assertThat(demand.uniqueKey()).isEqualTo("100|200|2026-11");
    }

    @Test
    @DisplayName("validPostCount ≥ 1（ck_mth_24）")
    void validPostCountAtLeastOne() {
        assertThatThrownBy(() -> demand(null, HeadcountState.NOT_COMPUTABLE, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(demand(5, HeadcountState.CALCULATED, 1).validPostCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("人数与状态联动：null ⇔ 不可计算（ck_mth_22）")
    void headcountNullIffNotComputable() {
        // 合法：null + 不可计算
        assertThat(demand(null, HeadcountState.NOT_COMPUTABLE, 3).headcount()).isNull();
        // 非法：null + 已计算
        assertThatThrownBy(() -> demand(null, HeadcountState.CALCULATED, 3))
                .isInstanceOf(IllegalArgumentException.class);
        // 非法：有数 + 不可计算
        assertThatThrownBy(() -> demand(5, HeadcountState.NOT_COMPUTABLE, 3))
                .isInstanceOf(IllegalArgumentException.class);
        // 非法：0 人（≥1 或「不可计算」，不得记 0）
        assertThatThrownBy(() -> demand(0, HeadcountState.CALCULATED, 3))
                .isInstanceOf(IllegalArgumentException.class);
        // 合法：有数 + 已计算
        assertThat(demand(5, HeadcountState.CALCULATED, 3).headcount()).isEqualTo(5);
    }

    @Test
    @DisplayName("headcountState 恰 2 值（ck_mth_23）")
    void headcountStateHasTwoValues() {
        assertThat(Arrays.stream(HeadcountState.values()).map(HeadcountState::code).toList())
                .containsExactly("已计算", "不可计算");
    }

    @Test
    @DisplayName("validityState 恰 3 值，未指定时默认「未判定」（ck_mth_25、OI-07）")
    void validityStateHasThreeValuesAndDefaultsToUndetermined() {
        assertThat(Arrays.stream(ValidityState.values()).map(ValidityState::code).toList())
                .containsExactly("有效期内", "已过期", "未判定");

        MonthlyDemand demand = new MonthlyDemand(1L, 100L, 200L, MonthPeriod.of(2026, 11),
                null, HeadcountState.NOT_COMPUTABLE, 3, null, null, COMPUTED_AT);
        assertThat(demand.validityState()).isEqualTo(ValidityState.UNDETERMINED);
    }

    private static MonthlyDemand demand(Integer headcount, HeadcountState state, int validPostCount) {
        return new MonthlyDemand(1L, 100L, 200L, MonthPeriod.of(2026, 11),
                headcount, state, validPostCount, ValidityState.UNDETERMINED, "B-20261130", COMPUTED_AT);
    }
}
