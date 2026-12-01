package com.njuit.ti.system.domain.repository;

import com.njuit.ti.system.domain.SysOpLog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * {@link SysOpLogRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>只增不改不删（plan 7.4、V2 授权只给 INSERT/SELECT）：替身没有提供任何删除入口，
 * 也没有 setter。追加时回填 id，`findRecent` 按发生时间倒序——顺序在真库是
 * `ORDER BY occurred_at DESC`，替身若不排序，3.9.7 的「最近 N 条」用例在内存里
 * 恰好按插入顺序通过，到真库才出现乱序。
 */
public final class InMemorySysOpLogRepository implements SysOpLogRepository {

    private final List<SysOpLog> rows = new ArrayList<>();
    private long sequence = 0;

    @Override
    public void append(SysOpLog log) {
        if (log == null) {
            throw new IllegalArgumentException("操作日志不能为空");
        }
        rows.add(new SysOpLog(++sequence, log.eventType(), log.userId(), log.username(),
                log.action(), log.module(), log.bizType(), log.bizId(), log.detailJson(),
                log.ip(), log.userAgent(), log.traceId(), log.result(), log.occurredAt()));
    }

    @Override
    public List<SysOpLog> findRecent(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("取数条数必须为正：" + limit);
        }
        List<SysOpLog> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparing(SysOpLog::occurredAt).reversed());
        return List.copyOf(sorted.subList(0, Math.min(limit, sorted.size())));
    }

    /** 总条数，供「登录成功/失败各一条」这类断言。 */
    public int size() {
        return rows.size();
    }

    /** 清空已存日志与自增序号（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public InMemorySysOpLogRepository clear() {
        rows.clear();
        sequence = 0;
        return this;
    }
}
