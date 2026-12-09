package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@link ImportTaskRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>纪律：**只在 id 为空时重建实例**。插入时聚合必处初始态（`ImportTask` 构造后
 * 就是「待校验」、进度 0），重建无损；更新时（id 非空）原样存回，绝不重建——
 * 重建会把状态机推进过的 `state`、`recordRows` 累加的进度一起抹掉，而这种丢失
 * 在用例里表现为「进度莫名回到 0」，很难反推到替身上。
 *
 * <p>唯一键 `uk_imp_no (task_no)` 按 1.3.8 的语义判冲突：抛
 * {@link ErrorCode#STATE_CONFLICT}（40901），不是静默覆盖。
 *
 * <p>本类只存在于 test 源集，`src/main` 不得引用（tasks 2.5.2 判据）。
 */
public final class InMemoryImportTaskRepository implements ImportTaskRepository {

    private final Map<Long, ImportTask> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public ImportTask save(ImportTask task) {
        if (task == null) {
            throw new IllegalArgumentException("导入任务不能为空");
        }
        if (task.id() == null) {
            assertTaskNoAbsent(task.taskNo());
            ImportTask saved = new ImportTask(++sequence, task.taskNo(), task.taskType(),
                    task.sourceChannel(), task.fileName(), task.storagePath(), task.totalRows(),
                    task.createdBy());
            rows.put(saved.id(), saved);
            return saved;
        }
        rows.put(task.id(), task);
        return task;
    }

    @Override
    public Optional<ImportTask> findById(long taskId) {
        return Optional.ofNullable(rows.get(taskId));
    }

    /**
     * 条件回写：语义与 MySQL 实现的 `UPDATE ... WHERE id=? AND status=?` 一致。
     *
     * <p>这里刻意**串行化**（方法级同步）：真库靠唯一键/行锁保证条件更新的原子性，
     * 内存替身没有事务，若不串行，「先比后写」在并发用例里必然复现不了那类缺陷，
     * 于是用例看起来是绿的、真机是红的。
     */
    @Override
    public synchronized boolean saveIfState(ImportTask task, ImportTaskState expected) {
        if (task == null || task.id() == null || expected == null) {
            throw new IllegalArgumentException("条件回写需要带 id 的聚合与期望状态");
        }
        ImportTask current = rows.get(task.id());
        if (current == null || current.state() != expected) {
            return false;
        }
        rows.put(task.id(), task);
        return true;
    }

    /**
     * 清空全部任务（tasks 4.2.1 的用例隔离用）。
     *
     * <p>Spring 上下文在同一测试类的所有方法间共享，端口 bean 是同一个实例；
     * 不提供清空入口，用例只能靠 {@code @DirtiesContext} 重建整个上下文——
     * 那会把每次断言的成本从毫秒拉到秒级。
     */
    public void clear() {
        rows.clear();
        sequence = 0;
    }

    private void assertTaskNoAbsent(String taskNo) {
        for (ImportTask existing : rows.values()) {
            if (existing.taskNo().equals(taskNo)) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "任务单号已存在（UK-19）：" + taskNo);
            }
        }
    }
}
