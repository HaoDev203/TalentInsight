package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.application.ExtractDispatchService;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 首抽任务薄壳（tasks 5.7.5）：只调编排与记四段日志，无循环、无 try/catch。 */
@Profile("!test")
@Component
public class ExtractJob {

    private static final Logger log = LoggerFactory.getLogger(ExtractJob.class);
    private final ExtractDispatchService service;

    public ExtractJob(ExtractDispatchService service) {
        this.service = service;
    }

    @XxlJob("extractJob")
    public void execute() {
        ExtractDispatchService.DispatchResult r = service.dispatchOnce();
        log.info("首抽完成：取到 {} / 成功 {} / 失败 {} / 回写批次 {}",
                r.readCount(), r.successCount(), r.failureCount(), r.writeBatches());
    }
}
