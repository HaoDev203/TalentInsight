package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.CurriculumGapAnalyzer;
import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;
import com.njuit.ti.analysis.domain.gap.GapDirection;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.interfaces.dto.CurriculumGapVO;
import com.njuit.ti.analysis.interfaces.dto.GapDirectionVO;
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
 * 课程缺口分析接口（tasks 4.4.12；SCN-07、REQ-27、AC-33/AC-34/AC-35、plan 6.2）。
 *
 * <p><b>两种「不成功」都走 HTTP 200。</b>`依据不足`（数据不够归纳）与 `分析不可用`（模型不可用）
 * 是**业务状态**而不是请求失败：请求本身完全合法，服务也确实跑完了，只是结论是「算不出来」。
 * 用 5xx 表达会让前端把它当成故障弹窗并让人报障（BI-09/BI-12），而正确的界面是整屏说明
 * 「缺什么、去找谁补」。
 *
 * <p><b>本类只做参数绑定与鉴权</b>（4.4.12 判据）：三态判定、依据阈值、模型降级、逐项与输入求交
 * 全部在 {@link CurriculumGapAnalyzer}，接口层再判一次就会出现两套口径。
 *
 * <p><b>教师可见但只见聚合</b>：spec 4.4「课程缺口分析（查看结论）」为 负责人 ●、教师 ○（仅聚合）、
 * 数据分析员 ○。响应里本就没有企业名与原始帖 id（`GapDirection` 只有 `postCount`/`enterpriseCount`
 * 两个计数），故这一层不需要再裁剪字段——**结构上拿不到**，比事后过滤更可靠。
 */
@RestController
@RequestMapping("/api/v1/analysis")
public class CurriculumGapController {

    /** 矩阵该行的三个可读角色。 */
    private static final RoleCode[] VIEWERS = {
            RoleCode.MAJOR_LEADER, RoleCode.TEACHER, RoleCode.DATA_ANALYST
    };

    /** plan 6.2 的默认 Top N。 */
    static final int DEFAULT_TOP_N = 50;

    private final CurriculumGapAnalyzer analyzer;

    public CurriculumGapController(CurriculumGapAnalyzer analyzer) {
        this.analyzer = analyzer;
    }

    /**
     * 课程缺口分析。
     *
     * @param topN 热度标签取前 N 条，默认 50；非正数 40001
     */
    @GetMapping("/curriculum-gap")
    public ApiResponse<CurriculumGapVO> curriculumGap(
            AuthContext auth,
            @RequestParam(value = "region", required = false) String region,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "topN", required = false) Integer topN) {
        auth.requireAnyRole(VIEWERS);
        MetricFilter filter = AnalysisFilters.filter(from, to, region, null, null);
        int limit = topN == null ? DEFAULT_TOP_N : topN;
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "Top N 必须为正：%s（缺省 %d）",
                    limit, DEFAULT_TOP_N);
        }

        CurriculumGapResult result;
        try {
            result = analyzer.analyze(filter, limit);
        } catch (IllegalArgumentException e) {
            // analyze 用 IAE 表达「入参不合规」（编程/参数错误），接口层翻成 40001
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
        return ApiResponse.ok(toVO(result));
    }

    /**
     * 三态结论 → 响应体。
     *
     * <p>包内可见：异步任务端点取到结果后也要转一次，两处各写一份映射必然漂移
     * （某天一边补了 `basis`、另一边忘了，同一份结论在两个入口长得不一样）。
     */
    static CurriculumGapVO toVO(CurriculumGapResult result) {
        List<GapDirectionVO> gaps = new ArrayList<>(result.gaps().size());
        for (GapDirection gap : result.gaps()) {
            gaps.add(new GapDirectionVO(gap.title(), gap.tagIds(), gap.postCount(),
                    gap.enterpriseCount(), gap.partiallyCoveredCourses(), gap.reason()));
        }
        CurriculumGapResult.Basis basis = result.basis();
        return new CurriculumGapVO(result.status().label(), result.reason(), gaps,
                new CurriculumGapVO.BasisVO(basis.hotTagCount(), basis.shortageTagCount(),
                        basis.coveredTagCount()));
    }
}
