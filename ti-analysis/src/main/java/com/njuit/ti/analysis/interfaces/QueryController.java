package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.DimensionQueryService;
import com.njuit.ti.analysis.application.RegionDrilldownService;
import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.port.FilterOptionReader;
import com.njuit.ti.analysis.interfaces.dto.DimensionSummaryVO;
import com.njuit.ti.analysis.interfaces.dto.FilterOptionsVO;
import com.njuit.ti.analysis.interfaces.dto.RegionDrilldownVO;
import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 多维查询与区域下钻接口（tasks 4.4.4；SCN-03、REQ-10~12、AC-13/AC-14/AC-16、plan 6.2）。
 *
 * <p><b>`MetricFilter` 的组装不在本类写第二遍。</b>4.4.4 判据明写「两 Controller 共用
 * `MetricFilter` 组装逻辑」，故 `from/to/region/positionId/tagId` 一律走
 * {@link AnalysisFilters}。各写一遍的后果不是代码重复，而是**口径漂移**：
 * 某天汇总把 `region=南京` 当成了省、下钻当成了市，同一块区域两个数字，而两边都不报错。
 *
 * <p><b>汇总与下钻的边界。</b>`/query/summary` 是「不限区域或按市」的汇总；
 * `/query/regions/drilldown` 必须给**省**——不给省就不是下钻，是「不筛区域」，
 * 应当走汇总。允许它在界面上会变成「区域维度有两个入口、两条口径」
 * （判定依据在 {@link RegionDrilldownService}，接层不预判，否则两处各判一半）。
 *
 * <p><b>五维组合的落点。</b>REQ-10 的五个维度是「时间 / 区域 / 企业 / 岗位 / 技能」，
 * 本端点把它们全部开放；`activeDimensions` 回显真正生效的那几个，前端据此渲染「当前筛选」。
 *
 * <p>权限按 spec 4.4「多维查询与统计汇总」行：专业负责人 ●、教师 ○（仅聚合）、数据分析员 ●。
 */
@RestController
@RequestMapping("/api/v1/analysis")
public class QueryController {

    /** 与 `MetricController` 同一行矩阵，同权。 */
    private static final RoleCode[] VIEWERS = {
            RoleCode.MAJOR_LEADER, RoleCode.TEACHER, RoleCode.DATA_ANALYST
    };

    /** 明细条数默认值：spec / plan 未规定，本层取 20；要改只改这一个常量。 */
    static final int DEFAULT_TOP_N = 20;

    /**
     * 教师看不到企业下拉的原因（人话，不含表名与任务号）。
     *
     * <p>这句话要能被使用者直接读懂：写成「BI-08 字段级脱敏」只会让人去搜代码。
     * 它同时是「为什么企业下拉是灰的」的唯一解释——没有它，用户只会看到一个空下拉，
     * 分不清是「没权限」还是「库里没有企业」。
     */
    static final String ENTERPRISE_HIDDEN_REASON =
            "教师账号的数据范围是「校内明细 + 校外聚合」，按企业筛选会定位到具体校外企业，故不提供企业选项";

    private final DimensionQueryService dimensionQueryService;
    private final RegionDrilldownService regionDrilldownService;
    private final FilterOptionReader filterOptionReader;

    public QueryController(DimensionQueryService dimensionQueryService,
                           RegionDrilldownService regionDrilldownService,
                           FilterOptionReader filterOptionReader) {
        this.dimensionQueryService = dimensionQueryService;
        this.regionDrilldownService = regionDrilldownService;
        this.filterOptionReader = filterOptionReader;
    }

