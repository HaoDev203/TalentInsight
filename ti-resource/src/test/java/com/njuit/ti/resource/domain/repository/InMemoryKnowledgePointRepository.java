package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.KnowledgePoint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link KnowledgePointRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>唯一键 `uk_kp_code (course_id, code, is_deleted)`：**同课程下**编码唯一，跨课程可重名
 * （两门课各有 KP-GE-01 是正常的，编码只在本课程内定位）。
 *
 * <p>`findAll` 原样返回全部点，包括未关联标签的：分母口径（`coverageEligible()`）只在
 * 2.4.14 判一次，替身若先过滤，AC-61 的「118/120」就永远算不出来。
 */
public final class InMemoryKnowledgePointRepository implements KnowledgePointRepository {

    private final Map<Long, KnowledgePoint> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public Optional<KnowledgePoint> findById(long knowledgePointId) {
        return Optional.ofNullable(rows.get(knowledgePointId));
    }

    @Override
    public List<KnowledgePoint> findByCourse(long courseId) {
        List<KnowledgePoint> result = new ArrayList<>();
        for (KnowledgePoint point : rows.values()) {
            if (point.courseId() == courseId) {
                result.add(point);
            }
        }
        return result;
    }

    @Override
    public List<KnowledgePoint> findAll() {
        return new ArrayList<>(rows.values());
    }

    @Override
    public KnowledgePoint save(KnowledgePoint knowledgePoint) {
        if (knowledgePoint == null) {
            throw new IllegalArgumentException("知识技能点不能为空");
        }
        if (knowledgePoint.id() == null) {
            assertCodeAbsent(0L, knowledgePoint);
            KnowledgePoint saved = new KnowledgePoint(++sequence, knowledgePoint.courseId(),
                    knowledgePoint.code(), knowledgePoint.name(), knowledgePoint.skillTags());
            rows.put(saved.id(), saved);
            return saved;
        }
        assertCodeAbsent(knowledgePoint.id(), knowledgePoint);
        rows.put(knowledgePoint.id(), knowledgePoint);
        return knowledgePoint;
    }

    private void assertCodeAbsent(long selfId, KnowledgePoint candidate) {
        for (KnowledgePoint existing : rows.values()) {
            if (existing.id() == selfId) {
                continue;
            }
            if (existing.courseId() == candidate.courseId() && existing.code().equals(candidate.code())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同课程下技能点编码已存在（uk_kp_code）：" + candidate.code());
            }
        }
    }

    /** 清空已存行与自增序号（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public InMemoryKnowledgePointRepository clear() {
        rows.clear();
        sequence = 0;
        return this;
    }
}
