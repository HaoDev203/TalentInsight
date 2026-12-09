package com.njuit.ti.collection.domain;

import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;

import java.time.LocalDateTime;

/**
 * 导入任务（`db-design` §6.2.3 {@code imp_task}；plan 5.1 六步管道；REQ-02、AC-01/AC-02）。
 *
 * <p>本类是**批次级**对象，行级明细在 {@link ImportRowResult}。两者分工不可互换：
 * 任务只说「这一批走到哪一步、共几行成了几行」，逐行原因沉到行表，任务表因此不会被上万行明细撑大
 * （plan 5.1「为什么逐行结果单独建表」）。
 *
 * <p>三条不变量在类内守住：
 * <ol>
 *   <li><b>状态只能过转移表</b>——不提供 {@code setState}，只有 {@link #transitTo}；服务层若绕过它
 *       直接改字段，「待校验 → 成功」这种跳步就拦不住（tasks 2.1.6 已把转移表集中在枚举里）；</li>
 *   <li><b>行计数只增不减</b>——回退意味着同一份文件被重复解析，成功行会虚高，
 *       月度需求随之多算（AC-01 的分母）；</li>
 *   <li><b>{@code 失败} 必带错误明细引用</b>——没有原因的失败任务对使用者等于「不知道哪儿错了」，
 *       排障得从头翻日志。</li>
 * </ol>
 *
 * <p>{@code total_rows} 可空：接口接入边解析边入库时总数未知，此时不设行数上限，进度也不做百分比。
 *
 * <p>对应 tasks 2.3.2。
 */
public final class ImportTask {

    private final Long id;
    private final String taskNo;
    private final TaskType taskType;
    private final SourceChannel sourceChannel;
    private final String fileName;
    private final String storagePath;
    private Integer totalRows;
    private final Long createdBy;

    private ImportTaskState state;
    private int successRows;
    private int failedRows;
    private String errorSummary;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;

    /**
     * 从持久化状态还原（tasks 5.1.1）。
     *
     * <p><b>为什么需要它，而不是一路 {@code transitTo} 走回来</b>：状态机只认「下一步」，
     * 从「待校验」还原到「成功」要连走四次；更糟的是每次转移都会把 {@code startedAt /
     * finishedAt} 覆盖成 {@code now()}，查出来的「耗时」会变成「从今天零点到现在」。
     * 持久化层读回的是一个**已经发生过的事实**，不是一次状态变更，因此走这个入口。
     *
     * <p>它只做赋值、不做校验：数据能进库就说明当时已通过校验；此处再校验一次，
     * 只会把「库被手工改坏」表现成「查询报错」，而真正该做的是让运维看见脏数据。
     * 调用方仅限 {@code infra} 层的适配器。
     */
    public static ImportTask reconstitute(Long id, String taskNo, TaskType taskType, SourceChannel sourceChannel,
                                          String fileName, String storagePath, Integer totalRows, Long createdBy,
                                          ImportTaskState state, int successRows, int failedRows,
                                          String errorSummary, LocalDateTime startedAt, LocalDateTime finishedAt) {
        ImportTask task = new ImportTask(id, taskNo, taskType, sourceChannel, fileName, storagePath,
                totalRows, createdBy);
        task.state = state;
        task.successRows = successRows;
        task.failedRows = failedRows;
        task.errorSummary = errorSummary;
        task.startedAt = startedAt;
        task.finishedAt = finishedAt;
        return task;
    }

    /**
     * @param fileName    手工补录为空；与 {@code storagePath} 成对（一方为空另一方也必须为空）
     * @param totalRows   解析前未知时传 {@code null}，不用 0 代替——0 是「解析出 0 行」的确切结论
     * @param createdBy   发起人（{@code imp_task.created_by} 非空）
     */
    public ImportTask(Long id, String taskNo, TaskType taskType, SourceChannel sourceChannel,
                      String fileName, String storagePath, Integer totalRows, Long createdBy) {
        this.id = id;
        this.taskNo = requireText(taskNo, "任务单号不能为空（UK-19）");
        this.taskType = requireArg(taskType, "任务类型不能为空（CK-40）");
        this.sourceChannel = requireArg(sourceChannel, "来源渠道不能为空");
        this.createdBy = requireArg(createdBy, "发起人不能为空");

        String name = trimToNull(fileName);
        String path = trimToNull(storagePath);
        if ((name == null) != (path == null)) {
            throw new IllegalArgumentException("文件名与存储路径必须成对出现");
        }
        this.fileName = name;
        this.storagePath = path;

        if (totalRows != null && totalRows < 0) {
            throw new IllegalArgumentException("总行数不能为负");
        }
        this.totalRows = totalRows;
        this.state = ImportTaskState.PENDING_VALIDATION;
    }

