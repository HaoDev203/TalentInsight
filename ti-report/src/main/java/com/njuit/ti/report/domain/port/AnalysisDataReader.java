package com.njuit.ti.report.domain.port;

import com.njuit.ti.report.domain.ReportMetric;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 报告取数端口（tasks 3.8.2；SCN-08、REQ-30/31、AC-37/38；P-52 从任务反推）。
 *
 * <p>报告侧**只固化、不聚合**：本端口把 analysis 在生成当时算好的指标值取回，服务层原样填进
 * {@code ReportSnapshot}，不做任何求和/求比。这是 plan 3.2「边界规则 2：统计口径只在 analysis
 * 实现一次」在报告侧的落点——报告自己再算一遍，就会出现「看板说 98.3%、报告说 98%」的无解争议。
 *
 * <p>端口从 3.8.1~3.8.4 的任务反推（P-52）：输入只有年度（报告粒度是年，D-17），输出恰好是
 * 构造一份快照所需的四样东西——数据起止月份、口径版本、参数取值、指标值。
 *
 * <p>指标值用报告域的 {@link ReportMetric}（value + 不可计算原因）而非 analysis 的
 * {@code MetricValue}：一是不跨模块引用（ArchUnit 零类引用），二是 delta/deltaType 属看板展示态、
 * 报告只需数值本身与原因做留痕。Phase 5 的适配器负责把 analysis 响应翻译成本类型。
 */
public interface AnalysisDataReader {

    ReportData load(int reportYear);

    record ReportData(String dataStartMonth, String dataEndMonth, String calculatorVersion,
                      Map<String, String> paramValues, Map<String, ReportMetric> metrics) {

        public ReportData {
            if (dataStartMonth == null || dataEndMonth == null || calculatorVersion == null) {
                throw new IllegalArgumentException("取数结果的数据范围与口径版本不能为空");
            }
            paramValues = paramValues == null ? Map.of() : new LinkedHashMap<>(paramValues);
            metrics = metrics == null ? Map.of() : new LinkedHashMap<>(metrics);
        }
    }
}
