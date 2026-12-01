package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.TrendSeriesService;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.TimeGranularity;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.interfaces.dto.TrendVO;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 趋势折线接口（tasks 4.4.4；SCN-03、REQ-13、AC-16/AC-17/AC-56、plan 6.2）。
 *
 * <p><b>与 `QueryController` 共用 {@link AnalysisFilters}</b>（4.4.4 判据）：筛选条件的装配
 * 只有一处，趋势与汇总的筛选口径因此不可能分叉。AC-56 要求「折线求和 = 汇总值」，
 * 而这条等式成立的前提就是两次调用拿到的是同一个 `MetricFilter`。
 *
 * <p><b>「无数据」整段返回空数组 + 文案</b>（AC-17）：返回一串 0 会画出一条贴底的折线，
 * 用户以为「这段时间没人招人」，实际是「没采到」。判定在
 * {@link TrendSeriesService}（按整段总量判，不按点判），本层只做形状转换。
 *
 * <p><b>粒度必填</b>（见 `AnalysisFilters.granularity`）；<b>锚点可缺省</b>，缺省取窗口结束月——
 * 锚点只决定「季度/年度取哪一段」，而窗口本身已由 `from`/`to` 约束，取结束月是唯一与窗口自洽的选择。
 *
 * <p>权限按 spec 4.4「产业看板与趋势」行：专业负责人 ●、教师 ○、数据分析员 ●。
 */
@RestController
@RequestMapping("/api/v1/analysis")
public class TrendController {

    private static final RoleCode[] VIEWERS = {
            RoleCode.MAJOR_LEADER, RoleCode.TEACHER, RoleCode.DATA_ANALYST
    };

    /** 本端点只画 MET-01（岗位数）的折线；回显编码是为了让前端能去查口径目录。 */
    static final String TREND_METRIC_CODE = MetricCode.MET_01.code();

    private final TrendSeriesService trendSeriesService;

    public TrendController(TrendSeriesService trendSeriesService) {
        this.trendSeriesService = trendSeriesService;
    }

    /**
     * 趋势序列。
     *
     * @param granularity 季度（按天出点）或年度（按月出点），必填
     * @param anchor      粒度锚点 `yyyy-MM`；缺省取 `to`
     */
    @GetMapping("/trends")
    public ApiResponse<TrendVO> trends(
            AuthContext auth,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "positionId", required = false) Long positionId,
            @RequestParam(value = "tagId", required = false) Long tagId,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "granularity", required = false) String granularity,
            @RequestParam(value = "anchor", required = false) String anchor) {
        auth.requireAnyRole(VIEWERS);
        MetricFilter filter = AnalysisFilters.filter(from, to, region, positionId, tagId);
        TimeGranularity parsed = AnalysisFilters.granularity(granularity);
        MonthPeriod anchorMonth = anchor == null
                ? AnalysisFilters.month(to, "to")
                : AnalysisFilters.month(anchor, "anchor");

        TrendSeriesService.TrendSeries series = trendSeriesService.series(filter, anchorMonth, parsed);
        List<TrendVO.Point> points = new ArrayList<>(series.points().size());
        for (TrendSeriesService.TrendPoint point : series.points()) {
            // reason 恒为 null：本端点不产生「逐点不可计算」，无数据时整段空数组（见类注释）
            points.add(new TrendVO.Point(point.label(), point.value(), null));
        }
        return ApiResponse.ok(new TrendVO(TREND_METRIC_CODE, parsed.code(), points, series.message()));
    }
}
