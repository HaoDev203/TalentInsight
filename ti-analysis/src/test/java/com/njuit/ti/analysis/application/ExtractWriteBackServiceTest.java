package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.analysis.domain.port.FakeSkillExtractStateWriter;
import com.njuit.ti.common.enums.SkillExtractState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 抽取状态回写（tasks 3.4.13/3.4.14；SCN-01、AC-19、BI-09、plan 6.1 E-02）。
 *
 * <p>五条：1200 条按 **500/500/200** 切 3 批；重放四项全部置值、次数不累加；
 * 某批 5xx 只重试该批；重试耗尽只记失败批、不回滚已入库帖子；空列表不发请求。
 */
class ExtractWriteBackServiceTest {

    private static final Instant AT = Instant.parse("2026-11-30T02:00:00Z");

    private FakeSkillExtractStateWriter writer;
    private ExtractWriteBackService service;

    @BeforeEach
    void setUp() {
        writer = new FakeSkillExtractStateWriter();
        service = new ExtractWriteBackService(writer);
    }

    private static List<ExtractStateChange> changes(int count) {
        List<ExtractStateChange> result = new ArrayList<>(count);
        for (long i = 1; i <= count; i++) {
            result.add(new ExtractStateChange(i, SkillExtractState.NOT_EXTRACTED, 1, AT.plusSeconds(i)));
        }
        return result;
    }

    @Test
    @DisplayName("1200 条切 500/500/200，恰好 3 次调用")
    void splitsInto500500200() {
        ExtractWriteBackService.WriteReport report = service.writeBack(changes(1200));

        assertThat(writer.callCount()).isEqualTo(3);
        assertThat(writer.batch(1)).hasSize(500);
        assertThat(writer.batch(2)).hasSize(500);
        assertThat(writer.batch(3)).hasSize(200);
        assertThat(report.batches()).isEqualTo(3);
        assertThat(report.failedBatches()).isEmpty();
    }

    @Test
    @DisplayName("同批重发：四项全部置值、报文逐字相同，retryCount 不累加")
    void replaySendsFullStateNotIncrement() {
        List<ExtractStateChange> input = changes(3);

        service.writeBack(input);
        service.writeBack(input);

        assertThat(writer.callCount()).isEqualTo(2);
        assertThat(writer.batch(1)).isEqualTo(writer.batch(2));
        assertThat(writer.batch(1).get(0).retryCount()).isEqualTo(1);
        assertThat(writer.batch(1).get(0).nextRetryAt()).isEqualTo(AT.plusSeconds(1));
    }

    @Test
    @DisplayName("第 2 批首调 5xx：只重试该批，第 1/3 批不重跑")
    void retriesOnlyFailedBatch() {
        writer.failBatch(2, 1);

        ExtractWriteBackService.WriteReport report = service.writeBack(changes(1200));

        assertThat(writer.callCount()).isEqualTo(4);
        assertThat(writer.batch(1)).hasSize(500);
        assertThat(writer.batch(2)).hasSize(500);
        assertThat(writer.batch(3)).isEqualTo(writer.batch(2)); // 第 2 批重试
        assertThat(writer.batch(4)).hasSize(200); // 第 3 批
        assertThat(report.failedBatches()).isEmpty();
    }

    @Test
    @DisplayName("重试耗尽：只记失败批号，已成功的批不被回滚")
    void exhaustedRetriesRecordFailedBatch() {
        writer.failBatch(2, Integer.MAX_VALUE);

        ExtractWriteBackService.WriteReport report = service.writeBack(changes(1200));

        assertThat(report.failedBatches()).containsExactly(2);
        assertThat(report.succeededBatches()).containsExactly(1, 3);
        assertThat(writer.callCount()).isEqualTo(5); // 批1、批2×3、批3
        assertThat(writer.batch(1)).hasSize(500);
        assertThat(writer.batch(5)).hasSize(200);
    }

    @Test
    @DisplayName("空列表不发任何请求，报告 0 批")
    void emptyInputMakesNoCall() {
        ExtractWriteBackService.WriteReport report = service.writeBack(List.of());

        assertThat(writer.callCount()).isZero();
        assertThat(report.batches()).isZero();
    }
}
