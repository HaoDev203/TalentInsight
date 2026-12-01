package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.application.ExtractStateWriteBackService;
import com.njuit.ti.collection.application.ManualEntryService;
import com.njuit.ti.collection.application.RowValidator;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.collection.domain.repository.JobPostRepository;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.2.3：手工补录与抽取状态回写（SCN-01、REQ-04、AC-05、BI-09、E-02、plan 6.2）。
 *
 * <p>三条硬判据在这里钉住：
 * <ol>
 *   <li><b>501 条拒收</b>——plan 6.2 的回写报文上限是 500 条，超一条即 40001，不做「切批代办」：
 *       切批是调用方（{@code ExtractWriteBackService}）的职责，服务端替它切会让
 *       「一批失败只重试该批」的边界失真；</li>
 *   <li><b>重放不变</b>——报文里 {@code retryCount} 是**绝对值**，服务端置值不自增。
 *       若做成自增，重放一次就多加一次，{@code CK-19} 的「5 次转人工」会被重试本身吃掉；</li>
 *   <li><b>{@code extract_at} 由服务端置</b>——调用方时钟不可信，报文里也不带这个字段。</li>
 * </ol>
 *
 * <p><b>为什么「前端角色 token 调回写接口得 40301」要单列一个用例</b>：网关不路由该路径只是
 * 第一道；服务端若只看身份头就放行，任何拿到访问令牌的人直连 8101 就能改抽取状态，
 * 等于开放了绕过抽取流程的后门。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "ti.internal.token=" + CollectionTestFixtures.SERVICE_TOKEN
})
@AutoConfigureMockMvc
@Import(CollectionTestFixtures.class)
@DisplayName("4.2.3 手工补录与抽取状态回写（REQ-04 · AC-05 · E-02）")
class PostControllerTest {

    private static final String SERVICE_TOKEN = CollectionTestFixtures.SERVICE_TOKEN;

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JobPostRepository posts;

    @BeforeEach
    void resetFixtures() {
        if (posts instanceof InMemoryJobPostRepository inMemory) {
            inMemory.clear();
        }
    }

