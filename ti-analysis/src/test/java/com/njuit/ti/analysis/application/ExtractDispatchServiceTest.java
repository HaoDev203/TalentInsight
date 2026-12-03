package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.port.FakePendingExtractReader;
import com.njuit.ti.analysis.domain.port.FakeSkillExtractStateWriter;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** tasks 5.7.4：上限 100、空集不调用、成功/失败两批、模型抛错不重试。 */
class ExtractDispatchServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("Asia/Shanghai"));

    @Test
    void readsAtMost100EvenWhen250AreWaiting() {
        FakePendingExtractReader reader = new FakePendingExtractReader();
        for (long i = 1; i <= 250; i++) {
            reader.withNextCandidate(candidate(i));
        }
        AtomicInteger calls = new AtomicInteger();
        LlmClient llm = request -> {
            calls.incrementAndGet();
            assertThat(request.inputJson().split("\"id\"", -1).length - 1).isEqualTo(100);
            return ExtractResult.ok("{\"items\":[]}");
        };
        FakeSkillExtractStateWriter writer = new FakeSkillExtractStateWriter();

        ExtractDispatchService.DispatchResult result = service(reader, llm, writer).dispatchOnce();

        assertThat(reader.lastLimit()).isEqualTo(100);
        assertThat(result.readCount()).isEqualTo(100);
        assertThat(calls).hasValue(1);
        assertThat(writer.batches()).singleElement().satisfies(batch -> assertThat(batch).hasSize(100));
    }

    @Test
    void emptyBatchDoesNotCallModelOrWriter() {
        FakePendingExtractReader reader = new FakePendingExtractReader();
        AtomicInteger calls = new AtomicInteger();
        LlmClient llm = request -> {
            calls.incrementAndGet();
            throw new AssertionError("空集不应调用模型");
        };
        FakeSkillExtractStateWriter writer = new FakeSkillExtractStateWriter();

        ExtractDispatchService.DispatchResult result = service(reader, llm, writer).dispatchOnce();

        assertThat(result.readCount()).isZero();
        assertThat(calls).hasValue(0);
        assertThat(writer.callCount()).isZero();
    }

    @Test
    void sixtySuccessAndFortyFailureAreWrittenAsTwoBatches() {
        FakePendingExtractReader reader = new FakePendingExtractReader();
        for (long i = 1; i <= 100; i++) {
            reader.withNextCandidate(candidate(i));
        }
        LlmClient llm = request -> ExtractResult.ok(extractedItems(60));
        FakeSkillExtractStateWriter writer = new FakeSkillExtractStateWriter();

        ExtractDispatchService.DispatchResult result = service(reader, llm, writer).dispatchOnce();

        assertThat(result.successCount()).isEqualTo(60);
        assertThat(result.failureCount()).isEqualTo(40);
        assertThat(result.writeBatches()).isEqualTo(2);
        assertThat(writer.batches()).hasSize(2);
        assertThat(writer.batch(1)).hasSize(60).allSatisfy(c -> {
            assertThat(c.state()).isEqualTo(SkillExtractState.EXTRACTED);
            assertThat(c.retryCount()).isZero();
            assertThat(c.nextRetryAt()).isNull();
        });
        assertThat(writer.batch(2)).hasSize(40).allSatisfy(c -> {
            assertThat(c.state()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
            assertThat(c.retryCount()).isEqualTo(1);
            assertThat(c.nextRetryAt()).isEqualTo(NOW.plusSeconds(60));
        });
    }

    @Test
    void modelExceptionFallsBackWholeBatchWithoutJobRetry() {
        FakePendingExtractReader reader = new FakePendingExtractReader();
        for (long i = 1; i <= 100; i++) {
            reader.withNextCandidate(candidate(i));
        }
        AtomicInteger calls = new AtomicInteger();
        LlmClient llm = request -> {
            calls.incrementAndGet();
            throw new IllegalStateException("model down");
        };
        FakeSkillExtractStateWriter writer = new FakeSkillExtractStateWriter();

        ExtractDispatchService.DispatchResult result = service(reader, llm, writer).dispatchOnce();

        assertThat(calls).hasValue(1);
        assertThat(result.failureCount()).isEqualTo(100);
        assertThat(writer.batches()).singleElement().satisfies(batch -> {
            assertThat(batch).hasSize(100);
            assertThat(batch).allSatisfy(c -> {
                assertThat(c.state()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
                assertThat(c.retryCount()).isEqualTo(1);
                assertThat(c.nextRetryAt()).isEqualTo(NOW.plusSeconds(60));
            });
        });
    }

    private static ExtractDispatchService service(FakePendingExtractReader reader, LlmClient llm,
                                                   FakeSkillExtractStateWriter writer) {
        SkillExtractService extract = new SkillExtractService(llm, (postId, tags) -> { });
        return new ExtractDispatchService(reader, extract, new ExtractWriteBackService(writer), CLOCK);
    }

    private static ExtractRetryCandidate candidate(long id) {
        return new ExtractRetryCandidate(id, "Java 开发", "JD " + id,
                SkillExtractState.NOT_EXTRACTED, 0);
    }

    private static String extractedItems(int count) {
        StringBuilder json = new StringBuilder("{\"items\":[");
        for (int i = 1; i <= count; i++) {
            if (i > 1) json.append(',');
            json.append("{\"id\":").append(i)
                    .append(",\"result\":\"extracted\",\"tags\":[{\"name\":\"Java\",")
                    .append("\"type\":\"工具\",\"evidence\":\"JD\"}]}");
        }
        return json.append("]}").toString();
    }
}
