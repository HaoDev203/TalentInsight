package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.application.CourseUpdateSuggestionService;
import com.njuit.ti.resource.domain.CourseUpdateSuggestion;
import com.njuit.ti.resource.interfaces.dto.SuggestionRequest;
import com.njuit.ti.resource.interfaces.dto.SuggestionVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 课程更新建议接口（tasks 4.5.6；SCN-06、REQ-25/26、AC-31/AC-32、plan 6.2）。
 *
 * <p><b>提交人、审批人都取自 `AuthContext`，报文里没有这两个字段</b>（4.5.6 判据）。
 * 前端能传就能伪造「是谁提的」「是谁批的」，而审批留痕（AC-32）的全部价值就在于这两个值可信。
 * `SuggestionRequest` 里因此只有 `courseId/content/basis/decision/reason` 这类业务字段。
 *
 * <p><b>自批的判断在领域（`CK-57`），本层只提供「是否允许自批」这个事实</b>：v3.12 起
 * 超管可审批包括自己提交的建议，专业负责人仍不可。这个区别只有本层知道（`AuthContext`），
 * 故由本层把 {@code auth.isSuperAdmin()} 传给服务层，领域不引入角色知识。
 * 两处口径必须一致——若这里传错，领域会拦掉超管或不拦负责人，前者是「接口说能批、实际 40301」，
 * 后者是「谁都拦不住」。
 *
 * <p>权限按 spec 4.4 两行分开：「课程更新建议提交」教师 ●；「课程更新审批」专业负责人 ●。
 * 两类动作在同一路径下，但角色闸门不同——教师能提不能批，负责人能批不能提。
 */
@RestController
@RequestMapping("/api/v1/resource/course-suggestions")
public class CourseUpdateSuggestionController {

    /** 「课程更新建议提交」行：仅教师。 */
    private static final RoleCode[] PROPOSERS = {RoleCode.TEACHER};
    /** 「课程更新审批」行：仅专业负责人。 */
    private static final RoleCode[] REVIEWERS = {RoleCode.MAJOR_LEADER};
    /** 列表：两类角色都要能看到与自己相关的建议。 */
    private static final RoleCode[] READERS = {RoleCode.TEACHER, RoleCode.MAJOR_LEADER};

    private final CourseUpdateSuggestionService service;

    public CourseUpdateSuggestionController(CourseUpdateSuggestionService service) {
        this.service = service;
    }

    /**
     * 建议列表。
     *
     * @param courseId 课程；空 = 全部课程
     * @param status   状态（待审批/已通过/已驳回）；空 = 全部状态
     */
    @GetMapping
    public ApiResponse<List<SuggestionVO>> list(AuthContext auth,
                                                @RequestParam(value = "courseId", required = false) Long courseId,
                                                @RequestParam(value = "status", required = false) String status) {
        auth.requireAnyRole(READERS);
        SuggestionState state = null;
        if (status != null && !status.isBlank()) {
            state = SuggestionState.of(status)
                    .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                            "未知建议状态：%s（可选 待审批/已通过/已驳回）", status));
        }
        List<SuggestionVO> rows = new ArrayList<>();
        for (CourseUpdateSuggestion suggestion : service.list(courseId, state)) {
            rows.add(SuggestionVO.of(suggestion));
        }
        return ApiResponse.ok(rows);
    }

    /** 教师提交建议；返回体键名按 plan 6.2 原文 `{suggestionId}`。 */
    @PostMapping
    public ApiResponse<Map<String, Long>> submit(AuthContext auth,
                                                 @RequestBody(required = false) SuggestionRequest request) {
        auth.requireAnyRole(PROPOSERS);
        if (request == null || request.courseId() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "courseId 与建议内容必填");
        }
        CourseUpdateSuggestion saved = service.submit(request.courseId(), auth.userId(),
                request.content(), request.basis(), request.relatedSkillTagId(),
                request.relatedMetricCode());
        return ApiResponse.ok(Map.of("suggestionId", saved.id()));
    }

    /**
     * 审批（通过 / 驳回）。
     *
     * <p>`decision` 接受两种写法：英文动作词（approve / reject）与中文结论（通过 / 驳回）。
     * 纯中文码在这里不够用——「已通过」是**状态**不是**动作**，让前端把动作写成状态
     * 会产生「提交一个已通过状态」这种无意义的请求。
     *
     * @throws BusinessException 40001 decision 未知或缺依据；40301 自批（负责人）；40901 已结案改判
     */
    @PostMapping("/{id}/review")
    public ApiResponse<Void> review(AuthContext auth,
                                    @PathVariable long id,
                                    @RequestBody(required = false) SuggestionRequest request) {
        auth.requireAnyRole(REVIEWERS);
        if (request == null || request.decision() == null || request.decision().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "decision 必填（approve / reject）");
        }
        String decision = request.decision().trim();
        // 超管可自批（v3.12 人类裁决）；负责人仍不可，由领域按这个标记决定放不放
        boolean selfApprovalAllowed = auth.isSuperAdmin();
        if (isApprove(decision)) {
            service.approve(id, auth.userId(), selfApprovalAllowed);
        } else if (isReject(decision)) {
            service.reject(id, auth.userId(), request.reason(), selfApprovalAllowed);
        } else {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "未知审批动作：%s（可选 approve/通过 或 reject/驳回）", decision);
        }
        return ApiResponse.ok(null);
    }

    private static boolean isApprove(String decision) {
        return "approve".equalsIgnoreCase(decision) || "通过".equals(decision)
                || "已通过".equals(decision);
    }

    private static boolean isReject(String decision) {
        return "reject".equalsIgnoreCase(decision) || "驳回".equals(decision)
                || "已驳回".equals(decision);
    }
}
