package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.SkillTagRef;
import com.njuit.ti.resource.domain.repository.InMemoryCourseRepository;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.InMemoryProjectCaseRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.5.3 / 4.5.4：项目案例与覆盖率（SCN-06、REQ-24、AC-30/AC-60/AC-61、D-30/D-32）。
 *
 * <p>四条判据的落点：
 * <ol>
 *   <li><b>下载鉴权</b>——无身份头调用下载 → 40301。**判据原文写「未登录 → 401」**，
 *       本项目按 P-57 的鉴权承载统一为 40301（缺身份头是「未被授权」）：
 *       401 的发生地在网关（JWT 校验失败即返回），请求打到服务时已带身份头；</li>
 *   <li><b>跨课程检索</b>——同一案例挂两门课的技能点时，从任一门课都能命中（D-30）；</li>
 *   <li><b>覆盖率含分子分母</b>——`covered`/`total` 必须同时给，只回一个 98.3% 无法解释
 *       剩下的 1.7%，也无法判断是「技能点漏维护」还是「案例没挂上」；</li>
 *   <li><b>响应不含磁盘路径</b>——列表与下载响应里都没有 `storagePath`
 *       （字段结构上不存在，比在每个出口脱敏可靠）。</li>
 * </ol>
 *
 * <p>另加：DC-09（零关联案例 40001）、无文件案例下载 40901（D-32），以及分母为 0 时
 * `rate=null` + `reason`（BI-12：不可计算不是 0%）。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(ResourceTestFixtures.class)
@DisplayName("4.5.3/4.5.4 项目案例与覆盖率（REQ-24 · AC-30/AC-61）")
class ProjectCaseControllerTest {

    private static final String LEADER_ID = "5";
    private static final String LEADER_ROLES = "MAJOR_LEADER";
    private static final String LEADER_SCOPE = "ALL";
    private static final String TEACHER_ID = "9";
    private static final String TEACHER_ROLES = "TEACHER";
    private static final String TEACHER_SCOPE = "CAMPUS_DETAIL_OUTSIDE_AGGREGATE";
    private static final String ADMIN_ID = "1";
    private static final String ADMIN_ROLES = "SYS_ADMIN";
    private static final String ADMIN_SCOPE = "ALL";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryCourseRepository courseRepository;

    @Autowired
    private InMemoryKnowledgePointRepository pointRepository;

    @Autowired
    private InMemoryProjectCaseRepository caseRepository;

    @Autowired
    private com.njuit.ti.resource.infra.storage.FakeFileStorage fileStorage;

    @BeforeEach
    void reset() {
        courseRepository.clear();
        pointRepository.clear();
        caseRepository.clear();
    }

