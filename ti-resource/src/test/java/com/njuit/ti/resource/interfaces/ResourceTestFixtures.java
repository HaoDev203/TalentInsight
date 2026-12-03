package com.njuit.ti.resource.interfaces;

import com.njuit.ti.resource.domain.port.FakeSkillTagTypeReader;
import com.njuit.ti.resource.domain.repository.InMemoryCourseRepository;
import com.njuit.ti.resource.domain.repository.InMemoryCourseUpdateSuggestionRepository;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.InMemoryProjectCaseRepository;
import com.njuit.ti.resource.infra.storage.FakeFileStorage;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 资源域 Controller 测试的公共装配（tasks 4.5.1~4.5.6）。
 *
 * <p>与采集/治理/分析三域同一理由：{@code @SpringBootTest} 会把本模块所有
 * {@code @RestController} 装起来，任何一个 Controller 缺依赖，全部用例的上下文都起不来。
 *
 * <p><b>这里只放端口替身，不放应用服务</b>（tasks 5.1.4）：五个应用服务在 Phase 5 已加
 * {@code @Service}，生产容器自己会建；测试里再 {@code @Bean} 一份就会同名冲突
 * （{@code BeanDefinitionOverrideException}），而冲突的修法不应该是关掉覆盖检查——
 * 那会让「两个 bean 抢同一个名字」这种真问题被永久掩盖。
 *
 * <p>生产适配器带 {@code @Profile("!test")}，测试类用 {@code @ActiveProfiles("test")}
 * 把它们排除掉，于是同一份 Controller 代码在测试里跑的是内存替身，
 * 在生产里跑的是 MySQL —— 这正是「替身不撒谎」要验的那条边界。
 */
@TestConfiguration
public class ResourceTestFixtures {

    @Bean
    public InMemoryCourseRepository courseRepository() {
        return new InMemoryCourseRepository();
    }

    @Bean
    public InMemoryKnowledgePointRepository knowledgePointRepository() {
        return new InMemoryKnowledgePointRepository();
    }

    @Bean
    public InMemoryProjectCaseRepository projectCaseRepository() {
        return new InMemoryProjectCaseRepository();
    }

    @Bean
    public InMemoryCourseUpdateSuggestionRepository courseUpdateSuggestionRepository() {
        return new InMemoryCourseUpdateSuggestionRepository();
    }

    @Bean
    public FakeSkillTagTypeReader skillTagTypeReader() {
        return new FakeSkillTagTypeReader();
    }

    @Bean
    public FakeFileStorage fileStorage() {
        return new FakeFileStorage();
    }
}
