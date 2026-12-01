package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.application.CleaningRuleService;
import com.njuit.ti.governance.domain.CleaningDiff;
import com.njuit.ti.governance.interfaces.dto.CleaningExecuteRequest;
import com.njuit.ti.governance.interfaces.dto.CleaningExecuteResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 清洗规则执行接口（tasks 4.3.4；SCN-02、REQ-07、AC-10、P-59 ②）。
 *
 * <p><b>路由不在 plan 6.2 的关键接口清单里</b>，依据是 tasks 4.3.4 的判据「规则执行接口
 * 返回命中数与 diff」——已由 P-59 ② 裁决为 `POST /api/v1/governance/cleaning-rules/{id}/execute`，
 * 并写进 plan 6.2（回写前 P-59 即为其依据）。
 *
 * <p><b>只对数据分析员开放</b>：spec 4.4「质量检测 / 清洗 / 评分」行只有该角色为 ●。
 * 清洗会改值，是本服务里唯一「能改别人数据」的入口，权限不能放宽到「能看台账」的四个角色。
 *
 * <p><b>规则从库里读，不从报文里回传。</b>回传整条规则时，`action` 与库里不一致就能造出
 * 「界面显示脱敏、实际删了字段」这类操作，而两次操作的留痕长得一样。
 */
@RestController
@RequestMapping("/api/v1/governance/cleaning-rules")
public class CleaningRuleController {

    private final CleaningRuleService cleaningRuleService;

    public CleaningRuleController(CleaningRuleService cleaningRuleService) {
        this.cleaningRuleService = cleaningRuleService;
    }

    /**
     * 对一批数据行执行一条清洗规则。
     *
     * @param id      规则 id
     * @param request 待清洗的行（列名 → 文本）；空行集合法，返回 0 命中
     * @return 命中数、真改值数、逐行前后对照（AC-10 的「命中数与 diff」）
     */
    @PostMapping("/{id}/execute")
    public ApiResponse<CleaningExecuteResponse> execute(
            AuthContext auth, @PathVariable long id,
            @RequestBody(required = false) CleaningExecuteRequest request) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        if (request == null || request.rows() == null) {
            // 服务层对 null 抛 IllegalArgumentException（编程错误）；接口层转成 40001，
            // 否则前端少传一个字段会拿到 50000 + traceId，看起来像服务挂了
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请提交待清洗的数据行（无数据请给空数组）");
        }
        List<Map<String, String>> rows = new ArrayList<>(request.rows().size());
        for (Map<String, String> row : request.rows()) {
            if (row == null) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "数据行不能为 null");
            }
            rows.add(row);
        }

        CleaningRuleService.CleaningOutcome outcome = cleaningRuleService.execute(id, rows);
        List<CleaningExecuteResponse.Diff> diffs = new ArrayList<>(outcome.hits().size());
        for (CleaningRuleService.CleaningHit hit : outcome.hits()) {
            CleaningDiff diff = hit.diff();
            diffs.add(new CleaningExecuteResponse.Diff(hit.rowIndex(), diff.field(),
                    diff.before(), diff.after(), diff.changed()));
        }
        return ApiResponse.ok(new CleaningExecuteResponse(outcome.ruleId(),
                outcome.hitCount(), outcome.changedCount(), diffs));
    }
}
