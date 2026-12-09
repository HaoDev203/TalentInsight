package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.ImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;

/**
 * 导入任务的编排服务（tasks 3.1.2；SCN-01、REQ-02、AC-03、plan 5.1）。
 *
 * <p>本类只做四件事：**建任务、推进状态、回写行数、读进度**。校验（3.1.6）、
 * 写库（3.1.8）、手工补录（3.1.10）都在各自的服务里，本类不碰它们——
 * 否则「谁负责逐行受理」在一处口径里说不清。
 *
 * <p><b>没有同步完成分支。</b>plan 5.1 明确「上传即返回 taskId，前端轮询任务进度」，
 * 理由是同批 1 万条在同步 HTTP 里必然撞网关 60s 超时——届时前端只看到 504，
 * 任务其实还在跑。所以 {@link #create} 只把任务落到「待校验」就返回，
 * 不调用任何校验器/写入端口。
 *
 * <p><b>状态推进只经聚合。</b>本类不写 {@code if (state == ...)} 选目标，
 * 一律调 {@code transitTo} / {@code fail} / {@code reject}，非法边由
 * {@link ImportTaskState} 的转移表抛 40901（tasks 2.1.6）。
 *
 * <p><b>「取消」不提供</b>：REQ-02 只要求受理与结果反馈，plan 6.2 采集域四端点也无取消，
 * `ck_impt_41` 七态没有「已取消」（tasks v4.36 裁决，缺口 P-36）。加取消须先补
 * spec 场景/AC 与一个新迁移脚本，不能在本类私下加一条状态边。
 *
 * <p>对应 tasks 3.1.2。
 */
@Service
public final class ImportTaskService {

    private static final DateTimeFormatter TASK_NO_CLOCK =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final AtomicInteger TASK_NO_SEQ = new AtomicInteger();

    private final ImportTaskRepository taskRepository;
    private final ImportRowResultRepository rowResultRepository;

    public ImportTaskService(ImportTaskRepository taskRepository,
                             ImportRowResultRepository rowResultRepository) {
        this.taskRepository = requireArg(taskRepository, "导入任务仓储不能为空");
        this.rowResultRepository = requireArg(rowResultRepository, "逐行结果仓储不能为空");
    }

    /**
     * 建任务并立即返回，状态为「待校验」。
     *
     * <p>业务单号由本类生成：`IMP` + 毫秒级时间戳 + 三位实例内序号（共 23 字符，
     * 在 `task_no VARCHAR(32)` 与 UK-19 之内）。**上游未定义单号格式**（缺口 P-38），
     * 这里取「不查库、不占序列」的方案；跨实例极端并发下的重号由 `uk_imp_no` 兜底。
     */
    public ImportTask create(NewImportTask command) {
        requireArg(command, "创建导入任务的参数不能为空");

        ImportTask task = new ImportTask(null, nextTaskNo(), command.taskType(),
                command.sourceChannel(), command.fileName(), command.storagePath(),
                command.totalRows(), command.createdBy());
        return taskRepository.save(task);
    }

    /** 校验开始（{@code 待校验 → 校验中}）。 */
    public ImportTask beginValidation(long taskId) {
        ImportTask task = load(taskId);
        task.transitTo(ImportTaskState.VALIDATING);
        return taskRepository.save(task);
    }

    /**
     * 解析完成后落总行数（AC-01 的分母，进度百分比的分母）。
     *
     * <p>与 {@link #completeValidation} 分开调用：解析一结束就知道总行数，
     * 而校验要逐行跑完才知道成功/失败——中间这段时间界面能显示真实的分母。
     */
    public ImportTask recordTotal(long taskId, int totalRows) {
        ImportTask task = load(taskId);
        task.recordTotal(totalRows);
        return taskRepository.save(task);
    }

