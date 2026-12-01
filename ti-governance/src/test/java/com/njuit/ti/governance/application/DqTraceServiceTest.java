package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.DqTrace;
import com.njuit.ti.governance.domain.PostRecord;
import com.njuit.ti.governance.domain.repository.DqIssueRepository;
import com.njuit.ti.governance.domain.repository.InMemoryDqIssueRepository;
import com.njuit.ti.governance.domain.repository.InMemoryJobPostQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.2.9：处理台账与逐条溯源（AC-12 · REQ-09 · BI-01）。
 *
 * <p>三条判据：① 台账记问题类型、处理人、处理时间、处理结果；② 任取一条记录可沿
 * 「渠道 → 采集时间 → 原始出处」回溯；③ 台账无删除路径（反射断言）。
 *
 * <p><b>为什么「无删除路径」要写成测试而不是靠自觉。</b>台账的价值在于「发生过什么」，
 * 删一行等于把「系统曾经脏过」这件事从记录里抹掉；更麻烦的是删除往往不是显式需求，
 * 而是某次「顺手加个 delete 方便清理测试数据」。反射断言把这条红线钉在编译产物上。
 */
@DisplayName("3.2.9 处理台账与溯源（AC-12 · REQ-09）")
class DqTraceServiceTest {

    private static final long TASK = 7L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);

    private InMemoryDqIssueRepository issues;
    private InMemoryJobPostQuery posts;
    private DqTraceService service;

    @BeforeEach
    void setUp() {
        issues = new InMemoryDqIssueRepository(10);
        posts = new InMemoryJobPostQuery();
        service = new DqTraceService(issues, posts);
    }

    @Test
    @DisplayName("台账记录问题类型/处理人/处理时间/处理结果——处理完仍在台账里可查")
    void ledgerKeepsHandlingFacts() {
        long issueId = saveMissingIssue(1L);

        issues.findById(issueId).orElseThrow().handle(9L, IssueStatus.HANDLED, "补录招聘人数");

        DqTrace trace = service.trace(issueId);
        assertThat(trace.issue().issueType()).isEqualTo(QualityIssueType.MISSING);
        assertThat(trace.issue().handlerId()).isEqualTo(9L);
        assertThat(trace.issue().handledAt()).isNotNull();
        assertThat(trace.issue().handleResult()).isEqualTo("补录招聘人数");
        assertThat(trace.issue().status()).isEqualTo(IssueStatus.HANDLED);
    }

    @Test
    @DisplayName("任取一条记录可回溯到渠道、采集时间与原始出处（AC-12 的三要素）")
    void tracesBackToProvenance() {
        long issueId = saveMissingIssue(1L);
        posts.insert(post(1L, "https://jobs.example.com/post/1"));

        DqTrace trace = service.trace(issueId);

        assertThat(trace.traceable()).isTrue();
        assertThat(trace.provenance()).isPresent();
        assertThat(trace.provenance().orElseThrow().channel())
                .isEqualTo(SourceChannel.RECRUITMENT_PLATFORM);
        assertThat(trace.provenance().orElseThrow().collectTime()).isEqualTo(NOW.minusDays(1));
        assertThat(trace.provenance().orElseThrow().origin())
                .isEqualTo("https://jobs.example.com/post/1");
    }

    @Test
    @DisplayName("接口接入无链接时，出处退化为「外部记录号：xxx」——不给空串冒充「查不到」")
    void originFallsBackToExternalNo() {
        long issueId = saveMissingIssue(1L);
        posts.insert(new PostRecord(1L, 10L, SourceChannel.API_INTEGRATION, null, "EXT-2026-001",
                NOW.minusDays(3), NOW.minusDays(1),
                "南京某科技有限公司", "Java 开发工程师", "南京",
                3, 15, 25, EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS, 1));

        assertThat(service.trace(issueId).provenance().orElseThrow().origin())
                .isEqualTo("外部记录号：EXT-2026-001");
    }

    @Test
    @DisplayName("重复问题没有具体记录（record_id 为空）→ 可查但不可回溯到单条帖子，显式表达而非抛错")
    void duplicateIssueHasNoSingleRecord() {
        issues.saveAll(List.of(new DqIssue(null, TASK, null, QualityIssueType.DUPLICATE, "job_post",
                null, null, "来源键相同：保留帖 #1，应合并 #2", null, null)));
        long issueId = issues.findOpen(10).get(0).id();

        DqTrace trace = service.trace(issueId);

        assertThat(trace.traceable()).isFalse();
        assertThat(trace.provenance()).isEmpty();
    }

    @Test
    @DisplayName("台账列表只列未结案的，按入库顺序；limit 非正 → 40001")
    void listsOpenIssues() {
        saveMissingIssue(1L);
        long second = saveMissingIssue(2L);

        assertThat(service.openIssues(10)).hasSize(2);

        issues.findById(second).orElseThrow().handle(9L, IssueStatus.IGNORED, "重复问题，合并在即");
        assertThat(service.openIssues(10)).hasSize(1);

        assertThatThrownBy(() -> service.openIssues(0))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);
    }

    @Test
    @DisplayName("问题不存在 → 40001（不是 500，也不是返回空对象）")
    void unknownIssueIsParamError() {
        assertThatThrownBy(() -> service.trace(404L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);
    }

    @Test
    @DisplayName("台账无删除路径：服务与仓储端口都不存在 delete / remove 方法（反射断言）")
    void noDeletePathExists() {
        for (Class<?> type : List.of(DqTraceService.class, DqIssueRepository.class)) {
            assertThat(Arrays.stream(type.getMethods()).map(Method::getName).map(String::toLowerCase))
                    .as("%s 不得提供删除入口：台账只增不删（REQ-09）", type.getSimpleName())
                    .noneMatch(name -> name.contains("delete") || name.contains("remove"));
        }
    }

    private long saveMissingIssue(long postId) {
        issues.saveAll(List.of(new DqIssue(null, TASK, null, QualityIssueType.MISSING, "job_post",
                postId, "headcount", "招聘人数未标注", null, null)));
        return issues.findOpen(10).get(issues.findOpen(10).size() - 1).id();
    }

    private static PostRecord post(long id, String sourceUrl) {
        return new PostRecord(id, 10L, SourceChannel.RECRUITMENT_PLATFORM, sourceUrl, null,
                NOW.minusDays(3), NOW.minusDays(1),
                "南京某科技有限公司", "Java 开发工程师", "南京",
                3, 15, 25, EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS, 1);
    }
}
