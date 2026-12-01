package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.ReviewState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.ReviewTask;
import com.njuit.ti.system.domain.repository.ReviewTaskRepository;

import java.time.LocalDateTime;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 通用复核编排（tasks 3.9.6；SCN-09、REQ-35、AC-42、BI-07、plan 7.2）。
 *
 * <p>一条复核任务挂在一个关键业务操作上（报告导出、授权变更等，由 {@link ApprovalBizType} 区分）。
 * 状态机与自审拦截在 {@link ReviewTask} 内（2.3.18 已验），本类只提供三个入口：
 * 提交、复核、以及给拦截切面用的 {@link #isEffective}——**未复核不生效**由此对外可判，
 * 5.2.6 的 {@code ReviewRequiredInterceptor} 直接复用，不另写一套判定。
 *
 * <p>「两个操作人」由聚合的 applicantId / approverId 两列天然承载，复核时无需额外写字段。
 */
@Service
public final class ReviewService {

    private final ReviewTaskRepository repository;

    public ReviewService(ReviewTaskRepository repository) {
        this.repository = Objects.requireNonNull(repository, "复核任务仓储不能为空");
    }

    /** 提交关键操作待复核；payloadJson 是提交时快照，待复核期间不可改（聚合保证）。 */
    public long submit(ApprovalBizType bizType, String bizId, String payloadJson, long applicantId) {
        ReviewTask task = new ReviewTask(null, bizType, bizId, payloadJson, applicantId, LocalDateTime.now());
        return repository.save(task).id();
    }

    public ReviewOutcome approve(long reviewTaskId, long approverId) {
        return decide(reviewTaskId, approverId, true);
    }

    public ReviewOutcome reject(long reviewTaskId, long approverId) {
        return decide(reviewTaskId, approverId, false);
    }

    /** 供拦截切面判定：只有「已通过」才生效，待复核/驳回/过期都不生效。 */
    public boolean isEffective(long reviewTaskId) {
        return requireTask(reviewTaskId).status() == ReviewState.APPROVED;
    }

    private ReviewOutcome decide(long reviewTaskId, long approverId, boolean approved) {
        ReviewTask task = requireTask(reviewTaskId);
        if (approved) {
            task.approve(approverId);
        } else {
            task.reject(approverId);
        }
        ReviewTask saved = repository.save(task);
        return new ReviewOutcome(saved.id(), saved.applicantId(), saved.approverId(),
                saved.status(), saved.approvedAt());
    }

    private ReviewTask requireTask(long reviewTaskId) {
        return repository.findById(reviewTaskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "复核任务不存在：%s", reviewTaskId));
    }

    public record ReviewOutcome(long reviewTaskId, long applicantId, Long approverId,
                                ReviewState status, LocalDateTime approvedAt) {
    }
}
