package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.repository.ImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.infra.storage.InMemoryFileStorage;
import com.njuit.ti.common.enums.RowResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.2.1：导入任务接口（SCN-01、REQ-01/02、AC-01/AC-02、plan 6.2）。
 *
 * <p><b>测契约不测算法</b>（plan 10.1）：路由、参数校验、错误码、分页边界。
 * 状态机、逐行受理、字段映射的业务判断分别由 3.1.1 / 3.1.5 / 3.1.7 承担。
 *
 * <p><b>「创建响应不含结果状态」为什么要单独断言</b>：plan 5.1 的受理是**异步**的——
 * 同批一万条在同步 HTTP 里必然撞网关 60s 超时，前端只看到 504、任务其实还在跑。
 * 若响应里带上 {@code success/failed/progress}，前端会当同步接口用，
 * 于是「点一下等结果」的交互重新出现，异步语义等于没落地。
 *
 * <p><b>分页越界为什么不夹到边界</b>：{@code PageQuery} 在构造期直接抛 40001（tasks 1.2.6）。
 * 静默夹到 200 会让调用方以为传 500 就拿到 500。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        // 契约测试不连库：让「虚机没开」表现为「构建红」会训练人忽略红
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "ti.internal.token=" + CollectionTestFixtures.SERVICE_TOKEN
})
@AutoConfigureMockMvc
@Import(CollectionTestFixtures.class)
@DisplayName("4.2.1 导入任务接口（REQ-01/02 · AC-01/AC-02）")
class ImportTaskControllerTest {

    /** 数据导入与批次受理在 spec 4.4 矩阵中只有数据分析员为 ●（其余五角色为 —）。 */
    private static final String[][] ANALYST = {
            {"X-User-Id", "7"}, {"X-User-Roles", "DATA_ANALYST"}, {"X-User-Data-Scope", "GRANTED"}};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ImportTaskRepository tasks;

    @Autowired
    private ImportRowResultRepository rows;

    @Autowired
    private InMemoryFileStorage storage;

    @BeforeEach
    void resetFixtures() {
        // 上下文在同一测试类的所有方法间共享，端口 bean 是同一个实例：每个用例从空表出发
        ((InMemoryImportTaskRepository) tasks).clear();
        ((InMemoryImportRowResultRepository) rows).clear();
        storage.clear();
    }

    @Test
    @DisplayName("创建任务：200 + taskId + 待校验，响应不含结果状态（异步语义）")
    void createReturnsTaskIdWithoutResultFields() throws Exception {
        mockMvc.perform(withAnalyst(multipart("/api/v1/collection/import-tasks"))
                        .file(templateFile())
                        .param("sourceChannel", "模板导入")
                        .param("collectedAt", "2026-11-01T10:00:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.taskId").isNotEmpty())
                .andExpect(jsonPath("$.data.status").value("待校验"))
                .andExpect(jsonPath("$.data.success").doesNotExist())
                .andExpect(jsonPath("$.data.failed").doesNotExist())
                .andExpect(jsonPath("$.data.progress").doesNotExist());

        assertThat(storage.size()).as("文件在受理时即落盘，不留给异步阶段去读已关闭的请求流").isEqualTo(1);
    }

