package com.njuit.ti.collection.application;

import com.alibaba.excel.EasyExcel;
import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.collection.domain.repository.JobTitleDirectory;
import com.njuit.ti.collection.infra.storage.InMemoryFileStorage;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 模板导入的解析编排（tasks 6.5.3；plan 5.1 六步管道；SCN-01、REQ-01/02、AC-02/AC-09）。
 *
 * <p><b>为什么这个类必须有单测</b>：它是 2026-12-06 核查发现的那根「缺失的线」——
 * 上传、校验、入库三个环节各自都有实现与测试，但没有任何东西把文件读出来交给它们，
 * 结果是任务永远停在「校验中」、{@code imp_row_result} 恒空。这种「各段都对、整条不通」
 * 的缺口，只有在**装配层**有断言才能被提前发现，而不是等真机截图报错。
 *
 * <p><b>v4.85 起第四步的语义变了</b>：未建档的企业 / 职位不再一律拒收，而是按
 * 「省份 + 城市」建档（P-42 裁决，`V11` 补了 INSERT）。所以这里的 Fake 目录要能「建」，
 * 并且**要断言省份真的透传到建档次**——省份参数是端到端最容易断的一环：
 * Controller 校验了、Runner 忘了传，编译不会报错，真机上表现为「所有行都按空省份建档」。
 *
 * <p><b>三类终态仍要分清</b>：跑通（成功）、逐行拒收（建档失败或徽章缺失仍要入库其余行）、
 * 整批拒绝（空文件 / 文件读不出）。把「文件级不可解析」也当逐行失败，
 * 界面会出现「0 成功 0 失败、状态失败、但没有一行原因」的黑箱。
 */
@DisplayName("6.5.3 导入解析编排（plan 5.1 六步）")
class ImportJobRunnerTest {

    private static final String ENTERPRISE = "南京云启软件有限公司";
    private static final String PROVINCE = "江苏";
    private static final long JOB_TITLE_ID = 88L;

    private InMemoryImportTaskRepository tasks;
    private InMemoryImportRowResultRepository rowResults;
    private InMemoryJobPostRepository posts;
    private InMemoryFileStorage storage;
    private ImportTaskService taskService;
    private FakeDirectory directory;
    private ImportJobRunner runner;

    @BeforeEach
    void setUp() {
        tasks = new InMemoryImportTaskRepository();
        rowResults = new InMemoryImportRowResultRepository();
        posts = new InMemoryJobPostRepository();
        storage = new InMemoryFileStorage();
        taskService = new ImportTaskService(tasks, rowResults);

        directory = new FakeDirectory();
        runner = new ImportJobRunner(tasks, taskService, new RowValidator(),
                new PostPersistService(tasks, posts, rowResults, tagRows -> 0), directory, storage,
                new ImportTaggingService(request -> ExtractResult.unavailable("测试环境未配置模型"),
                        () -> java.util.List.of()));
    }

    /**
     * 正常流水：已建档的一行直接入库、未建档的一行走建档、缺原始出处的一行拒收。
     *
     * <p>拒收原因必须写清是哪一类：① 建档失败（库里建不出来）；
     * ② 缺少原始出处（DC-01 的来源三要素）。前者是「系统没建成」，后者是「文件里没写」，
     * 界面文案必须能区分，否则用户不知道是去补数据还是补模板。
     */
    @Test
    @DisplayName("已建档复用、未建档建档、缺出处拒收（AC-02 行级受理）")
    void persistsValidRowsAndCreatesMissingEntities() {
        long taskId = newTask(xlsx(
                List.of("职位名称", "企业名称", "工作城市", "原始链接", "发布时间", "招聘人数", "职位描述"),
                List.of("Java 开发工程师", ENTERPRISE, "南京", "https://example.com/jobs/1",
                        "2026-01-05 09:00:00", "3", "负责后端服务开发与维护"),
                List.of("测试工程师", "苏州恒锐信息科技有限公司", "苏州", "https://example.com/jobs/2",
                        "2026-01-06 09:00:00", "1", "负责测试用例设计与执行"),
                List.of("前端开发工程师", ENTERPRISE, "南京", "",
                        "2026-01-07 09:00:00", "2", "负责前端页面开发")));

        runner.run(taskId, PROVINCE);

        ImportTask task = tasks.findById(taskId).orElseThrow();
        assertThat(task.state()).isEqualTo(ImportTaskState.SUCCESS);
        assertThat(task.totalRows()).isEqualTo(3);
        assertThat(task.successRows()).isEqualTo(2);
        assertThat(task.failedRows()).isEqualTo(1);

        assertThat(rowResults.findByTask(taskId))
                .hasSize(3)
                .extracting(ImportRowResult::result)
                .containsExactly(RowResult.SUCCESS, RowResult.SUCCESS, RowResult.FAILURE);
        List<String> failures = rowResults.findByTask(taskId).stream()
                .filter(r -> r.result() == RowResult.FAILURE)
                .map(ImportRowResult::errorMessage)
                .toList();
        assertThat(failures).anySatisfy(message -> assertThat(message).contains("缺少原始出处"));

        assertThat(posts.all()).hasSize(2);
        assertThat(posts.all()).extracting(JobPost::jobTitleId)
                .containsExactlyInAnyOrder(JOB_TITLE_ID, FakeDirectory.FIRST_CREATED_ID);
        JobPost created = posts.all().stream()
                .filter(p -> p.jobTitleId() == FakeDirectory.FIRST_CREATED_ID)
                .findFirst().orElseThrow();
        assertThat(created.titleNameRaw()).isEqualTo("测试工程师");
        // 模板没写「来源渠道」「采集时间」两列，编排必须补齐（P-59 ③）
        assertThat(created.sourceChannel()).isEqualTo(SourceChannel.TEMPLATE_IMPORT);
        assertThat(created.collectTime()).isNotNull();

        // 省份是建档的前置常量，必须真的传到目录端口——断在编译期之前最容易被忽略的一环
        assertThat(directory.lastProvince).isEqualTo(PROVINCE);
        assertThat(directory.createdKeys).containsExactly("苏州恒锐信息科技有限公司|测试工程师");
    }