    /**
     * 按 {@link ImportTaskState} 的转移表推进；非法边由枚举抛 {@code 40901}，此处不改状态。
     *
     * <p>转入终态时补 {@code finished_at}：终态之后再无动作，时间必须落在这里，
     * 否则「跑了多久」只能靠推算。
     */
    public void transitTo(ImportTaskState target) {
        if (target == ImportTaskState.FAILED && errorSummary == null) {
            throw new IllegalArgumentException("失败必须带错误明细引用（error_summary），请用 fail(原因) 落终态");
        }
        this.state = state.transitTo(target);
        LocalDateTime now = LocalDateTime.now();
        if (target == ImportTaskState.VALIDATING && startedAt == null) {
            startedAt = now;
        }
        if (target == ImportTaskState.SUCCESS
                || target == ImportTaskState.FAILED
                || target == ImportTaskState.VALIDATION_FAILED) {
            finishedAt = now;
        }
    }

    /**
     * 返回一个**已推进到 {@code target} 的新实例**，本实例保持不变。
     *
     * <p><b>为什么需要「不改自己」的推进方式</b>：并发闸门靠
     * {@code ImportTaskRepository#saveIfState} 的「当前状态仍等于 X」成立。若先
     * {@code transitTo} 改自己、再把这个实例交给仓储，那么「当前状态」已经被自己改掉了——
     * 在真库上侥幸能过（库里那一行还是旧值），在内存替身上必然失败（存的就是同一个对象），
     * 于是单测红、真机绿，或者反过来。让推进返回新实例，判断依据才与实现无关。
     *
     * <p>只在需要「条件回写」的地方用它；顺序推进的单线程路径仍用 {@link #transitTo}。
     */
    public ImportTask advancedTo(ImportTaskState target) {
        ImportTask advanced = reconstitute(id, taskNo, taskType, sourceChannel, fileName, storagePath,
                totalRows, createdBy, state, successRows, failedRows, errorSummary, startedAt, finishedAt);
        advanced.transitTo(target);
        return advanced;
    }

    /**
     * 解析完成后确认本批总行数（`待校验` 建任务时未知，传 {@code null}）。
     *
     * <p><b>为什么必须有这个方法：</b>受理时传的是 `null`（解析前未知，不用 0 冒充），
     * 而 AC-01 要求「总行数 = 成功 + 失败」，进度百分比也以它为分母。
     * 没有写入点时，任务跑到「成功」仍然是 `total = 0`，界面上看着像「什么都没解析出来」。
     *
     * <p><b>只允许写一次，且不得小于已记行数：</b>改小会让「成功 + 失败 &gt; 总数」，
     * 改大则说明文件被重新解析过——两者都会让 AC-01 的等式失效。
     */
    public void recordTotal(int total) {
        if (total < 0) {
            throw new IllegalArgumentException("总行数不能为负：" + total);
        }
        if (totalRows != null && totalRows != total) {
            throw new IllegalArgumentException("总行数已确定，不得改写：" + totalRows + " → " + total);
        }
        if (total < successRows + failedRows) {
            throw new IllegalArgumentException(
                    "总行数（" + total + "）小于已记行的成功 + 失败（" + (successRows + failedRows) + "）");
        }
        this.totalRows = total;
    }

