package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.PositionCreatedSource;
import com.njuit.ti.common.enums.PositionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.3：名称唯一、分类三值、{@code isAiRelated} 三态、停用岗不参与排行。
 *
 * <p>三态是 D-35 的核心：{@code 是 / 否 / 未判定} 三者在类型层面就必须可区分。
 * 若用 {@code boolean}，未判定会被默认成「否」，MET-03 的分子当场偏低且无法察觉。
 */
@DisplayName("2.2.3 标准岗位（spec B.2 · D-35）")
class StandardPositionTest {

    @Test
    @DisplayName("名称非空")
    void nameMustNotBeBlank() {
        assertThatThrownBy(() -> new StandardPosition(1L, "  ", PositionCategory.SOFTWARE,
                Boolean.TRUE, PositionStatus.ACTIVE, PositionCreatedSource.SYSTEM_BASELINE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("岗位分类恰 4 值（ck_std_07，v3.19 起含「其他」兜底类）")
    void categoryHasFourValues() {
        assertThat(Arrays.stream(PositionCategory.values()).map(PositionCategory::code).toList())
                .containsExactly("软件研发", "数据与 AI", "测试运维", "其他");
    }

    @Test
    @DisplayName("isAiRelated 三态各自可构造且可区分（ck_std_08）")
    void aiRelatedIsTriState() {
        StandardPosition yes = position(Boolean.TRUE);
        StandardPosition no = position(Boolean.FALSE);
        StandardPosition unknown = position(null);

        assertThat(yes.aiRelated()).isTrue();
        assertThat(no.aiRelated()).isFalse();
        assertThat(unknown.aiRelated()).isNull();
        // 未判定不得被归一成 false：断言它是 null 且与 FALSE 不相等
        assertThat(unknown.aiRelated()).isNotEqualTo(Boolean.FALSE);
    }

    @Test
    @DisplayName("停用岗不参与排行")
    void disabledPositionIsNotRankable() {
        assertThat(new StandardPosition(1L, "Java 开发工程师", PositionCategory.SOFTWARE,
                Boolean.TRUE, PositionStatus.ACTIVE, PositionCreatedSource.SYSTEM_BASELINE)
                .isRankable()).isTrue();
        assertThat(new StandardPosition(2L, "Java 开发工程师", PositionCategory.SOFTWARE,
                Boolean.TRUE, PositionStatus.DISABLED, PositionCreatedSource.SYSTEM_BASELINE)
                .isRankable()).isFalse();
    }

    @Test
    @DisplayName("状态与来源枚举值域（ck_std_09 / ck_std_10）")
    void statusAndCreatedSourceValues() {
        assertThat(Arrays.stream(PositionStatus.values()).map(PositionStatus::code).toList())
                .containsExactly("启用", "停用");
        assertThat(Arrays.stream(PositionCreatedSource.values()).map(PositionCreatedSource::code).toList())
                .containsExactly("系统基线", "人工新建");
    }

    private static StandardPosition position(Boolean aiRelated) {
        return new StandardPosition(1L, "Java 开发工程师", PositionCategory.SOFTWARE,
                aiRelated, PositionStatus.ACTIVE, PositionCreatedSource.SYSTEM_BASELINE);
    }
}
