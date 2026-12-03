package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.resource.domain.port.FakeSkillTagTypeReader;
import com.njuit.ti.resource.domain.repository.InMemoryCourseRepository;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.5.1 / 4.5.2：课程与知识技能点（SCN-06、REQ-23、AC-29/AC-59、DC-06/DC-10）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>多标签提交后回读 &gt; 1</b>——提交 3 个 tagId，回读必须仍是 3 个。只留第一个时
 *       覆盖率分子会凭空变小，而界面上看不出「少存了」；</li>
 *   <li><b>未关联时 `tagState=未关联标签`</b>——「未关联」是独立状态而不是空数组（DC-10），
 *       它不进覆盖率分母，因此必须与「已清空」在响应上可区分；</li>
 *   <li><b>没有物理删除</b>——停开走 `PUT` 状态（4.5.2 判据），`DELETE` 在整个
 *       `/resource/**` 上没有处理器（本类反向断言 404）。</li>
 * </ol>
 *
 * <p>另加两条超出字面判据但必须有的：**外部标签被拒**（DC-06 —— 若接口层给每个 id 硬填
 * `COURSE`，这条校验在边界上等于被关掉，故必须有 `SkillTagTypeReader` 真查类型），
 * 以及矩阵三角色（负责人可写、教师只读、数据分析员不可见）。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(ResourceTestFixtures.class)
@DisplayName("4.5.1/4.5.2 课程与知识技能点（REQ-23 · AC-29/AC-59）")
class CourseControllerTest {

    private static final String LEADER_ID = "5";
    private static final String LEADER_ROLES = "MAJOR_LEADER";
    private static final String LEADER_SCOPE = "ALL";
    private static final String TEACHER_ID = "9";
    private static final String TEACHER_ROLES = "TEACHER";
    private static final String TEACHER_SCOPE = "CAMPUS_DETAIL_OUTSIDE_AGGREGATE";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryCourseRepository courseRepository;

    @Autowired
    private InMemoryKnowledgePointRepository pointRepository;

    @Autowired
    private FakeSkillTagTypeReader tagTypes;

    @BeforeEach
    void reset() {
        courseRepository.clear();
        pointRepository.clear();
        tagTypes.clear();
    }

    // --- 课程 ---

