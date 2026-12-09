package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.collection.domain.repository.JobTitleDirectory;
import com.njuit.ti.collection.infra.excel.ImportTemplateParser;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.web.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 模板导入的解析编排（plan 5.1 六步管道；tasks 5.3.2 / 6.5.3；SCN-01、REQ-01/02、AC-01/02/09）。
 *
 * <p><b>为什么需要这个类。</b>`ImportUploadService` 只落盘建任务、`FieldMappingService` 只推进状态、
 * `RowValidator` / `PostPersistService` 只处理「已经拿到的行」——2026-12-06 核查发现**没有任何东西
 * 把文件读出来交给它们**：任务永远停在「校验中」，`imp_row_result` 恒空。本类就是那根缺失的线。
 *
 * <p><b>异步、进程内、不落队列表</b>（plan 5.1「上传即返回、前端 3 秒轮询」）：一万行若在
 * HTTP 请求里跑完，必然撞网关 60 秒超时，前端只看到 504 而任务其实还在跑。固定 2 线程 +
 * 有界队列，**拒绝即显式失败**（`AbortPolicy`）——静默丢弃会让界面永远停在「校验中」。
 *
 * <p><b>五步推进顺序不可调换</b>：落总行数 → 逐行校验 → 入库（先「待入库」再「入库中」）→
 * 回写成功/失败 → 终态「成功」。每步都经 `ImportTaskService`，状态机非法边由枚举抛 40901。
 *
 * <p><b>来源两要素的补齐（P-59 ③）。</b>模板可能没有「来源渠道」「采集时间」两列（标准模板有，
 * 客户表往往没有），而 `RowValidator` 第一条就查它们。故解析后按「列里有就用列里的、
 * 没有就用任务上的渠道 + 解析时刻」补齐，**不因为缺列就整批拒收**。采集时刻取解析时刻
 * （`imp_task` 没有 `collected_at` 列，上传时传的 `collectedAt` 无处可存，见 P-59）。
 *
 * <p><b>入库前置：`jobTitleId` 查不到就建档（v4.85，P-42 裁决）。</b>`job_post.job_title_id` NOT NULL，
 * 而新客户表里的企业与职位在库里往往不存在。v4.85 之前这里只能逐行拒收（采集侧对
 * `ent_enterprise` / `job_title` 只有 SELECT），结果是「导入」只对存量库有效。
 * 现在按人工在映射环节选定的省份 + 行内城市**当场建档**（`V11` 补了 INSERT，仍不授 UPDATE / DELETE）。
 *
 * <p>建档失败（省份非法、名称非法、唯一键冲突后仍取不到 id）**仍然逐行拒收**并写明是哪家企业
 * 哪个职位、失败原因是什么——建档是一条新引入的失败路径，不能因为它「应该总能成功」就不报。
 *
 * <p><b>本类不是「谁都能跑」的。</b>启动闸门在 {@code FieldMappingService#confirm}（条件回写），
 * 所以正常情况下不会有第二个执行者。万一有（重复提交绕过了闸门、运维手工把状态改回去），
 * 状态机的 40901 表示「这条任务不归我」——此时**放弃本次运行**并留 WARN，绝不 {@code fail()}，
 * 否则会把别人正在推进的任务改成「失败」（P-93 的真机现象）。
 */
@Profile("!test")
@Service
public final class ImportJobRunner implements ImportJobLauncher {

    private static final Logger log = LoggerFactory.getLogger(ImportJobRunner.class);
    private static final DateTimeFormatter COLLECT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int WORKERS = 2;
    private static final int QUEUE_CAPACITY = 64;

    private final ImportTaskRepository tasks;
    private final ImportTaskService taskService;
    private final RowValidator validator;
    private final PostPersistService persistence;
    private final JobTitleDirectory jobTitles;
    private final FileStorage storage;
    private final ImportTaggingService tagging;
    private final ImportTemplateParser parser = new ImportTemplateParser();
    private final ThreadPoolExecutor executor;

    public ImportJobRunner(ImportTaskRepository tasks, ImportTaskService taskService,
                           RowValidator validator, PostPersistService persistence,
                           JobTitleDirectory jobTitles, FileStorage storage,
                           ImportTaggingService tagging) {
        this.tasks = requireArg(tasks, "导入任务仓储不能为空");
        this.taskService = requireArg(taskService, "导入任务服务不能为空");
        this.validator = requireArg(validator, "逐行校验器不能为空");
        this.persistence = requireArg(persistence, "逐行入库服务不能为空");
        this.jobTitles = requireArg(jobTitles, "已建档职位目录不能为空");
        this.storage = requireArg(storage, "文件存储端口不能为空");
        this.tagging = requireArg(tagging, "导入打标服务不能为空");

        AtomicInteger seq = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(WORKERS, WORKERS, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "import-job-" + seq.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @Override
    public void launch(long taskId, String enterpriseProvince) {
        try {
            executor.execute(() -> run(taskId, enterpriseProvince));
        } catch (RejectedExecutionException e) {
            // 队列满不是「稍后就好」：任务停在「校验中」且没人会再推进它，必须让调用方看见
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "导入队列已满（" + QUEUE_CAPACITY + " 个任务在排队），请稍后重新提交映射");
        }
    }

    /**
     * 跑完一整条管道。任何异常都必须把任务推到终态之一——停在「校验中」等于永远转圈。
     */
    void run(long taskId, String enterpriseProvince) {
        ImportTask task = tasks.findById(taskId).orElse(null);
        if (task == null) {
            log.warn("导入任务 {} 在解析开始时已不存在，跳过", taskId);
            return;
        }
        try {
            Parsed parsed = readAndValidate(task);
            if (parsed.rows().isEmpty()) {
                taskService.rejectBatch(taskId, "模板第 2 行起没有任何数据行（空文件或表头后全空）");
                return;
            }
            taskService.recordTotal(taskId, parsed.rows().size());

            // 标签映射（v4.91）：在校验之后、入库之前。放在这里而不是入库后，是因为
            // 标签要与帖子同一批落库；放在状态推进之后，是因为「打标中」对用户来说仍是
            // 「这次导入还在准备」，不该显示成「待入库」——那会让人以为已经写进去了。
            Map<Integer, ImportTaggingService.RowTags> tags = tagRows(parsed);

            List<PostPersistService.PendingRow> pending = resolveTargets(task, parsed, enterpriseProvince);
            int rejected = countRejected(pending);
            taskService.completeValidation(taskId, pending.size() - rejected, rejected);

            taskService.beginStorage(taskId);
            PostPersistService.PersistSummary summary = persistence.persist(taskId, pending, tags);
            taskService.markStored(taskId, summary.successRows(), summary.failedRows());
            log.info("导入任务 {} 完成：共 {} 行，成功 {}，失败 {}", taskId, parsed.rows().size(),
                    summary.successRows(), summary.failedRows());
        } catch (UnreadableTemplate e) {
            // 文件读不出/解析不了属「格式级整批拒绝」：此时没有可信的行边界，逐行受理无从谈起
            markRejected(taskId, e.getMessage());
        } catch (RuntimeException e) {
            if (isNotMine(e)) {
                // 40901 = 状态已被别的执行者推进：本次运行是重复启动，**放弃**而不是落「失败」。
                // 原实现会把正在入库/已入库的任务打成失败（真机上表现为「任务失败、逐行结果却有成功的」），
                // 那是把并发问题错记成数据问题。放弃必须留痕，故 WARN 而非静默返回。
                log.warn("导入任务 {} 已被别的执行者推进，本次运行放弃：{}", taskId, messageOf(e));
                return;
            }
            log.error("导入任务 {} 解析失败", taskId, e);
            markFailed(taskId, messageOf(e));
        }
    }

    /** 状态机拒绝（40901）说明「这条任务不是我能推进的」，与真实故障要分开处理。 */
    private static boolean isNotMine(RuntimeException e) {
        return e instanceof BusinessException business
                && business.getErrorCode() == ErrorCode.STATE_CONFLICT;
    }

    /** 读文件 → 逐行校验；缺来源列时补齐渠道与采集时刻。 */
    private Parsed readAndValidate(ImportTask task) {
        byte[] bytes;
        try {
            bytes = storage.read(task.storagePath());
        } catch (RuntimeException e) {
            throw new UnreadableTemplate("读取已上传文件失败：" + messageOf(e) + "，请重新上传");
        }

        List<ImportTemplateParser.ParsedRow> raw = new ArrayList<>();
        try {
            parser.parse(new ByteArrayInputStream(bytes), raw::add);
        } catch (RuntimeException e) {
            throw new UnreadableTemplate("模板无法解析（需 xlsx，且第一行为表头）：" + messageOf(e));
        }

        LocalDateTime collectAt = LocalDateTime.now().withNano(0);
        List<RowValidator.Row> rows = new ArrayList<>(raw.size());
        for (ImportTemplateParser.ParsedRow row : raw) {
            rows.add(new RowValidator.Row(row.rowNo(),
                    withProvenance(row.values(), task.sourceChannel(), collectAt)));
        }
        List<RowValidator.RowVerdict> verdicts = validator.validate(rows);
        return new Parsed(rows, verdicts);
    }

    /**
     * 把「已通过校验的行」装配成待入库行：查不到的企业 / 职位当场建档，装配失败则逐行拒收。
     *
     * <p><b>建档失败也是一条正常的失败路径</b>：省份非法、名称非法、唯一键冲突后仍取不到 id
     * 都会走到 {@code catch}，按行拒收并把原因写进 `imp_row_result`——整批继续（AC-02），
     * 不因为「建档一般都能成功」就把异常吞成整批 50000。
     *
     * <p>校验通过但装配失败（领域不变量最后一道闸）同样按拒收处理。
     */
    /**
     * 对本批**通过校验**的行打标（T-07）。拒收行不打：它们的帖根本不会入库，
     * 打标只会白烧一次模型额度，还会在逐行结果里给出「有标签却失败」的矛盾记录。
     *
     * <p><b>异常不外抛。</b>打标是附加信息，读候选集失败、模型超时都不该让 1000 行回滚；
     * 但也不能安静地变成「无标签」——全部记为未打标并写原因（AC-73）。
     */
    private Map<Integer, ImportTaggingService.RowTags> tagRows(Parsed parsed) {
        Map<Integer, Map<String, String>> valuesByRow = new HashMap<>();
        for (RowValidator.Row row : parsed.rows()) {
            valuesByRow.put(row.rowNo(), row.values());
        }
        List<ImportTaggingService.Item> items = new ArrayList<>();
        for (RowValidator.RowVerdict verdict : parsed.verdicts()) {
            if (!verdict.accepted()) {
                continue;
            }
            Map<String, String> values = valuesByRow.get(verdict.rowNo());
            if (values == null) {
                continue;
            }
            items.add(new ImportTaggingService.Item(verdict.rowNo(),
                    ImportValues.text(values, "titleNameRaw"),
                    ImportValues.text(values, "jdText")));
        }
        if (items.isEmpty()) {
            return Map.of();
        }
        try {
            return tagging.tag(items);
        } catch (RuntimeException e) {
            log.error("导入任务打标异常，本批全部记为未打标", e);
            Map<Integer, ImportTaggingService.RowTags> fallback = new HashMap<>();
            for (ImportTaggingService.Item item : items) {
                fallback.put(item.rowNo(), ImportTaggingService.RowTags.failed("打标异常：" + messageOf(e)));
            }
            return fallback;
        }
    }

    private List<PostPersistService.PendingRow> resolveTargets(ImportTask task, Parsed parsed,
                                                               String enterpriseProvince) {
        Map<Integer, Map<String, String>> valuesByRow = new HashMap<>();
        for (RowValidator.Row row : parsed.rows()) {
            valuesByRow.put(row.rowNo(), row.values());
        }

        List<PostPersistService.PendingRow> pending = new ArrayList<>(parsed.verdicts().size());
        for (RowValidator.RowVerdict verdict : parsed.verdicts()) {
            if (!verdict.accepted()) {
                pending.add(PostPersistService.PendingRow.rejected(verdict.rowNo(),
                        verdict.errorField(), verdict.errorMessage()));
                continue;
            }
            Map<String, String> values = valuesByRow.get(verdict.rowNo());
            String enterprise = ImportValues.text(values, "enterpriseNameRaw");
            String title = ImportValues.text(values, "titleNameRaw");
            SourceChannel channel = channelOf(values, task.sourceChannel());
            long jobTitleId;
            try {
                jobTitleId = jobTitles.resolveOrCreate(enterprise, title,
                        ImportValues.text(values, "workCity"), enterpriseProvince, channel);
            } catch (RuntimeException e) {
                pending.add(PostPersistService.PendingRow.rejected(verdict.rowNo(), "titleNameRaw",
                        "企业与职位建档失败：企业「" + enterprise + "」/ 职位「" + title
                                + "」，原因：" + messageOf(e)));
                continue;
            }
            try {
                pending.add(PostPersistService.PendingRow.of(verdict.rowNo(),
                        JobPostFactory.assemble(jobTitleId, channel, values)));
            } catch (RuntimeException e) {
                pending.add(PostPersistService.PendingRow.rejected(verdict.rowNo(), null, messageOf(e)));
            }
        }
        return pending;
    }

    /**
     * 补齐来源两要素（P-59 ③）：模板列有值就用，没有就用任务上的渠道与解析时刻。
     *
     * <p>复制成 `HashMap` 再写：`ParsedRow.values()` 是 `Map.copyOf` 出来的不可变副本，
     * 直接写会抛 `UnsupportedOperationException`，而那个异常会被当成「解析失败」整批拒收。
     */
    private static Map<String, String> withProvenance(Map<String, String> values,
                                                      SourceChannel channel, LocalDateTime collectAt) {
        Map<String, String> filled = new HashMap<>(values);
        if (ImportValues.text(filled, "sourceChannel") == null) {
            filled.put("sourceChannel", channel.code());
        }
        if (ImportValues.text(filled, "collectTime") == null) {
            filled.put("collectTime", collectAt.format(COLLECT_TIME));
        }
        return filled;
    }

    /** 行内渠道合法就采用（模板常写「招聘平台公开信息」），否则退回任务渠道。 */
    private static SourceChannel channelOf(Map<String, String> values, SourceChannel fallback) {
        return SourceChannel.of(ImportValues.text(values, "sourceChannel")).orElse(fallback);
    }

    private static int countRejected(List<PostPersistService.PendingRow> pending) {
        int rejected = 0;
        for (PostPersistService.PendingRow row : pending) {
            if (row.rejected()) {
                rejected++;
            }
        }
        return rejected;
    }

    /** 校验中 → 校验失败；已过这一步（状态已推进）时退回「失败」，不让状态机异常盖住真实原因。 */
    private void markRejected(long taskId, String reason) {
        try {
            taskService.rejectBatch(taskId, reason);
        } catch (RuntimeException e) {
            markFailed(taskId, reason);
        }
    }

    private void markFailed(long taskId, String reason) {
        try {
            taskService.fail(taskId, reason);
        } catch (RuntimeException e) {
            // 状态已不是「入库中」时 fail() 也会 40901：此时没有合法终态可写，只能留日志（不静默）
            log.error("导入任务 {} 无法落失败终态：{} / 原因：{}", taskId, messageOf(e), reason);
        }
    }

    private static String messageOf(Throwable e) {
        String message = NestedExceptionUtils.getMostSpecificCause(e).getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /** 解析结果：行与逐行结论。 */
    private record Parsed(List<RowValidator.Row> rows, List<RowValidator.RowVerdict> verdicts) {
    }

    /** 文件级不可解析（区别于「某一行不合规」）。 */
    private static final class UnreadableTemplate extends RuntimeException {
        private UnreadableTemplate(String message) {
            super(message);
        }
    }
}
