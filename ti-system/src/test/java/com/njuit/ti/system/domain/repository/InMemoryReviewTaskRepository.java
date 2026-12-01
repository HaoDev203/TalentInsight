package com.njuit.ti.system.domain.repository;

import com.njuit.ti.system.domain.ReviewTask;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@link ReviewTaskRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>新插入的复核任务必处「待复核」（聚合构造后的初始态），重建无损；复核之后
 * 原样存回，否则 `approverId`/`approvedAt` 会被抹掉，而 AC-42 要断言的正是这两个字段。
 *
 * <p>自审由聚合抛 40301，替身不重复判。
 */
public final class InMemoryReviewTaskRepository implements ReviewTaskRepository {

    private final Map<Long, ReviewTask> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public Optional<ReviewTask> findById(long reviewTaskId) {
        return Optional.ofNullable(rows.get(reviewTaskId));
    }

    @Override
    public ReviewTask save(ReviewTask reviewTask) {
        if (reviewTask == null) {
            throw new IllegalArgumentException("复核任务不能为空");
        }
        if (reviewTask.id() == null) {
            ReviewTask saved = new ReviewTask(++sequence, reviewTask.bizType(), reviewTask.bizId(),
                    reviewTask.payloadJson(), reviewTask.applicantId(), reviewTask.appliedAt());
            rows.put(saved.id(), saved);
            return saved;
        }
        rows.put(reviewTask.id(), reviewTask);
        return reviewTask;
    }
}