    /** 建档失败（例如省份被写坏）：该行拒收并把原因写进逐行结果，其余行照常入库。 */
    @Test
    @DisplayName("建档失败逐行拒收，给出企业与职位（不吞成整批故障）")
    void createFailureRejectsThatRowOnly() {
        directory.failOnCreate = true;
        long taskId = newTask(xlsx(
                List.of("职位名称", "企业名称", "工作城市", "原始链接", "发布时间", "招聘人数", "职位描述"),
                List.of("Java 开发工程师", ENTERPRISE, "南京", "https://example.com/jobs/1",
                        "2026-01-05 09:00:00", "3", "负责后端服务开发与维护"),
                List.of("测试工程师", "苏州恒锐信息科技有限公司", "苏州", "https://example.com/jobs/2",
                        "2026-01-06 09:00:00", "1", "负责测试用例设计与执行")));

        runner.run(taskId, PROVINCE);

        ImportTask task = tasks.findById(taskId).orElseThrow();
        assertThat(task.state()).isEqualTo(ImportTaskState.SUCCESS);
        assertThat(task.successRows()).isEqualTo(1);
        assertThat(task.failedRows()).isEqualTo(1);

        List<String> failures = rowResults.findByTask(taskId).stream()
                .filter(r -> r.result() == RowResult.FAILURE)
                .map(ImportRowResult::errorMessage)
                .toList();
        assertThat(failures).anySatisfy(message -> assertThat(message)
                .contains("企业与职位建档失败")
                .contains("苏州恒锐信息科技有限公司")
                .contains("测试工程师"));
        assertThat(posts.all()).hasSize(1);
    }

    /** 空文件（只有表头）：整批拒绝，状态「校验失败」并写明原因，不是「成功 0 行」。 */
    @Test
    @DisplayName("空模板整批拒绝")
    void emptyTemplateIsRejectedAsWholeBatch() {
        long taskId = newTask(xlsx(
                List.of("职位名称", "企业名称", "工作城市", "原始链接")));

        runner.run(taskId, PROVINCE);

        ImportTask task = tasks.findById(taskId).orElseThrow();
        assertThat(task.state()).isEqualTo(ImportTaskState.VALIDATION_FAILED);
        assertThat(task.errorSummary()).contains("没有任何数据行");
        assertThat(rowResults.findByTask(taskId)).isEmpty();
        assertThat(posts.all()).isEmpty();
    }

    /** 文件读不出：同样整批拒绝，且不能留任务在「校验中」转圈。 */
    @Test
    @DisplayName("文件读不出整批拒绝，不留在校验中")
    void unreadableFileIsRejectedNotLeftRunning() {        ImportTask task = taskService.create(new ImportTaskService.NewImportTask(
                TaskType.TEMPLATE_IMPORT, SourceChannel.TEMPLATE_IMPORT,
                "岗位模板.xlsx", "import/缺文件.xlsx", null, 1L));
        long taskId = taskService.beginValidation(task.id()).id();

        runner.run(taskId, PROVINCE);

        assertThat(tasks.findById(taskId).orElseThrow().state())
                .isEqualTo(ImportTaskState.VALIDATION_FAILED);
        assertThat(tasks.findById(taskId).orElseThrow().errorSummary())
                .contains("读取已上传文件失败");
    }

