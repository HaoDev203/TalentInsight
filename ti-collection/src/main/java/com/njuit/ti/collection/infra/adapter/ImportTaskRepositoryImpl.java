package com.njuit.ti.collection.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.collection.infra.mapper.ImpTaskMapper;
import com.njuit.ti.collection.infra.po.ImpTaskPO;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * {@link ImportTaskRepository} 的 MySQL 实现（tasks 5.1.1）。
 *
 * <p>读回走 {@link ImportTask#reconstitute} 而不是 {@code transitTo} 连走几步：
 * 状态机每次转移都会把起止时间刷成 {@code now()}，查历史任务会得到「耗时 = 从今天零点到现在」。
 */
@Profile("!test")
@Repository
public class ImportTaskRepositoryImpl implements ImportTaskRepository {

    private final ImpTaskMapper tasks;

    public ImportTaskRepositoryImpl(ImpTaskMapper tasks) {
        this.tasks = tasks;
    }

    @Override
    public ImportTask save(ImportTask task) {
        ImpTaskPO po = toPo(task);
        if (task.id() == null) {
            tasks.insert(po);
            // 自增主键由 MyBatis-Plus 回填到 po.id；聚合是不可变的，故读回一个带 id 的实例。
            // 原实现直接 return task，调用方拿到 id=null，接口把 "null" 当 taskId 回给前端，
            // 后续 /import-tasks/null 全部 500（2026-12-06 真机实测）。
            return ImportTask.reconstitute(po.id, task.taskNo(), task.taskType(), task.sourceChannel(),
                    task.fileName(), task.storagePath(), task.totalRows(), task.createdBy(),
                    task.state(), task.successRows(), task.failedRows(), task.errorSummary(),
                    task.startedAt(), task.finishedAt());
        }
        tasks.updateById(po);
        return task;
    }

    @Override
    public Optional<ImportTask> findById(long taskId) {
        return Optional.ofNullable(tasks.selectById(taskId)).map(ImportTaskRepositoryImpl::toDomain);
    }

    @Override
    public boolean saveIfState(ImportTask task, ImportTaskState expected) {
        if (task == null || task.id() == null || expected == null) {
            throw new IllegalArgumentException("条件回写需要带 id 的聚合与期望状态");
        }
        ImpTaskPO po = toPo(task);
        // 条件放在 WHERE 里，而不是「先查一次再比」：后者与并发写者之间仍有窗口，
        // 等于没加锁。受影响行数为 0 就说明库里的状态已经不是我读到的那个了。
        return tasks.update(po, Wrappers.<ImpTaskPO>update().eq("id", task.id())
                .eq("status", expected.code())) > 0;
    }

    private static ImportTask toDomain(ImpTaskPO po) {
        TaskType type = TaskType.of(po.taskType)
                .orElseThrow(() -> new IllegalStateException("imp_task.task_type 非法：" + po.taskType));
        SourceChannel channel = SourceChannel.of(po.sourceChannel)
                .orElseThrow(() -> new IllegalStateException("imp_task.source_channel 非法：" + po.sourceChannel));
        ImportTaskState state = ImportTaskState.of(po.status)
                .orElseThrow(() -> new IllegalStateException("imp_task.status 非法：" + po.status));
        return ImportTask.reconstitute(po.id, po.taskNo, type, channel, po.fileName, po.storagePath,
                po.totalRows, po.createdBy, state,
                po.successRows == null ? 0 : po.successRows,
                po.failedRows == null ? 0 : po.failedRows,
                po.errorSummary, po.startedAt, po.finishedAt);
    }

    private static ImpTaskPO toPo(ImportTask task) {
        ImpTaskPO po = new ImpTaskPO();
        po.id = task.id();
        po.taskNo = task.taskNo();
        po.taskType = task.taskType().code();
        po.sourceChannel = task.sourceChannel().code();
        po.fileName = task.fileName();
        po.storagePath = task.storagePath();
        po.status = task.state().code();
        po.totalRows = task.totalRows();
        po.successRows = task.successRows();
        po.failedRows = task.failedRows();
        po.errorSummary = task.errorSummary();
        po.startedAt = task.startedAt();
        po.finishedAt = task.finishedAt();
        po.createdBy = task.createdBy();
        return po;
    }

    /** 供适配器内部判断「按单号找任务」这类查询；当前端口不需要，故不暴露。 */
    static Optional<ImpTaskPO> byTaskNo(ImpTaskMapper tasks, String taskNo) {
        return Optional.ofNullable(tasks.selectOne(Wrappers.<ImpTaskPO>query().eq("task_no", taskNo)));
    }
}
