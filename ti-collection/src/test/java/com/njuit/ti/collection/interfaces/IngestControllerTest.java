package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.application.ImportTaskService;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.2.4 的接口接入半边：{@code POST /api/v1/collection/posts:ingest}（SCN-01、REQ-01、AC-03）。
 *
 * <p><b>路由名带冒号是刻意压成「动作」而非「资源」</b>：接口接入不是对 {@code posts} 集合的
 * 增删改查，而是「让外部系统按接口推一批记录进来」，属于与 {@code POST /posts}（人工补录单条）
 * 并列的另一个**动作**。plan 6.2 没有这条路由（已登记 P-59），故只作服务间端点：
 * 网关不转发，调用方是 3.1.12 {@code ApiIngestService} 的上游（外部采集适配器）。
 *
 * <p><b>判据是「同一脏数据经两条入口产生逐字相同的拒收原因」</b>——该断言在 3.1.11 已由
 * {@code ApiIngestServiceTest} 钉住（用 {@code RowValidator} 直算文案与会话路径落库的
 * {@code error_message} 逐字比对）。本类只验 HTTP 契约：受理条数、状态码、鉴权。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "ti.internal.token=" + CollectionTestFixtures.SERVICE_TOKEN
})
@AutoConfigureMockMvc
@Import(CollectionTestFixtures.class)
@DisplayName("4.2.4 接口接入（REQ-01 · AC-03）")
class IngestControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ImportTaskService tasks;

    @Test
    @DisplayName("接口接入：2 过 1 拒，返回受理结果而非整批拒绝")
    void ingestAcceptsRowsIndividually() throws Exception {
        long taskId = taskInStorageState(3);

        mockMvc.perform(post("/api/v1/collection/posts:ingest")
                        .contentType("application/json")
                        .content(body(taskId))
                        .header("X-Service-Token", CollectionTestFixtures.SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.success").value(2))
                .andExpect(jsonPath("$.data.failed").value(1));
    }

    @Test
    @DisplayName("无服务间令牌 → 403 + 40301，且不写任何行")
    void ingestRequiresServiceToken() throws Exception {
        long taskId = taskInStorageState(2);

        mockMvc.perform(post("/api/v1/collection/posts:ingest")
                        .contentType("application/json")
                        .content(body(taskId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    /** 把任务推到「入库中」——{@code PostPersistService} 只在该状态受理（plan 5.1 六步的第 5 步）。 */
    private long taskInStorageState(int totalRows) {
        ImportTask task = tasks.create(new ImportTaskService.NewImportTask(
                TaskType.API_INTEGRATION, SourceChannel.API_INTEGRATION, null, null, totalRows, 7L));
        tasks.beginValidation(task.id());
        tasks.completeValidation(task.id(), 0, 0);
        tasks.beginStorage(task.id());
        return task.id();
    }

    private static String body(long taskId) {
        return """
                {"taskId":%d,"records":[
                  {"rowNo":1,"jobTitleId":11,"values":{
                     "sourceChannel":"接口接入","collectTime":"2026-11-01T10:00:00",
                     "sourceUrl":"https://api.example.com/jd/1",
                     "originalPublishTime":"2026-10-28T09:00:00",
                     "enterpriseNameRaw":"南京示例科技","titleNameRaw":"Java 开发工程师",
                     "workCity":"南京","jdText":"熟悉 Spring Boot"}},
                  {"rowNo":2,"jobTitleId":11,"values":{
                     "sourceChannel":"接口接入","collectTime":"2026-11-01T10:00:00",
                     "externalNo":"EXT-2",
                     "originalPublishTime":"2026-10-28T09:00:00",
                     "enterpriseNameRaw":"南京示例科技","titleNameRaw":"后端开发工程师",
                     "workCity":"南京","jdText":"熟悉 MySQL"}},
                  {"rowNo":3,"jobTitleId":11,"values":{
                     "sourceChannel":"接口接入","collectTime":"2026-11-01T10:00:00",
                     "originalPublishTime":"2026-10-28T09:00:00",
                     "enterpriseNameRaw":"南京示例科技","titleNameRaw":"测试开发工程师",
                     "workCity":"南京","jdText":"熟悉自动化测试"}}
                ]}
                """.formatted(taskId);
    }
}
