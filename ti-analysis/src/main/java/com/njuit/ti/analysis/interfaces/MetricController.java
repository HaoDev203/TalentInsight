package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.MetricBatchService;
import com.njuit.ti.analysis.application.MetricQueryService;
import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.interfaces.dto.BatchMetricVO;
import com.njuit.ti.analysis.interfaces.dto.MetricVO;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 看板指标接口（tasks 4.4.2；SCN-03、REQ-10/13、REQ-37~46、AC-45、BI-12、plan 6.2）。
 *
 * <p><b>单项与批量分开，语义不同</b>：单项端点供「点开某张卡」时精算，编码不存在是 404；
 * 批量端点供看板首屏，任一指标算不出来只降级该项（`value=null` + `reason`），不能让整屏报错——
 * 9 项里 1 项缺数据就把首屏打成错误页，是把「部分不可用」当成了「系统故障」。
 *
 * <p><b>批量只调一次服务</b>（4.4.2 判据）：{@link MetricBatchService#batch} 内部按指标类型
 * 共享一次取数缓存；在外层循环单项查询会把这个缓存打散成 N 次全量扫描，且各指标的取数时点
 * 不再一致，同一屏上的数字可能来自两个瞬间。
 *
 * <p><b>`MET-07` / `MET-09` 在批量里只回一句原因。</b>它们是列表类指标（热度榜、明细排行），
 * 装不进 `MetricVO` 的单值形状；批量端点给 `value=null` + 指向何处取的 `reason`，
 * 而不是把列表硬塞进 `value` 或悄悄省掉——省掉会让前端以为这两项「没配」。
 *
 * <p>权限按 spec 4.4「多维查询与统计汇总」「产业看板与趋势」两行：专业负责人 ●、教师 ○、数据分析员 ●。
 */
@RestController
@RequestMapping("/api/v1/analysis")
public class MetricController {

    /** 三项可读角色；教师只覆盖聚合视图（矩阵读法第 2 条），故与本接口同权，限制在 4.3 的字段边界。 */
    private static final RoleCode[] VIEWERS = {
            RoleCode.MAJOR_LEADER, RoleCode.TEACHER, RoleCode.DATA_ANALYST
    };

    /** 列表类指标在批量端点里的说明文案（不冒充「没配」，也不塞进单值字段）。 */
    static final String LIST_METRIC_REASON = "列表类指标：走明细接口取（MET-07 见 /skills 热度、MET-09 见明细排行）";

    private final MetricQueryService queryService;
    private final MetricBatchService batchService;

    public MetricController(MetricQueryService queryService, MetricBatchService batchService) {
        this.queryService = queryService;
        this.batchService = batchService;
    }

    /**
     * 单项指标。
     *
     * <p><b>v0.68 起接受 {@code enterpriseId} / {@code tagId}。</b>不是新增能力：
     * {@code countPostsFiltered} / {@code countByCity} 一直是按这两个条件取数的，
     * 只是 HTTP 层没声明。未声明的 query 参数会被 Spring **静默忽略**，
     * 调用方以为筛过了、其实拿到的是全量——那是最难发现的一类错。
     */
    @GetMapping("/metrics/{metricCode}")
    public ApiResponse<MetricVO> metric(
            AuthContext auth,
            @PathVariable String metricCode,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "enterpriseId", required = false) Long enterpriseId,
            @RequestParam(value = "positionId", required = false) Long positionId,
            @RequestParam(value = "tagId", required = false) Long tagId,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        auth.requireAnyRole(VIEWERS);
        MetricCode code = MetricCode.of(metricCode)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "指标编码不存在：%s（有效编码 MET-01~04、MET-06~10，MET-05 已删除）", metricCode));
        MetricFilter filter = AnalysisFilters.filter(from, to, region, enterpriseId, positionId, tagId);
        return ApiResponse.ok(toVO(queryService.query(code, filter)));
    }

    /**
     * 看板首屏批量取（缺省 9 项）。
     *
     * <p><b>v0.68 起接受 {@code enterpriseId} / {@code tagId}，与看板筛选栏对齐。</b>
     * 在此之前这两个参数不存在，于是「选了企业，六张卡还是全库数字」——
     * 页面看起来筛过了，实际没有。MET-04 / MET-10 两项全库口径指标带维度时不计算，
     * 由 {@code GlobalOnlyMetrics} 判定后落 {@code value=null} + 原因（BI-12）。
     *
     * @param metricCodes 逗号分隔的指标编码；空 = 首屏全部（9 项，不含已删除的 MET-05）
     */
    @GetMapping("/metrics/batch")
    public ApiResponse<BatchMetricVO> batch(
            AuthContext auth,
            @RequestParam(value = "metricCodes", required = false) String metricCodes,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "enterpriseId", required = false) Long enterpriseId,
            @RequestParam(value = "positionId", required = false) Long positionId,
            @RequestParam(value = "tagId", required = false) Long tagId,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        auth.requireAnyRole(VIEWERS);
        MetricFilter filter = AnalysisFilters.filter(from, to, region, enterpriseId, positionId, tagId);
        Set<MetricCode> codes = parseCodes(metricCodes);

        // 一次调用：服务内部按指标类型共享取数缓存（4.4.2 判据）
        MetricBatchService.MetricBatch batch = batchService.batch(codes, filter);

        Map<String, MetricVO> metrics = new LinkedHashMap<>();
        batch.metrics().forEach((code, value) -> metrics.put(code.code(), toVO(value)));
        for (MetricCode code : codes.isEmpty() ? List.of(MetricCode.values()) : codes) {
            if (code == MetricCode.MET_07 || code == MetricCode.MET_09) {
                // putIfAbsent 而不是 put：MET-07 的取数若真失败，批量服务已经带回了真实原因
                // （薪资列未接入 / 权重未定），这里再覆盖成「走明细接口取」就是在替它编一个
                // 不存在的去处——热度榜至今没有入口。MET-09 没有原因，才落这句占位。
                metrics.putIfAbsent(code.code(), new MetricVO(null, null, null, LIST_METRIC_REASON,
                        MetricCalculator.CALCULATOR_VERSION, null, null));
            }
        }
        return ApiResponse.ok(new BatchMetricVO(metrics));
    }

    /** CSV → 编码集合；未知编码 40001（批量是「按名点单」，名字错了要当场说）。 */
    private static Set<MetricCode> parseCodes(String metricCodes) {
        Set<MetricCode> codes = new LinkedHashSet<>();
        if (metricCodes == null || metricCodes.isBlank()) {
            return codes;
        }
        for (String part : metricCodes.split(",")) {
            String token = part.trim();
            if (token.isEmpty()) {
                continue;
            }
            codes.add(MetricCode.of(token)
                    .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                            "指标编码不存在：%s", token)));
        }
        return codes;
    }

    /**
     * 值对象 → VO。
     *
     * <p>`trackBreakdown` / `targetRate` 本期留空：MET-04 的赛道分布与目标企业占比由
     * `MetricCalculator.calcTrackDistribution` 单独算，`MetricValue` 装不下两个附加字段，
     * 而扩字段要改 2.4.x 的值对象与全部既有用例——登记于 tasks P-63 ⑩，Phase 5 前处理。
     * 留空而不是填 0：0 是「赛道里一个企业都没有」，与「没算」是两个结论（BI-12）。
     */
    static MetricVO toVO(MetricValue value) {
        // deltaType 用库里的中文码（同比/环比/PP），与状态列同一套对外编码；给枚举名会让前端多一层翻译
        return new MetricVO(value.value(), value.delta(),
                Optional.ofNullable(value.deltaType()).map(delta -> delta.code()).orElse(null),
                value.reason(), value.calculatorVersion(), null, null);
    }
}
