package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.PositionStatus;
import com.njuit.ti.governance.domain.StandardPosition;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link StandardPositionRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>`StandardPosition` 是不可变对象（没有 setter，赛道/三态都在构造期定），
 * 所以回写只能重建实例——这里**不是**偷懒的「覆盖」，而是把「只写未判定行」
 * 这条条件写在方法里：已判定的岗位返回 false，且原有值与留痕保持不变（幂等）。
 */
public final class InMemoryStandardPositionRepository implements StandardPositionRepository {

    private final Map<Long, StandardPosition> rows = new LinkedHashMap<>();
    private final Map<Long, String> basis = new LinkedHashMap<>();
    private final Map<Long, BigDecimal> confidence = new LinkedHashMap<>();
    private long sequence = 0;

    public StandardPosition insert(StandardPosition position) {
        StandardPosition saved = new StandardPosition(++sequence, position.name(), position.category(),
                position.aiRelated(), position.status(), position.createdSource());
        rows.put(saved.id(), saved);
        return saved;
    }

    @Override
    public Optional<StandardPosition> findById(long positionId) {
        return Optional.ofNullable(rows.get(positionId));
    }

    @Override
    public List<StandardPosition> findAllEnabled() {
        return rows.values().stream()
                .filter(position -> position.status() == PositionStatus.ACTIVE)
                .sorted(Comparator.comparing((StandardPosition p) -> p.category().code())
                        .thenComparing(StandardPosition::name))
                .toList();
    }

    @Override
    public List<StandardPosition> findPendingAiJudge(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("待判定取数条数必须为正：" + limit);
        }
        List<StandardPosition> pending = new ArrayList<>();
        for (StandardPosition position : rows.values()) {
            if (position.aiRelated() == null) {
                pending.add(position);
                if (pending.size() == limit) {
                    break;
                }
            }
        }
        return pending;
    }

    @Override
    public boolean updateAiRelated(long positionId, Boolean aiRelated, String basisText, BigDecimal confidenceValue) {
        if (basisText == null || basisText.isBlank()) {
            throw new IllegalArgumentException("判定依据不能为空（留痕不可缺）");
        }
        StandardPosition current = rows.get(positionId);
        if (current == null || current.aiRelated() != null) {
            return false;
        }
        rows.put(positionId, new StandardPosition(positionId, current.name(), current.category(),
                aiRelated, current.status(), current.createdSource()));
        basis.put(positionId, basisText);
        confidence.put(positionId, confidenceValue);
        return true;
    }

    /** 供用例断言留痕：判定依据与置信度落到了哪一行。 */
    public Optional<String> basisOf(long positionId) {
        return Optional.ofNullable(basis.get(positionId));
    }

    public Optional<BigDecimal> confidenceOf(long positionId) {
        return Optional.ofNullable(confidence.get(positionId));
    }

    /** 清空并复位编号：同一 Spring 上下文里多条用例共用这个替身。 */
    public void clear() {
        rows.clear();
        basis.clear();
        confidence.clear();
        sequence = 0;
    }
}
