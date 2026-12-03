package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.analysis.domain.port.PendingExtractReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 补抽触发编排（tasks 4.4.6 的 `POST /extract/retry`；SCN-04、REQ-21、AC-58、BI-09）。
 *
 * <p><b>返回的是「受理了多少条」，不是「抽出了什么」。</b>抽取本身由 `ti-analysis` 的
 * 抽取流程在后台跑，一次 HTTP 请求等不到结果——真等到了，接口就该设成分钟级超时，
 * 而超时的那一刻前端分不清「还在跑」与「已经挂了」。所以端点只回三件事：
 * 读到多少到期行、规划了多少条状态变更、回写切了几批（以及失败批号）。**AC-58 要的是
 * 「补抽可触发」**，不是「补抽同步完成」。
 *
 * <p><b>三段职责不合并。</b>`ExtractRetryService` 只算退避时刻、`ExtractWriteBackService`
 * 只做切批回写，本类只按顺序调它们。合并的诱惑是少写一个类，代价是退避表（1m/5m/30m/2h）
 * 与切批上限（500）会跟编排逻辑缠在一起，3.4.4 / 3.4.14 的既有用例随之失去独立性。
 *
 * <p><b>上限取 500 而不是另设一个数。</b>单次补抽受两件事夹：回写单批上限
 * （{@link ExtractWriteBackService#BATCH_SIZE} = 500）与视图扫描量。取同一个 500，
 * 一次触发恰好一批，失败批号也就只有一个；另设 1000 会让「一批成功一批失败」成为常态，
 * 而失败批要人工重放时才需要判断该重放哪一批。
 */
@Service
public final class ExtractRetryTriggerService {

    private static final Logger log = LoggerFactory.getLogger(ExtractRetryTriggerService.class);

    /** 单次补抽上限，与回写单批上限一致（见类注释）。 */
    public static final int MAX_LIMIT = ExtractWriteBackService.BATCH_SIZE;

    private final PendingExtractReader reader;
    private final ExtractRetryService retryService;
    private final ExtractWriteBackService writeBackService;
    private final Clock clock;

    public ExtractRetryTriggerService(PendingExtractReader reader,
                                      ExtractRetryService retryService,
                                      ExtractWriteBackService writeBackService,
                                      Clock clock) {
        this.reader = Objects.requireNonNull(reader, "待补抽取数端口不能为空");
        this.retryService = Objects.requireNonNull(retryService, "退避计算服务不能为空");
        this.writeBackService = Objects.requireNonNull(writeBackService, "回写服务不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
    }

    /**
     * 一次补抽触发。
     *
     * @param limit 本次最多处理的到期行数，1~{@value #MAX_LIMIT}；越界由接口层夹取
     * @return 受理结果（条数 + 回写批次），不含抽取结论
     * @throws IllegalArgumentException limit 非正
     */
    public TriggerResult trigger(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("补抽条数必须为正：" + limit);
        }
        List<ExtractRetryCandidate> candidates = reader.dueForRetry(limit, clock.instant());
        if (candidates == null) {
            // 端口返回 null 是违约（应返回空列表），此时不能当成「没有到期行」静默放过
            throw new IllegalStateException("待补抽取数端口返回 null（应返回空列表表示无到期行）");
        }
        List<ExtractStateChange> changes = retryService.planRetries(candidates);
        ExtractWriteBackService.WriteReport report = writeBackService.writeBack(changes);
        log.info("补抽触发：candidates={} planned={} batches={} failedBatches={}",
                candidates.size(), changes.size(), report.batches(), report.failedBatches());
        return new TriggerResult(candidates.size(), changes.size(),
                report.batches(), report.failedBatches());
    }

    /**
     * 受理结果。
     *
     * @param readCount     读到的到期行数（含不可重试的，已被 {@link ExtractRetryService} 跳过）
     * @param acceptedCount 实际规划的补抽条数 = 本次受理条数
     * @param batches       回写切了几批；无变更时为 0
     * @param failedBatches 回写失败的批号；空表示全部写入成功
     */
    public record TriggerResult(int readCount, int acceptedCount, int batches, List<Integer> failedBatches) {

        public TriggerResult {
            failedBatches = List.copyOf(failedBatches);
        }
    }
}
