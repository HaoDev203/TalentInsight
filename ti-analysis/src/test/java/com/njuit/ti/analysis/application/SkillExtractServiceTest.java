package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractSource;
import com.njuit.ti.analysis.domain.extract.InMemoryPostTagWriter;
import com.njuit.ti.analysis.domain.extract.PostExtractResult;
import com.njuit.ti.analysis.domain.extract.RawTag;
import com.njuit.ti.analysis.infra.llm.FakeLlmClient;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.TagDimension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-01 原始标签抽取（tasks 3.4.1；SCN-04、REQ-14、AC-18/19、OI-01）。
 *
 * <p>四条判据：三类可区分且带原文片段；**模型不可用时帖子仍返回未抽取、不写标签**；
 * 字段全集未定时不脑补——只按 T-01 输出的三类归档；**同一帖连抽两次行数不变**（覆盖写，不是追加）。
 */
class SkillExtractServiceTest {

    private static final ExtractSource JAVA = new ExtractSource(1001L, "Java开发工程师",
            "熟悉Spring Boot、MyBatis，负责微服务架构设计与代码评审");
    private static final ExtractSource SALES = new ExtractSource(1002L, "销售代表",
            "负责区域客户开发与维护，完成季度销售指标");

    private FakeLlmClient llm;
    private InMemoryPostTagWriter writer;
    private SkillExtractService service;

    @BeforeEach
    void setUp() {
        llm = new FakeLlmClient();
        writer = new InMemoryPostTagWriter();
        service = new SkillExtractService(llm, writer);
    }

    private static String response(String items) {
        return "{\"batchId\":\"B-1\",\"items\":" + items + "}";
    }

    @Test
    @DisplayName("三类标签各自可区分，且每条带原文片段")
    void extractsThreeDistinctDimensionsWithEvidence() {
        llm.returning(response("""
                [{"id":1001,"result":"extracted","tags":[
                  {"name":"Spring Boot","type":"工具","evidence":"熟悉Spring Boot、MyBatis"},
                  {"name":"微服务设计","type":"技能","evidence":"负责微服务架构设计"},
                  {"name":"代码评审","type":"工程能力","evidence":"代码评审"}]}]
                """));

        List<PostExtractResult> results = service.extract(List.of(JAVA));

        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.state()).isEqualTo(SkillExtractState.EXTRACTED);
            assertThat(r.tags()).extracting(RawTag::dimension)
                    .containsExactlyInAnyOrder(TagDimension.TOOL, TagDimension.SKILL,
                            TagDimension.ENGINEERING);
            assertThat(r.tags()).allSatisfy(t -> assertThat(t.evidence()).isNotBlank());
        });
        assertThat(llm.templateIds()).containsExactly("T-01@v1");
    }

    @Test
    @DisplayName("无可抽取内容：result=empty 且 tags 为空 → 终态「无可抽取内容」，不写标签")
    void emptyResultIsTerminalState() {
        llm.returning(response("[{\"id\":1002,\"result\":\"empty\",\"tags\":[]}]"));

        List<PostExtractResult> results = service.extract(List.of(SALES));

        assertThat(results).singleElement()
                .extracting(PostExtractResult::state).isEqualTo(SkillExtractState.NO_CONTENT);
        assertThat(writer.totalRows()).isZero();
    }

    @Test
    @DisplayName("模型不可用：返回「未抽取」+原因，不写空标签、不写 null")
    void unavailableFallsBackToNotExtracted() {
        llm.failing("timeout:trace-9");

        List<PostExtractResult> results = service.extract(List.of(SALES));

        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.state()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
            assertThat(r.reason()).contains("trace-9");
            assertThat(r.tags()).isEmpty();
        });
        assertThat(writer.writeCount()).isZero();
    }

    @Test
    @DisplayName("字段全集未定（OI-01）：非法类型标签丢弃、其余保留，不整批失败")
    void dropsInvalidTagButKeepsRest() {
        llm.returning(response("""
                [{"id":1001,"result":"extracted","tags":[
                  {"name":"Spring Boot","type":"工具","evidence":"熟悉Spring Boot"},
                  {"name":"臆造维度","type":"软技能","evidence":"软技能"}]}]
                """));

        List<PostExtractResult> results = service.extract(List.of(JAVA));

        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.state()).isEqualTo(SkillExtractState.EXTRACTED);
            assertThat(r.tags()).extracting(RawTag::name).containsExactly("Spring Boot");
        });
    }

    @Test
    @DisplayName("result 与 tags 自相矛盾 → 解析失败，按未抽取处理（不吞错）")
    void inconsistentResultIsNotExtracted() {
        llm.returning(response("[{\"id\":1001,\"result\":\"empty\",\"tags\":[{\"name\":\"X\"}]}]"));

        List<PostExtractResult> results = service.extract(List.of(JAVA));

        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.state()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
            assertThat(r.reason()).contains("解析失败");
        });
    }

    @Test
    @DisplayName("同一帖连抽两次：覆盖写，行数与内容都不变（首抽/补抽/重试共用一条路径）")
    void repeatedExtractionIsIdempotent() {
        llm.returning(response("""
                [{"id":1001,"result":"extracted","tags":[
                  {"name":"Spring Boot","type":"工具","evidence":"熟悉Spring Boot"}]}]
                """));
        service.extract(List.of(JAVA));
        service.extract(List.of(JAVA));

        assertThat(writer.writeCount()).isEqualTo(2);
        assertThat(writer.totalRows()).isEqualTo(1);
        assertThat(writer.tagsOf(1001L)).extracting(RawTag::name).containsExactly("Spring Boot");
    }

    @Test
    @DisplayName("空输入不发模型请求（不为 0 条帖造一次空批次）")
    void emptyInputSkipsModel() {
        assertThat(service.extract(List.of())).isEmpty();
        assertThat(llm.callCount()).isZero();
    }
}
