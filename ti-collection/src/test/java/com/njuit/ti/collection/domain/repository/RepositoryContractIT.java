package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 5.8.6 采集域 Repository <b>端口契约 + InMemory 替身行为</b>（tasks 5.8.6；plan 3.6 / 10.1）。
 *
 * <p><b>边界声明（按用户裁决）：本测试不声称「与真实 MyBatis 实现行为一致」。</b>
 * SDD 5.8.6 原判据要求把同一组用例参数化跑 {@code InMemory*Repository} 与 MyBatis 实现，
 * 但那需要 Phase 5.1 虚机上的 MySQL（本机无 Docker），把连不上库写成「跳过」再宣称两边一致
 * 就是伪造对照。本测试只做两件本机可证的事：
 * <ol>
 *   <li><b>接口契约</b>：三个端口是 {@code domain.repository} 下的接口，方法集逐字固定，
 *       且不泄漏 MyBatis / Mapper / infra 类型——端口一旦漂移（多一个方法、塞进持久层类型）即红；</li>
 *   <li><b>InMemory 行为</b>：三个 2.5.2 内存替身确实实现端口，且守住「id 回填、唯一键冲突
 *       按 40901、按来源键命中、逐行结果全量留痕」这些替身不撒谎的最低语义。</li>
 * </ol>
 * 真实库侧的行为对照留给 Phase 5.1 迁移验收与 {@code ti-arch-test/DbPrivilegeTest}（连库断言），
 * 不在本文件里假装完成。
 *
 * <p>对应 tasks 5.8.6（放 ti-collection：契约对象与替身同模块，无需跨模块 test 依赖）。
 */
@DisplayName("5.8.6 采集域 Repository 端口契约 + InMemory 行为（非 MyBatis 对照）")
class RepositoryContractIT {

    private static final LocalDateTime PUBLISH = LocalDateTime.of(2026, 10, 1, 9, 0);
    private static final LocalDateTime COLLECT = LocalDateTime.of(2026, 11, 1, 10, 0);

    @Test
    @DisplayName("① 三个端口是 domain.repository 接口，方法集与契约逐字一致")
    void portsDeclareExactlyTheContractMethods() {
        List<Class<?>> ports = List.of(ImportTaskRepository.class,
                ImportRowResultRepository.class, JobPostRepository.class);
        assertThat(ports).allSatisfy(port -> {
            assertThat(port.isInterface()).isTrue();
            assertThat(port.getPackageName()).isEqualTo("com.njuit.ti.collection.domain.repository");
        });

        assertThat(methodNames(ImportTaskRepository.class))
                .containsExactly("findById", "save", "saveIfState");
        assertThat(methodNames(ImportRowResultRepository.class)).containsExactly("findByTask", "saveAll");
        assertThat(methodNames(JobPostRepository.class))
                .containsExactly("findById", "findBySourceKey", "save", "saveAll");
    }

    @Test
    @DisplayName("② 端口不泄漏 MyBatis / Mapper / infra 类型（契约独立于持久层实现）")
    void portsDoNotLeakPersistenceImplementation() {
        for (Class<?> port : List.of(ImportTaskRepository.class,
                ImportRowResultRepository.class, JobPostRepository.class)) {
            for (Method method : port.getDeclaredMethods()) {
                assertThat(signatureTypeNames(method))
                        .as("%s.%s 的签名不得出现持久层实现类型", port.getSimpleName(), method.getName())
                        .noneMatch(name -> name.startsWith("org.apache.ibatis")
                                || name.startsWith("com.baomidou")
                                || name.contains(".infra."));
            }
        }
    }

    @Test
    @DisplayName("③ 三个 InMemory 替身都实现对应端口")
    void inMemoryFakesImplementTheirPorts() {
        assertThat(ImportTaskRepository.class.isAssignableFrom(InMemoryImportTaskRepository.class)).isTrue();
        assertThat(ImportRowResultRepository.class.isAssignableFrom(InMemoryImportRowResultRepository.class)).isTrue();
        assertThat(JobPostRepository.class.isAssignableFrom(InMemoryJobPostRepository.class)).isTrue();
    }

