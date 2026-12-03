package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.application.ExtractDispatchService;
import com.njuit.ti.analysis.application.ExtractWriteBackService;
import com.njuit.ti.analysis.application.SkillExtractService;
import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.port.FakePendingExtractReader;
import com.njuit.ti.analysis.domain.port.FakeSkillExtractStateWriter;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** tasks 5.7.2：同一任务重复触发，第二次无待处理行，不产生重复回写。 */
class JobIdempotencyTest {

    @Test
    void secondTriggerDoesNotDuplicateResults() {
        FakePendingExtractReader reader = new FakePendingExtractReader();
        for (long i = 1; i <= 100; i++) {
            reader.withNextCandidate(new ExtractRetryCandidate(i, "Java", "JD",
                    SkillExtractState.NOT_EXTRACTED, 0));
        }
        AtomicInteger modelCalls = new AtomicInteger();
        LlmClient llm = request -> {
            modelCalls.incrementAndGet();
            return ExtractResult.ok("{\"items\":[]}");
        };
        FakeSkillExtractStateWriter writer = new FakeSkillExtractStateWriter();
        ExtractDispatchService service = new ExtractDispatchService(reader,
                new SkillExtractService(llm, (postId, tags) -> { }),
                new ExtractWriteBackService(writer),
                Clock.fixed(Instant.parse("2026-12-02T02:00:00Z"), ZoneId.of("Asia/Shanghai")));

        assertThat(service.dispatchOnce().readCount()).isEqualTo(100);
        assertThat(writer.callCount()).isEqualTo(1);

        reader.clear(); // 模拟回写成功后，下一轮视图不再返回这些帖子
        assertThat(service.dispatchOnce().readCount()).isZero();
        assertThat(modelCalls).hasValue(1);
        assertThat(writer.callCount()).isEqualTo(1);
    }
}
