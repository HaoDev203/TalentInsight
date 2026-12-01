package com.njuit.ti.analysis.domain.gap;

import java.util.List;

/**
 * 供给侧课程覆盖快照（T-06 输入 {@code supply} 段；tasks 3.11.2、ai-prompts §6.2）。
 *
 * <p>数据源是只读视图 {@code v_course_skill_coverage}（`course` → `knowledge_point` → `skill_tag`
 * 三表投影，db-design §6.4）。视图随 `V3` 段建（1.3.11），故本类在 Phase 3 由测试替身构造，
 * 真实 MyBatis 适配器留 Phase 5——与 P-49 / 3.8 同一处理方式。
 *
 * <p><b>两个字段分别对应 T-06 的两条校验：</b>
 * {@code courses} 是第 2 条校验的允许集合（{@code partiallyCoveredCourses} 只能取自
 * {@code courses[].name}，越界逐个剔除）；{@code coveredTags} 用于构造提示词里的
 * 「已被覆盖的标签及对应课程名」，让模型知道哪些方向只是「覆盖一小部分」。
 *
 * @param courses     本校课程及各自的技能标签
 * @param coveredTags 已被课程覆盖的标签及承接课程名
 * @param dataVersion 数据版本（缓存键要素之一）
 */
public record SupplySnapshot(List<Course> courses, List<CoveredTag> coveredTags, String dataVersion) {

    public SupplySnapshot {
        courses = courses == null ? List.of() : List.copyOf(courses);
        coveredTags = coveredTags == null ? List.of() : List.copyOf(coveredTags);
        if (dataVersion == null || dataVersion.isBlank()) {
            throw new IllegalArgumentException("供给侧数据版本不能为空（缓存键须含数据版本）");
        }
    }

    /**
     * 一门课程及其技能标签。
     *
     * @param courseId 课程 id
     * @param code     课程编号（如 SE201）
     * @param name     课程名——T-06 第 2 条校验以它为比对键
     * @param tagIds   该课程经知识点承接的技能标签
     */
    public record Course(long courseId, String code, String name, List<Long> tagIds) {

        public Course {
            if (courseId <= 0) {
                throw new IllegalArgumentException("课程 id 必须为正：" + courseId);
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("课程名不能为空");
            }
            tagIds = tagIds == null ? List.of() : List.copyOf(tagIds);
        }
    }

    /**
     * 已被课程覆盖的标签。
     *
     * @param tagId       技能标签 id
     * @param name        标签名
     * @param courseNames 承接该标签的课程名（可能多门）
     */
    public record CoveredTag(long tagId, String name, List<String> courseNames) {

        public CoveredTag {
            if (tagId <= 0) {
                throw new IllegalArgumentException("标签 id 必须为正：" + tagId);
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("标签名不能为空");
            }
            courseNames = courseNames == null ? List.of() : List.copyOf(courseNames);
        }
    }

    /** 供给侧是否为空（课程或覆盖标签都为空）——AC-34「课程标签基线未维护」的判定依据。 */
    public boolean isEmpty() {
        return courses.isEmpty() && coveredTags.isEmpty();
    }

    /** 本校课程名集合。T-06 第 2 条校验的允许集合。 */
    public java.util.Set<String> courseNames() {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        courses.forEach(c -> names.add(c.name()));
        return java.util.Collections.unmodifiableSet(names);
    }

    /** 已被覆盖的标签 id 集合。 */
    public java.util.Set<Long> coveredTagIds() {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        coveredTags.forEach(t -> ids.add(t.tagId()));
        return java.util.Collections.unmodifiableSet(ids);
    }
}
