package com.njuit.ti.analysis.interfaces;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.njuit.ti.analysis.domain.gap.DemandSnapshot;
import com.njuit.ti.analysis.domain.gap.SupplySnapshot;
import com.njuit.ti.analysis.domain.port.FakeCourseCoverageReader;
import com.njuit.ti.analysis.domain.port.FakeDemandTagSource;
import com.njuit.ti.analysis.infra.llm.FakeLlmClient;
import com.njuit.ti.common.task.AiTaskRegistry;
import com.njuit.ti.common.task.AiTaskSnapshot;
import com.njuit.ti.common.task.AiTaskStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.4.13 / 4.4.14：AI 任务的提交—轮询—取结果三端点（plan 5.3.1、6.2、D-38；AC-65/AC-66）。
 *
 * <p><b>为什么这一条必须用闩锁，不能只断言「跑得快」。</b>
 * 提交端点最容易的退化是「顺手在提交时先算一遍」——Fake 模型 3 毫秒返回，
 * 同步实现照样 3 毫秒，任何计时断言都发现不了。把模型调用卡在 {@code CountDownLatch} 上，
 * 提交仍然返回任务号，这才是结构证明：同步实现的 HTTP 线程会跟着卡死，用例挂到超时。
 *
 * <p><b>两种「不成功」分开验。</b>任务 {@code FAILED}（系统/模型故障）走状态；
 * 「依据不足 / 分析不可用」是**任务成功后的三态结论**。合并会让前端把「数据不够」
 * 渲染成故障弹窗，或把「模型挂了」读成「本校不缺课」（BI-12）。
 *
 * <p>最后一条用例读源码断言控制器里不出现 {@code analyzer.analyze}（4.4.14 判据）——
 * 行为测试挡不住「先算一遍再提交」这种写法，只要没人看耗时它就永远是绿的。
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@DisplayName("4.4.13/4.4.14 AI 任务三端点（REQ-27 · AC-65/AC-66 · plan 5.3.1）")
@ActiveProfiles("test")
class AiTaskControllerTest {

    private static final String TASKS = "/api/v1/analysis/ai-tasks";
    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";
    private static final String SUBMIT_BODY =
            "{\"kind\":\"CURRICULUM_GAP\",\"from\":\"2026-01\",\"to\":\"2026-03\"}";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeLlmClient llm;

    @Autowired
    private FakeDemandTagSource demand;

    @Autowired
    private FakeCourseCoverageReader coverage;

    @Autowired
    private AiTaskRegistry registry;

    /**
     * 每个用例都要把闩锁放掉：泄漏一次，下一个用例的模型调用会白等 10 秒。
     * 不放在 finally 里而放在 {@code @AfterEach}，是因为断言失败时 finally 也会执行、
     * 两者等价，但集中一处不会漏写。
     */
    @AfterEach
    void cleanUp() {
        llm.reset();
    }

