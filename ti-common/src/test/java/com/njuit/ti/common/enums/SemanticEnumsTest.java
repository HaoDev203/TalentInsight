package com.njuit.ti.common.enums;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 2.1.3 语义枚举测试。
 *
 * <p>期望值全部硬编码抄自上游，不引用被测枚举的常量集合，避免「自己抄自己」的自证通过：</p>
 * <ul>
 *   <li>{@code spec.md} 附录 B.8「枚举与约束汇总」:1248-1251；</li>
 *   <li>{@code db-design.md} §8.1 / §8.2 的 CHECK 值域（CK-18 三态、CK-31 分类维度单值）；</li>
 *   <li>{@code spec.md} :87 术语表「产业分类」三值、:759 AS-06「不设其他类」。</li>
 * </ul>
 *
 * <p>2.1.4 判据「无兜底值」也在此断言：枚举里出现 OTHER / UNKNOWN 会把「未判定」伪装成已判定
 * （spec D-35、BI-12）。</p>
 */
class SemanticEnumsTest {

    @Test
    @DisplayName("SkillExtractState 恰 3 值：未抽取 / 已抽取 / 无可抽取内容")
    void skillExtractStateHasExactlyThreeValues() {
        assertThat(codes(SkillExtractState.values(), SkillExtractState::code))
                .containsExactly("未抽取", "已抽取", "无可抽取内容");
    }

    @Test
    @DisplayName("SkillExtractState 三态不可合并：无可抽取内容 ≠ 已抽取、≠ 未抽取")
    void skillExtractStatesAreNotMappable() {
        // BI-09：JD 过短确实没有技术词，与「服务挂了」是两件事；三态各自独立，不能靠 code 互转
        assertThat(SkillExtractState.NO_CONTENT.code())
                .isNotEqualTo(SkillExtractState.EXTRACTED.code())
                .isNotEqualTo(SkillExtractState.NOT_EXTRACTED.code());
        assertThat(Arrays.stream(SkillExtractState.values()).map(SkillExtractState::code).distinct().count())
                .isEqualTo(3);
    }

    @Test
    @DisplayName("TagType 两层：课程技能标签 / 外部技能标签")
    void tagTypeHasTwoLayers() {
        assertThat(codes(TagType.values(), TagType::code))
                .containsExactly("课程技能标签", "外部技能标签");
    }

    @Test
    @DisplayName("TagDimension 单值三值：技能 / 工具 / 工程能力")
    void tagDimensionIsSingleValuedWithThreeValues() {
        assertThat(codes(TagDimension.values(), TagDimension::code))
                .containsExactly("技能", "工具", "工程能力");
    }

    @Test
    @DisplayName("PositionCategory 三分类：软件研发 / 数据与 AI / 测试运维")
    void positionCategoryHasThreeCategories() {
        assertThat(codes(PositionCategory.values(), PositionCategory::code))
                .containsExactly("软件研发", "数据与 AI", "测试运维");
    }

    @Test
    @DisplayName("2.1.4 判据：四枚举均无 OTHER / UNKNOWN 兜底值")
    void noFallbackValues() {
        assertThat(names(SkillExtractState.values())).doesNotContain("OTHER", "UNKNOWN", "UNRECOGNIZED", "UNDEFINED");
        assertThat(names(TagType.values())).doesNotContain("OTHER", "UNKNOWN", "UNRECOGNIZED", "UNDEFINED");
        assertThat(names(TagDimension.values())).doesNotContain("OTHER", "UNKNOWN", "UNRECOGNIZED", "UNDEFINED");
        assertThat(names(PositionCategory.values())).doesNotContain("OTHER", "UNKNOWN", "UNRECOGNIZED", "UNDEFINED");
    }

    private static <E extends Enum<E>> List<String> codes(E[] values, Function<E, String> accessor) {
        return Arrays.stream(values).map(accessor).toList();
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
