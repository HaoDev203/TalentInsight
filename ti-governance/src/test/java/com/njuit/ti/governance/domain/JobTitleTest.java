package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.NormalizeMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.5：{@code rawName} 原样保留不可改写、{@code stdPositionId} 为空即未归一、
 * 归一方式/操作人/时间三者同为空或同有值。
 *
 * <p>三条留痕字段的原子性在数据库层由 {@code ck_jt_13} 守住（db-design §6.2.1）；
 * 领域模型必须在**构造/转移期**就拒绝「只有方式没有操作人」这类半条留痕，
 * 否则要等一次 INSERT 失败才发现，且失败点离错误来源很远。
 */
@DisplayName("2.2.5 企业职位（spec B.3 · BI-04）")
class JobTitleTest {

    private static final LocalDateTime NORMALIZED_AT = LocalDateTime.of(2026, 11, 30, 8, 0);

    @Test
    @DisplayName("rawName 原样保留，改写被拒")
    void rawNameIsImmutable() {
        JobTitle jobTitle = new JobTitle(1L, "Java 开发工程师（急聘）", 100L);

        assertThat(jobTitle.rawName()).isEqualTo("Java 开发工程师（急聘）");
        assertThatThrownBy(() -> jobTitle.rename("Java 开发工程师"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(jobTitle.rawName()).isEqualTo("Java 开发工程师（急聘）");
    }

    @Test
    @DisplayName("stdPositionId 为空即未归一（ck_jt_12 的上游语义）")
    void nullStdPositionMeansNotNormalized() {
        JobTitle jobTitle = new JobTitle(1L, "Java 开发", 100L);

        assertThat(jobTitle.stdPositionId()).isNull();
        assertThat(jobTitle.isNormalized()).isFalse();
    }

    @Test
    @DisplayName("归一留痕三列同为空或同有值（ck_jt_13）：只填其一被拒")
    void normalizeTraceIsAtomic() {
        JobTitle jobTitle = new JobTitle(1L, "Java 开发", 100L);

        // 有目标岗位，却没有方式/操作人/时间 → 半条留痕，拒绝
        assertThatThrownBy(() -> jobTitle.normalizeTo(200L, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        // 有方式和操作人，却缺时间 → 同样拒绝
        assertThatThrownBy(() -> jobTitle.normalizeTo(200L, NormalizeMode.MANUAL, 9L, null))
                .isInstanceOf(IllegalArgumentException.class);

        jobTitle.normalizeTo(200L, NormalizeMode.MANUAL, 9L, NORMALIZED_AT);
        assertThat(jobTitle.stdPositionId()).isEqualTo(200L);
        assertThat(jobTitle.normalizeMode()).isEqualTo(NormalizeMode.MANUAL);
        assertThat(jobTitle.normalizedBy()).isEqualTo(9L);
        assertThat(jobTitle.normalizedAt()).isEqualTo(NORMALIZED_AT);
        assertThat(jobTitle.isNormalized()).isTrue();
    }

    @Test
    @DisplayName("归一方式恰 2 值（ck_jt_12）")
    void normalizeModeHasTwoValues() {
        assertThat(Arrays.stream(NormalizeMode.values()).map(NormalizeMode::code).toList())
                .containsExactly("系统建议采纳", "人工指定");
    }
}