    @Test
    @DisplayName("提交立刻返回任务号：模型卡在闩锁上也不等（AC-65 的 2 秒）")
    void submitReturnsBeforeModelFinishes() throws Exception {
        givenDemand("v-async");
        givenSupply("v-async");
        llm.gate().returning("""
                {"gaps":[{"title":"云原生方向","tagIds":[1],"partiallyCoveredCourses":[]}]}
                """);
        warmUp();

        long started = System.nanoTime();
        MvcResult submitted = mockMvc.perform(asAnalyst(post(TASKS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SUBMIT_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.taskId").value(not(emptyOrNullString())))
                .andExpect(jsonPath("$.data.status").value("QUEUED"))
                .andReturn();
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        String taskId = taskIdOf(submitted);

        // 模型此刻仍被闩锁卡着。提交已经返回，就是「不等模型」的结构证明；
        // 2 秒是 AC-65 的量化要求，不是随手取的宽松值。
        assertThat(elapsedMs).isLessThan(2000L);
        AiTaskSnapshot afterSubmit = registry.snapshot(taskId).orElseThrow();
        assertThat(afterSubmit.status().isTerminal()).isFalse();

        // 未完成时取结果 → 409，而不是「空 gaps」。空数组会被页面画成「本校没有缺口」（AC-34 反面）
        mockMvc.perform(asAnalyst(get(TASKS + "/" + taskId + "/result")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));
    }

    @Test
    @DisplayName("任务跑完：状态 SUCCESS、进度 1.0，结果与同步端点同结构且计数由后端回填")
    void resultIsAvailableAfterSuccess() throws Exception {
        givenDemand("v-done");
        givenSupply("v-done");
        llm.returning("""
                {"gaps":[{"title":"云原生方向","tagIds":[1],"partiallyCoveredCourses":["Java 程序设计"]}]}
                """);

        String taskId = submitOk();

        AiTaskSnapshot done = awaitTerminal(taskId);
        assertThat(done.status()).isEqualTo(AiTaskStatus.SUCCESS);
        assertThat(done.progress()).isEqualTo(1.0);

        mockMvc.perform(asAnalyst(get(TASKS + "/" + taskId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.taskId").value(taskId))
                .andExpect(jsonPath("$.data.status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.success").value(1))
                .andExpect(jsonPath("$.data.progress").value(1.0));

        // 结构与返回体都必须是同步端点那一份：换的只是执行方式，不是口径
        mockMvc.perform(asAnalyst(get(TASKS + "/" + taskId + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("正常"))
                .andExpect(jsonPath("$.data.gaps.length()").value(1))
                .andExpect(jsonPath("$.data.gaps[0].title").value("云原生方向"))
                .andExpect(jsonPath("$.data.gaps[0].partiallyCoveredCourses[0]").value("Java 程序设计"))
                // 岗位数由后端按 tagIds 聚合回填（模型没有这两个数，让它给就是编造）
                .andExpect(jsonPath("$.data.gaps[0].postCount").value(notNullValue()))
                .andExpect(jsonPath("$.data.basis.hotTagCount").value(10));
    }

    @Test
    @DisplayName("任务失效：状态与结果都 404/40401，文案含「请重新发起」（AC-66）")
    void missingTaskTellsUserToResubmit() throws Exception {
        mockMvc.perform(asAnalyst(get(TASKS + "/no-such-task")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401))
                .andExpect(jsonPath("$.message").value(containsString("请重新发起")));

        mockMvc.perform(asAnalyst(get(TASKS + "/no-such-task/result")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401))
                .andExpect(jsonPath("$.message").value(containsString("请重新发起")));
    }

    @Test
    @DisplayName("未知任务类型 40001，且一次模型都不调（不许先跑再判）")
    void rejectsUnknownKind() throws Exception {
        int before = llm.callCount();

        mockMvc.perform(asAnalyst(post(TASKS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"T-01\",\"from\":\"2026-01\",\"to\":\"2026-03\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("CURRICULUM_GAP")));

        // 本期只接通 T-06；其余模板没有提示词正文，放进来只会得到一个「分析不可用」
        assertThat(llm.callCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("参数校验在提交时同步做：缺时间窗 / Top N 非正 / 缺 kind 都是 40001")
    void rejectsBadParametersSynchronously() throws Exception {
        mockMvc.perform(asAnalyst(post(TASKS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"CURRICULUM_GAP\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(asAnalyst(post(TASKS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"CURRICULUM_GAP\",\"from\":\"2026-01\","
                                + "\"to\":\"2026-03\",\"topN\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        // 空 kind 走到「未知任务类型」，提示里点名本期唯一可用的值，而不是只说「参数错误」
        mockMvc.perform(asAnalyst(post(TASKS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("CURRICULUM_GAP")));
    }

    @Test
    @DisplayName("权限：安全管理员与审计员 40301，超管放行（D-37）")
    void rejectsNonBusinessRoles() throws Exception {
        mockMvc.perform(get(TASKS + "/probe")
                        .header("X-User-Id", "2")
                        .header("X-User-Roles", "SEC_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(get(TASKS + "/probe")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "LOG_READONLY"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        // 超管放行：越过权限闸门后落到「任务不存在」，故意用 404 而不是 200 来证明放行
        // （200 需要真造一个任务，等于为了测鉴权去跑模型）
        mockMvc.perform(get(TASKS + "/probe")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("4.4.14 判据：控制器里没有 analyze 直调，活只经 registry.submit 交出去")
    void controllerNeverCallsAnalyzerDirectly() throws Exception {
        String controller = stripComments(Files.readString(Path.of("src", "main", "java",
                "com", "njuit", "ti", "analysis", "interfaces", "AiTaskController.java")));
        String task = stripComments(Files.readString(Path.of("src", "main", "java",
                "com", "njuit", "ti", "analysis", "interfaces", "CurriculumGapTask.java")));

        assertThat(controller).doesNotContain("analyzer.analyze");
        assertThat(controller).contains("registry.submit");
        // 包装类必须真的在调用分析：「没直调」不能靠「根本没算」达成
        assertThat(task).contains("analyzer.analyze");
    }

    /**
     * 剥掉块注释与整行注释后再做源码断言。
     *
     * <p>控制器类注释里为了说明「不许直调」写下了那个字面量，不剥的话判据会被自己的
     * 说明文字判红——这类误报最终会逼人删掉说明，比不写更糟。
     */
    private static String stripComments(String source) {
        return source
                .replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)^\\s*//.*$", "");
    }

    // --- 夹具 ---

    /**
     * 预热一次：首次 MockMvc 请求要初始化 DispatcherServlet 与参数解析器（数百毫秒），
     * 不预热的话「提交 &lt; 2 秒」的断言测到的是框架冷启动，而不是端点行为。
     */
    private void warmUp() throws Exception {
        mockMvc.perform(asAnalyst(get(TASKS + "/warmup"))).andExpect(status().isNotFound());
    }

    private String submitOk() throws Exception {
        MvcResult result = mockMvc.perform(asAnalyst(post(TASKS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SUBMIT_BODY))
                .andExpect(status().isOk())
                .andReturn();
        return taskIdOf(result);
    }

    private static String taskIdOf(MvcResult result) throws Exception {
        JsonNode body = JSON.readTree(result.getResponse().getContentAsString());
        String taskId = body.path("data").path("taskId").asText("");
        assertThat(taskId).as("提交必须返回任务号").isNotBlank();
        return taskId;
    }

    /**
     * 等任务到终态。
     *
     * <p>轮询读的是注册表而不是 HTTP 端点：这里要验的是「任务会结束」，
     * 而端点的形状已由 {@link #resultIsAvailableAfterSuccess()} 单独断言——
     * 每 20 毫秒打一次 HTTP 只是把测试变慢，不会多证明任何事。
     */
    private AiTaskSnapshot awaitTerminal(String taskId) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            AiTaskSnapshot snapshot = registry.snapshot(taskId)
                    .orElseThrow(() -> new AssertionError("任务在终态前就被回收了：" + taskId));
            if (snapshot.status().isTerminal()) {
                return snapshot;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("任务 15 秒内未到终态：" + registry.snapshot(taskId));
    }

    private static MockHttpServletRequestBuilder asAnalyst(MockHttpServletRequestBuilder builder) {
        return builder.header("X-User-Id", ANALYST_ID)
                .header("X-User-Roles", ANALYST_ROLES)
                .header("X-User-Data-Scope", ANALYST_SCOPE);
    }

    /** 需求侧：10 个热度标签 + 5 个紧缺标签（阈值 3 以上，够归纳）。与 4.4.11 同一份夹具。 */
    private void givenDemand(String dataVersion) {
        List<DemandSnapshot.HotTag> hot = new ArrayList<>();
        for (long id = 1; id <= 10; id++) {
            hot.add(new DemandSnapshot.HotTag(id, "热词" + id, 10.0 - id));
        }
        List<DemandSnapshot.ShortageTag> shortage = new ArrayList<>();
        for (long id = 11; id <= 15; id++) {
            shortage.add(new DemandSnapshot.ShortageTag(id, "紧缺词" + id));
        }
        demand.withDataVersion(dataVersion).withHotTags(hot).withShortageTags(shortage)
                .withDefaultSupport(12, 5);
    }

    /** 供给侧：1 门课程覆盖 4 个标签。 */
    private void givenSupply(String dataVersion) {
        coverage.withDataVersion(dataVersion)
                .withCourses(List.of(new SupplySnapshot.Course(100L, "CS101", "Java 程序设计",
                        List.of(1L, 2L, 3L, 4L))))
                .withCoveredTags(List.of(
                        new SupplySnapshot.CoveredTag(1L, "Java", List.of("Java 程序设计")),
                        new SupplySnapshot.CoveredTag(2L, "Spring", List.of("Java 程序设计")),
                        new SupplySnapshot.CoveredTag(3L, "MySQL", List.of("Java 程序设计")),
                        new SupplySnapshot.CoveredTag(4L, "Git", List.of("Java 程序设计"))));
    }
}
