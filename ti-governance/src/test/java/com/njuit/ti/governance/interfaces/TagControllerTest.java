package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.InMemorySkillTagRepository;
import com.njuit.ti.governance.infra.llm.FakeLlmClient;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.3.5 / 4.3.6：未映射标签与映射确认（SCN-04、REQ-15/16、AC-20/AC-54/AC-55、DC-06）。
 *
 * <p>三条判据钉在这里：
 * <ol>
 *   <li><b>未映射列表带频次</b>——频次是 6.7.4 排序的依据，也是「先处理最常见的词」的前提；
 *       零引用给 0 而不是 null（null 排序会跑到最前）；</li>
 *   <li><b>确认写确认人与时间，且取自身份头</b>——`map_confirmed_by` 是「谁认可了这条映射」的
 *       唯一依据，前端能传就等于能伪造；</li>
 *   <li><b>反向映射被拒 40001</b>——DC-06 只允许外部 → 课程，课程 → 外部与外部 → 外部一律拒。</li>
 * </ol>
 *
 * <p>另加「已映射再映射 40901」：AC-55 的「未确认等同未映射」要求映射列是条件更新，
 * 允许覆盖会让一条被人明确否掉的映射被下一次建议悄悄改掉。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(GovernanceTestFixtures.class)
@DisplayName("4.3.5/4.3.6 标签映射（REQ-15/16 · AC-20/AC-55）")
class TagControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemorySkillTagRepository tags;

    @Autowired
    private FakeLlmClient llm;

    @BeforeEach
    void setUp() {
        tags.clear();
        llm.returning("{\"items\":[]}");
        tags.insertWithId(1L, "SpringBoot", TagType.EXTERNAL);
        tags.insertWithId(2L, "Spring 框架", TagType.COURSE);
        tags.insertWithId(3L, "Docker", TagType.EXTERNAL);
    }

    @Test
    @DisplayName("未映射列表：只列外部且未映射，带频次；零引用给 0")
    void listsUnmappedWithFrequency() throws Exception {
        tags.declarePostCount(1L, 42);

        mockMvc.perform(get("/api/v1/governance/tags/unmapped")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                // 课程标签不在未映射列表里（它本就无映射概念）
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].id").value("1"))
                .andExpect(jsonPath("$.data.list[0].name").value("SpringBoot"))
                .andExpect(jsonPath("$.data.list[0].category").value("技能"))
                .andExpect(jsonPath("$.data.list[0].postCount").value(42))
                // 没有引用记录的标签按 0，而不是 null
                .andExpect(jsonPath("$.data.list[1].postCount").value(0));
    }

    @Test
    @DisplayName("确认映射：写确认人与时间（取自身份头），此后不再出现在未映射列表")
    void confirmsMappingWithTrace() throws Exception {
        mockMvc.perform(post("/api/v1/governance/tags/1/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetTagId\":2}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        SkillTag after = tags.findById(1L).orElseThrow();
        assertThat(after.mappedToId()).isEqualTo(2L);
        assertThat(after.mapConfirmedBy()).as("确认人取自身份头").isEqualTo(7L);
        assertThat(after.mapConfirmedAt())
                .isEqualTo(LocalDateTime.parse(GovernanceTestFixtures.FIXED_NOW));

        mockMvc.perform(get("/api/v1/governance/tags/unmapped")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].name").value("Docker"));
    }

    @Test
    @DisplayName("反向映射：课程 → 外部 40001；已映射再映射 40901")
    void rejectsReverseDirectionAndReconfirm() throws Exception {
        mockMvc.perform(post("/api/v1/governance/tags/2/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetTagId\":1}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(post("/api/v1/governance/tags/1/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetTagId\":2}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk());

        // 再映射到同一个或另一个目标都算状态冲突：映射列是条件更新，不允许覆盖
        mockMvc.perform(post("/api/v1/governance/tags/1/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetTagId\":2}")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));

        assertThat(tags.findById(1L).orElseThrow().mapConfirmedBy())
                .as("后到者不得覆盖前一次的确认人").isEqualTo(7L);
    }

    @Test
    @DisplayName("缺目标标签：40001；教师调用：40301")
    void rejectsMissingTargetAndNonAnalyst() throws Exception {
        mockMvc.perform(post("/api/v1/governance/tags/1/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/governance/tags/unmapped")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    /**
     * tasks 6.8.8（关闭 P-58 主因）：读白名单放开到专业负责人，教师仍拒绝。
     *
     * <p>依据 spec 4.4「紧缺结果查看」行：专业负责人 **●**、教师 **△（OI-18 待裁定）**。
     * 原来只开 `DATA_ANALYST`，六角色里五个 403，而这一页的正牌受众恰是负责人与教师——
     * 那是权限错位，不是权限设计。教师保持 403 是**刻意的**：待裁定项不能因为「要能用」
     * 就顺手放开。写操作（`/tags/{id}/map`）的白名单不动。
     */
    @Test
    @DisplayName("未映射列表：专业负责人可读（200），教师仍 403（OI-18 待裁定）")
    void leaderCanReadUnmappedButTeacherStaysForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/governance/tags/unmapped")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "MAJOR_LEADER")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/api/v1/governance/tags/unmapped")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        // 写操作不跟着放开：负责人调 map 仍 403
        mockMvc.perform(post("/api/v1/governance/tags/1/map")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetTagId\":2}")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "MAJOR_LEADER")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("课程标签全集：只列启用课程标签且带分类；教师可读（选标签用）但不可写")
    void courseTagListIsEnabledOnly() throws Exception {
        mockMvc.perform(get("/api/v1/governance/tags/course-tags")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value("2"))
                .andExpect(jsonPath("$.data[0].name").value("Spring 框架"))
                .andExpect(jsonPath("$.data[0].category").exists());

        // v5.00：教师提交课程更新建议要从同一闭集里选标签（REQ-25），故读白名单加教师。
        // 这条断言如果还写着 40301，界面上「关联技能标签」下拉在教师账号下必然是空的。
        mockMvc.perform(get("/api/v1/governance/tags/course-tags")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("Spring 框架"));

        // 读放开不等于写放开：教师建标签仍 403（矩阵「课程技能标签基线维护」教师是 △，默认拒绝）
        mockMvc.perform(post("/api/v1/governance/tags/course-tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"TeacherTag\",\"category\":\"技能\"}")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("新建课程标签：专业负责人 200；同名 40901、维度非法 40001、数据分析员 40301")
    void createCourseTagValidatesOwnerNameAndDimension() throws Exception {
        mockMvc.perform(post("/api/v1/governance/tags/course-tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Kubernetes\",\"category\":\"工具\"}")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "MAJOR_LEADER")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").exists())
                .andExpect(jsonPath("$.data.category").value("工具"));

        // 全角名归一后与上面同名：uk_tag_name_norm 应挡成 40901，而不是 500
        mockMvc.perform(post("/api/v1/governance/tags/course-tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ｋｕｂｅｒｎｅｔｅｓ\",\"category\":\"工具\"}")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "MAJOR_LEADER")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));

        mockMvc.perform(post("/api/v1/governance/tags/course-tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"XYZ\",\"category\":\"不存在\"}")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "MAJOR_LEADER")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(post("/api/v1/governance/tags/course-tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"NoAuth\",\"category\":\"技能\"}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("停用课程标签：软删后不再进候选；不存在 40401")
    void disableCourseTagRemovesItFromCandidates() throws Exception {
        mockMvc.perform(post("/api/v1/governance/tags/course-tags/2/disable")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "MAJOR_LEADER")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/governance/tags/course-tags")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        mockMvc.perform(post("/api/v1/governance/tags/course-tags/999/disable")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "MAJOR_LEADER")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    @Test
    @DisplayName("AI 辅助匹配：只写建议列、mapped_to_id 仍空；模型不可用时 reason 显式回传")
    void suggestWritesSuggestionButNeverMapping() throws Exception {
        llm.returning("""
                {"items":[{"tagId":1,"name":"SpringBoot","decision":"suggest",
                  "candidates":[{"targetTagId":2,"confidence":0.91,"reason":"具体版本写法"}],
                  "splitHint":false}]}
                """);

        mockMvc.perform(post("/api/v1/governance/tags/suggest")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestions[0].targetTagId").value("2"))
                .andExpect(jsonPath("$.data.suggestions[0].confidence").value(0.91))
                .andExpect(jsonPath("$.data.suggestions[0].reason").value("具体版本写法"));

        // 建议 ≠ 映射：未映射队列仍含该词，确认依旧可用（AC-55 / BI-10）
        assertThat(tags.findById(1L).orElseThrow().isMapped()).isFalse();
        assertThat(tags.findById(1L).orElseThrow().mapSuggestedId()).isEqualTo(2L);
        mockMvc.perform(get("/api/v1/governance/tags/unmapped")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].suggestedId").value("2"));

        // 模型不可用：不吞错、不写建议，reason 带回调用链
        llm.failing("timeout:trace-t2");
        mockMvc.perform(post("/api/v1/governance/tags/suggest")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.suggestions.length()").value(0))
                .andExpect(jsonPath("$.data.reason")
                        .value(org.hamcrest.Matchers.containsString("trace-t2")));

        // 触发建议属于写侧动作，教师不得调用
        mockMvc.perform(post("/api/v1/governance/tags/suggest")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }
}
