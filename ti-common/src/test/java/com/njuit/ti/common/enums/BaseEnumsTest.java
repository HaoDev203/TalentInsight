package com.njuit.ti.common.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * tasks 2.1.1：基础枚举的取值集合、中文映射与 DB 存储值三者一致（spec 附录 B.8）。
 *
 * <p>期望值不从枚举自身读取，而是逐字抄自 {@code V1__init_schema.sql} 的
 * {@code ck_post_dict01 / ck_post_dict02 / ck_post_dict03}（另见 db-design §8.1、
 * spec B.8）。三处值域若与这里不一致，枚举写入数据库时会被 CHECK 直接拒绝，
 * 而编译期与只测 {@code values().length} 的单测都看不出来。
 *
 * <p>Q2 裁决（2026-11-28）：{@code code} 直接存中文字符串，中文映射与 DB
 * 存储值是同一个值，不设第二套英文码。
 */
@DisplayName("2.1.1 基础枚举（spec 附录 B.8 / db-design §8.1）")
class BaseEnumsTest {

    /** ck_post_dict01 / ck_ent_dict01 / ck_impt_dict01：三处值域相同。 */
    private static final List<String> SOURCE_CHANNEL_DB = List.of(
            "招聘平台公开信息", "行业资料", "统计公开数据", "采购人提供资料",
            "模板导入", "接口接入", "手工补录");

    /** ck_post_dict02：NOT NULL DEFAULT '未标注'（DB-CF-07）。 */
    private static final List<String> EDUCATION_DB = List.of(
            "不限", "大专", "本科", "硕士", "博士", "未标注");

    /** ck_post_dict03：区间用 U+2013 EN DASH，不是 hyphen-minus。 */
    private static final List<String> EXPERIENCE_DB = List.of(
            "不限", "1 年以下", "1\u20133 年", "3\u20135 年", "5 年以上", "未标注");

    @Test
    @DisplayName("SourceChannel 恰 7 值，code 逐一等于 ck_post_dict01")
    void sourceChannelCodesMatchDbCheck() {
        assertThat(SourceChannel.values()).hasSize(7);
        assertThat(codes(SourceChannel.values(), SourceChannel::code))
                .containsExactlyElementsOf(SOURCE_CHANNEL_DB);
    }

    @Test
    @DisplayName("EducationLevel 恰 6 值，code 逐一等于 ck_post_dict02")
    void educationCodesMatchDbCheck() {
        assertThat(EducationLevel.values()).hasSize(6);
        assertThat(codes(EducationLevel.values(), EducationLevel::code))
                .containsExactlyElementsOf(EDUCATION_DB);
    }

    @Test
    @DisplayName("ExperienceLevel 恰 6 值，code 逐一等于 ck_post_dict03")
    void experienceCodesMatchDbCheck() {
        assertThat(ExperienceLevel.values()).hasSize(6);
        assertThat(codes(ExperienceLevel.values(), ExperienceLevel::code))
                .containsExactlyElementsOf(EXPERIENCE_DB);
    }

    @Test
    @DisplayName("经验区间用 U+2013 en dash，与 ck_post_dict03 逐字一致")
    void experienceRangesUseEnDash() {
        assertThat(ExperienceLevel.ONE_TO_THREE_YEARS.code()).isEqualTo("1\u20133 年");
        assertThat(ExperienceLevel.THREE_TO_FIVE_YEARS.code()).isEqualTo("3\u20135 年");
        assertThat(codes(ExperienceLevel.values(), ExperienceLevel::code))
                .doesNotContain("1-3 年", "3-5 年");
    }

    @Test
    @DisplayName("code 是显式中文值，不依赖 ordinal() 或枚举名（2.1.2）")
    void codesAreExplicitNotOrdinal() {
        assertExplicit(SourceChannel.values(), SourceChannel::code, SourceChannel::name);
        assertExplicit(EducationLevel.values(), EducationLevel::code, EducationLevel::name);
        assertExplicit(ExperienceLevel.values(), ExperienceLevel::code, ExperienceLevel::name);
    }

    /**
     * 排版差异归一：连字符 / EN DASH / 全角连字符 / 波浪线、有无空格，都算同一个取值。
     *
     * <p><b>为什么这不是放宽校验</b>：真机导入实测发现，模板示例写 {@code 3-5年}、
     * 客户表写 {@code 5年以上}，而库里的存储值是 {@code 3–5 年} / {@code 5 年以上}
     * ——逐字比对会把它们全判「无法识别的经验取值」，整批行被逐行拒收，
     * 而界面上只显示「取值无法识别」，没人能看出差的是一个空格。
     * 这种差异是**排版噪声**，不是语义分歧，归一它不会引入错误数据。
     *
     * <p>同时钉住「不猜语义」：{@code 10年以上}、{@code 三年}、{@code 应届} 仍必须返回空，
     * 由 3.1.6 拒收——把「5 年以上」猜成「10 年以上」属数据判断，不是格式归一。
     */
    @Test
    @DisplayName("ExperienceLevel.of 归一排版差异（连字符/空格），但不猜语义")
    void experienceLookupNormalizesFormattingOnly() {
        assertThat(ExperienceLevel.of("5年以上")).contains(ExperienceLevel.OVER_FIVE_YEARS);
        assertThat(ExperienceLevel.of("5 年以上")).contains(ExperienceLevel.OVER_FIVE_YEARS);
        assertThat(ExperienceLevel.of("\u30005年以上\u3000"))
                .contains(ExperienceLevel.OVER_FIVE_YEARS);
        assertThat(ExperienceLevel.of("3-5年")).contains(ExperienceLevel.THREE_TO_FIVE_YEARS);
        assertThat(ExperienceLevel.of("3\u20135年")).contains(ExperienceLevel.THREE_TO_FIVE_YEARS);
        assertThat(ExperienceLevel.of("3 \u2013 5 年")).contains(ExperienceLevel.THREE_TO_FIVE_YEARS);
        assertThat(ExperienceLevel.of("3—5年")).contains(ExperienceLevel.THREE_TO_FIVE_YEARS);
        assertThat(ExperienceLevel.of("1~3年")).contains(ExperienceLevel.ONE_TO_THREE_YEARS);
        assertThat(ExperienceLevel.of("不限")).contains(ExperienceLevel.UNLIMITED);

        // 语义不同的写法一律不认（拒收而不是静默兜底成「未标注」）
        assertThat(ExperienceLevel.of("10年以上")).isEmpty();
        assertThat(ExperienceLevel.of("三年")).isEmpty();
        assertThat(ExperienceLevel.of("应届")).isEmpty();
        assertThat(ExperienceLevel.of("  ")).isEmpty();
        assertThat(ExperienceLevel.of(null)).isEmpty();
    }

    private static <E extends Enum<E>> List<String> codes(E[] values, Function<E, String> code) {
        return Arrays.stream(values).map(code).toList();
    }

    private static <E extends Enum<E>> void assertExplicit(
            E[] values, Function<E, String> code, Function<E, String> name) {
        for (E value : values) {
            assertThat(code.apply(value))
                    .isNotBlank()
                    .isNotEqualTo(name.apply(value))
                    .isNotEqualTo(String.valueOf(value.ordinal()));
        }
    }
}
