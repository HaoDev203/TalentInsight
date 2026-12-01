package com.njuit.ti.system.infra.adapter;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.ReviewState;
import com.njuit.ti.system.domain.ReviewTask;
import com.njuit.ti.system.domain.repository.ReviewTaskRepository;
import com.njuit.ti.system.infra.mapper.SysApprovalMapper;
import com.njuit.ti.system.infra.po.SysApprovalPO;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import org.springframework.context.annotation.Profile;

/**
 * {@link ReviewTaskRepository} 的 MySQL 实现（tasks 5.1.6，表 {@code sys_approval}）。
 *
 * <p><b>读回已决申请时的时间精度损失，先说明清楚</b>：{@code ReviewTask} 只允许通过
 * {@code approve/reject/expire} 改状态，而这三个方法把 {@code approvedAt} 写成 {@code now()}。
 * 因此把一条历史申请读回内存时，审批时刻会变成「此刻」。当前唯一的读路径是复核待办
 * （{@code status = 待复核}），不会触碰这三个方法；审计展示走 {@code sys_op_log} 的明细，
 * 不依赖本对象。若将来要展示历史审批时刻，应给领域对象补一个恢复构造，
 * 而不是在这里用反射绕过不变式。
 */
@Profile("!test")
@Repository
public class ReviewTaskRepositoryImpl implements ReviewTaskRepository {

    private final SysApprovalMapper approvals;

    public ReviewTaskRepositoryImpl(SysApprovalMapper approvals) {
        this.approvals = approvals;
    }

    @Override
    public Optional<ReviewTask> findById(long reviewTaskId) {
        return Optional.ofNullable(approvals.selectById(reviewTaskId)).map(ReviewTaskRepositoryImpl::toDomain);
    }

    @Override
    public ReviewTask save(ReviewTask task) {
        SysApprovalPO po = toPo(task);
        if (task.id() == null) {
            approvals.insert(po);
            return task;
        }
        approvals.updateById(po);
        return task;
    }

    private static ReviewTask toDomain(SysApprovalPO po) {
        ApprovalBizType bizType = ApprovalBizType.of(po.bizType)
                .orElseThrow(() -> new IllegalStateException("sys_approval.biz_type 非法：" + po.bizType));
        ReviewTask task = new ReviewTask(po.id, bizType, po.bizId, po.payloadJson,
                po.applicantId, po.appliedAt);
        ReviewState state = ReviewState.of(po.status)
                .orElseThrow(() -> new IllegalStateException("sys_approval.status 非法：" + po.status));
        // 按 DB 状态把领域对象推到同一条边；PENDING 是构造出来的默认态，不用动。
        if (state != ReviewState.PENDING && po.approverId != null) {
            switch (state) {
                case APPROVED -> task.approve(po.approverId);
                case REJECTED -> task.reject(po.approverId);
                case EXPIRED -> task.expire();
                default -> throw new IllegalStateException("未处理的复核状态：" + state);
            }
        }
        return task;
    }

    private static SysApprovalPO toPo(ReviewTask task) {
        SysApprovalPO po = new SysApprovalPO();
        po.id = task.id();
        po.bizType = task.bizType().code();
        po.bizId = task.bizId();
        po.payloadJson = task.payloadJson();
        po.applicantId = task.applicantId();
        po.approverId = task.approverId();
        po.status = task.status().code();
        po.appliedAt = task.appliedAt();
        po.approvedAt = task.approvedAt();
        return po;
    }
}
