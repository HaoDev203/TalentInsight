package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.application.ExtractDispatchService;
import com.njuit.ti.analysis.application.ExtractRetryService;
import com.njuit.ti.analysis.application.ExtractRetryTriggerService;
import com.njuit.ti.analysis.application.ExtractWriteBackService;
import com.njuit.ti.analysis.application.MetricCacheService;
import com.njuit.ti.analysis.application.SkillExtractService;
import com.njuit.ti.analysis.domain.port.FakePendingExtractReader;
import com.njuit.ti.analysis.domain.port.FakeSkillExtractStateWriter;
import com.njuit.ti.analysis.domain.port.InMemoryMetricCache;
import com.njuit.ti.common.infra.llm.ExtractResult;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** 虚机无 XXL-Job admin：直接调用三个 handler，验证不依赖控制台即可执行。 */
class JobHandlerSmokeTest {

    @Test
    void allThreeHandlersCanBeInvokedLocally() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-02T02:00:00Z"), ZoneId.of("Asia/Shanghai"));
        FakePendingExtractReader reader = new FakePendingExtractReader();
        FakeSkillExtractStateWriter stateWriter = new FakeSkillExtractStateWriter();
        ExtractWriteBackService writeBack = new ExtractWriteBackService(stateWriter);
        SkillExtractService extract = new SkillExtractService(
                request -> ExtractResult.ok("{\"items\":[]}"), (postId, tags) -> { });

        new ExtractJob(new ExtractDispatchService(reader, extract, writeBack, clock)).execute();
        new ExtractRetryJob(new ExtractRetryTriggerService(reader,
                new ExtractRetryService(clock), writeBack, clock)).execute();
        new MetricCacheWarmJob(new MetricCacheService(new InMemoryMetricCache(clock))).execute();
    }
}