    @Test
    @DisplayName("课程：新建后可在列表回读，total 是总条数（不是本页条数）")
    void createsAndListsCourse() throws Exception {
        mockMvc.perform(post("/api/v1/resource/courses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"CS101","name":"Java 程序设计","major":"软件工程",
                                 "credit":3,"hours":48,"status":"在用"}
                                """)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                // plan 6.1：Long 一律按字符串下发（JS 安全整数上限 2^53-1），故断 "1" 而不是数字
                .andExpect(jsonPath("$.data.courseId").value("1"));

        mockMvc.perform(get("/api/v1/resource/courses?page=1&size=10")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].name").value("Java 程序设计"))
                .andExpect(jsonPath("$.data.list[0].status").value("在用"))
                // 领域 Course 没有 code 字段（P-64），响应里就不该出现一个编造的编码
                .andExpect(jsonPath("$.data.list[0].code").doesNotExist());
    }

    @Test
    @DisplayName("课程：直接建「拟新增」40901（只能由课程更新建议产生）")
    void rejectsPlannedOnCreate() throws Exception {
        mockMvc.perform(post("/api/v1/resource/courses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"云原生","major":"软件工程","credit":2,"hours":32,"status":"拟新增"}
                                """)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));
    }

    @Test
    @DisplayName("课程：学分 ≤ 0 等不变量由领域拒 → 40001（不是 50000）")
    void rejectsInvalidCourse() throws Exception {
        mockMvc.perform(post("/api/v1/resource/courses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"无效课程","major":"软件工程","credit":0,"hours":32}
                                """)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("学分")));
    }

    @Test
    @DisplayName("课程：停开走状态变更，不提供物理删除")
    void suspendsInsteadOfDeleting() throws Exception {
        long courseId = createCourse("Java 程序设计");

        mockMvc.perform(put("/api/v1/resource/courses/" + courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"停开\"}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/resource/courses")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(jsonPath("$.data.list[0].status").value("停开"));

        // 停开不是删除：`/courses/{id}` 上只有 PUT，没有 DELETE 处理器。
        // 路径存在而方法不存在 → 405（不是 404：404 只说明「连这个资源都没有」，
        // 反而证明不了「课程还在、只是不给删」）。405 由框架默认处理，未编造新错误码。
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/resource/courses/" + courseId)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isMethodNotAllowed());

        // 删除请求之后课程仍在（停开状态），这是「没有物理删除」的直接证据
        mockMvc.perform(get("/api/v1/resource/courses")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    @DisplayName("课程：PUT 缺 status 40001；改成「拟新增」40901")
    void updateOnlyCarriesStatus() throws Exception {
        long courseId = createCourse("数据结构");

        mockMvc.perform(put("/api/v1/resource/courses/" + courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(put("/api/v1/resource/courses/" + courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"拟新增\"}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));
    }

    // --- 知识技能点 ---

    @Test
    @DisplayName("技能点：3 个标签提交后回读仍是 3 个（多标签，D-18）")
    void keepsAllTags() throws Exception {
        long courseId = createCourse("Java 程序设计");
        tagTypes.withTag(11, TagType.COURSE).withTag(12, TagType.COURSE).withTag(13, TagType.COURSE);

        mockMvc.perform(post("/api/v1/resource/knowledge-points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":%d,"code":"KP-SE-01","name":"面向对象设计","tagIds":[11,12,13]}
                                """.formatted(courseId))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpId").value("1"));

        mockMvc.perform(get("/api/v1/resource/knowledge-points?courseId=" + courseId)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].tagCount").value(3))
                .andExpect(jsonPath("$.data[0].tagIds.length()").value(3))
                // 已关联时标记为 null（不是空串：空串会被渲染成一个空标签）
                .andExpect(jsonPath("$.data[0].tagState").value(nullValue()));
    }

    @Test
    @DisplayName("技能点：未关联标签 → tagState=未关联标签（DC-10 独立状态）")
    void marksUntaggedPoint() throws Exception {
        long courseId = createCourse("Java 程序设计");

        mockMvc.perform(post("/api/v1/resource/knowledge-points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":%d,"code":"KP-SE-02","name":"异常处理"}
                                """.formatted(courseId))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/resource/knowledge-points?courseId=" + courseId)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].tagCount").value(0))
                .andExpect(jsonPath("$.data[0].tagState").value("未关联标签"));
    }

    @Test
    @DisplayName("技能点：外部标签被拒 40001（DC-06，类型必须真查而非硬填课程标签）")
    void rejectsExternalTag() throws Exception {
        long courseId = createCourse("Java 程序设计");
        tagTypes.withTag(99, TagType.EXTERNAL);

        mockMvc.perform(post("/api/v1/resource/knowledge-points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":%d,"code":"KP-SE-03","name":"Spring","tagIds":[99]}
                                """.formatted(courseId))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("课程技能标签")));
    }

    @Test
    @DisplayName("技能点：编码格式错 40001；缺 courseId 查列表 40001")
    void rejectsBadInputs() throws Exception {
        long courseId = createCourse("Java 程序设计");

        mockMvc.perform(post("/api/v1/resource/knowledge-points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":%d,"code":"SE-01","name":"编码不合规"}
                                """.formatted(courseId))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/resource/knowledge-points")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    // --- 权限 ---

    @Test
    @DisplayName("权限：教师只读（△ 默认拒绝写）；数据分析员不可见")
    void enforcesMatrixRoles() throws Exception {
        long courseId = createCourse("Java 程序设计");

        mockMvc.perform(get("/api/v1/resource/courses")
                        .header("X-User-Id", TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/resource/courses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"教师想建课","major":"软件工程","credit":2,"hours":32}
                                """)
                        .header("X-User-Id", TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(get("/api/v1/resource/knowledge-points?courseId=" + courseId)
                        .header("X-User-Id", "7")
                        .header("X-User-Roles", "DATA_ANALYST")
                        .header("X-User-Data-Scope", "GRANTED"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    private long createCourse(String name) throws Exception {
        mockMvc.perform(post("/api/v1/resource/courses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","major":"软件工程","credit":3,"hours":48}
                                """.formatted(name))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());
        return courseRepository.findAll().get(courseRepository.findAll().size() - 1).id();
    }
}