    /**
     * 记入本批已完成的行数（覆盖式，不是累加式——每次刷新的是「当前累计」）。
     *
     * <p>回退与超总数都拒：前者说明重复解析，后者说明行号或计数逻辑有错，两者都会让 AC-01 的
     * 「总行数 = 成功 + 失败」不成立。
     */
    public void recordRows(int success, int failed) {
        if (success < 0 || failed < 0) {
            throw new IllegalArgumentException("行数不能为负");
        }
        if (success + failed < successRows + failedRows) {
            throw new IllegalArgumentException(
                    "行计数不允许回退：" + (successRows + failedRows) + " → " + (success + failed));
        }
        if (totalRows != null && success + failed > totalRows) {
            throw new IllegalArgumentException(
                    "成功 + 失败（" + (success + failed) + "）超过总行数（" + totalRows + "）");
        }
        this.successRows = success;
        this.failedRows = failed;
    }

    /** 失败落终态的唯一入口：先记原因，再走转移表（{@code 入库中 → 失败}）。 */
    public void fail(String reason) {
        this.errorSummary = fitColumn(requireText(reason, "失败原因不能为空"));
        transitTo(ImportTaskState.FAILED);
    }

    /**
     * 格式级整批拒绝落 {@code 校验失败}：同样先记原因再走转移表（{@code 校验中 → 校验失败}）。
     *
     * <p>与 {@link #fail(String)} 分成两个方法而不是共用一个「落终态 + 原因」：
     * 两者的**出边源头不同**（前者只能从 {@code 入库中}，后者只能从 {@code 校验中}），
     * 合并就得在方法内部先判当前状态再选目标，等于把转移表复制了一份。
     *
     * <p>plan 5.1 要求「整批拒绝须给出逐行错误说明」——所以原因必填，不能只改状态。
     */
    public void reject(String reason) {
        this.errorSummary = fitColumn(requireText(reason, "整批拒绝原因不能为空"));
        transitTo(ImportTaskState.VALIDATION_FAILED);
    }

    /**
     * 进度百分比，按「已处理行 / 总行数」向下取整。
     *
     * <p>总行数未知返回 0：没有分母就没有进度，编造一个 100 会让界面在未知状态下显示「已完成」。
     */
    public int progressPercent() {
        if (totalRows == null || totalRows == 0) {
            return 0;
        }
        int processed = successRows + failedRows;
        return Math.min(100, (int) Math.floor(processed * 100.0 / totalRows));
    }

    public Long id() {
        return id;
    }

    public String taskNo() {
        return taskNo;
    }

    public TaskType taskType() {
        return taskType;
    }

    public SourceChannel sourceChannel() {
        return sourceChannel;
    }

    public String fileName() {
        return fileName;
    }

    public String storagePath() {
        return storagePath;
    }

    public Integer totalRows() {
        return totalRows;
    }

    public Long createdBy() {
        return createdBy;
    }

    public ImportTaskState state() {
        return state;
    }

    public int successRows() {
        return successRows;
    }

    public int failedRows() {
        return failedRows;
    }

    public String errorSummary() {
        return errorSummary;
    }

    public LocalDateTime startedAt() {
        return startedAt;
    }

    public LocalDateTime finishedAt() {
        return finishedAt;
    }

    /** 必填引用缺失按「业务数据不合法」处理（IAE），不抛 NPE：{@code null} 来自调用方漏填，
     *  不是空指针解引用事故，前端应拿到 400 而不是 500。 */
    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String requireText(String value, String message) {
        String text = trimToNull(value);
        if (text == null) {
            throw new IllegalArgumentException(message);
        }
        return text;
    }

    /** {@code error_summary} 的列容量（V1 imp_task DDL）。任务级失败原因同样来自异常消息，长度不可控。 */
    static final int LENGTH_ERROR_SUMMARY = 1000;

    /** 截断标记（5 字符）：与 {@link ImportRowResult} 同一规则，被截过的原因仍可辨认。 */
    private static final String TRUNCATION_MARK = "…（截断）";

    /** 按列容量截断：超长原因不再把任务终态的落库本身炸成第二次 Data truncation。 */
    private static String fitColumn(String value) {
        if (value.length() <= LENGTH_ERROR_SUMMARY) {
            return value;
        }
        return value.substring(0, LENGTH_ERROR_SUMMARY - TRUNCATION_MARK.length()) + TRUNCATION_MARK;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