    /**
     * 重复启动（真机故障回归，P-93）：任务已经被别的执行者推进到「入库中」，
     * 本条运行抢不到推进权，**必须放弃而不是落「失败」**。
     *
     * <p>原实现把它当普通异常走 {@code markFailed}，于是正常入库的任务被打成「失败」，
     * 同时逐行结果里已经有了成功行——用户看到的是自相矛盾的两个结论。
     * 「放弃」与「失败」是两件事：前者是并发去重，后者是真故障，
     * 混在一起就再也分不清「数据有问题」还是「有人点了两次」。
     */
    @Test
    @DisplayName("状态被别的执行者推进时放弃，不落失败终态")
    void abandonsWhenAnotherRunnerOwnsTheTask() {
        long taskId = newTask(xlsx(
                List.of("职位名称", "企业名称", "工作城市", "原始链接", "发布时间", "招聘人数", "职位描述"),
                List.of("Java 开发工程师", ENTERPRISE, "南京", "https://example.com/jobs/1",
                        "2026-01-05 09:00:00", "3", "负责后端服务开发与维护")));

        ImportTask inProgress = tasks.findById(taskId).orElseThrow();
        inProgress.transitTo(ImportTaskState.PENDING_STORAGE);
        inProgress.transitTo(ImportTaskState.STORING);
        tasks.save(inProgress);

        runner.run(taskId, PROVINCE);

        ImportTask after = tasks.findById(taskId).orElseThrow();
        assertThat(after.state()).isEqualTo(ImportTaskState.STORING);
        assertThat(after.errorSummary()).isNull();
        assertThat(rowResults.findByTask(taskId)).isEmpty();
        assertThat(posts.all()).isEmpty();
    }

    /** 造一个「已上传、已确认映射（校验中）」的任务，文件内容由给定的 xlsx 决定。 */
    private long newTask(byte[] xlsx) {
        String path = storage.store("批量导入.xlsx", xlsx);
        ImportTask task = taskService.create(new ImportTaskService.NewImportTask(
                TaskType.TEMPLATE_IMPORT, SourceChannel.TEMPLATE_IMPORT,
                "批量导入.xlsx", path, null, 1L));
        return taskService.beginValidation(task.id()).id();
    }

    /** 表头 + 若干数据行（无数据行即空模板）。 */
    @SafeVarargs
    private static byte[] xlsx(List<String> headers, List<String>... rows) {
        List<List<String>> head = new ArrayList<>();
        for (String header : headers) {
            head.add(List.of(header));
        }
        List<List<String>> data = new ArrayList<>();
        for (List<String> row : rows) {
            data.add(List.of(row.toArray(new String[0])));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).head(head).autoCloseStream(false).sheet("导入模板").doWrite(data);
        return out.toByteArray();
    }

    /**
     * 目录假件：{@code ENTERPRISE} 视为已建档，其余走「建档」并分配递增 id。
     *
     * <p>它同时记录省份与建过哪些键——把「参数透传」变成可断言的事实，
     * 否则 Runner 少传一个参数，编译不会报错、单测也全绿。
     */
    private static final class FakeDirectory implements JobTitleDirectory {

        static final long FIRST_CREATED_ID = 100L;

        private final Map<String, Long> created = new LinkedHashMap<>();
        private final List<String> createdKeys = new ArrayList<>();
        private boolean failOnCreate;
        private String lastProvince;

        @Override
        public Optional<Long> findJobTitleId(String enterprise, String title) {
            return ENTERPRISE.equals(enterprise) ? Optional.of(JOB_TITLE_ID) : Optional.empty();
        }

        @Override
        public long resolveOrCreate(String enterprise, String title, String city, String province,
                                    SourceChannel channel) {
            lastProvince = province;
            if (ENTERPRISE.equals(enterprise)) {
                return JOB_TITLE_ID;
            }
            if (failOnCreate) {
                throw new IllegalArgumentException("省份「" + province + "」不是省级行政区");
            }
            String key = enterprise + "|" + title;
            Long id = created.get(key);
            if (id == null) {
                id = FIRST_CREATED_ID + created.size();
                created.put(key, id);
                createdKeys.add(key);
            }
            return id;
        }
    }
}