    @Test
    @DisplayName("④ ImportTaskRepository 行为：回填 id、按 id 查回、任务单号重复报 40901、条件回写")
    void taskFakeKeepsContractBehaviour() {
        InMemoryImportTaskRepository repository = new InMemoryImportTaskRepository();

        ImportTask saved = repository.save(task("T-001"));

        assertThat(saved.id()).isNotNull();
        assertThat(repository.findById(saved.id())).contains(saved);
        assertThatThrownBy(() -> repository.save(task("T-001")))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));

        // 条件回写（P-93 的并发闸门）：期望状态成立时写成功，状态已变时返回 false 且不动库
        ImportTask pending = repository.findById(saved.id()).orElseThrow();
        assertThat(repository.saveIfState(pending.advancedTo(ImportTaskState.VALIDATING),
                ImportTaskState.PENDING_VALIDATION)).isTrue();
        assertThat(repository.findById(saved.id()).orElseThrow().state())
                .isEqualTo(ImportTaskState.VALIDATING);
        assertThat(repository.saveIfState(pending.advancedTo(ImportTaskState.VALIDATING),
                ImportTaskState.PENDING_VALIDATION)).isFalse();
        assertThat(repository.findById(saved.id()).orElseThrow().state())
                .isEqualTo(ImportTaskState.VALIDATING);
    }

    @Test
    @DisplayName("⑤ ImportRowResultRepository 行为：全量留痕按行号可查，同键冲突整批不入库")
    void rowResultFakeKeepsContractBehaviour() {
        InMemoryImportRowResultRepository repository = new InMemoryImportRowResultRepository();
        repository.saveAll(List.of(successRow(1L, 1, 10L), failureRow(1L, 2)));

        assertThat(repository.findByTask(1L)).hasSize(2);
        assertThat(repository.findByTask(1L)).extracting(ImportRowResult::rowNo)
                .containsExactly(1, 2);
        assertThat(repository.countByTask()).containsEntry(1L, 2);

        assertThatThrownBy(() -> repository.saveAll(List.of(successRow(1L, 1, 99L))))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
        assertThat(repository.findByTask(1L)).hasSize(2);
    }

    @Test
    @DisplayName("⑥ JobPostRepository 行为：按来源键命中、双键皆空 IAE、同渠道同链接 40901")
    void jobPostFakeKeepsContractBehaviour() {
        InMemoryJobPostRepository repository = new InMemoryJobPostRepository();
        JobPost saved = repository.save(post("https://a/1", "EXT-1"));

        assertThat(saved.id()).isNotNull();
        assertThat(repository.findBySourceKey(SourceChannel.RECRUITMENT_PLATFORM, "https://a/1", null))
                .contains(saved);
        assertThat(repository.findBySourceKey(SourceChannel.RECRUITMENT_PLATFORM, null, "EXT-1"))
                .contains(saved);
        assertThatThrownBy(() -> repository.findBySourceKey(
                SourceChannel.RECRUITMENT_PLATFORM, "  ", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repository.save(post("https://a/1", "EXT-2")))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
        assertThat(repository.count()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 反射/夹具

    private static List<String> methodNames(Class<?> port) {
        return Arrays.stream(port.getDeclaredMethods()).map(Method::getName).sorted().toList();
    }

    private static List<String> signatureTypeNames(Method method) {
        List<String> names = new ArrayList<>();
        names.add(method.getReturnType().getName());
        Arrays.stream(method.getParameterTypes()).map(Class::getName).forEach(names::add);
        return names;
    }

    private static ImportTask task(String taskNo) {
        return new ImportTask(null, taskNo, TaskType.TEMPLATE_IMPORT, SourceChannel.TEMPLATE_IMPORT,
                "岗位.xlsx", "/data/import/岗位.xlsx", 20, 1L);
    }

    private static ImportRowResult successRow(long taskId, int rowNo, long postId) {
        return new ImportRowResult(null, taskId, rowNo, RowResult.SUCCESS, null, null, null, postId);
    }

    private static ImportRowResult failureRow(long taskId, int rowNo) {
        return new ImportRowResult(null, taskId, rowNo, RowResult.FAILURE,
                "40001", "sourceUrl", "缺少原始出处", null);
    }

    private static JobPost post(String url, String externalNo) {
        return new JobPost(null, 100L, SourceChannel.RECRUITMENT_PLATFORM, url, externalNo,
                PUBLISH, COLLECT, "某科技有限公司", "Java 开发工程师", "南京",
                2, 10000, 15000, EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "负责后端开发", SkillExtractState.NOT_EXTRACTED, 1);
    }
}