    @Test
    @DisplayName("手工补录缺原始出处 → 40001 且一行都没落库")
    void manualEntryWithoutOriginIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/collection/posts")
                        .contentType("application/json")
                        .content(manualBody(null, "2026-11-01T10:00:00"))
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        assertThat(inMemoryCount()).isZero();
    }

    @Test
    @DisplayName("手工补录成功：返回 postId，来源渠道被服务端强制为「手工补录」（AC-05）")
    void manualEntryForcesManualChannel() throws Exception {
        mockMvc.perform(post("/api/v1/collection/posts")
                        .contentType("application/json")
                        // 入参故意写「招聘平台公开信息」，验证服务端覆盖（P-41 裁决）
                        .content(manualBody("https://example.com/jd/1", "2026-11-01T10:00:00"))
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.postId").isNotEmpty())
                .andExpect(jsonPath("$.data.snapshotVersion").value(1));

        JobPost saved = onlyPost();
        assertThat(saved.sourceChannel()).isEqualTo(SourceChannel.MANUAL_ENTRY);
        assertThat(saved.sourceUrl()).isEqualTo("https://example.com/jd/1");
    }

    @Test
    @DisplayName("回写 501 条 → 400 + 40001（上限 500，服务端不代切批）")
    void writeBackRejectsMoreThan500() throws Exception {
        long postId = seedPost();
        String body = "{\"items\":[" + repeatedItems(postId, 501) + "]}";

        mockMvc.perform(put("/api/v1/collection/posts/skill-extract-status")
                        .contentType("application/json")
                        .content(body)
                        .header("X-Service-Token", SERVICE_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("同一批连发两次：状态与重试计数均不变（置值不是自增）")
    void writeBackIsIdempotent() throws Exception {
        long postId = seedPost();
        String body = """
                {"items":[{"postId":%d,"state":"未抽取","retryCount":1,"nextRetryAt":"2026-11-01T10:05:00"}]}
                """.formatted(postId);

        for (int round = 0; round < 2; round++) {
            mockMvc.perform(put("/api/v1/collection/posts/skill-extract-status")
                            .contentType("application/json")
                            .content(body)
                            .header("X-Service-Token", SERVICE_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.updated").value(1));
        }

        JobPost reloaded = onlyPost();
        assertThat(reloaded.skillExtractState()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
        assertThat(reloaded.extractRetryCount()).isEqualTo(1);
        assertThat(reloaded.extractNextRetryAt()).isEqualTo(LocalDateTime.parse("2026-11-01T10:05:00"));
        assertThat(reloaded.extractAt()).as("未抽取不是完成态，extract_at 必须为空").isNull();
    }

    @Test
    @DisplayName("已抽取：extract_at 由服务端置为当前时刻（请求里带该字段也不采纳）")
    void writeBackSetsExtractAtServerSide() throws Exception {
        long postId = seedPost();
        LocalDateTime before = LocalDateTime.now().minusSeconds(2);

        mockMvc.perform(put("/api/v1/collection/posts/skill-extract-status")
                        .contentType("application/json")
                        .content("""
                                {"items":[{"postId":%d,"state":"已抽取","retryCount":0,"nextRetryAt":null,
                                "extractAt":"2000-01-01T00:00:00"}]}
                                """.formatted(postId))
                        .header("X-Service-Token", SERVICE_TOKEN))
                .andExpect(status().isOk());

        JobPost reloaded = onlyPost();
        assertThat(reloaded.skillExtractState()).isEqualTo(SkillExtractState.EXTRACTED);
        assertThat(reloaded.extractAt())
                .as("extract_at 取服务端时钟，报文里的 2000 年不采纳")
                .isAfter(before);
    }

    @Test
    @DisplayName("前端角色 token 调内部回写接口 → 403 + 40301（无服务间令牌）")
    void writeBackRequiresServiceToken() throws Exception {
        long postId = seedPost();

        mockMvc.perform(put("/api/v1/collection/posts/skill-extract-status")
                        .contentType("application/json")
                        .content("""
                                {"items":[{"postId":%d,"state":"已抽取","retryCount":0,"nextRetryAt":null}]}
                                """.formatted(postId))
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        assertThat(onlyPost().skillExtractState()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
    }

    @Test
    @DisplayName("回写不存在的帖子 → 404 + 40401，同批其余行也不落（整批回滚）")
    void writeBackRollsBackWholeBatchOnMissingPost() throws Exception {
        long postId = seedPost();

        mockMvc.perform(put("/api/v1/collection/posts/skill-extract-status")
                        .contentType("application/json")
                        .content("""
                                {"items":[
                                  {"postId":%d,"state":"已抽取","retryCount":0,"nextRetryAt":null},
                                  {"postId":999999,"state":"已抽取","retryCount":0,"nextRetryAt":null}]}
                                """.formatted(postId))
                        .header("X-Service-Token", SERVICE_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));

        assertThat(onlyPost().skillExtractState())
                .as("同一事务内任一失败全批回滚，前面的行不得先提交")
                .isEqualTo(SkillExtractState.NOT_EXTRACTED);
    }

    private static String manualBody(String originUrl, String collectedAt) {
        String origin = originUrl == null ? "null" : "\"" + originUrl + "\"";
        return """
                {"sourceChannel":"招聘平台公开信息","collectedAt":"%s","originUrl":%s,
                 "originalPublishTime":"2026-10-28T09:00:00","jobTitleId":11,
                 "enterpriseName":"南京示例科技有限公司","title":"Java 开发工程师",
                 "workCity":"南京","jdText":"熟悉 Spring Boot 与 MySQL"}
                """.formatted(collectedAt, origin);
    }

    private static String repeatedItems(long postId, int count) {
        List<String> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            items.add("{\"postId\":" + postId + ",\"state\":\"已抽取\",\"retryCount\":0,\"nextRetryAt\":null}");
        }
        return String.join(",", items);
    }

    private long seedPost() {
        JobPost post = new JobPost(null, 11L, SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/jd/seed",
                null, LocalDateTime.parse("2026-10-28T09:00:00"), LocalDateTime.parse("2026-11-01T10:00:00"),
                "南京示例科技有限公司", "Java 开发工程师", "南京", 2, 10000, 15000,
                com.njuit.ti.common.enums.EducationLevel.BACHELOR,
                com.njuit.ti.common.enums.ExperienceLevel.ONE_TO_THREE_YEARS,
                "熟悉 Spring Boot", SkillExtractState.NOT_EXTRACTED, 1);
        return posts.save(post).id();
    }

    private JobPost onlyPost() {
        List<JobPost> all = ((InMemoryJobPostRepository) posts).all();
        assertThat(all).hasSize(1);
        return all.get(0);
    }

    private int inMemoryCount() {
        return ((InMemoryJobPostRepository) posts).count();
    }

}
