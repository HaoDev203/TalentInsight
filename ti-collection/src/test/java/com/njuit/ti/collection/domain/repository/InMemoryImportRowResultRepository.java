package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link ImportRowResultRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>唯一键 `uk_row (task_id, row_no)`：同一任务同一行号只能一条。冲突按 40901 报
 * （1.3.8 的口径），**不做「后写覆盖」**——覆盖会让「行数 = 导入行数（含被拒行）」
 * 这条 3.1.8 判据永远成立，等于把重复落库的缺陷藏起来。
 *
 * <p>逐行结果只增不改：端口没有更新方法，替身也不提供。
 */
public final class InMemoryImportRowResultRepository implements ImportRowResultRepository {

    private final List<ImportRowResult> rows = new ArrayList<>();
    private final Set<String> rowKeys = new LinkedHashSet<>();
    private long sequence = 0;

    @Override
    public void saveAll(List<ImportRowResult> batch) {
        if (batch == null) {
            throw new IllegalArgumentException("逐行结果批次不能为空");
        }
        List<ImportRowResult> staged = new ArrayList<>(batch.size());
        Set<String> stagedKeys = new LinkedHashSet<>();
        for (ImportRowResult row : batch) {
            if (row == null) {
                throw new IllegalArgumentException("逐行结果不能为 null");
            }
            String key = row.taskId() + "#" + row.rowNo();
            if (rowKeys.contains(key) || !stagedKeys.add(key)) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同一任务的行号重复（UK-20）：task=" + row.taskId() + ", rowNo=" + row.rowNo());
            }
            staged.add(row);
        }
        // 先整批校验再落库：批次内有一条冲突就整批不入，避免「落了一半才发现重复」
        for (ImportRowResult row : staged) {
            rowKeys.add(row.taskId() + "#" + row.rowNo());
            rows.add(new ImportRowResult(++sequence, row.taskId(), row.rowNo(), row.result(),
                    row.errorCode(), row.errorField(), row.errorMessage(), row.postId()));
        }
    }

    @Override
    public List<ImportRowResult> findByTask(long taskId) {
        List<ImportRowResult> result = new ArrayList<>();
        for (ImportRowResult row : rows) {
            if (row.taskId() == taskId) {
                result.add(row);
            }
        }
        return result;
    }

    /** 便于用例断言「落库行数 = 导入行数」而不必按任务过滤。 */
    public Map<Long, Integer> countByTask() {
        Map<Long, Integer> counts = new LinkedHashMap<>();
        for (ImportRowResult row : rows) {
            counts.merge(row.taskId(), 1, Integer::sum);
        }
        return counts;
    }

    /** 清空（tasks 4.2.1 的用例隔离用，理由同 {@code InMemoryImportTaskRepository#clear}）。 */
    public void clear() {
        rows.clear();
        rowKeys.clear();
        sequence = 0;
    }
}
