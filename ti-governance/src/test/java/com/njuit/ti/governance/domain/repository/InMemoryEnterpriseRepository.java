package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.Track;
import com.njuit.ti.governance.domain.Enterprise;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link EnterpriseRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>`track` 为 null 是**未判定**，不是「其他」（spec 4.1：五类里「其他」是判过的结果）。
 * 故 `updateTrack` 拒绝 null 并在已有值上返回 false：前者挡住「把判不出写成清空」，
 * 后者保证「已有值不重判」这条幂等要求（3.4.16）在替身上也成立。
 */
public final class InMemoryEnterpriseRepository implements EnterpriseRepository {

    private final Map<Long, Enterprise> rows = new LinkedHashMap<>();
    private final Map<Long, String> reasons = new LinkedHashMap<>();
    private long sequence = 0;

    public Enterprise insert(Enterprise enterprise) {
        Enterprise saved = new Enterprise(++sequence, enterprise.name(), enterprise.creditCode(),
                enterprise.province(), enterprise.city(), enterprise.track(),
                enterprise.firstSeenAt(), enterprise.sourceChannel());
        rows.put(saved.id(), saved);
        return saved;
    }

    @Override
    public Optional<Enterprise> findById(long enterpriseId) {
        return Optional.ofNullable(rows.get(enterpriseId));
    }

    @Override
    public List<Enterprise> findPendingTrack(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("待判定取数条数必须为正：" + limit);
        }
        List<Enterprise> pending = new ArrayList<>();
        for (Enterprise enterprise : rows.values()) {
            if (enterprise.track() == null) {
                pending.add(enterprise);
                if (pending.size() == limit) {
                    break;
                }
            }
        }
        return pending;
    }

    @Override
    public boolean updateTrack(long enterpriseId, Track track, String reason) {
        if (track == null) {
            throw new IllegalArgumentException("赛道不得为 null：判不出应保持未判定，而不是写空");
        }
        Enterprise current = rows.get(enterpriseId);
        if (current == null || current.track() != null) {
            return false;
        }
        rows.put(enterpriseId, new Enterprise(enterpriseId, current.name(), current.creditCode(),
                current.province(), current.city(), track, current.firstSeenAt(), current.sourceChannel()));
        reasons.put(enterpriseId, reason);
        return true;
    }

    /** 供用例断言判定依据留在哪一行。 */
    public Optional<String> reasonOf(long enterpriseId) {
        return Optional.ofNullable(reasons.get(enterpriseId));
    }
}