    /**
     * 筛选栏的三组下拉（tasks 4.4.21；plan v0.67）。
     *
     * <p><b>为什么不按时间窗裁剪</b>：这个端点回答的是「系统里有哪些岗位 / 技能 / 企业」，
     * 不是「这段时间里有哪些」。收窄到窗口内会让同一个下拉在每次查询后换一批值——
     * 某岗位 1 月有、2 月无时就从列表里消失，用户会以为岗位被删了；而「选了但本窗无数据」
     * 本就有 AC-17 的空态出口，不影响选择本身。
     *
     * <p><b>教师分支必须挡在查询之前</b>：`enabledEnterprises()` 对教师一次都不调。
     * 查完再丢只是事后遮掩——今天这个出口过滤了，明天新加一个带企业名的出口就会漏。
     */
    @GetMapping("/filter-options")
    public ApiResponse<FilterOptionsVO> filterOptions(AuthContext auth) {
        auth.requireAnyRole(VIEWERS);
        List<FilterOptionsVO.PositionOption> positions = new ArrayList<>();
        for (FilterOptionReader.Option option : filterOptionReader.enabledPositions()) {
            positions.add(new FilterOptionsVO.PositionOption(
                    option.id(), option.name(), option.category()));
        }
        List<FilterOptionsVO.TagOption> tags = new ArrayList<>();
        for (FilterOptionReader.Option option : filterOptionReader.externalTags()) {
            tags.add(new FilterOptionsVO.TagOption(option.id(), option.name(), option.category()));
        }
        boolean campusOnly = auth.dataScope() == DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE;
        List<FilterOptionsVO.EnterpriseOption> enterprises = new ArrayList<>();
        if (!campusOnly) {
            for (FilterOptionReader.Enterprise enterprise : filterOptionReader.enabledEnterprises()) {
                enterprises.add(new FilterOptionsVO.EnterpriseOption(
                        enterprise.enterpriseId(), enterprise.enterpriseName()));
            }
        }
        return ApiResponse.ok(new FilterOptionsVO(positions, tags, enterprises,
                campusOnly ? ENTERPRISE_HIDDEN_REASON : null));
    }

    /**
     * 五维组合汇总。
     *
     * @param topN 明细条数，缺省 {@value #DEFAULT_TOP_N}；非正数 40001
     */
    @GetMapping("/query/summary")
    public ApiResponse<DimensionSummaryVO> summary(
            AuthContext auth,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "enterpriseId", required = false) Long enterpriseId,
            @RequestParam(value = "positionId", required = false) Long positionId,
            @RequestParam(value = "tagId", required = false) Long tagId,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "topN", required = false) Integer topN) {
        auth.requireAnyRole(VIEWERS);
        MetricFilter filter = AnalysisFilters.filter(from, to, region, enterpriseId, positionId, tagId);
        int limit = topN == null ? DEFAULT_TOP_N : topN;
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "明细条数必须为正：%s（缺省 %d）", limit, DEFAULT_TOP_N);
        }
        DimensionQueryService.DimensionSummary summary = dimensionQueryService.summarize(filter, limit);
        return ApiResponse.ok(toVO(summary));
    }

    /**
     * 区域两级下钻（省 → 市）。
     *
     * <p>`region` 缺失或给的是市名时返回 40001：这不是「不筛」，是请求与端点语义不符
     * （见类注释）。服务层已经拒了，这里不重复判，只把结果原样映射。
     */
    @GetMapping("/query/regions/drilldown")
    public ApiResponse<RegionDrilldownVO> drilldown(
            AuthContext auth,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "positionId", required = false) Long positionId,
            @RequestParam(value = "tagId", required = false) Long tagId,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        auth.requireAnyRole(VIEWERS);
        MetricFilter filter = AnalysisFilters.filter(from, to, region, positionId, tagId);
        return ApiResponse.ok(toVO(regionDrilldownService.drilldown(filter)));
    }

    private static DimensionSummaryVO toVO(DimensionQueryService.DimensionSummary summary) {
        List<DimensionSummaryVO.PositionVO> ranking = new ArrayList<>(summary.ranking().size());
        for (PositionDetailRanker.PositionDetail detail : summary.ranking()) {
            ranking.add(new DimensionSummaryVO.PositionVO(detail.positionName(), detail.demandCount(),
                    detail.yoy(), detail.yoyReason(), detail.coreSkills(), detail.cities()));
        }
        return new DimensionSummaryVO(MetricController.toVO(summary.positionCount()), ranking,
                summary.activeDimensions());
    }

    private static RegionDrilldownVO toVO(RegionDrilldownService.RegionDrilldown drilldown) {
        List<RegionDrilldownVO.CityVO> cities = new ArrayList<>(drilldown.cities().size());
        for (MetricCalculator.CityCount city : drilldown.cities()) {
            cities.add(new RegionDrilldownVO.CityVO(city.city(), city.count()));
        }
        return new RegionDrilldownVO(drilldown.province(), drilldown.provinceTotal(), cities,
                drilldown.warnings(), drilldown.singleNode());
    }
}
