package com.njuit.ti.report.interfaces;

import com.njuit.ti.report.application.ReportGenerateService;
import com.njuit.ti.report.application.ReportQueryService;
import com.njuit.ti.report.domain.port.FakeAnalysisDataReader;
import com.njuit.ti.report.domain.repository.InMemoryAnnualReportRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 报告域 Controller 测试的公共装配（tasks 4.6.1/4.6.2）。
 *
 * <p>与其他三域同一理由：{@code @SpringBootTest} 会装起本模块所有 {@code @RestController}，
 * 任何一个 Controller 缺依赖，全部用例的上下文都起不来。这里只装配端口替身与应用服务，
 * Controller 仍由组件扫描创建——跑的是生产那份代码。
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

    @Bean
    public ReportGenerateService reportGenerateService(InMemoryAnnualReportRepository repository,
                                                       FakeAnalysisDataReader reader) {
        // 端口参数写具体替身类型：分析域踩过「按接口注入被 primary 的 Feign bean 抢走」（P-63）
        return new ReportGenerateService(repository, reader);
    }

    @Bean
    public ReportQueryService reportQueryService(InMemoryAnnualReportRepository repository,
                                                 StubReportExporter exporter) {
        return new ReportQueryService(repository, exporter);
    }
}
