package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.MonthlyDemand;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandRepository;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandSource;
import com.njuit.ti.common.enums.HeadcountState;
import com.njuit.ti.common.enums.ValidityState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 月度需求物化（tasks 3.3.16；SCN-03、REQ-10、spec B.5、BI-03/BI-04、TR-07、ARCH-AD-04）。
 *
 * <p><b>口径</b>：从 {@link MonthlyDemandSource}（{@code v_post_for_analysis} 的聚合投影）
 * 读某月的「企业 × 标准岗位」聚合行，逐行生成 {@link MonthlyDemand}，整月交给
 * {@link MonthlyDemandRepository#replaceMonth} 先删后插。三处不能让步：
 * <ol>
 *   <li>未归一的职位（{@code stdPositionId == null}）跳过并计入 {@code skipped}（BI-04）；
 *       不在 SQL 里静默过滤，是为了让「少了几行」有可解释的计数。</li>
 *   <li>人数全缺时写 {@code null} + {@link HeadcountState#NOT_COMPUTABLE}（DC-07），
 *       绝不写 0——0 会进均值与排序，把「没数据」伪装成「招 0 人」。</li>
 *   <li>月份之间互不牵连：某月取数或写库失败，只把该月标为失败并带上原因，
 *       后续月份照常重算（TR-07）。失败不静默：既进 {@link RebuildResult} 的可展示结果，
 *       也以 WARN 带堆栈落日志。</li>
 * </ol>
 *
 * <p><b>事务边界</b>：每个月份是一次独立的替换单元，由仓储适配器把
 * {@code replaceMonth} 的「先删后插」包在单个事务里（TR-07 要求按月份提交、不是一个大事务）。
 * 本类保持纯 Java、不持有 {@code TransactionTemplate}：一是端口契约已把原子性写在
 * {@code replaceMonth} 上，二是把事务框架塞进领域应用层会让 3.3.15 的逐条对拍
 * 被迫启动 Spring 上下文。真正的事务划分在 5.x 的适配器与 3.3.18 的 Job 层验证。
 *
 * <p>对应 tasks 3.3.15 / 3.3.16。
 */
public final class MonthlyDemandRebuildService {

    private static final Logger log = LoggerFactory.getLogger(MonthlyDemandRebuildService.class);
    private static final DateTimeFormatter BATCH_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final MonthlyDemandSource source;
    private final MonthlyDemandRepository repository;
    private final Clock clock;

    public MonthlyDemandRebuildService(MonthlyDemandSource source, MonthlyDemandRepository repository) {
        this(source, repository, Clock.systemDefaultZone());
    }

    public MonthlyDemandRebuildService(MonthlyDemandSource source, MonthlyDemandRepository repository,
                                       Clock clock) {
        this.source = Objects.requireNonNull(source, "月度需求取数端口不能为空");
        this.repository = Objects.requireNonNull(repository, "月度需求仓储不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
    }

    /**
     * 按给定月份逐月重算；空列表是 no-op（不生成批次、不写库、结果视为全成功）。
     *
     * <p>入参月份按传入顺序处理，结果顺序与之对应——Job 层按序打日志，
     * 对账时能直接看出是哪一个月先失败。
     */
    public RebuildResult rebuild(List<MonthPeriod> months) {
        if (months == null) {
            throw new IllegalArgumentException("重算月份列表不能为空（无需重算时传空列表）");
        }
        if (months.isEmpty()) {
            return new RebuildResult(List.of());
        }

        LocalDateTime computedAt = LocalDateTime.now(clock);
        String batchNo = "MTH-" + computedAt.format(BATCH_STAMP);
        List<MonthOutcome> outcomes = new ArrayList<>(months.size());
        for (MonthPeriod month : months) {
            outcomes.add(rebuildMonth(month, batchNo, computedAt));
        }
        return new RebuildResult(List.copyOf(outcomes));
    }

    private MonthOutcome rebuildMonth(MonthPeriod month, String batchNo, LocalDateTime computedAt) {
        if (month == null) {
            throw new IllegalArgumentException("重算月份不能为 null");
        }
        int skipped = 0;
        try {
            List<MonthlyDemandSource.AggregatedDemand> rows = source.loadMonth(month);
            if (rows == null) {
                throw new IllegalStateException("取数端口返回 null（应返回空列表表示无数据）");
            }
            List<MonthlyDemand> demands = new ArrayList<>(rows.size());
            for (MonthlyDemandSource.AggregatedDemand row : rows) {
                if (row.stdPositionId() == null) {
                    skipped++;
                    continue;
                }
                boolean computable = row.headcount() != null;
                demands.add(new MonthlyDemand(
                        null,
                        row.enterpriseId(),
                        row.stdPositionId(),
                        month,
                        row.headcount(),
                        computable ? HeadcountState.CALCULATED : HeadcountState.NOT_COMPUTABLE,
                        row.postCount(),
                        ValidityState.UNDETERMINED,
                        batchNo,
                        computedAt));
            }
            // 空列表同样替换：该月确无数据时要清空旧行，不能保留上轮结果（TR-07）。
            repository.replaceMonth(month, demands);
            log.info("月度需求物化完成：month={} batch={} rows={} skipped={}",
                    month.text(), batchNo, demands.size(), skipped);
            return new MonthOutcome(month, true, null, skipped);
        } catch (RuntimeException e) {
            // 显式失败：原因进入结果供界面/Job 展示，堆栈进日志供排查；不重试、不吞掉。
            String reason = "重算 " + month.text() + " 失败：" + e.getMessage();
            log.warn("月度需求物化失败：month={} batch={}", month.text(), batchNo, e);
            return new MonthOutcome(month, false, reason, skipped);
        }
    }

    /** 某月的重算结果。{@code reason} 仅在失败时有值。 */
    public record MonthOutcome(MonthPeriod month, boolean success, String reason, int skipped) {
        public MonthOutcome {
            Objects.requireNonNull(month, "月份不能为空");
        }
    }

    /** 整轮重算的结果：按入参月份顺序排列。 */
    public record RebuildResult(List<MonthOutcome> months) {

        public RebuildResult {
            months = List.copyOf(months);
        }

        public boolean allSucceeded() {
            return months.stream().allMatch(MonthOutcome::success);
        }
    }
}