    /**
     * 校验结束，进入待入库。
     *
     * <p><b>有拒收行也走这条路</b>——AC-02 的「3 拒 17 过」里那 3 行只是行级拒收，
     * 整批仍是成功任务。只有结构/格式不可解析时才用 {@link #rejectBatch}。
     */
    public ImportTask completeValidation(long taskId, int successRows, int failedRows) {
        ImportTask task = load(taskId);
        task.recordRows(successRows, failedRows);
        task.transitTo(ImportTaskState.PENDING_STORAGE);
        return taskRepository.save(task);
    }

    /** 格式级整批拒绝（{@code 校验中 → 校验失败}），原因必填。 */
    public ImportTask rejectBatch(long taskId, String reason) {
        ImportTask task = load(taskId);
        task.reject(reason);
        return taskRepository.save(task);
    }

    /** 入库开始（{@code 待入库 → 入库中}）。 */
    public ImportTask beginStorage(long taskId) {
        ImportTask task = load(taskId);
        task.transitTo(ImportTaskState.STORING);
        return taskRepository.save(task);
    }

    /** 入库完成（{@code 入库中 → 成功}），终态前回写最终行数。 */
    public ImportTask markStored(long taskId, int successRows, int failedRows) {
        ImportTask task = load(taskId);
        task.recordRows(successRows, failedRows);
        task.transitTo(ImportTaskState.SUCCESS);
        return taskRepository.save(task);
    }

    /** 入库阶段不可恢复错误（{@code 入库中 → 失败}），原因必填。 */
    public ImportTask fail(long taskId, String reason) {
        ImportTask task = load(taskId);
        task.fail(reason);
        return taskRepository.save(task);
    }

    /**
     * 进度视图。
     *
     * <p>失败终态才回查 `imp_row_result` 取失败行号：成功任务的逐行结果可能上万条，
     * 每次轮询都拉一遍纯属浪费；而失败任务若不带行号，使用者只能看到「失败了」，
     * 还得自己去翻文件对行（AC-09 要求能逐条定位）。
     */
    public Progress progress(long taskId) {
        ImportTask task = load(taskId);
        List<Integer> failedRowNos = isFailedTerminal(task.state())
                ? failedRowNos(taskId)
                : List.of();
        return new Progress(task.taskNo(), task.state(), task.totalRows(),
                task.successRows(), task.failedRows(), task.progressPercent(),
                task.errorSummary(), failedRowNos);
    }

    private List<Integer> failedRowNos(long taskId) {
        List<Integer> rowNos = new ArrayList<>();
        for (ImportRowResult row : rowResultRepository.findByTask(taskId)) {
            if (row.result() == RowResult.FAILURE) {
                rowNos.add(row.rowNo());
            }
        }
        return List.copyOf(rowNos);
    }

    private static boolean isFailedTerminal(ImportTaskState state) {
        return state == ImportTaskState.FAILED || state == ImportTaskState.VALIDATION_FAILED;
    }

    private ImportTask load(long taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "导入任务不存在"));
    }

    private static String nextTaskNo() {
        int seq = Math.floorMod(TASK_NO_SEQ.incrementAndGet(), 1000);
        return "IMP" + LocalDateTime.now().format(TASK_NO_CLOCK) + "%03d".formatted(seq);
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 创建任务的入参。
     *
     * <p>{@code totalRows} 为 {@code null} 表示「解析前未知」（接口接入边解析边入库），
     * 不用 0 代替——0 是「解析出 0 行」的确切结论，两者的界面表现完全不同。
     */
    public record NewImportTask(TaskType taskType, SourceChannel sourceChannel,
                                String fileName, String storagePath, Integer totalRows,
                                long createdBy) {
    }

    /**
     * 进度视图。
     *
     * @param failedRowNos 仅失败终态非空；其余状态为空列表
     */
    public record Progress(String taskNo, ImportTaskState state, Integer totalRows,
                           int successRows, int failedRows, int percent,
                           String errorSummary, List<Integer> failedRowNos) {
    }
}
