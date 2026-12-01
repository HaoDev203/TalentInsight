package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.TagType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.15：{@code (courseId, code)} 唯一、{@code code} 形如 {@code KP-GE-01}、
 * 关联标签必须为课程标签、未关联标签时覆盖率分母不含它（DC-10）。
 *
 * <p>编码正则 {@code ^KP-[A-Z]{2,6}-\d{2}$} 的依据：db-design §8.2 只给了
 * 「{@code KP-} + 院系/课程缩写 + {@code NN}」而未定缩写长度，经裁决取 2~6 位大写字母，
 * 可覆盖 GE / CS / AI 及更长缩写；序号固定 2 位。
 *
 * <p>「未关联标签」必须是**独立状态**而不是「空集合」：DC-10 要求这类技能点不计入
 * 覆盖率分母，若与「有关联但被清空」共用同一个空列表，统计时就无法区分
 * 「尚未维护」与「维护后删光」，分母会随维护进度抖动。
 */
@DisplayName("2.2.15 知识技能点（spec B.7 · DC-10）")
class KnowledgePointTest {

    @Test
    @DisplayName("code 必须匹配 ^KP-[A-Z]{2,6}-\\d{2}$")
    void codeMustMatchPattern() {
        assertThat(kp("KP-GE-01").code()).isEqualTo("KP-GE-01");
        assertThat(kp("KP-CS-12").code()).isEqualTo("KP-CS-12");
        // 非法：小写、无序号、序号 1 位、缩写超长
        assertThatThrownBy(() -> kp("kp-GE-01")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> kp("KP-GE")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> kp("KP-GE-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> kp("KP-ABCDEFG-01")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("唯一键由 (courseId, code) 组成（UK-14）")
    void uniqueKeyIsCourseAndCode() {
        assertThat(kp("KP-GE-01").uniqueKey()).isEqualTo("300|KP-GE-01");
    }

    @Test
    @DisplayName("关联标签必须是课程技能标签（DC-06 同理）")
    void tagsMustBeCourseTags() {
        KnowledgePoint tagged = new KnowledgePoint(1L, 300L, "KP-GE-01", "集合与映射",
                List.of(new SkillTagRef(10L, TagType.COURSE)));
        assertThat(tagged.isTagged()).isTrue();

        assertThatThrownBy(() -> new KnowledgePoint(1L, 300L, "KP-GE-01", "集合与映射",
                List.of(new SkillTagRef(11L, TagType.EXTERNAL))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("未关联标签是独立状态，且不计入覆盖率分母（DC-10）")
    void untaggedIsDistinctStateAndNotCounted() {
        KnowledgePoint untagged = kp("KP-GE-01");

        assertThat(untagged.isTagged()).isFalse();
        assertThat(untagged.coverageEligible()).isFalse();
        assertThat(untagged.skillTags()).isEmpty();
        // 与「有关联」可区分
        KnowledgePoint tagged = new KnowledgePoint(1L, 300L, "KP-GE-01", "集合与映射",
                List.of(new SkillTagRef(10L, TagType.COURSE)));
        assertThat(tagged.coverageEligible()).isTrue();
    }

    @Test
    @DisplayName("名称非空")
    void nameMustNotBeBlank() {
        assertThatThrownBy(() -> new KnowledgePoint(1L, 300L, "KP-GE-01", " ",
                List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static KnowledgePoint kp(String code) {
        return new KnowledgePoint(1L, 300L, code, "集合与映射", List.of());
    }
}
