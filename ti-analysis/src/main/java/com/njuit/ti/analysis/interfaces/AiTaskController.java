package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.CurriculumGapAnalyzer;
import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.interfaces.dto.AiTaskSubmitRequest;
import com.njuit.ti.analysis.interfaces.dto.AiTaskVO;
import com.njuit.ti.analysis.interfaces.dto.CurriculumGapVO;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.task.AiTaskRegistry;
import com.njuit.ti.common.task.AiTaskSnapshot;
import com.njuit.ti.common.task.AiTaskStatus;
import com.njuit.ti.common.task.TaskQueueFullException;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 任务的提交、查状态与取结果（tasks 4.4.13/4.4.14；plan 5.3.1、6.2、D-38）。
 *
 * <p><b>为什么不能同步做</b>：网关 {@code httpclient.response-timeout} 是 10 秒，
 * 一次模型调用经常超过它。同步端点拿到的只会是 504 空响应，前端连「为什么失败」都看不到。
 * 所以这里只做两件快事：**校验参数**、**把活丢进线程池**，然后立刻返回任务号。
 *
 * <p><b>控制器里不许出现 {@code analyzer.analyze} 直调</b>（4.4.14 判据）：
 * 一旦有人图省事在提交时顺手算一次，这个端点就悄悄变回同步，而且只在模型慢的时候出问题——
 * 测试环境用 Fake 永远发现不了。所以「怎么算」在 {@link CurriculumGapTask} 里，本类只负责
 * <b>校验参数</b>与<b>交给线程池</b>。
 *
 * <p><b>两种「不成功」不要混</b>：任务失败（{@code FAILED}，系统或模型故障）走状态；
 * 分析不可用（模型没配、依据不足）是**任务成功返回的三态结论之一**。混在一起，
 * 前端会把「数据不够」渲染成故障弹窗，或者把「模型挂了」渲染成「本校不缺课」（BI-12）。
 */
@RestController
@RequestMapping("/api/v1/analysis/ai-tasks")
public class AiTaskController {

    /** 矩阵该行的三个可读角色，与同步缺口端点一致。 */
    private static final RoleCode[] VIEWERS = {
            RoleCode.MAJOR_LEADER, RoleCode.TEACHER, RoleCode.DATA_ANALYST
    };

    /** 本期唯一接通的模板（D-40）。其余模板尚未接上提示词与入口，不接受提交。 */
    static final String KIND_CURRICULUM_GAP = "CURRICULUM_GAP";

    private final AiTaskRegistry registry;
    private final CurriculumGapAnalyzer analyzer;

    public AiTaskController(AiTaskRegistry registry, CurriculumGapAnalyzer analyzer) {
        this.registry = registry;
        this.analyzer = analyzer;
    }

    /**
     * 提交一次缺口分析，立刻返回任务号。
     *
     * <p>参数错误在这里同步抛出（40001）：把「月份写错了」藏进任务里，
     * 用户要等一轮轮询才知道自己少填了一个字段。
     */
    @PostMapping
    public ApiResponse<AiTaskVO> submit(AuthContext auth,
                                        @RequestBody(required = false) AiTaskSubmitRequest request) {
        auth.requireAnyRole(VIEWERS);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String kind = request.kind() == null ? "" : request.kind().trim();
        if (!KIND_CURRICULUM_GAP.equals(kind)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "未知任务类型：%s（本期仅支持 %s）", kind.isEmpty() ? "（空）" : kind,
                    KIND_CURRICULUM_GAP);
        }

        // 时间窗必填由 AnalysisFilters 保证（AC-13），这里不另判一遍——两处判定必然漂移
        MetricFilter filter = AnalysisFilters.filter(request.from(), request.to(),
                request.region(), null, null);
        int limit = request.topN() == null ? CurriculumGapController.DEFAULT_TOP_N : request.topN();
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "Top N 必须为正：%s（缺省 %d）",
                    limit, CurriculumGapController.DEFAULT_TOP_N);
        }

        String taskId;
        try {
            taskId = registry.submit(kind, CurriculumGapTask.of(analyzer, filter, limit));
        } catch (TaskQueueFullException e) {
            // 队列满是一个可预期的业务状态，不是系统故障：409 比 500 更能指导用户「稍后再点」
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "%s", e.getMessage());
        }
        return ApiResponse.ok(new AiTaskVO(taskId, AiTaskStatus.QUEUED.name(), 0, 0, 0, 0.0, null));
    }

    /** 查状态与进度。任务不存在或已回收 → 40401，前端据此提示「请重新发起」（AC-66）。 */
    @GetMapping("/{taskId}")
    public ApiResponse<AiTaskVO> status(AuthContext auth, @PathVariable String taskId) {
        auth.requireAnyRole(VIEWERS);
        AiTaskSnapshot snapshot = registry.snapshot(taskId)
                .orElseThrow(AiTaskController::taskGone);
        return ApiResponse.ok(AiTaskVO.of(snapshot));
    }

    /**
     * 取结果，**只在终态成功时**可读。
     *
     * <p>未完成时用 409 而不是「返回空结果」：空结果会被页面渲染成「没有缺口」，
     * 而真相是「还没算完」——这正是 AC-34 要防的那类误读。
     */
    @GetMapping("/{taskId}/result")
    public ApiResponse<CurriculumGapVO> result(AuthContext auth, @PathVariable String taskId) {
        auth.requireAnyRole(VIEWERS);
        AiTaskSnapshot snapshot = registry.snapshot(taskId)
                .orElseThrow(AiTaskController::taskGone);
        if (snapshot.status() != AiTaskStatus.SUCCESS) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "任务尚未完成（当前状态：%s），请稍后再取结果", snapshot.status());
        }
        Object payload = registry.result(taskId).orElseThrow(AiTaskController::taskGone);
        return ApiResponse.ok(CurriculumGapController.toVO((CurriculumGapResult) payload));
    }

    private static BusinessException taskGone() {
        return new BusinessException(ErrorCode.NOT_FOUND,
                "任务已失效（服务已重启或超过保留时长），请重新发起");
    }
}
