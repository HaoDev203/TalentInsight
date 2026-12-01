package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.NormalizeMode;
import com.njuit.ti.governance.domain.JobTitle;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link JobTitleRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>`confirmNormalization` 的语义按 SQL 的 `affectedRows` 复刻：只有「仍未被归一」
 * 才写入并返回 true；重复确认返回 false（调用方翻译成 40901），**不覆盖**前一次
 * 的归一结果与留痕——两个管理员同时确认同一条时，后到的那个必须是失败方。
 */
public final class InMemoryJobTitleRepository implements JobTitleRepository {

    private final Map<Long, JobTitle> rows = new LinkedHashMap<>();
    private long sequence = 0;

    /** 供用例准备数据：按原始名插入一条待归一职位。 */
    public JobTitle insert(String rawName, long enterpriseId) {
        JobTitle saved = new JobTitle(++sequence, rawName, enterpriseId);
        rows.put(saved.id(), saved);
        return saved;
    }

    @Override
    public PageSlice<JobTitle> findPendingNormalize(String keyword, int offset, int limit) {
        if (offset < 0) {
            throw new IllegalArgumentException("跳过行数不能为负：" + offset);
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("待归一取数条数必须为正：" + limit);
        }
        List<JobTitle> matched = new ArrayList<>();
        for (JobTitle title : rows.values()) {
            if (title.isNormalized()) {
                continue;
            }
            if (keyword != null && !keyword.isBlank()
                    && !title.rawName().contains(keyword.trim())) {
                continue;
            }
            matched.add(title);
        }
        int from = Math.min(offset, matched.size());
        int to = Math.min(from + limit, matched.size());
        return new PageSlice<>(matched.subList(from, to), matched.size());
    }

    @Override
    public Optional<JobTitle> findById(long titleId) {
        return Optional.ofNullable(rows.get(titleId));
    }

    @Override
    public boolean confirmNormalization(long titleId, long stdPositionId, NormalizeMode mode,
                                        long operatorId, LocalDateTime at) {
        JobTitle title = rows.get(titleId);
        if (title == null || title.isNormalized()) {
            return false;
        }
        title.normalizeTo(stdPositionId, mode, operatorId, at);
        return true;
    }

    public int size() {
        return rows.size();
    }

    /** 清空并复位编号：同一 Spring 上下文里多条用例共用这个替身。 */
    public void clear() {
        rows.clear();
        sequence = 0;
    }
}
