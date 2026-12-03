package com.njuit.ti.analysis.infra.job;

import com.xxl.job.core.executor.impl.XxlJobSpringExecutor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** XXL-Job 执行器配置（tasks 5.7.1）。虚机无 admin 时执行器仍可启动，handler 可本地直调。 */
@Profile("!test")
@Configuration
public class XxlJobConfig {

    @Bean
    public XxlJobSpringExecutor xxlJobExecutor(
            @Value("${xxl.job.admin.addresses:}") String adminAddresses,
            @Value("${xxl.job.executor.appname:ti-analysis}") String appname,
            @Value("${xxl.job.executor.port:0}") int port,
            @Value("${xxl.job.executor.logpath:./logs/xxl-job}") String logPath) {
        XxlJobSpringExecutor executor = new XxlJobSpringExecutor();
        executor.setAdminAddresses(adminAddresses);
        executor.setAppname(appname);
        executor.setPort(port);
        executor.setLogPath(logPath);
        executor.setAccessToken("");
        return executor;
    }
}