    @Test
    @DisplayName("创建任务：文件与渠道都是必填，缺任一 → 400 + 40001")
    void createRequiresFileAndChannel() throws Exception {
        mockMvc.perform(withAnalyst(multipart("/api/v1/collection/import-tasks"))
                        .param("sourceChannel", "模板导入"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(withAnalyst(multipart("/api/v1/collection/import-tasks"))
                        .file(templateFile()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("创建任务：未知来源渠道 → 400 + 40001，且一行文件都没落盘")
    void createRejectsUnknownChannel() throws Exception {
        mockMvc.perform(withAnalyst(multipart("/api/v1/collection/import-tasks"))
                        .file(templateFile())
                        .param("sourceChannel", "招聘网站"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        assertThat(storage.size()).as("先校验后落盘：渠道不合法时不该留下孤儿文件").isZero();
    }

    @Test
    @DisplayName("查询进度：返回状态与进度字段；任务不存在 → 404 + 40401")
    void statusReturnsProgressOr404() throws Exception {
        String taskId = createTask();

        mockMvc.perform(withAnalyst(get("/api/v1/collection/import-tasks/" + taskId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("待校验"))
                .andExpect(jsonPath("$.data.progress").value(0.0));

        mockMvc.perform(withAnalyst(get("/api/v1/collection/import-tasks/999999")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    @Test
    @DisplayName("提交字段映射：必填列齐 → 推进到校验中；缺必填列 → 40001 且点名缺哪列")
    void fieldMapAdvancesOnlyWhenRequiredColumnsPresent() throws Exception {
        String taskId = createTask();

        mockMvc.perform(withAnalyst(put("/api/v1/collection/import-tasks/" + taskId + "/field-map"))
                        .contentType("application/json")
                        .content("{\"mappings\":[{\"sourceColumn\":\"职位名称\",\"targetField\":\"titleNameRaw\"}],"
                                + "\"enterpriseProvince\":\"江苏\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("必填列未映射")));

        mockMvc.perform(withAnalyst(put("/api/v1/collection/import-tasks/" + taskId + "/field-map"))
                        .contentType("application/json")
                        .content("""
                                {"mappings":[
                                  {"sourceColumn":"职位名称","targetField":"titleNameRaw"},
                                  {"sourceColumn":"企业名称","targetField":"enterpriseNameRaw"},
                                  {"sourceColumn":"工作城市","targetField":"workCity"}
                                ],"enterpriseProvince":"江苏"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("校验中"));
    }

    /**
     * 省份是建档的前置常量（P-42 裁决），必须在提交映射这一步就被拦住。
     *
     * <p>放它进后台线程才失败，用户已经离开映射页，只会看到满屏「建档失败」而不知道是自己省份没选。
     * 「江苏省」这类带后缀的写法也必须拒——`ent_enterprise.province` 只接受 31 省简称（D-36）。
     */
    @Test
    @DisplayName("提交字段映射：省份为空 / 带「省」后缀 → 40001，任务不进入校验中")
    void fieldMapRequiresValidProvince() throws Exception {
        String taskId = createTask();
        String mappings = "{\"mappings\":["
                + "{\"sourceColumn\":\"职位名称\",\"targetField\":\"titleNameRaw\"},"
                + "{\"sourceColumn\":\"企业名称\",\"targetField\":\"enterpriseNameRaw\"},"
                + "{\"sourceColumn\":\"工作城市\",\"targetField\":\"workCity\"}],";
        String url = "/api/v1/collection/import-tasks/" + taskId + "/field-map";

        mockMvc.perform(withAnalyst(put(url))
                        .contentType("application/json")
                        .content(mappings + "\"enterpriseProvince\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("请选择企业所在省份")));

        mockMvc.perform(withAnalyst(put(url))
                        .contentType("application/json")
                        .content(mappings + "\"enterpriseProvince\":\"江苏省\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("31 省简称")));

        // 两次都被拦在闸门前：任务仍停在「待校验」，不能出现「已进解析但省份是空的」
        mockMvc.perform(withAnalyst(get("/api/v1/collection/import-tasks/" + taskId)))
                .andExpect(jsonPath("$.data.status").value("待校验"));
    }

    @Test
    @DisplayName("逐行结果：分页返回；size 越界与 page<1 均 40001（不静默夹边界）")
    void rowsPagingRejectsOutOfRange() throws Exception {
        String taskId = createTask();
        long id = Long.parseLong(taskId);
        rows.saveAll(List.of(
                new ImportRowResult(null, id, 1, RowResult.FAILURE, "40001", "sourceUrl", "缺少原始出处", null),
                new ImportRowResult(null, id, 2, RowResult.FAILURE, "40001", "headcount", "人数必须 ≥ 1", null)));

        mockMvc.perform(withAnalyst(get("/api/v1/collection/import-tasks/" + taskId + "/rows"))
                        .param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].rowNo").value(1))
                .andExpect(jsonPath("$.data.list[0].errorField").value("sourceUrl"))
                .andExpect(jsonPath("$.data.list[0].reason").value("缺少原始出处"));

        mockMvc.perform(withAnalyst(get("/api/v1/collection/import-tasks/" + taskId + "/rows"))
                        .param("size", "201"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(withAnalyst(get("/api/v1/collection/import-tasks/" + taskId + "/rows"))
                        .param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("非数据分析员调导入接口 → 403 + 40301；超管放行（D-37）")
    void nonAnalystIsForbidden() throws Exception {
        // 反例改用 AUDITOR：D-37 之后 SYS_ADMIN 一律放行，继续拿它当反例验不到闸门；
        // v3.22 删 SEC_ADMIN 后，唯一「有账号、无业务权限」的角色就是审计员
        mockMvc.perform(get("/api/v1/collection/import-tasks/1")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "LOG_READONLY"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        // 超管放行：用一个真实存在的任务断言 200，而不是拿不存在的 id 断言「不是 403」——
        // 后者在闸门放行后走的是「查不到」，分不清是权限过了还是别的错
        String taskId = createTask();
        mockMvc.perform(get("/api/v1/collection/import-tasks/" + taskId)
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk());
    }

    /**
     * 字段映射建议（T-05）：标准模板全部命中别名 → 建议齐全、无法识别为空、不必调模型。
     *
     * <p><b>为什么是「别名表条数」而不是「模板列数」</b>：模板有 14 列，但
     * {@code 来源渠道} 与 {@code 采集时间} 由服务端补齐（BI-01）、不参与映射
     * （{@link com.njuit.ti.collection.infra.excel.ImportTemplateColumns#SERVER_FILLED_FIELDS}），
     * 所以可映射的只有 12 列。若把它们算进「无法识别」，每次出建议都会白调一次模型，
     * 下面 {@code unrecognized} 为空这条断言正是钉住这一点。
     */
    @Test
    @DisplayName("映射建议：标准模板的可映射列全部命中别名，无需模型、无未识别表头")
    void suggestFieldMapOnStandardTemplate() throws Exception {
        String body = mockMvc.perform(withAnalyst(multipart("/api/v1/collection/import-tasks"))
                        .file(standardTemplateFile())
                        .param("sourceChannel", "模板导入"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String taskId = com.jayway.jsonpath.JsonPath.read(body, "$.data.taskId");

        mockMvc.perform(withAnalyst(
                        post("/api/v1/collection/import-tasks/" + taskId + "/field-map/suggest")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.suggestions.length()")
                        .value(com.njuit.ti.collection.config.CollectionConfig
                                .defaultHeaderAliases().size()))
                .andExpect(jsonPath("$.data.suggestions[0].matchType").value("完全匹配"))
                .andExpect(jsonPath("$.data.suggestions[0].confidence").value(1.0))
                .andExpect(jsonPath("$.data.unrecognized").isEmpty());
    }

    /** 建议端点的错误码：任务不存在 40401（不是 500，也不是空建议列表装作成功了）。 */
    @Test
    @DisplayName("映射建议：任务不存在 → 404 + 40401")
    void suggestFieldMapOnUnknownTask() throws Exception {
        mockMvc.perform(withAnalyst(
                        post("/api/v1/collection/import-tasks/999999/field-map/suggest")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    private String createTask() throws Exception {
        String body = mockMvc.perform(withAnalyst(multipart("/api/v1/collection/import-tasks"))
                        .file(templateFile())
                        .param("sourceChannel", "模板导入"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return com.jayway.jsonpath.JsonPath.read(body, "$.data.taskId");
    }

    private static MockMultipartFile templateFile() {
        return new MockMultipartFile("file", "岗位模板.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "fake-xlsx".getBytes());
    }

    /** 真 xlsx（导出器生成）：建议端点要读表头，字节是假的不可能通过。 */
    private static MockMultipartFile standardTemplateFile() {
        return new MockMultipartFile("file", "岗位模板.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                new com.njuit.ti.collection.infra.excel.ImportTemplateExporter().export());
    }

    /** 统一带上数据分析员身份的三个头（缺任一头会被解析器拒成 40301）。 */
    private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder withAnalyst(
            org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder builder) {
        for (String[] header : ANALYST) {
            builder.header(header[0], header[1]);
        }
        return builder;
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder withAnalyst(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) {
        for (String[] header : ANALYST) {
            builder.header(header[0], header[1]);
        }
        return builder;
    }
}
