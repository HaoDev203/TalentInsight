package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;
import com.njuit.ti.analysis.domain.gap.DemandSnapshot;
import com.njuit.ti.analysis.domain.gap.GapDirection;
import com.njuit.ti.analysis.domain.gap.GapStatus;
import com.njuit.ti.analysis.domain.gap.SupplySnapshot;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.port.CurriculumGapCache;
import com.njuit.ti.analysis.domain.port.FakeCourseCoverageReader;
import com.njuit.ti.analysis.domain.port.FakeCurriculumGapCache;
import com.njuit.ti.analysis.domain.port.FakeDemandTagSource;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.llm.FakeLlmClient;
import com.njuit.ti.common.infra.llm.LlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 课程缺口归纳（tasks 3.11.1；SCN-07、REQ-27、AC-33/34/35、ai-prompts T-06、BI-09/BI-12）。
 *
 * <p>四个分支各一个用例——正常缺口 / 编造课程被剔 / 依据不足 / 分析不可用，
 * 外加两条 T-06 §6.5 的硬校验（tagIds 越界整条丢弃、缓存键含数据版本）。
 */
class CurriculumGapAnalyzerTest {

    private static final MetricFilter FILTER = new MetricFilter(
            MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 9), "江苏", null, null, null, null);

    private static final int TOP_N = 50;

    private FakeDemandTagSource demand;
    private FakeCourseCoverageReader coverage;
    private FakeCurriculumGapCache cache;
    private FakeLlmClient llm;
    private CurriculumGapAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        demand = new FakeDemandTagSource()
                .withHotTags(hotTags())
                .withShortageTags(shortageTags());
        coverage = new FakeCourseCoverageReader()
                .withCourses(List.of(
                        new SupplySnapshot.Course(11L, "SE201", "数据库原理", List.of(301L)),
                        new SupplySnapshot.Course(12L, "SE202", "软件工程导论", List.of(302L))))
                .withCoveredTags(List.of(
                        new SupplySnapshot.CoveredTag(301L, "SQL", List.of("数据库原理"))));
        cache = new FakeCurriculumGapCache();
        llm = new FakeLlmClient();
        analyzer = new CurriculumGapAnalyzer(llm, demand, coverage, cache,
                CurriculumGapAnalyzer.DEFAULT_MIN_DEMAND_TAGS);
    }

    @Test
    @DisplayName("正常：两个缺口方向的 tagIds 非空且全部来自输入集合；岗位数/企业数由后端回填")
    void normalCaseKeepsOnlyInputTagsAndBackfillsSupport() {
        demand.withSupport(347, 42, 301L, 302L, 311L);
        llm.returning("""
                {"gaps":[
                  {"title":"数据治理","tagIds":[302,311],"partiallyCoveredCourses":["数据库原理"]},
                  {"title":"云原生运维","tagIds":[311],"partiallyCoveredCourses":[]}
                ]}
                """);

        CurriculumGapResult result = analyzer.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.NORMAL);
        assertThat(result.reason()).isNull();
        assertThat(result.gaps()).hasSize(2);

        GapDirection first = result.gaps().get(0);
        assertThat(first.title()).isEqualTo("数据治理");
        assertThat(first.tagIds()).containsExactly(302L, 311L);
        assertThat(first.partiallyCoveredCourses()).containsExactly("数据库原理");
        // 后端回填，不是模型给的
        assertThat(first.postCount()).isEqualTo(347L);
        assertThat(first.enterpriseCount()).isEqualTo(42L);

        // 每个方向的 tagIds 都必须在输入集合内
        var allowed = demand.loadDemand(FILTER, TOP_N).allTagIds();
        assertThat(result.gaps())
                .allSatisfy(g -> assertThat(allowed).containsAll(g.tagIds()));

        // 模板号是 T-06
        assertThat(llm.templateIds()).containsExactly(CurriculumGapPrompt.TEMPLATE_ID);
    }

    @Test
    @DisplayName("防编造：课程表中不存在的课程名被剔除，缺口方向本身保留")
    void fabricatedCourseDroppedButDirectionKept() {
        llm.returning("""
                {"gaps":[
                  {"title":"数据治理","tagIds":[302],"partiallyCoveredCourses":["机器学习","数据库原理"]}
                ]}
                """);

        CurriculumGapResult result = analyzer.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.NORMAL);
        assertThat(result.gaps()).hasSize(1);
        assertThat(result.gaps().get(0).title()).isEqualTo("数据治理");
        assertThat(result.gaps().get(0).partiallyCoveredCourses())
                .containsExactly("数据库原理")
                .doesNotContain("机器学习");
    }

    @Test
    @DisplayName("防编造：tagIds 含输入集合外的标签时整个方向丢弃（方向无法回溯到数据）")
    void outOfVocabularyTagDropsWholeDirection() {
        llm.returning("""
                {"gaps":[
                  {"title":"大模型","tagIds":[999],"partiallyCoveredCourses":[]},
                  {"title":"数据治理","tagIds":[302],"partiallyCoveredCourses":[]}
                ]}
                """);

        CurriculumGapResult result = analyzer.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.NORMAL);
        assertThat(result.gaps()).hasSize(1);
        assertThat(result.gaps().get(0).title()).isEqualTo("数据治理");
    }

    @Test
    @DisplayName("依据不足：输入标签合计不足阈值 → 不调模型，gaps 为空且 reason 点名缺什么")
    void insufficientDemandTagsStatesReasonWithoutCallingModel() {
        demand.withHotTags(List.of(new DemandSnapshot.HotTag(301L, "Flink", 87)))
                .withShortageTags(List.of());

        CurriculumGapResult result = analyzer.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.INSUFFICIENT);
        assertThat(result.gaps()).isEmpty();
        assertThat(result.reason()).contains("不足");
        assertThat(llm.callCount()).isZero();
        // 诊断计数仍给出，前端据此说明缺口
        assertThat(result.basis().hotTagCount()).isEqualTo(1);
        assertThat(result.basis().shortageTagCount()).isZero();
    }

    @Test
    @DisplayName("依据不足：课程技能标签基线为空（AC-34 的典型缺失项）→ 不调模型，reason 点明基线")
    void emptySupplyIsInsufficientNotNoGap() {
        coverage.withCourses(List.of()).withCoveredTags(List.of());

        CurriculumGapResult result = analyzer.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.INSUFFICIENT);
        assertThat(result.gaps()).isEmpty();
        assertThat(result.reason()).contains("课程");
        assertThat(llm.callCount()).isZero();
    }

    @Test
    @DisplayName("模型不可用：LlmClient 返回不可用 → status=分析不可用，不外抛")
    void llmUnavailableDegradesToUnavailableStatus() {
        llm.failing("超时 60s");

        CurriculumGapResult result = analyzer.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.UNAVAILABLE);
        assertThat(result.gaps()).isEmpty();
        assertThat(result.reason()).contains("超时");
    }

    @Test
    @DisplayName("模型不可用：LlmClient 直接抛异常也不外抛（契约之外的实现也要兜住）")
    void throwingClientIsCaughtAndDegraded() {
        LlmClient throwing = request -> {
            throw new IllegalStateException("连接被重置");
        };
        CurriculumGapAnalyzer guarded = new CurriculumGapAnalyzer(
                throwing, demand, coverage, cache, CurriculumGapAnalyzer.DEFAULT_MIN_DEMAND_TAGS);

        CurriculumGapResult result = guarded.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.UNAVAILABLE);
        assertThat(result.reason()).contains("连接被重置");
    }

    @Test
    @DisplayName("模型返回非法 JSON → 按分析不可用处理，不抛异常")
    void malformedJsonDegrades() {
        llm.returning("这不是 JSON");

        CurriculumGapResult result = analyzer.analyze(FILTER, TOP_N);

        assertThat(result.status()).isEqualTo(GapStatus.UNAVAILABLE);
        assertThat(result.gaps()).isEmpty();
        assertThat(result.reason()).isNotBlank();
    }

    @Test
    @DisplayName("缓存：同参重复分析命中缓存不再调模型；数据版本变化后旧结论不复用")
    void cacheKeyIncludesDataVersion() {
        llm.returning("""
                {"gaps":[{"title":"数据治理","tagIds":[302],"partiallyCoveredCourses":[]}]}
                """);

        analyzer.analyze(FILTER, TOP_N);
        assertThat(llm.callCount()).isEqualTo(1);

        // 同参第二次：命中缓存
        CurriculumGapResult second = analyzer.analyze(FILTER, TOP_N);
        assertThat(llm.callCount()).isEqualTo(1);
        assertThat(second.gaps()).hasSize(1);

        // 数据版本变化：键变化，重新分析
        demand.withDataVersion("dv-2");
        analyzer.analyze(FILTER, TOP_N);
        assertThat(llm.callCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("不可用态不写缓存（一次超时不该被放大成 TTL 内持续不可用）")
    void unavailableIsNotCached() {
        llm.failing("429");

        analyzer.analyze(FILTER, TOP_N);

        assertThat(cache.putCount()).isZero();
        assertThat(cache.get("x")).isEmpty();
    }

    @Test
    @DisplayName("本类不写任何表：源码无 INSERT/UPDATE，且不引用 adj_*、curriculum_gap")
    void analyzerHasNoWriteOrDroppedTableReferences() throws IOException {
        String source = Files.readString(
                Path.of("src/main/java/com/njuit/ti/analysis/application/CurriculumGapAnalyzer.java"),
                StandardCharsets.UTF_8).toLowerCase();

        assertThat(source).doesNotContain("insert ").doesNotContain("update ")
                .doesNotContain("adj_").doesNotContain("curriculum_gap");
    }

    private static List<DemandSnapshot.HotTag> hotTags() {
        List<DemandSnapshot.HotTag> tags = new ArrayList<>();
        for (long id = 301; id <= 310; id++) {
            tags.add(new DemandSnapshot.HotTag(id, "技能" + id, 90 - (id - 301) * 3));
        }
        return tags;
    }

    private static List<DemandSnapshot.ShortageTag> shortageTags() {
        List<DemandSnapshot.ShortageTag> tags = new ArrayList<>();
        for (long id = 311; id <= 315; id++) {
            tags.add(new DemandSnapshot.ShortageTag(id, "紧缺" + id));
        }
        return tags;
    }
}
