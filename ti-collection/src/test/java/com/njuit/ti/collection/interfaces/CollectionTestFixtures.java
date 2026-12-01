package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.application.ApiIngestService;
import com.njuit.ti.collection.application.ExtractStateWriteBackService;
import com.njuit.ti.collection.application.FieldMappingService;
import com.njuit.ti.collection.application.ImportTaskService;
import com.njuit.ti.collection.application.ImportUploadService;
import com.njuit.ti.collection.application.ManualEntryService;
import com.njuit.ti.collection.application.PostPersistService;
import com.njuit.ti.collection.application.RowValidator;
import com.njuit.ti.collection.domain.repository.ImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.collection.domain.repository.JobPostRepository;
import com.njuit.ti.collection.infra.storage.InMemoryFileStorage;
import com.njuit.ti.common.storage.FileStorage;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 采集域 Controller 测试的公共装配（tasks 4.2.1~4.2.4）。
 *
 * <p><b>为什么是一份共享装配而不是每个测试类各写一份</b>：{@code @SpringBootTest} 会加载
 * 全部 {@code @RestController}——任何一个 Controller 缺依赖，**所有**测试类的上下文都起不来。
 * 各写一份的话，加一个 Controller 就要记得回头改三个测试配置，漏一处表现成
 * 「与本段无关的用例突然红」，比直接共享更难查。
 *
 * <p>只装配端口实现与应用服务；Controller 由组件扫描创建，测试与生产跑同一份代码。
 */
@TestConfiguration
public class CollectionTestFixtures {

    /** 服务间令牌的测试值；三个测试类共用同一份，改一处即可（生产值走 {@code ti.internal.token}）。 */
    public static final String SERVICE_TOKEN = "test-service-token";

    @Bean
    public ImportTaskRepository importTaskRepository() {
        return new InMemoryImportTaskRepository();
    }

    @Bean
    public ImportRowResultRepository importRowResultRepository() {
        return new InMemoryImportRowResultRepository();
    }

    @Bean
    public JobPostRepository jobPostRepository() {
        return new InMemoryJobPostRepository();
    }

    @Bean
    public InMemoryFileStorage fileStorage() {
        return new InMemoryFileStorage();
    }

    @Bean
    public RowValidator rowValidator() {
        return new RowValidator();
    }

    @Bean
    public ImportTaskService importTaskService(ImportTaskRepository tasks, ImportRowResultRepository rows) {
        return new ImportTaskService(tasks, rows);
    }

    @Bean
    public ImportUploadService importUploadService(FileStorage storage, ImportTaskService tasks) {
        return new ImportUploadService(storage, tasks);
    }

    @Bean
    public FieldMappingService fieldMappingService(ImportTaskRepository tasks) {
        // 别名表是构造入参而不是类内常量：业务人员在向导里改映射不该改代码重发版（3.1.4 判据）
        return new FieldMappingService(tasks,
                Map.of("titleNameRaw", List.of("职位名称", "岗位名称"),
                        "enterpriseNameRaw", List.of("企业名称", "公司名称"),
                        "workCity", List.of("工作城市", "城市"),
                        "sourceUrl", List.of("原始链接", "链接")),
                Set.of("titleNameRaw", "enterpriseNameRaw", "workCity"));
    }

    @Bean
    public PostPersistService postPersistService(ImportTaskRepository tasks, JobPostRepository posts,
                                                 ImportRowResultRepository rows) {
        return new PostPersistService(tasks, posts, rows);
    }

    @Bean
    public ManualEntryService manualEntryService(RowValidator validator, JobPostRepository posts) {
        return new ManualEntryService(validator, posts);
    }

    @Bean
    public ApiIngestService apiIngestService(RowValidator validator, PostPersistService persist) {
        return new ApiIngestService(validator, persist);
    }

    @Bean
    public ExtractStateWriteBackService extractStateWriteBackService(JobPostRepository posts) {
        return new ExtractStateWriteBackService(posts, Clock.systemDefaultZone());
    }
}
