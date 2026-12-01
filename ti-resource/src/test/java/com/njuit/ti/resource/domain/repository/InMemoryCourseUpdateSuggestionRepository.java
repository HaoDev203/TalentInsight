package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.resource.domain.CourseUpdateSuggestion;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link CourseUpdateSuggestionRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>新插入的建议必处「待审批」（聚合构造后的初始态），重建无损；更新路径（审批 / 驳回）
 * 原样存回，否则 `approverId`/`approvedAt`/驳回理由会被抹掉，而用例恰好要断言这三个字段。
 */
public final class InMemoryCourseUpdateSuggestionRepository implements CourseUpdateSuggestionRepository {

    private final Map<Long, CourseUpdateSuggestion> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public Optional<CourseUpdateSuggestion> findById(long suggestionId) {
        return Optional.ofNullable(rows.get(suggestionId));
    }

    @Override
    public CourseUpdateSuggestion save(CourseUpdateSuggestion suggestion) {
        if (suggestion == null) {
            throw new IllegalArgumentException("课程更新建议不能为空");
        }
        if (suggestion.id() == null) {
            CourseUpdateSuggestion saved = new CourseUpdateSuggestion(++sequence, suggestion.courseId(),
                    suggestion.proposerId(), suggestion.content(), suggestion.basis(),
                    suggestion.relatedSkillTagId(), suggestion.relatedMetricCode());
            rows.put(saved.id(), saved);
            return saved;
        }
        rows.put(suggestion.id(), suggestion);
        return suggestion;
    }

    @Override
    public List<CourseUpdateSuggestion> find(Long courseId, SuggestionState status) {
        return rows.values().stream()
                .filter(suggestion -> courseId == null || courseId.equals(suggestion.courseId()))
                .filter(suggestion -> status == null || status == suggestion.status())
                .toList();
    }

    /** 清空已存建议与自增序号（上下文在测试类之间复用，必须能复位）。 */
    public InMemoryCourseUpdateSuggestionRepository clear() {
        rows.clear();
        sequence = 0;
        return this;
    }
}
