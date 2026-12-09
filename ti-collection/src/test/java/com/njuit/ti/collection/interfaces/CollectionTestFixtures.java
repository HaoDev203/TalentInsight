package com.njuit.ti.collection.interfaces;

import com.njuit.ti.collection.config.CollectionConfig;
import com.njuit.ti.collection.domain.repository.ImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.collection.domain.repository.JobPostRepository;
import com.njuit.ti.collection.infra.mapper.PostSkillTagMapper;
import com.njuit.ti.collection.infra.mapper.SkillTagQueryMapper;
import com.njuit.ti.collection.infra.storage.InMemoryFileStorage;
import com.njuit.ti.common.storage.FileStorage;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 采集域 Controller 测试的公共装配（tasks 4.2.1~4.2.4；5.1.1 后收窄）。
 *
 * <p><b>为什么是一份共享装配而不是每个测试类各写一份</b>：{@code @SpringBootTest} 会加载
 * 全部 {@code @RestController}——任何一个 Controller 缺依赖，**所有**测试类的上下文都起不来。
 * 各写一份的话，加一个 Controller 就要记得回头改三处，漏一处表现成「与本段无关的用例突然红」。
 *
 * <p><b>5.1.1 起本类只提供「端口替身 + 三个无主配置」</b>：应用服务已全部加 {@code @Service}，
 * 生产容器自己会建；测试里再 {@code @Bean} 一份会同名冲突。之前那八个服务 bean 因此删除——
 * 它们依赖的端口仍由下面四个内存替身提供，按接口注入只有一个候选。
 *
 * <p>别名表与必填集复用 {@link CollectionConfig} 的静态方法，而不是在测试里另写一套：
 * 两套写法会让「测试绿、上线映射错」变成可能，而这类问题只在业务人员真正上传时才暴露。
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
    public FileStorage fileStorage() {
        return new InMemoryFileStorage();
    }

    /**
     * 打标用的两个 Mapper 替身（v4.91）：测试档包排除了 DataSource 自动配置，
     * MyBatis 的 Mapper 根本不会注册，而 {@code PostPersistService} / {@code ImportTaggingService}
     * 是按构造器注入的——缺一个 bean 会让**所有** Controller 测试的上下文都起不来。
     *
     * <p>替身的行为刻意选「空候选集 + 不写关联」：打标在这一层不是被测对象（它有自己的
     * {@code ImportTaggingServiceTest}），Controller 测试只关心接口契约。空候选集会让每行
     * 明确落到「未打标：候选集为空」，而不是伪造出命中结果——测试数据不该假装 AI 判过。
     */
    @Bean
    public PostSkillTagMapper postSkillTagMapper() {
        return rows -> 0;
    }

    @Bean
    public SkillTagQueryMapper skillTagQueryMapper() {
        return List::of;
    }

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    @Bean
    public Map<String, List<String>> headerAliases() {
        return CollectionConfig.defaultHeaderAliases();
    }

    @Bean
    public Set<String> requiredFields() {
        return CollectionConfig.defaultRequiredFields();
    }
}
