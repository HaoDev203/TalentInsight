package com.njuit.ti.collection.application;

import com.alibaba.excel.EasyExcel;
import com.njuit.ti.collection.config.CollectionConfig;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.infra.storage.InMemoryFileStorage;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 字段映射建议（**T-05**；tasks 6.5.4；ai-prompts §5、SCN-01、REQ-01、AC-01）。
 *
 * <p><b>为什么必须覆盖「编造字段」「重复字段」「别名冲突」三类</b>：§5.4 的三条后端校验
 * 是这套方案唯一的护栏。模型输出永远可能不合结构（提示词契约只降低概率，不保证），
 * 校验若形同虚设，界面上会出现「一表头对两列」这种提交必被 40001 打回的建议，
 * 而用户完全看不出是哪条造成的。
 *
 * <p><b>为什么钉住「别名命中不调模型」</b>：这是花费上的判据，不是实现细节。
 * 14 个标准表头全能被别名命中，每次都送模型等于每次导入多花一次 token 额度，
 * 且把一个本来确定的答案交给一个不确定的来源。断言的是「模型调用次数为 0」，
 * 而不是「结果看起来对」——后者在多发一次调用时同样成立。
 */
@DisplayName("6.5.4 字段映射建议 T-05（AI-prompts §5）")
class FieldMappingSuggestServiceTest {

    private InMemoryImportTaskRepository tasks;
    private InMemoryFileStorage storage;
    private StubLlm llm;
    private FieldMappingSuggestService service;

    @BeforeEach
    void setUp() {
        tasks = new InMemoryImportTaskRepository();
        storage = new InMemoryFileStorage();
        llm = new StubLlm();
        FieldMappingService fieldMapping = new FieldMappingService(tasks,
                CollectionConfig.defaultHeaderAliases(), CollectionConfig.defaultRequiredFields());
        service = new FieldMappingSuggestService(tasks, storage, fieldMapping, llm);
    }

    /** 标准表头全部能被别名命中：一条建议都不该来自模型（省掉一次调用）。 */
    @Test
    void aliasHitsDoNotCallModel() {
        long taskId = newTask("职位名称", "公司名称", "城市");

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        assertThat(batch.suggestions()).hasSize(3);
        assertThat(batch.suggestions())
                .allSatisfy(s -> {
                    assertThat(s.matchType()).isEqualTo("完全匹配");
                    assertThat(s.confidence()).isEqualTo(1.0);
                })
                .extracting(FieldMappingSuggestService.Suggestion::targetField)
                .containsExactlyInAnyOrder("titleNameRaw", "enterpriseNameRaw", "workCity");
        assertThat(batch.unrecognized()).isEmpty();
        assertThat(batch.modelReason()).isNull();
        assertThat(llm.calls).isZero();
    }

    /** 别名没命中的表头交给模型做语义匹配。 */
    @Test
    void modelFillsSemanticMatch() {
        long taskId = newTask("职位名称", "公司名称", "工作城市", "福利待遇");
        llm.result = ExtractResult.ok("""
                [{"header":"福利待遇","targetFieldKey":"jdText","targetFieldLabel":"职位描述",
                  "matchType":"语义匹配","confidence":0.66,"reason":"福利通常写在职位描述里"}]
                """);

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        assertThat(batch.suggestions()).hasSize(4);
        FieldMappingSuggestService.Suggestion added = batch.suggestions().get(3);
        assertThat(added.sourceColumn()).isEqualTo("福利待遇");
        assertThat(added.targetField()).isEqualTo("jdText");
        assertThat(added.matchType()).isEqualTo("语义匹配");
        assertThat(added.confidence()).isEqualTo(0.66);
        assertThat(added.reason()).isEqualTo("福利通常写在职位描述里");
        assertThat(batch.unrecognized()).isEmpty();
        assertThat(batch.modelReason()).isNull();
        assertThat(llm.calls).isEqualTo(1);
    }