    @Test
    @DisplayName("案例：新建后可检索，响应不含磁盘路径")
    void createsCaseWithoutLeakingPath() throws Exception {
        long courseId = course("Java 程序设计");
        long pointId = point(courseId, "KP-SE-01");

        mockMvc.perform(post("/api/v1/resource/project-cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"电商订单系统","kpIds":[%d],"resources":[
                                  {"resourceType":"案例文档","fileName":"order.pdf",
                                   "storagePath":"/srv/ti/cases/order.pdf","contentType":"application/pdf",
                                   "sizeBytes":1024,"industryScene":"电商"}
                                ]}
                                """.formatted(pointId))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.caseId").value("1"));

        mockMvc.perform(get("/api/v1/resource/project-cases")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("电商订单系统"))
                .andExpect(jsonPath("$.data[0].downloadable").value(true))
                .andExpect(jsonPath("$.data[0].knowledgePointIds[0]").value((int) pointId))
                // 4.5.4 判据：响应不含磁盘绝对路径
                .andExpect(jsonPath("$.data[0].storagePath").doesNotExist());
    }

    @Test
    @DisplayName("上传：字节落盘后案例可检索、可下载，路径不外泄（v4.71 / P-88）")
    void uploadStoresFileAndCreatesCase() throws Exception {
        long courseId = course("Java 程序设计");
        long pointId = point(courseId, "KP-SE-01");

        mockMvc.perform(multipart("/api/v1/resource/project-cases/upload")
                        .file(new MockMultipartFile("file", "order.pdf", "application/pdf",
                                "订单系统实验指导".getBytes(StandardCharsets.UTF_8)))
                        .param("name", "电商订单系统")
                        .param("resourceType", "案例文档")
                        .param("industryScene", "电商")
                        .param("kpIds", String.valueOf(pointId))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.caseId").value("1"));

        // 存储确实被调用：相对路径由 FileStorage 决定，本层不拼也不透出
        assertThat(fileStorage.storedFiles()).containsExactly("order.pdf");

        mockMvc.perform(get("/api/v1/resource/project-cases")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("电商订单系统"))
                .andExpect(jsonPath("$.data[0].downloadable").value(true))
                .andExpect(jsonPath("$.data[0].storagePath").doesNotExist());
    }

    @Test
    @DisplayName("上传：未关联知识点 40001（换 Content-Type 也不能绕过 DC-09）")
    void uploadRejectsCaseWithoutKnowledgePoint() throws Exception {
        mockMvc.perform(multipart("/api/v1/resource/project-cases/upload")
                        .file(new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1, 2, 3}))
                        .param("name", "空关联案例")
                        .param("resourceType", "案例文档")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("关联至少 1 个知识技能点")));
    }

    @Test
    @DisplayName("上传：教师无写权限 40301（写操作只归专业负责人）")
    void uploadRequiresWriterRole() throws Exception {
        long courseId = course("Java 程序设计");
        long pointId = point(courseId, "KP-SE-01");

        mockMvc.perform(multipart("/api/v1/resource/project-cases/upload")
                        .file(new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1}))
                        .param("name", "教师上传")
                        .param("resourceType", "案例文档")
                        .param("kpIds", String.valueOf(pointId))
                        .header("X-User-Id", TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("上传：系统管理员可写——矩阵的「—」是职责分工，闸门按 D-37 对超管短路（spec 4.4 第 4 条）")
    void uploadAllowedForSuperAdmin() throws Exception {
        long courseId = course("Java 程序设计");
        long pointId = point(courseId, "KP-SE-01");

        // 这条锁的是「界面与接口看到同一个事实」：`AuthContext.requireAnyRole` 对 SYS_ADMIN
        // 短路放行（真机用 admin 令牌实测 200）。若这里变成 40301，前端那个「+ 新增案例」
        // 就是个必然失败的摆设；若前端藏了按钮而这里 200，超管就只能手写 multipart 建案例
        mockMvc.perform(multipart("/api/v1/resource/project-cases/upload")
                        .file(new MockMultipartFile("file", "admin.pdf", "application/pdf", new byte[]{1}))
                        .param("name", "管理员上传")
                        .param("resourceType", "案例文档")
                        .param("kpIds", String.valueOf(pointId))
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.caseId").value("1"));
    }

    @Test
    @DisplayName("案例：零关联技能点 40001（DC-09）")
    void rejectsCaseWithoutKnowledgePoint() throws Exception {
        // resources 里必须带一个合法 resourceType：否则会先被「资源类型必填」拦下，
        // 这条用例就变成在验另一条规则（DC-09 根本没被走到）
        mockMvc.perform(post("/api/v1/resource/project-cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"空关联案例","kpIds":[],"resources":[
                                  {"resourceType":"案例文档","fileName":"half.pdf","sizeBytes":0}
                                ]}
                                """)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("关联至少 1 个知识技能点")));
    }

    @Test
    @DisplayName("下载：签发短时令牌，响应只有令牌/地址/到期秒")
    void downloadIssuesTemporaryTicket() throws Exception {
        long caseId = createCaseWithFile();

        mockMvc.perform(get("/api/v1/resource/project-cases/" + caseId + "/download")
                        .header("X-User-Id", TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value(notNullValue()))
                .andExpect(jsonPath("$.data.location").value(containsString("token=")))
                .andExpect(jsonPath("$.data.expiresAtEpochSecond").value(matchesPattern("\\d{10}")))
                .andExpect(jsonPath("$.data.storagePath").doesNotExist());
    }

    @Test
    @DisplayName("下载：无身份头 40301（判据的 401 由网关发出，见类注释）")
    void downloadRequiresIdentity() throws Exception {
        long caseId = createCaseWithFile();

        mockMvc.perform(get("/api/v1/resource/project-cases/" + caseId + "/download"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("下载：无文件案例 40901，不给空令牌（D-32）")
    void downloadWithoutFileIsConflict() throws Exception {
        long courseId = course("Java 程序设计");
        long pointId = point(courseId, "KP-SE-01");
        long caseId = createCase(pointId, "只有元信息的案例", null, 0);

        mockMvc.perform(get("/api/v1/resource/project-cases/" + caseId + "/download")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));
    }

    @Test
    @DisplayName("检索：跨课程命中（同一案例挂两门课的技能点，从两门课都能查到）")
    void searchHitsAcrossCourses() throws Exception {
        long javaCourse = course("Java 程序设计");
        long dataCourse = course("数据分析");
        long javaPoint = point(javaCourse, "KP-SE-01");
        long dataPoint = point(dataCourse, "KP-DA-01");
        // 同一案例挂两门课的技能点（D-30 资源复用）
        long caseId = createCaseLinkedTo(List.of(javaPoint, dataPoint));

        mockMvc.perform(get("/api/v1/resource/project-cases?courseId=" + javaCourse)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value((int) caseId));

        mockMvc.perform(get("/api/v1/resource/project-cases?courseId=" + dataCourse)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        // 关键词筛：命中名称关键字 → 1 条；不命中 → 0 条（不是「忽略关键字返回全部」）
        mockMvc.perform(get("/api/v1/resource/project-cases?keyword=订单&courseId=" + javaCourse)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(get("/api/v1/resource/project-cases?keyword=不存在的词&courseId=" + javaCourse)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("覆盖率：分子分母同时给，未关联标签不进分母但单列")
    void coverageReportsNumeratorAndDenominator() throws Exception {
        long courseId = course("Java 程序设计");
        long covered = point(courseId, "KP-SE-01");
        point(courseId, "KP-SE-02");
        untaggedPoint(courseId, "KP-SE-03");
        createCase(covered, "覆盖第一个技能点", "srv/cases/a.pdf", 1024);

        mockMvc.perform(get("/api/v1/resource/coverage?courseId=" + courseId)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(1))
                // 分母只含已关联标签的两个技能点；未关联的那个不进分母（DC-10）
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.rate").value(50.0))
                .andExpect(jsonPath("$.data.unlinkedCount").value(1))
                .andExpect(jsonPath("$.data.uncovered.length()").value(1))
                .andExpect(jsonPath("$.data.uncovered[0].kpCode").value("KP-SE-02"))
                .andExpect(jsonPath("$.data.reason").value(nullValue()));
    }

    @Test
    @DisplayName("覆盖率：分母为 0 → rate 为 null + reason（BI-12，不以 0% 代填）")
    void coverageWithoutDenominatorIsNotZero() throws Exception {
        mockMvc.perform(get("/api/v1/resource/coverage")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(0))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.rate").value(nullValue()))
                .andExpect(jsonPath("$.data.reason").value(notNullValue()));
    }

    // --- 夹具 ---

    private long course(String name) {
        return courseRepository.save(new Course(null, name, "软件工程",
                new BigDecimal("3"), 48, CourseStatus.ACTIVE)).id();
    }

    private long point(long courseId, String code) {
        return pointRepository.save(new KnowledgePoint(null, courseId, code, "技能点 " + code,
                List.of(new SkillTagRef(1L, TagType.COURSE)))).id();
    }

    private long untaggedPoint(long courseId, String code) {
        return pointRepository.save(new KnowledgePoint(null, courseId, code, "未关联 " + code,
                List.of())).id();
    }

    private long createCaseWithFile() throws Exception {
        long courseId = course("Java 程序设计");
        long pointId = point(courseId, "KP-SE-01");
        return createCase(pointId, "电商订单系统", "/srv/ti/cases/order.pdf", 2048);
    }

    private long createCase(long pointId, String name, String storagePath, long sizeBytes)
            throws Exception {
        // 「上传中断」的真实形态：元信息登记了类型与文件名，但没有落盘路径、字节数为 0。
        // 不是「resources 为空」——那连资源类型都没有，按接口约定应当 40001
        String resources = storagePath == null
                ? """
                [{"resourceType":"案例文档","fileName":"half.pdf","sizeBytes":0}]
                """
                : """
                [{"resourceType":"案例文档","fileName":"order.pdf","storagePath":"%s",
                  "contentType":"application/pdf","sizeBytes":%d,"industryScene":"电商"}]
                """.formatted(storagePath, sizeBytes);
        mockMvc.perform(post("/api/v1/resource/project-cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","kpIds":[%d],"resources":%s}
                                """.formatted(name, pointId, resources))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());
        return caseRepository.findAll().get(caseRepository.findAll().size() - 1).id();
    }

    private long createCaseLinkedTo(List<Long> pointIds) throws Exception {
        String kpIds = pointIds.stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("");
        mockMvc.perform(post("/api/v1/resource/project-cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"电商订单系统","kpIds":[%s],"resources":[
                                  {"resourceType":"案例文档","fileName":"order.pdf",
                                   "storagePath":"srv/cases/order.pdf","contentType":"application/pdf",
                                   "sizeBytes":2048}
                                ]}
                                """.formatted(kpIds))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());
        return caseRepository.findAll().get(caseRepository.findAll().size() - 1).id();
    }
}
