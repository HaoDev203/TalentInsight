package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.application.ExtractRetryTriggerService;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 补抽任务薄壳（tasks 5.7.1）：只处理 dueForRetry 行，自身无退避公式/SQL/Feign。 */
@Profile("!test")
@Component
public class ExtractRetryJob {

    private static final Logger log = LoggerFactory.getLogger(ExtractRetryJob.class);
    private final ExtractRetryTriggerService service;

    public ExtractRetryJob(ExtractRetryTriggerService service) {
        this.service = service;
    }

    @XxlJob("extractRetryJob")
    public void execute() {
        ExtractRetryTriggerService.TriggerResult r = service.trigger(100);
        log.info("补抽完成：读到 {} / 受理 {} / 回写批次 {} / 失败批次 {}",
                r.readCount(), r.acceptedCount(), r.batches(), r.failedBatches());
    }
}
