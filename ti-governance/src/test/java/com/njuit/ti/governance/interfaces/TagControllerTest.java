package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.InMemorySkillTagRepository;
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

    @BeforeEach
    void setUp() {
        tags.clear();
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
}
