package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.application.MetricCacheService;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 指标缓存预热任务（tasks 5.7.1）：当前端口没有批量预加载，先失效以促使下次按需重建。 */
@Profile("!test")
@Component
public class MetricCacheWarmJob {

    private static final Logger log = LoggerFactory.getLogger(MetricCacheWarmJob.class);
    private final MetricCacheService cache;

    public MetricCacheWarmJob(MetricCacheService cache) {
        this.cache = cache;
    }

    @XxlJob("metricCacheWarmJob")
    public void execute() {
        int evicted = cache.invalidateAll();
        log.info("指标缓存预热：失效旧缓存 {} 条，下次查询按需重建", evicted);
    }
}
