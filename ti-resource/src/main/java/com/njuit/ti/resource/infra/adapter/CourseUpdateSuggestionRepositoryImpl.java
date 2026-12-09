package com.njuit.ti.resource.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.resource.domain.CourseUpdateSuggestion;
import com.njuit.ti.resource.domain.repository.CourseUpdateSuggestionRepository;
import com.njuit.ti.resource.infra.mapper.CourseUpdateSuggestionMapper;
import com.njuit.ti.resource.infra.po.CourseUpdateSuggestionPO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * {@link CourseUpdateSuggestionRepository} 的 MySQL 实现（tasks 5.1.4）。
 *
 * <p>审批态（approver / approvedAt / rejectReason）是可变字段，读回时必须一并还原，
 * 否则「已通过」的建议在列表里丢了审批人，AC-31 的留痕就断了。
 */
@Profile("!test")
@Repository
public class CourseUpdateSuggestionRepositoryImpl implements CourseUpdateSuggestionRepository {

    private final CourseUpdateSuggestionMapper mapper;

    public CourseUpdateSuggestionRepositoryImpl(CourseUpdateSuggestionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<CourseUpdateSuggestion> findById(long suggestionId) {
        return Optional.ofNullable(mapper.selectById(suggestionId)).map(CourseUpdateSuggestionRepositoryImpl::toDomain);
    }

    @Override
    public CourseUpdateSuggestion save(CourseUpdateSuggestion suggestion) {
        CourseUpdateSuggestionPO po = toPo(suggestion);
        if (suggestion.id() == null) {
            mapper.insert(po);
            return toDomain(mapper.selectById(po.id));
        }
        mapper.updateById(po);
        return suggestion;
    }

    @Override
    public List<CourseUpdateSuggestion> find(Long courseId, SuggestionState status) {
        var query = Wrappers.<CourseUpdateSuggestionPO>query();
        if (courseId != null) {
            query.eq("course_id", courseId);
        }
        if (status != null) {
            query.eq("status", status.code());
        }
        return mapper.selectList(query.orderByDesc("id")).stream()
                .map(CourseUpdateSuggestionRepositoryImpl::toDomain).toList();
    }

    private static CourseUpdateSuggestion toDomain(CourseUpdateSuggestionPO po) {
        CourseUpdateSuggestion domain = new CourseUpdateSuggestion(po.id, po.courseId, po.proposerId,
                po.content, po.basis, po.relatedSkillTagId, po.relatedMetricCode);
        // 审批态不是构造参数（构造出来的必然是「待审批」），只能按状态重放：
        // 已通过 → approve，已驳回 → reject。**重放不是审批**，因此传 selfApprovalAllowed=true：
        // 库里可能已经存在超管自批的行（v3.12 允许），回读时再校验一次会让列表整页 500。
        // 自批的裁决只在写入路径（Controller → Service → 领域）做一次。
        SuggestionState state = SuggestionState.of(po.status)
                .orElseThrow(() -> new IllegalStateException("course_update_suggestion.status 取值非法：" + po.status));
        if (state == SuggestionState.APPROVED) {
            domain.approve(po.approverId, true);
        } else if (state == SuggestionState.REJECTED) {
            domain.reject(po.approverId, po.rejectReason, true);
        }
        return domain;
    }

    private static CourseUpdateSuggestionPO toPo(CourseUpdateSuggestion s) {
        CourseUpdateSuggestionPO po = new CourseUpdateSuggestionPO();
        po.id = s.id();
        po.courseId = s.courseId();
        po.proposerId = s.proposerId();
        po.content = s.content();
        po.basis = s.basis();
        po.relatedSkillTagId = s.relatedSkillTagId();
        po.relatedMetricCode = s.relatedMetricCode();
        po.status = s.status().code();
        po.approverId = s.approverId();
        po.approvedAt = s.approvedAt();
        po.rejectReason = s.rejectReason();
        po.isDeleted = 0;
        return po;
    }
}
