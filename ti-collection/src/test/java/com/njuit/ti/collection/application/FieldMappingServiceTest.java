package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.FieldMapping;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link FieldMappingService} 的用例（tasks 3.1.3；SCN-01、REQ-01、AC-01、plan 5.1）。
 *
 * <p>三条判据的落法：
 * <ol>
 *   <li><b>表头自动识别</b>——别名表是构造入参（数据），不是类内常量；同一系统列的
 *       多个别名同时出现时只取首个命中，不因「列重复」中断导入；</li>
 *   <li><b>改映射后重跑不需要重新上传</b>——{@link FieldMappingService#confirm} 只收
 *       `taskId` + 映射，文件已在任务上；断言任务的文件名/存储路径/单号前后不变，
 *       且没有新建任务。tasks 原文写的是 `verify(upload, never())`，但全仓没有文件存储
 *       端口（映射由解析器读完后以表头+映射形式传入），故改为等价的行为断言（缺口 P-39）；</li>
 *   <li><b>必填未映射拒绝进入校验</b>——抛 40001，且任务状态停在「待校验」。</li>
 * </ol>
 */
@DisplayName("字段映射服务（3.1.3）")
class FieldMappingServiceTest {

    private static final Map<String, List<String>> ALIASES = Map.of(
            "titleName", List.of("职位名称", "岗位名称", "招聘职位"),
            "enterpriseNameRaw", List.of("企业名称", "公司名称"),
            "workCity", List.of("工作城市", "城市", "工作地点"));

    private static final Set<String> REQUIRED = Set.of("titleName", "enterpriseNameRaw", "workCity");

    private InMemoryImportTaskRepository taskRepository;
    private FieldMappingService service;

    @BeforeEach
    void setUp() {
        taskRepository = new InMemoryImportTaskRepository();
        service = new FieldMappingService(taskRepository, ALIASES, REQUIRED);
    }

    @Nested
    @DisplayName("自动识别")
    class AutoMap {

        @Test
        @DisplayName("标准表头按系统列名直接命中")
        void mapsStandardHeaders() {
            FieldMappingService.MappingResult result =
                    service.autoMap(List.of("titleName", "enterpriseNameRaw", "workCity"));

            assertThat(result.mapping().asView())
                    .containsEntry("titleName", "titleName")
                    .containsEntry("workCity", "workCity");
            assertThat(result.unrecognized()).isEmpty();
            assertThat(result.mapping().canProceed()).isTrue();
        }

        @Test
        @DisplayName("别名表命中：岗位名称 → titleName")
        void mapsByAlias() {
            FieldMappingService.MappingResult result =
                    service.autoMap(List.of("岗位名称", "公司名称", "工作地点"));

            assertThat(result.mapping().asView())
                    .containsEntry("titleName", "岗位名称")
                    .containsEntry("enterpriseNameRaw", "公司名称")
                    .containsEntry("workCity", "工作地点");
            assertThat(result.mapping().canProceed()).isTrue();
        }

        @Test
        @DisplayName("表头前后空白不影响识别")
        void ignoresSurroundingWhitespace() {
            FieldMappingService.MappingResult result =
                    service.autoMap(List.of("  职位名称 ", "企业名称", "城市\t"));

            assertThat(result.mapping().asView()).containsEntry("titleName", "职位名称");
        }

        @Test
        @DisplayName("同一系统列的多个别名同时出现时只取首个命中，不中断")
        void keepsFirstWhenSeveralAliasesPresent() {
            FieldMappingService.MappingResult result =
                    service.autoMap(List.of("职位名称", "岗位名称", "企业名称", "城市"));

            assertThat(result.mapping().asView()).containsEntry("titleName", "职位名称");
            assertThat(result.mapping().asView()).hasSize(3);
        }

        @Test
        @DisplayName("无法识别的表头单独列出，不抛异常、不影响已识别列")
        void collectsUnrecognizedHeaders() {
            FieldMappingService.MappingResult result =
                    service.autoMap(List.of("职位名称", "薪资范围", "企业名称", "城市"));

            assertThat(result.unrecognized()).containsExactly("薪资范围");
            assertThat(result.mapping().asView()).hasSize(3);
        }

        @Test
        @DisplayName("表头集合为空或为 null 抛 40001")
        void rejectsEmptyHeaders() {
            assertThatThrownBy(() -> service.autoMap(List.of()))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
            assertThatThrownBy(() -> service.autoMap(null))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("人工改映射")
    class Manual {

        @Test
        @DisplayName("自动识别缺一列时确认被拒：40001，任务停在「待校验」")
        void rejectsIncompleteMapping() {
            ImportTask task = newTask();
            FieldMapping partial = service.autoMap(List.of("职位名称", "企业名称")).mapping();

            assertThatThrownBy(() -> service.confirm(task.id(), partial))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
            assertThat(stateOf(task.id())).isEqualTo(ImportTaskState.PENDING_VALIDATION);
        }

        @Test
        @DisplayName("补上缺列后确认成功，任务进入「校验中」")
        void confirmsAfterCompletingMapping() {
            ImportTask task = newTask();
            FieldMapping complete = service.autoMap(List.of("职位名称", "企业名称", "城市")).mapping();

            service.confirm(task.id(), complete);

            assertThat(stateOf(task.id())).isEqualTo(ImportTaskState.VALIDATING);
        }

        @Test
        @DisplayName("改映射不新建任务、不动文件信息——重跑不需重新上传")
        void reusesSameTaskWithoutReupload() {
            ImportTask created = newTask();
            FieldMapping complete = service.autoMap(List.of("职位名称", "企业名称", "城市")).mapping();

            ImportTask afterConfirm = service.confirm(created.id(), complete);
            ImportTask reloaded = taskRepository.findById(created.id()).orElseThrow();

            assertThat(afterConfirm.id()).isEqualTo(created.id());
            assertThat(reloaded.taskNo()).isEqualTo(created.taskNo());
            assertThat(reloaded.fileName()).isEqualTo(created.fileName());
            assertThat(reloaded.storagePath()).isEqualTo(created.storagePath());
        }

        @Test
        @DisplayName("人工改选可覆盖自动识别结果")
        void manualChoiceOverridesAutomatic() {
            ImportTask task = newTask();
            FieldMapping auto = service.autoMap(List.of("职位名称", "企业名称", "城市")).mapping();

            FieldMappingMappingBuilder builder = new FieldMappingMappingBuilder();
            FieldMapping overridden = builder
                    .put("titleName", "招聘职位")
                    .put("enterpriseNameRaw", "企业名称")
                    .put("workCity", "城市")
                    .build(REQUIRED);

            service.confirm(task.id(), overridden);

            assertThat(overridden.headerOf("titleName")).isEqualTo("招聘职位");
            assertThat(auto.headerOf("titleName")).isEqualTo("职位名称");
            assertThat(stateOf(task.id())).isEqualTo(ImportTaskState.VALIDATING);
        }

        @Test
        @DisplayName("映射到未知系统列抛 40001")
        void rejectsUnknownSystemField() {
            ImportTask task = newTask();
            FieldMapping bogus = new FieldMappingMappingBuilder()
                    .put("titleName", "职位名称")
                    .put("enterpriseNameRaw", "企业名称")
                    .put("workCity", "城市")
                    .put("salaryRange", "薪资范围")
                    .build(Set.of());

            assertThatThrownBy(() -> service.confirm(task.id(), bogus))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }

        @Test
        @DisplayName("确认时映射为 null 抛 40001")
        void rejectsNullMapping() {
            ImportTask task = newTask();

            assertThatThrownBy(() -> service.confirm(task.id(), null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }
    }

    private ImportTaskState stateOf(long taskId) {
        return taskRepository.findById(taskId).orElseThrow().state();
    }

    private ImportTask newTask() {
        return taskRepository.save(new ImportTask(null, "IMP-TEST-0001", TaskType.TEMPLATE_IMPORT,
                SourceChannel.TEMPLATE_IMPORT, "招聘信息模板.xlsx", "2026/11/30/t.xlsx", 20, 7L));
    }

    /** 测试侧的映射构造器：FieldMapping 的 {@code withMapping} 是链式不可变的，写起来太长。 */
    private static final class FieldMappingMappingBuilder {
        private final Map<String, String> entries = new LinkedHashMap<>();

        FieldMappingMappingBuilder put(String systemField, String header) {
            entries.put(systemField, header);
            return this;
        }

        FieldMapping build(Set<String> required) {
            FieldMapping mapping = new FieldMapping(required);
            for (Map.Entry<String, String> e : entries.entrySet()) {
                mapping = mapping.withMapping(e.getKey(), e.getValue());
            }
            return mapping;
        }
    }
}
