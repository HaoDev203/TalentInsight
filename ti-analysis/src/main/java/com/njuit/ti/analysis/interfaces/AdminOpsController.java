package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.MonthlyDemandRebuildService;
import com.njuit.ti.analysis.domain.metric.MetricCatalog;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.interfaces.dto.MetricCatalogVO;
import com.njuit.ti.analysis.interfaces.dto.RebuildRequest;
import com.njuit.ti.analysis.interfaces.dto.RebuildVO;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 运维接口：月度需求重算触发 + 指标口径目录（tasks 4.4.10；SCN-03、REQ-10、AC-45、
 * plan 6.2 / E-02、TR-07）。
 *
 * <p><b>重算只有一条物化路径</b>（4.4.10 判据）：本类调
 * {@link MonthlyDemandRebuildService#rebuild}，与每日 02:00 的
 * `MonthlyDemandRebuildJob` 是**同一个方法**。给手动触发另写一条「只算这几个月」的捷径，
 * 会让两条路径的归一跳过规则、缺失表达（DC-07）、批次号格式慢慢分叉，
 * 而分叉只表现为「手动跑过之后数字变了」。
 *
 * <p><b>只接受区间，且跨度上限 24 个月。</b>理由有两条：一是 `RebuildRequest` 注释里的
 * 「区间比离散列表更贴近使用场景」；二是**防误操作**——`from=1970-01&to=2026-12` 会让一次点击
 * 变成 684 次「先删后插」，中途失败时半张表已是新数据。上限取 24，与 Job 的滚动窗口
 * （`MonthlyDemandRebuildJob.MONTH_COUNT`）一致，超了要求分段重算。
 *
 * <p><b>权限按 spec 4.4「参数配置 / 任务调度 / 备份恢复」行：只有系统管理员 ●。</b>
 * 重算属于任务调度，不是业务数据操作——系统管理员在业务数据行上全是 —/○，唯独这一行是 ●。
 *
 * <p><b>口径目录对多个角色开放。</b>它不返回任何业务数据，只回答「这个数用的哪版口径」；
 * 审计员要拿它做口径追溯（原 `annual_report.snapshot_meta` 存的就是这里的 version，
 * 该表随 SCN-08 裁撤后，口径版本只剩本端点这唯一出口），
 * 负责人/教师/数据分析员要拿它在界面上解释「参数为建议值」。安全管理员不在其列——
 * 矩阵里它只管安全策略与审计策略配置，与口径无关。
 */
@RestController
@RequestMapping("/api/v1/analysis")
public class AdminOpsController {

    /** 「参数配置 / 任务调度 / 备份恢复」行：仅系统管理员。 */
    private static final RoleCode[] OPERATORS = {RoleCode.SYS_ADMIN};

    /** 口径目录是元数据，不是业务数据：可解释指标的四个角色 + 审计员。 */
    private static final RoleCode[] CATALOG_READERS = {
            RoleCode.SYS_ADMIN, RoleCode.AUDITOR, RoleCode.MAJOR_LEADER,
            RoleCode.TEACHER, RoleCode.DATA_ANALYST
    };

    /** 单次手动重算的月份跨度上限，与 Job 的滚动窗口一致（见类注释）。 */
    static final int MAX_MONTHS = 24;

    private final MonthlyDemandRebuildService rebuildService;

    public AdminOpsController(MonthlyDemandRebuildService rebuildService) {
        this.rebuildService = rebuildService;
    }

    /**
     * 手动触发月度需求重算。
     *
     * @throws BusinessException 40001：区间缺失/格式错/倒置/跨度超限
     */
    @PostMapping("/monthly-demands:rebuild")
    public ApiResponse<RebuildVO> rebuild(AuthContext auth,
                                          @RequestBody(required = false) RebuildRequest request) {
        auth.requireAnyRole(OPERATORS);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "重算区间必填：from 与 to");
        }
        List<MonthPeriod> months = monthsBetween(request.from(), request.to());
        MonthlyDemandRebuildService.RebuildResult result = rebuildService.rebuild(months);

        List<RebuildVO.MonthVO> rows = new ArrayList<>(result.months().size());
        for (MonthlyDemandRebuildService.MonthOutcome outcome : result.months()) {
            rows.add(new RebuildVO.MonthVO(outcome.month().text(), outcome.success(),
                    outcome.reason(), outcome.skipped()));
        }
        return ApiResponse.ok(new RebuildVO(rows, result.allSucceeded()));
    }

    /** 指标口径目录：9 项（不含已删除的 MET-05，见 `MetricCatalog`）。 */
    @GetMapping("/metric-catalog")
    public ApiResponse<List<MetricCatalogVO>> metricCatalog(AuthContext auth) {
        auth.requireAnyRole(CATALOG_READERS);
        List<MetricCatalogVO> rows = MetricCatalog.entries().stream()
                .map(entry -> new MetricCatalogVO(entry.metricCode(), entry.name(), entry.version(),
                        entry.params(), entry.isConfirmed()))
                .toList();
        return ApiResponse.ok(rows);
    }

    /**
     * 展开 `[from, to]` 为连续月份（含两端，先旧后新）。
     *
     * <p>倒置（`from` 晚于 `to`）单独报一句人话：`MonthPeriod` 只能表达单个年月，
     * 「区间倒置」这个错必须在本层判，否则展开出来是空列表，重算变 no-op 且返回「全部成功」——
     * 那是最坏的结果：用户以为算过了。
     */
    private static List<MonthPeriod> monthsBetween(String from, String to) {
        MonthPeriod fromMonth = AnalysisFilters.month(from, "from");
        MonthPeriod toMonth = AnalysisFilters.month(to, "to");
        YearMonth start = YearMonth.of(fromMonth.year(), fromMonth.month());
        YearMonth end = YearMonth.of(toMonth.year(), toMonth.month());
        long span = ChronoUnit.MONTHS.between(start, end) + 1;
        if (span <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "区间倒置：from=%s 晚于 to=%s", fromMonth.text(), toMonth.text());
        }
        if (span > MAX_MONTHS) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "单次重算不得超过 %d 个月（本次 %d 个月：%s ~ %s），请分段重算",
                    MAX_MONTHS, span, fromMonth.text(), toMonth.text());
        }
        List<MonthPeriod> months = new ArrayList<>((int) span);
        for (YearMonth cursor = start; !cursor.isAfter(end); cursor = cursor.plusMonths(1)) {
            months.add(MonthPeriod.of(cursor.getYear(), cursor.getMonthValue()));
        }
        return months;
    }
}
