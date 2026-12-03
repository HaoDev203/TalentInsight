package com.njuit.ti.report.application;

import com.njuit.ti.common.enums.ReportState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.AnalysisDataReader;
import com.njuit.ti.report.domain.repository.AnnualReportRepository;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * 年度报告生成编排（tasks 3.8.2；SCN-08、REQ-30、AC-37、D-17；plan 5.5）。
 *
 * <p><b>只固化、不聚合</b>：指标值全部来自 {@link AnalysisDataReader}（analysis 已算好），本类
 * 不写任何统计/求和逻辑——口径只在 analysis 实现一次（plan 3.2 边界规则 2）。报告要做的只是
 * 把取数结果冻成一份快照，让后续数据修正改不到已生成报告（AC-37）。
 *
 * <p><b>一年一份</b>：同年已存在走 {@link AnnualReport#reissue}（版本 +1、换快照、清格式路径），
 * 不新建行（UK-31）。归档行拒绝再生成（40901）——归档是冻结入口，不是第五个状态。
 *
 * <p><b>数据不完整显式标注</b>：任一指标不可计算，`ReportState.INCOMPLETE`，不用 0 冒充。
 * plan 5.5 的「异步 + RocketMQ」投递与三格式导出留 Phase 5（同 P-49 的边界）；本类同步完成
 * 快照固化并返回 taskId 供届时轮询，单测可全脱网验证核心行为。
 */
@Service
public final class ReportGenerateService {

    private final AnnualReportRepository repository;
    private final AnalysisDataReader reader;

    public ReportGenerateService(AnnualReportRepository repository, AnalysisDataReader reader) {
        this.repository = Objects.requireNonNull(repository, "年度报告仓储不能为空");
        this.reader = Objects.requireNonNull(reader, "报告取数端口不能为空");
    }

    public GenerateResult generate(int reportYear, long operatorId) {
        AnalysisDataReader.ReportData data = reader.load(reportYear);
        ReportSnapshot snapshot = new ReportSnapshot(data.dataStartMonth(), data.dataEndMonth(),
                data.calculatorVersion(), data.paramValues(), data.metrics());

        AnnualReport existing = repository.findByYear(reportYear).orElse(null);
        AnnualReport report;
        if (existing == null) {
            report = new AnnualReport(null, reportYear, titleOf(reportYear), snapshot, operatorId);
        } else {
            rejectIfArchived(existing);
            existing.reissue(snapshot);
            report = existing;
        }

        // 先 save 再改状态：内存替身（与 Phase 5 的 MyBatis 实现同理）在 id 为空时会重建实例，
        // 若先 transitTo 再 save，改的是原对象、存的是重建副本，状态会退回 GENERATING。
        AnnualReport saved = repository.save(report);
        boolean incomplete = snapshot.metrics().values().stream().anyMatch(ReportMetric::isUncomputable);
        saved.transitTo(incomplete ? ReportState.INCOMPLETE : ReportState.GENERATED);
        AnnualReport finalReport = repository.save(saved);

        return new GenerateResult("RPT-" + reportYear + "-" + UUID.randomUUID(),
                reportYear, finalReport.reportVersion(), finalReport.status());
    }

    private static void rejectIfArchived(AnnualReport report) {
        if (report.isArchived()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "年度报告已归档，不可重新生成：" + report.reportYear());
        }
    }

    private static String titleOf(int reportYear) {
        return reportYear + " 年度专业人才需求分析报告";
    }

    /** @param taskId 异步受理号，供 Phase 5 的 MQ 投递与轮询使用 */
    public record GenerateResult(String taskId, int reportYear, int reportVersion, ReportState status) {
        public GenerateResult {
            if (taskId == null || taskId.isBlank()) {
                throw new IllegalArgumentException("taskId 不能为空");
            }
        }
    }
}
