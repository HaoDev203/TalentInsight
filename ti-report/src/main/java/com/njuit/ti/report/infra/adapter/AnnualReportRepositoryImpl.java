package com.njuit.ti.report.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.njuit.ti.common.enums.ReportState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.repository.AnnualReportRepository;
import com.njuit.ti.report.infra.mapper.AnnualReportMapper;
import com.njuit.ti.report.infra.po.AnnualReportPO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@link AnnualReportRepository} 的 MySQL 实现（tasks 5.1.5）。
 *
 * <p><b>口径快照存在一列 JSON 里</b>（{@code snapshot_meta}）：口径版本、参数取值与九项指标
 * 是同一份「生成当时的数据口径」，拆成多列会让「快照完整」这件事失去一个可校验的边界；
 * 拆成多表则要为一列 JSON 再开两张表（DB-DV 已否）。
 *
 * <p><b>领域对象没有「设置版本号 / 状态」的入口</b>（只有 {@code reissue} 与 {@code transitTo}），
 * 所以还原读回的事实要按领域自己的路径重放：{@code reissue} 次数 = 版本号 - 1，
 * 再 {@code attach*} 回三份路径、{@code transitTo} 回状态。这样做的好处是
 * 「读回来的对象一定满足领域不变量」——绕过构造器直接塞字段的还原方式，
 * 会在某天写进一份「版本 0」或「已归档却仍可改」的坏对象。
 */
@Profile("!test")
@Repository
public class AnnualReportRepositoryImpl implements AnnualReportRepository {

    private final AnnualReportMapper mapper;
    private final ObjectMapper json;

    public AnnualReportRepositoryImpl(AnnualReportMapper mapper, ObjectMapper json) {
        this.mapper = mapper;
        this.json = json;
    }

    @Override
    public Optional<AnnualReport> findByYear(int reportYear) {
        return Optional.ofNullable(
                        mapper.selectOne(Wrappers.<AnnualReportPO>query().eq("report_year", reportYear)))
                .map(this::toDomain);
    }

    @Override
    public AnnualReport save(AnnualReport report) {
        AnnualReportPO po = toPo(report);
        if (report.id() == null) {
            mapper.insert(po);
            // 自增主键要带回领域对象：ReportGenerateService 在同一次生成里会 save 两次
            // （先落「生成中」，再改状态落终态）。若这里返回的仍是 id=null 的原对象，
            // 第二次 save 会再走 INSERT，撞 uk_report_year → 「Duplicate entry」500，
            // 而第一次插入的行留在「生成中」，报告再也走不到终态。
            return toDomain(po);
        }
        mapper.updateById(po);
        return report;
    }

    // --- 映射 ---

    private AnnualReport toDomain(AnnualReportPO po) {
        ReportSnapshot snapshot = readSnapshot(po);
        AnnualReport report = new AnnualReport(po.id, po.reportYear, po.title, snapshot, po.generatedBy);
        // 版本号：1 是构造初值，之后每 reissue 一次 +1（reissue 同时清空三份路径并回到「生成中」）
        for (int v = 1; v < po.reportVersion; v++) {
            report.reissue(snapshot);
        }
        if (po.docxPath != null) {
            report.attachDocx(po.docxPath);
        }
        if (po.pdfPath != null) {
            report.attachPdf(po.pdfPath);
        }
        if (po.xlsxPath != null) {
            report.attachXlsx(po.xlsxPath);
        }
        ReportState state = ReportState.of(po.status)
                .orElseThrow(() -> new IllegalStateException("annual_report.status 取值非法：" + po.status));
        if (state != ReportState.GENERATING) {
            report.transitTo(state);
        }
        if (po.archivedAt != null) {
            report.archive(po.archivedAt);
        }
        return report;
    }

    private AnnualReportPO toPo(AnnualReport report) {
        AnnualReportPO po = new AnnualReportPO();
        po.id = report.id();
        po.reportYear = report.reportYear();
        po.title = report.title();
        po.reportVersion = report.reportVersion();
        po.dataStartMonth = report.snapshot().dataStartMonth();
        po.dataEndMonth = report.snapshot().dataEndMonth();
        po.snapshotMeta = writeSnapshot(report.snapshot());
        po.docxPath = report.docxPath();
        po.pdfPath = report.pdfPath();
        po.xlsxPath = report.xlsxPath();
        po.status = report.status().code();
        po.generatedBy = report.generatedBy();
        po.generatedAt = LocalDateTime.now();
        po.archivedAt = report.archivedAt();
        return po;
    }

    private String writeSnapshot(ReportSnapshot snapshot) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("calculatorVersion", snapshot.calculatorVersion());
        meta.put("paramValues", snapshot.paramValues());
        Map<String, Object> metrics = new LinkedHashMap<>();
        snapshot.metrics().forEach((code, metric) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("value", metric.value());
            item.put("reason", metric.reason());
            metrics.put(code, item);
        });
        meta.put("metrics", metrics);
        try {
            return json.writeValueAsString(meta);
        } catch (Exception e) {
            // 序列化失败＝快照根本不能落库，宁可让生成本身失败，也不写一条读不回来的报告
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "报告口径快照序列化失败：%s", e.getMessage());
        }
    }

    private ReportSnapshot readSnapshot(AnnualReportPO po) {
        try {
            Map<String, Object> meta = json.readValue(po.snapshotMeta,
                    new TypeReference<Map<String, Object>>() { });
            String version = String.valueOf(meta.getOrDefault("calculatorVersion", "v1"));
            Map<String, String> params = new LinkedHashMap<>();
            Object rawParams = meta.get("paramValues");
            if (rawParams instanceof Map<?, ?> map) {
                map.forEach((k, v) -> params.put(String.valueOf(k), String.valueOf(v)));
            }
            Map<String, ReportMetric> metrics = new LinkedHashMap<>();
            Object rawMetrics = meta.get("metrics");
            if (rawMetrics instanceof Map<?, ?> map) {
                map.forEach((k, v) -> metrics.put(String.valueOf(k), toMetric(v)));
            }
            return new ReportSnapshot(po.dataStartMonth, po.dataEndMonth, version, params, metrics);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "annual_report.snapshot_meta 无法解析（report_year=" + po.reportYear + "）", e);
        }
    }

    private static ReportMetric toMetric(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            Object value = map.get("value");
            Object reason = map.get("reason");
            if (value == null) {
                return ReportMetric.uncomputable(reason == null ? "未记录原因" : String.valueOf(reason));
            }
            return ReportMetric.of(((Number) value).doubleValue());
        }
        return ReportMetric.uncomputable("快照格式不可识别");
    }
}
