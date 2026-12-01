package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.PositionCreatedSource;
import com.njuit.ti.common.enums.PositionStatus;
import com.njuit.ti.governance.domain.StandardPosition;
import com.njuit.ti.governance.domain.repository.FakeAiJudgeSampleReader;
import com.njuit.ti.governance.domain.repository.InMemoryStandardPositionRepository;
import com.njuit.ti.governance.infra.llm.FakeLlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI 协同岗位判定（tasks 3.4.11/3.4.12；SCN-04、REQ-39、AC-47、D-35、DC-07、BI-12）。
 *
 * <p>四种「应留 NULL」场景逐一断言，**尤其不得落 0**：低置信度、模型不可用、aiFlag 非法、
 * 多条 JD 结论分歧（人工未复核）。NULL 进人工队列、不计入 MET-03 分子；
 * 高置信且带原文依据的才写 1/0。判定只改本服务自有表，无跨服务写调用。
 */
class AiCollabJudgeServiceTest {

    private InMemoryStandardPositionRepository positions;
    private FakeAiJudgeSampleReader samples;
    private FakeLlmClient llm;
    private AiCollabJudgeService service;

    @BeforeEach
    void setUp() {
        positions = new InMemoryStandardPositionRepository();
        samples = new FakeAiJudgeSampleReader();
        llm = new FakeLlmClient();
        service = new AiCollabJudgeService(positions, samples, llm, 5);
        positions.insert(position("Java 开发工程师"));
        samples.withSamples(1L, "熟练使用 Copilot、Cursor 等 AI 编程工具");
    }

    private static StandardPosition position(String name) {
        return new StandardPosition(null, name, PositionCategory.SOFTWARE, null,
                PositionStatus.ACTIVE, PositionCreatedSource.SYSTEM_BASELINE);
    }

    private static String item(long id, int flag, double confidence, String evidence, String reason) {
        return """
                {"id":%d,"aiFlag":%d,"confidence":%s,"evidence":"%s","reason":"%s"}
                """.formatted(id, flag, confidence, evidence, reason);
    }

    private void respond(String item) {
        llm.returning("{\"items\":[" + item + "]}");
    }

    @Test
    @DisplayName("明确要求用 AI 且高置信 → 写 1，依据与置信度留痕")
    void writesOneWithEvidence() {
        respond(item(1L, 1, 0.93, "熟练使用 Copilot、Cursor 等 AI 编程工具", "多条 JD 均要求 AI 工具"));

        List<AiCollabJudgeService.JudgeOutcome> outcomes = service.judge(10);

        assertThat(outcomes).singleElement().satisfies(o -> {
            assertThat(o.value()).isEqualTo(true);
            assertThat(o.needsReview()).isFalse();
        });
        assertThat(positions.findById(1L).orElseThrow().aiRelated()).isEqualTo(true);
        assertThat(positions.basisOf(1L)).isPresent().get().asString().contains("Copilot");
        assertThat(positions.confidenceOf(1L)).isPresent();
    }

    @Test
    @DisplayName("明确不用 AI 且高置信 → 写 0（0 是有效结论，不等于未判定）")
    void writesZeroWhenClear() {
        respond(item(1L, 0, 0.88, "", "公司属 AI 行业但岗位职责与 AI 无关"));

        service.judge(10);

        assertThat(positions.findById(1L).orElseThrow().aiRelated()).isEqualTo(false);
    }

    @Test
    @DisplayName("置信度 0.60 < 0.70 → 留 NULL 转人工，不落 0")
    void lowConfidenceStaysNull() {
        respond(item(1L, 0, 0.60, "", "仅提及工具，未说明应用场景"));

        List<AiCollabJudgeService.JudgeOutcome> outcomes = service.judge(10);

        assertThat(outcomes).singleElement().satisfies(o -> {
            assertThat(o.value()).isNull();
            assertThat(o.needsReview()).isTrue();
            assertThat(o.reason()).contains("置信度");
        });
        assertThat(positions.findById(1L).orElseThrow().aiRelated()).isNull();
    }

    @Test
    @DisplayName("模型不可用 → 留 NULL 并带原因，不写 0、不抛异常")
    void unavailableStaysNull() {
        llm.failing("timeout:trace-3");

        List<AiCollabJudgeService.JudgeOutcome> outcomes = service.judge(10);

        assertThat(outcomes).singleElement().satisfies(o -> {
            assertThat(o.value()).isNull();
            assertThat(o.reason()).contains("trace-3");
            assertThat(o.needsReview()).isTrue();
        });
        assertThat(positions.findById(1L).orElseThrow().aiRelated()).isNull();
    }

    @Test
    @DisplayName("aiFlag 非法（2）→ 解析失败留 NULL，不得默认按 0 处理")
    void invalidFlagStaysNull() {
        respond(item(1L, 2, 0.95, "Copilot", "非法值"));

        service.judge(10);

        assertThat(positions.findById(1L).orElseThrow().aiRelated()).isNull();
    }

    @Test
    @DisplayName("aiFlag=1 但 evidence 为空 → 降为 NULL 待复核（AC-47 可解释）")
    void missingEvidenceStaysNull() {
        respond(item(1L, 1, 0.95, "", "无原文片段"));

        service.judge(10);

        assertThat(positions.findById(1L).orElseThrow().aiRelated()).isNull();
    }

    @Test
    @DisplayName("多条 JD 结论分歧（reason 含分歧）→ 人工未复核前留 NULL")
    void conflictNeedsManualReview() {
        respond(item(1L, 1, 0.91, "Copilot", "3 条中 2 条要求 AI 工具，1 条未提，存在分歧"));

        List<AiCollabJudgeService.JudgeOutcome> outcomes = service.judge(10);

        assertThat(outcomes).singleElement().satisfies(o -> {
            assertThat(o.value()).isNull();
            assertThat(o.needsReview()).isTrue();
        });
    }

    @Test
    @DisplayName("同岗位重复判定不重复写行：已判定不再进待判定批")
    void repeatedJudgeIsIdempotent() {
        respond(item(1L, 1, 0.93, "Copilot", "明确要求"));
        service.judge(10);

        service.judge(10);

        assertThat(llm.callCount()).isEqualTo(1);
        assertThat(positions.findById(1L).orElseThrow().aiRelated()).isEqualTo(true);
    }

    @Test
    @DisplayName("无代表 JD 的岗位留 NULL 并说明原因，不调模型")
    void noSamplesStaysNull() {
        positions.insert(position("行政专员"));

        respond(item(1L, 1, 0.93, "Copilot", "明确要求"));
        service.judge(10);

        assertThat(positions.findById(2L).orElseThrow().aiRelated()).isNull();
        assertThat(llm.callCount()).isEqualTo(1);
    }
}
