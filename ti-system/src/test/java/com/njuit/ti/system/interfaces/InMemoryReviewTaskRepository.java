package com.njuit.ti.system.interfaces;

import com.njuit.ti.system.domain.ReviewTask;
import com.njuit.ti.system.domain.repository.ReviewTaskRepository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@link ReviewTaskRepository} 的内存替身（tasks 5.1.6 的测试侧配套）。
 *
 * <p>为什么现在才需要它：{@code PermissionApprovalService} / {@code ReviewService} 在 4.7 之前
 * 是单测里直接 {@code new} 的，不需要容器；5.1.6 给它们加了 {@code @Service} 之后，
 * 容器要有端口 bean 才能装配，于是补这个替身。
 *
 * <p><b>为什么要重建对象而不直接回填 id</b>：{@code ReviewTask.id} 是 final，
 * 领域对象不允许在构造后换身份——这是对的，id 一旦发出去就不该变。内存替身因此
 * 「用同一个 id 造一个状态相同的新对象」来模拟数据库回填自增主键。
 */
class InMemoryReviewTaskRepository implements ReviewTaskRepository {

    private final Map<Long, ReviewTask> store = new LinkedHashMap<>();
    private long sequence;

    /** 上下文在测试类之间缓存复用，用例开始前必须清空（否则前一个用例的数据会串进来）。 */
    void clear() {
        store.clear();
        sequence = 0;
    }

    @Override
    public Optional<ReviewTask> findById(long reviewTaskId) {
        return Optional.ofNullable(store.get(reviewTaskId));
    }

    @Override
    public ReviewTask save(ReviewTask task) {
        if (task.id() != null) {
            store.put(task.id(), task);
            return task;
        }
        ReviewTask saved = withId(++sequence, task);
        store.put(saved.id(), saved);
        return saved;
    }

    private static ReviewTask withId(long id, ReviewTask source) {
        ReviewTask copy = new ReviewTask(id, source.bizType(), source.bizId(),
                source.payloadJson(), source.applicantId(), source.appliedAt());
        // 状态只能通过领域方法推进：直接改字段会绕过状态机的合法性校验
        switch (source.status()) {
            case APPROVED -> copy.approve(source.approverId());
            case REJECTED -> copy.reject(source.approverId());
            case EXPIRED -> copy.expire();
            default -> {
                // PENDING 是构造出来的默认态
            }
        }
        return copy;
    }
}
