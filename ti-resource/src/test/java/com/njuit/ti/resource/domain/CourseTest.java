package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.CourseStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.13：名称唯一、学分/学时 &gt; 0、状态三值。
 *
 * <p>学分用 {@link BigDecimal} 而非 {@code double}：{@code DECIMAL(4,1)} 的语义是十进制定点，
 * 用二进制浮点会出现 {@code 2.5 + 0.1 = 2.6000000000000001} 这类误差，而学分是要参与
 * 「总学分是否达标」这类比较的。
 *
 * <p>状态**只有三个合法值**，不实现 {@code canTransitTo()}——课程状态流转规则（在用 ↔ 停开 ↔ 拟新增）
 * 在上游 spec / plan 中均未定义，spec B.7 只说明「拟新增由课程更新建议产生」。没有转移表就写
 * 流转判定，等于编造业务规则。
 */
@DisplayName("2.2.13 课程（spec B.7）")
class CourseTest {

    @Test
    @DisplayName("名称非空")
    void nameMustNotBeBlank() {
        assertThatThrownBy(() -> new Course(1L, "  ", "软件工程",
                new BigDecimal("3.0"), 48, CourseStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("适用专业非空")
    void majorMustNotBeBlank() {
        assertThatThrownBy(() -> new Course(1L, "Java 程序设计", " ",
                new BigDecimal("3.0"), 48, CourseStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("学分必须 > 0（ck_35）")
    void creditMustBePositive() {
        assertThatThrownBy(() -> new Course(1L, "Java 程序设计", "软件工程",
                BigDecimal.ZERO, 48, CourseStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Course(1L, "Java 程序设计", "软件工程",
                new BigDecimal("-1.0"), 48, CourseStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new Course(1L, "Java 程序设计", "软件工程",
                new BigDecimal("2.5"), 48, CourseStatus.ACTIVE).credit())
                .isEqualByComparingTo("2.5");
    }

    @Test
    @DisplayName("学时必须 > 0（ck_36）")
    void hoursMustBePositive() {
        assertThatThrownBy(() -> new Course(1L, "Java 程序设计", "软件工程",
                new BigDecimal("3.0"), 0, CourseStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("状态恰 3 值（ck_37）")
    void statusHasThreeValues() {
        assertThat(Arrays.stream(CourseStatus.values()).map(CourseStatus::code).toList())
                .containsExactly("在用", "停开", "拟新增");
    }

    @Test
    @DisplayName("软删腾名：后缀带 id，同一课名删两次得到的名字不同（否则第二次仍撞 uk_course_name）")
    void tombstoneNameFreesTheOldName() {
        assertThat(Course.tombstoneName("Java 程序设计", 9)).isEqualTo("Java 程序设计（已删除#9）");
        // 两个人删了同名课程，各留一条已删行——名字必须互不相同，否则第二行撞 (name,1)
        assertThat(Course.tombstoneName("Java 程序设计", 9))
                .isNotEqualTo(Course.tombstoneName("Java 程序设计", 11));
    }

    @Test
    @DisplayName("软删腾名：VARCHAR(120) 装不下时截断原名、后缀完整（按码点，不从 emoji 中间切开）")
    void tombstoneNameFitsColumn() {
        String longName = "课".repeat(118);
        String tombstone = Course.tombstoneName(longName, 12345);

        // 列宽是 120 个字符：超了会被 MySQL 拒（1406 Data too long），删除就变成 50000
        assertThat(tombstone.codePointCount(0, tombstone.length())).isLessThanOrEqualTo(120);
        assertThat(tombstone).endsWith("（已删除#12345）");
        assertThat(tombstone).startsWith("课");

        // 4 字节字符（emoji）按 String.length() 算 2 个，按码点算 1 个：
        // 用 length() 截断会把代理对从中间切开，存进库变成乱码
        String emojiName = "😀".repeat(118);
        String emojiTombstone = Course.tombstoneName(emojiName, 1);
        assertThat(emojiTombstone.codePointCount(0, emojiTombstone.length())).isLessThanOrEqualTo(120);
        assertThat(emojiTombstone).doesNotContain("\uFFFD");
        assertThat(Character.isHighSurrogate(emojiTombstone.charAt(emojiTombstone.length() - 1))).isFalse();
    }
}
