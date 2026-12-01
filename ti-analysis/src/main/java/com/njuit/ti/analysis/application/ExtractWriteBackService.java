package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.analysis.domain.port.SkillExtractStateWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 抽取状态回写编排（tasks 3.4.14；SCN-01、AC-19、BI-09、plan 6.1 E-02）。
 *
 * <p>切批 500 固定（plan 6.2 单批上限），1200 → 500/500/200；重试只重试失败批，
 * 已成功的批不重跑；重试耗尽只记批号，不回滚已入库帖子——帖子在抽取前就已入库（BI-09），
 * 回写失败不能把帖子删掉。
 *
 * <p>每批发送**四个字段的全量置值**（postId/state/retryCount/nextRetryAt），不做增量；
 * 重复发同一批结果不变，所以 5xx 重试与手工重放共用同一条路径。`extractAt` 不在报文里，
 * 由服务端置（plan 6.2）。
 */
public final class ExtractWriteBackService {

    private static final Logger log = LoggerFactory.getLogger(ExtractWriteBackService.class);

    /** 单批上限，plan 6.2 写死；只在一处定义，避免切批与服务端校验各用各的数。 */
    public static final int BATCH_SIZE = 500;
    private static final int MAX_ATTEMPTS = 3;

    private final SkillExtractStateWriter writer;

    public ExtractWriteBackService(SkillExtractStateWriter writer) {
        this.writer = Objects.requireNonNull(writer, "回写端口不能为空");
    }

    /** 按顺序切批回写；单批失败最多再试 2 次，结果显式列出成功/失败批号。 */
    public WriteReport writeBack(List<ExtractStateChange> changes) {
        if (changes == null) {
            throw new IllegalArgumentException("回写列表不能为 null（无变更请传空列表）");
        }
        if (changes.isEmpty()) {
            return new WriteReport(0, List.of(), List.of());
        }

        List<Integer> succeeded = new ArrayList<>();
        List<Integer> failed = new ArrayList<>();
        int batches = (changes.size() + BATCH_SIZE - 1) / BATCH_SIZE;
        for (int batchIndex = 0; batchIndex < batches; batchIndex++) {
            int from = batchIndex * BATCH_SIZE;
            List<ExtractStateChange> batch = changes.subList(from, Math.min(from + BATCH_SIZE, changes.size()));
            if (writeWithRetry(batchIndex + 1, batch)) {
                succeeded.add(batchIndex + 1);
            } else {
                failed.add(batchIndex + 1);
            }
        }
        return new WriteReport(batches, List.copyOf(succeeded), List.copyOf(failed));
    }

    private boolean writeWithRetry(int batchNo, List<ExtractStateChange> batch) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                writer.writeBatch(batch);
                return true;
            } catch (RuntimeException e) {
                log.warn("抽取状态回写失败：batch={} attempt={}/{} size={}",
                        batchNo, attempt, MAX_ATTEMPTS, batch.size(), e);
            }
        }
        // 显式失败：批号进报告由调用方决定告警/人工处理，不吞掉已成功批的结果。
        return false;
    }

    public record WriteReport(int batches, List<Integer> succeededBatches, List<Integer> failedBatches) {
        public WriteReport {
            succeededBatches = List.copyOf(succeededBatches);
            failedBatches = List.copyOf(failedBatches);
        }
    }
}
