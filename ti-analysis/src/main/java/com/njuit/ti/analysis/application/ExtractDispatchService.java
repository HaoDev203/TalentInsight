package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.extract.ExtractSource;
import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.analysis.domain.extract.PostExtractResult;
import com.njuit.ti.analysis.domain.port.PendingExtractReader;
import com.njuit.ti.common.enums.SkillExtractState;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 首抽编排（tasks 5.7.5）：取 100 条 → 切批抽取 → 成功/失败两批回写。
 *
 * <p>单次只处理一批，下一批留给下一次调度；Job 内不递归、不重试模型。
 * 失败帖统一回写「未抽取 / retryCount+1 / now+1min」，后续由补抽任务按退避表接管。
 */
@Service
public final class ExtractDispatchService {

    public static final int BATCH_SIZE = 100;
    private static final Duration RETRY_DELAY = Duration.ofMinutes(1);

    private final PendingExtractReader reader;
    private final SkillExtractService skillExtractService;
    private final ExtractWriteBackService writeBackService;
    private final Clock clock;

    public ExtractDispatchService(PendingExtractReader reader,
                                  SkillExtractService skillExtractService,
                                  ExtractWriteBackService writeBackService,
                                  Clock clock) {
        this.reader = Objects.requireNonNull(reader, "待抽取读取端口不能为空");
        this.skillExtractService = Objects.requireNonNull(skillExtractService, "技能抽取服务不能为空");
        this.writeBackService = Objects.requireNonNull(writeBackService, "回写服务不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
    }

    public DispatchResult dispatchOnce() {
        List<ExtractRetryCandidate> candidates = reader.nextBatch(BATCH_SIZE);
        if (candidates == null) {
            throw new IllegalStateException("待抽取读取端口返回 null（应返回空列表）");
        }
        if (candidates.isEmpty()) {
            return new DispatchResult(0, 0, 0, 0);
        }

        Instant now = clock.instant();
        List<ExtractSource> sources = candidates.stream().map(ExtractRetryCandidate::toSource).toList();
        List<PostExtractResult> results;
        try {
            results = skillExtractService.extract(sources);
        } catch (RuntimeException e) {
            // 模型整批抛错：本层不重试，统一落回未抽取，退避交补抽任务。
            List<ExtractStateChange> failed = candidates.stream()
                    .map(c -> failedChange(c, now)).toList();
            ExtractWriteBackService.WriteReport report = writeBackService.writeBack(failed);
            return new DispatchResult(candidates.size(), 0, candidates.size(), report.batches());
        }

        Map<Long, PostExtractResult> byPostId = new LinkedHashMap<>();
        for (PostExtractResult result : results) {
            byPostId.putIfAbsent(result.postId(), result);
        }
        List<ExtractStateChange> succeeded = new ArrayList<>();
        List<ExtractStateChange> failed = new ArrayList<>();
        for (ExtractRetryCandidate candidate : candidates) {
            PostExtractResult result = byPostId.get(candidate.postId());
            if (result == null || result.state() == SkillExtractState.NOT_EXTRACTED) {
                failed.add(failedChange(candidate, now));
            } else {
                succeeded.add(new ExtractStateChange(candidate.postId(), result.state(), 0, null));
            }
        }
        ExtractWriteBackService.WriteReport successReport = writeBackService.writeBack(succeeded);
        ExtractWriteBackService.WriteReport failedReport = writeBackService.writeBack(failed);
        return new DispatchResult(candidates.size(), succeeded.size(), failed.size(),
                successReport.batches() + failedReport.batches());
    }

    private static ExtractStateChange failedChange(ExtractRetryCandidate candidate, Instant now) {
        return new ExtractStateChange(candidate.postId(), SkillExtractState.NOT_EXTRACTED,
                candidate.retryCount() + 1, now.plus(RETRY_DELAY));
    }

    public record DispatchResult(int readCount, int successCount, int failureCount, int writeBatches) {
    }
}
