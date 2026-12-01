package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.11：名称全库唯一（大小写/全半角归一）、映射目标只能是课程类型（DC-06 方向不可反转）、
 * {@code mappedToId} 为空即未映射。
 *
 * <p>DC-06 的方向性有两个方向都要拒：课程标签不能去映射外部标签（反向），
 * 外部标签也不能映射外部标签（同类）。只测「反向被拒」会漏掉后者。
 *
 * <p>两层结构（{@code tagType} + {@code tagDimension}）分别建模，不合并成一个字段——
 * 这是 D-18 与 BI-05 的落点，合并后「课程锚点」与「技能/工具/工程能力」就再也分不开了。
 */
@DisplayName("2.2.11 技能标签（spec B.6 · BI-10 · DC-06）")
class SkillTagTest {

    private static final LocalDateTime CONFIRMED_AT = LocalDateTime.of(2026, 11, 30, 8, 0);

    @Test
    @DisplayName("名称归一：全半角与大小写差异视为同名")
    void nameNormalizationTreatsFullWidthAsSame() {
        assertThat(SkillTag.normalizeName("Java"))
                .isEqualTo(SkillTag.normalizeName("ＪＡＶＡ"));
    }

    @Test
    @DisplayName("名称非空")
    void nameMustNotBeBlank() {
        assertThatThrownBy(() -> new SkillTag(1L, "  ", TagType.EXTERNAL,
                TagDimension.SKILL, TagCreatedSource.EXTRACTED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("映射只允许 外部标签 → 课程标签；反向与同类均被拒（DC-06）")
    void mappingDirectionIsIrreversible() {
        SkillTag external = externalTag(1L, "大模型应用");
        SkillTag course = courseTag(2L, "Java 基础");

        external.mapTo(course, 9L, CONFIRMED_AT);
        assertThat(external.mappedToId()).isEqualTo(2L);
        assertThat(external.isMapped()).isTrue();

        // 反向：课程 → 外部
        assertThatThrownBy(() -> courseTag(3L, "数据结构").mapTo(external, 9L, CONFIRMED_AT))
                .isInstanceOf(IllegalArgumentException.class);
        // 同类：外部 → 外部
        assertThatThrownBy(() -> externalTag(4L, "K8s").mapTo(externalTag(5L, "Docker"), 9L, CONFIRMED_AT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("mappedToId 为空即未映射（计入紧缺，BI-10）")
    void nullMappedToMeansUnmapped() {
        SkillTag external = externalTag(1L, "K8s");

        assertThat(external.mappedToId()).isNull();
        assertThat(external.isMapped()).isFalse();
    }

    @Test
    @DisplayName("两层结构分别建模：tagType 与 tagDimension 互不替代")
    void tagTypeAndDimensionAreSeparateFields() {
        SkillTag tag = new SkillTag(1L, "Docker", TagType.EXTERNAL,
                TagDimension.TOOL, TagCreatedSource.EXTRACTED);

        assertThat(tag.tagType()).isEqualTo(TagType.EXTERNAL);
        assertThat(tag.tagDimension()).isEqualTo(TagDimension.TOOL);
        // 维度是单值（CK-31），不是集合
        assertThat(Arrays.stream(TagDimension.values()).map(TagDimension::code).toList())
                .containsExactly("技能", "工具", "工程能力");
    }

    @Test
    @DisplayName("创建来源恰 3 值（ck_tag_30）")
    void createdSourceHasThreeValues() {
        assertThat(Arrays.stream(TagCreatedSource.values()).map(TagCreatedSource::code).toList())
                .containsExactly("课程维护", "抽取产生", "人工新建");
    }

    private static SkillTag externalTag(Long id, String name) {
        return new SkillTag(id, name, TagType.EXTERNAL, TagDimension.SKILL, TagCreatedSource.EXTRACTED);
    }

    private static SkillTag courseTag(Long id, String name) {
        return new SkillTag(id, name, TagType.COURSE, TagDimension.SKILL, TagCreatedSource.COURSE_MAINTAINED);
    }
}
