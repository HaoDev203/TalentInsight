package com.njuit.ti.resource.interfaces;

import com.njuit.ti.resource.application.CourseService;
import com.njuit.ti.resource.application.CourseUpdateSuggestionService;
import com.njuit.ti.resource.application.CoverageService;
import com.njuit.ti.resource.application.KnowledgePointService;
import com.njuit.ti.resource.application.ProjectCaseService;
import com.njuit.ti.resource.domain.repository.CourseRepository;
import com.njuit.ti.resource.domain.repository.CourseUpdateSuggestionRepository;
import com.njuit.ti.resource.domain.repository.InMemoryCourseRepository;
import com.njuit.ti.resource.domain.repository.InMemoryCourseUpdateSuggestionRepository;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.InMemoryProjectCaseRepository;
import com.njuit.ti.resource.domain.repository.KnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.ProjectCaseRepository;
import com.njuit.ti.resource.domain.port.FakeSkillTagTypeReader;
import com.njuit.ti.resource.infra.storage.FakeFileStorage;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 资源域 Controller 测试的公共装配（tasks 4.5.1~4.5.6）。
 *
 * <p>与采集/治理/分析三域同一理由：{@code @SpringBootTest} 会把本模块所有
 * {@code @RestController} 装起来，任何一个 Controller 缺依赖，全部用例的上下文都起不来。
 *
 * <p>只装配端口替身与应用服务，Controller 由组件扫描创建——测试跑的是生产那份代码。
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

    @Bean
    public CourseService courseService(CourseRepository repository) {
        return new CourseService(repository);
    }

    @Bean
    public KnowledgePointService knowledgePointService(KnowledgePointRepository repository) {
        return new KnowledgePointService(repository);
    }

    @Bean
    public ProjectCaseService projectCaseService(ProjectCaseRepository cases,
                                                 KnowledgePointRepository points,
                                                 FakeFileStorage storage) {
        // 参数类型写具体替身：FileStorage 若将来有生产实现并发 @FeignClient，
        // 按接口注入会与 primary 的 Feign bean 竞争（分析域的 P-63 已踩过）
        return new ProjectCaseService(cases, points, storage);
    }

    @Bean
    public CoverageService coverageService(KnowledgePointRepository points,
                                           ProjectCaseRepository cases) {
        return new CoverageService(points, cases);
    }

    @Bean
    public CourseUpdateSuggestionService courseUpdateSuggestionService(
            CourseUpdateSuggestionRepository repository) {
        return new CourseUpdateSuggestionService(repository);
    }
}
