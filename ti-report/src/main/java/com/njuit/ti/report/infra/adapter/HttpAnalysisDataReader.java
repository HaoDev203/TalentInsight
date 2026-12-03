package com.njuit.ti.report.infra.adapter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthHeaders;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.port.AnalysisDataReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link AnalysisDataReader} 的分析服务实现（tasks 5.1.5，P-52）。
 *
 * <p><b>为什么走 HTTP 而不是直接读表</b>：报告要的九个指标口径只在 analysis 一处实现
 * （plan 3.2 规则 2、BI-11）。让 report 自己写一遍 SQL，就会有第二份 98.3%，
 * 而 AC-56「三处同值」正是要防这件事。
 *
 * <p><b>内部调用身份</b>：指标接口按角色闸门（{@code requireAnyRole}）放行，
 * 服务间调用没有登录态，这里用配置项注入一个「数据分析员 / 全部范围」的服务身份。
 * 这是临时口径——5.2 的服务令牌（{@code ServiceTokenGuard}）落地后应替换为令牌，
 * 届时只需改本类构造请求头的那三行。已在 tasks.md 登记。
 */
@Profile("!test")
@Repository
public class HttpAnalysisDataReader implements AnalysisDataReader {

    private static final String CALCULATOR_VERSION_FALLBACK = "v1";

    private final RestClient client;
    private final ObjectMapper json;
    private final String baseUrl;
    private final String serviceUserId;

    public HttpAnalysisDataReader(ObjectMapper json,
                                  @Value("${ti.analysis.base-url:http://localhost:8103}") String baseUrl,
                                  // 不能默认 0：AuthContext 要求用户标识为正数（tasks 5.1.3 实测），
                                  // 传 0 会让 analysis 侧在参数解析阶段就抛 IllegalArgumentException → 500。
                                  // 1 是「内部服务身份」的最小合法占位；5.2 服务令牌落地后整体替换。
                                  @Value("${ti.report.service-user-id:1}") String serviceUserId) {
        this.json = json;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.serviceUserId = serviceUserId;
        this.client = RestClient.builder().baseUrl(this.baseUrl).build();
    }

    @Override
    public ReportData load(int reportYear) {
        String from = reportYear + "-01";
        String to = reportYear + "-12";
        String body;
        try {
            body = client.get()
                    .uri(uri -> uri.path("/api/v1/analysis/metrics/batch")
                            .queryParam("from", from)
                            .queryParam("to", to)
                            .build())
                    .header(AuthHeaders.USER_ID, serviceUserId)
                    .header(AuthHeaders.ROLES, RoleCode.DATA_ANALYST.name())
                    .header(AuthHeaders.DATA_SCOPE, DataScope.ALL.name())
                    .retrieve()
                    .body(String.class);
        } catch (RuntimeException e) {
            // 取不到数就明确失败：报告要么带真实口径，要么不带。用 0 或缺省值顶替会让
            // 「数据不完整」这个状态失去意义（BI-12 禁止以 0 代填）。
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "报告取数失败：analysis 服务不可用（%s）", baseUrl);
        }
        return parse(body, from, to);
    }

    private ReportData parse(String body, String from, String to) {
        try {
            Map<String, Object> root = json.readValue(body, new TypeReference<Map<String, Object>>() { });
            Object data = root.get("data");
            if (!(data instanceof Map<?, ?> dataMap)) {
                throw new IllegalStateException("响应缺少 data");
            }
            Object rawMetrics = dataMap.get("metrics");
            Map<String, ReportMetric> metrics = new LinkedHashMap<>();
            String calculatorVersion = CALCULATOR_VERSION_FALLBACK;
            if (rawMetrics instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    String code = String.valueOf(entry.getKey());
                    if (entry.getValue() instanceof Map<?, ?> metric) {
                        metrics.put(code, toMetric(metric));
                        Object version = metric.get("calculatorVersion");
                        if (version != null) {
                            calculatorVersion = String.valueOf(version);
                        }
                    }
                }
            }
            return new ReportData(from, to, calculatorVersion, Map.of(), metrics);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "报告取数响应无法解析：%s", e.getMessage());
        }
    }

    private static ReportMetric toMetric(Map<?, ?> metric) {
        Object value = metric.get("value");
        Object reason = metric.get("reason");
        if (value == null) {
            // 分析侧给 null 就是「不可计算」，原因常见为「列表类指标不提供单值」或「数据不足」
            return ReportMetric.uncomputable(reason == null ? "分析服务未给出原因" : String.valueOf(reason));
        }
        return ReportMetric.of(((Number) value).doubleValue());
    }

    /** 供测试与排障读当前指向的分析服务地址。 */
    List<String> targets() {
        return List.of(baseUrl);
    }
}
