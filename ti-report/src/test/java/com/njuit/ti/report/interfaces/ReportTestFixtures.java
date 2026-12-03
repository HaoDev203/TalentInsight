package com.njuit.ti.report.interfaces;

import com.njuit.ti.report.domain.port.FakeAnalysisDataReader;
import com.njuit.ti.report.domain.repository.InMemoryAnnualReportRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 报告域 Controller 测试的公共装配（tasks 4.6.1/4.6.2）。
 *
 * <p>与其他三域同一理由：{@code @SpringBootTest} 会装起本模块所有 {@code @RestController}，
 * 任何一个 Controller 缺依赖，全部用例的上下文都起不来。
 *
 * <p><b>只装配端口替身</b>（tasks 5.1.5）：两个应用服务在 Phase 5 已加 {@code @Service}，
 * 测试里再 {@code @Bean} 一份会同名冲突。生产适配器带 {@code @Profile("!test")}，
 * 测试类用 {@code @ActiveProfiles("test")} 把它们排除，于是 Controller 跑的还是生产那份代码。
 */
@TestConfiguration
public class ReportTestFixtures {

    @Bean
    public InMemoryAnnualReportRepository annualReportRepository() {
        return new InMemoryAnnualReportRepository();
    }

    @Bean
    public FakeAnalysisDataReader analysisDataReader() {
        return new FakeAnalysisDataReader();
    }

    @Bean
    public StubReportExporter reportExporter() {
        return new StubReportExporter();
    }
}