    /** 模型编造系统列外的字段：整条丢弃，表头仍留在「无法识别」里交人工。 */
    @Test
    void fabricatedTargetFieldIsDiscarded() {
        long taskId = newTask("职位名称", "公司名称", "工作城市", "薪资范围");
        llm.result = ExtractResult.ok("""
                [{"header":"薪资范围","targetFieldKey":"salaryRange","matchType":"语义匹配",
                  "confidence":0.9,"reason":"薪资区间"}]
                """);

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        assertThat(batch.suggestions())
                .extracting(FieldMappingSuggestService.Suggestion::targetField)
                .containsExactlyInAnyOrder("titleNameRaw", "enterpriseNameRaw", "workCity");
        assertThat(batch.unrecognized()).containsExactly("薪资范围");
    }

    /** 两个表头都想映射到同一列：只留更可信的一条，另一条留在「无法识别」。 */
    @Test
    void sameTargetFieldKeepsTheMoreTrustedOne() {
        long taskId = newTask("职位名称", "公司名称", "工作城市", "职责说明", "员工福利");
        llm.result = ExtractResult.ok("""
                [{"header":"职责说明","targetFieldKey":"jdText","matchType":"语义匹配",
                  "confidence":0.6,"reason":"职责即描述"},
                 {"header":"员工福利","targetFieldKey":"jdText","matchType":"语义匹配",
                  "confidence":0.85,"reason":"福利写在描述里"}]
                """);

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        List<FieldMappingSuggestService.Suggestion> jd = batch.suggestions().stream()
                .filter(s -> "jdText".equals(s.targetField())).toList();
        assertThat(jd).hasSize(1);
        assertThat(jd.get(0).sourceColumn()).isEqualTo("员工福利");
        assertThat(jd.get(0).confidence()).isEqualTo(0.85);
        assertThat(batch.unrecognized()).containsExactly("职责说明");
    }

    /**
     * 别名的「确定答案」不被模型的猜测挤掉。
     *
     * <p>模型把「职位名称」判成「职位描述」时，若不拦，列表里就会出现
     * 「职位名称 → titleNameRaw」与「职位名称 → jdText」两条同源建议；
     * 用户全选提交后 {@code FieldMapping} 以「一表头对两列」抛 40001。
     */
    @Test
    void modelCannotReassignHeaderAlreadyClaimedByAlias() {
        long taskId = newTask("职位名称", "公司名称", "工作城市");
        llm.result = ExtractResult.ok("""
                [{"header":"职位名称","targetFieldKey":"jdText","matchType":"语义匹配",
                  "confidence":0.95,"reason":"名称里带职责"}]
                """);

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        assertThat(batch.suggestions())
                .extracting(FieldMappingSuggestService.Suggestion::sourceColumn)
                .containsOnlyOnce("职位名称");
        assertThat(batch.suggestions().stream()
                .filter(s -> "职位名称".equals(s.sourceColumn()))
                .map(FieldMappingSuggestService.Suggestion::targetField))
                .containsExactly("titleNameRaw");
    }

    /** 「待确认」原样保留（不升级成确定），且该表头仍留在无法识别里。 */
    @Test
    void pendingMatchIsKeptAsPendingAndStillUnrecognized() {
        long taskId = newTask("职位名称", "公司名称", "工作城市", "补充说明");
        llm.result = ExtractResult.ok("""
                [{"header":"补充说明","targetFieldKey":"jdText","matchType":"待确认",
                  "confidence":0.4,"reason":"不确定是描述还是备注"}]
                """);

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        FieldMappingSuggestService.Suggestion pending = batch.suggestions().get(3);
        assertThat(pending.matchType()).isEqualTo("待确认");
        assertThat(batch.unrecognized()).containsExactly("补充说明");
    }

    /**
     * 模型不可用：**降级而不是报错**，且必须说清原因。
     *
     * <p>{@code LlmClient} 的「不可用」是独立第三态（BI-09）。回空列表等于告诉用户
     * 「这些表头没有可映射的字段」，与事实（没调到模型）不同；采集域当前也没有
     * {@code ti.llm.*} 配置（tasks P-61），真机上这条路必然走到，故不能沉默。
     */
    @Test
    void modelUnavailableFallsBackWithReason() {
        long taskId = newTask("职位名称", "公司名称", "工作城市", "福利待遇");
        llm.result = ExtractResult.unavailable("未配置 ti.llm.base-url");

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        assertThat(batch.suggestions()).hasSize(3);
        assertThat(batch.unrecognized()).containsExactly("福利待遇");
        assertThat(batch.modelReason()).contains("模型不可用").contains("未配置 ti.llm.base-url");
    }

    /** 模型返回一堆不是 JSON 的东西：一条都不采纳，但别名建议照旧可用。 */
    @Test
    void unparsableModelOutputIsIgnored() {
        long taskId = newTask("职位名称", "公司名称", "工作城市", "福利待遇");
        llm.result = ExtractResult.ok("抱歉，我无法完成这个任务。");

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        assertThat(batch.suggestions()).hasSize(3);
        assertThat(batch.unrecognized()).containsExactly("福利待遇");
        assertThat(batch.modelReason()).isNull();
    }

    /** 模型把 JSON 包在 ```json 围栏里：剥掉围栏后仍然采纳（格式漂亮与否不影响有效性）。 */
    @Test
    void fencedJsonIsAccepted() {
        long taskId = newTask("职位名称", "公司名称", "工作城市", "福利待遇");
        llm.result = ExtractResult.ok("""
                ```json
                [{"header":"福利待遇","targetFieldKey":"jdText","matchType":"语义匹配",
                  "confidence":0.7,"reason":"描述里会写福利"}]
                ```
                """);

        FieldMappingSuggestService.SuggestionBatch batch = service.suggest(taskId);

        assertThat(batch.suggestions()).hasSize(4);
        assertThat(batch.unrecognized()).isEmpty();
    }

    @Test
    void unknownTaskIs40401() {
        assertThatThrownBy(() -> service.suggest(9999))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
    }

    /** 任务上没有文件（接口接入等无文件任务）：40001 而不是 500。 */
    @Test
    void taskWithoutFileIs40001() {
        ImportTask task = tasks.save(new ImportTask(null, "TASK-NOFILE", TaskType.TEMPLATE_IMPORT,
                SourceChannel.TEMPLATE_IMPORT, null, null, null, 1L));

        assertThatThrownBy(() -> service.suggest(task.id()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    /** 造一个「已上传但未解析」的任务：文件真在存储里，表头由 xlsx 决定。 */
    private long newTask(String... headers) {
        byte[] xlsx = xlsx(headers);
        String path = storage.store("岗位模板.xlsx", xlsx);
        ImportTask task = tasks.save(new ImportTask(null, "TASK-" + headers.length,
                TaskType.TEMPLATE_IMPORT, SourceChannel.TEMPLATE_IMPORT,
                "岗位模板.xlsx", path, null, 1L));
        return task.id();
    }

    /** 只写表头、不写数据行：映射建议只需要表头，写数据行会让断言依赖无关内容。 */
    private static byte[] xlsx(String... headers) {
        List<List<String>> head = new ArrayList<>();
        for (String header : headers) {
            head.add(List.of(header));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).head(head).autoCloseStream(false).sheet("导入模板").doWrite(List.of());
        return out.toByteArray();
    }

    /** 可编程的模型替身：记录调用次数、按用例给定三态结果。 */
    private static final class StubLlm implements LlmClient {

        private ExtractResult result = ExtractResult.ok("[]");
        private int calls;

        @Override
        public ExtractResult call(LlmRequest request) {
            calls++;
            return result;
        }
    }
}
