package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.common.web.PageQuery;
import com.njuit.ti.common.web.PageResult;
import com.njuit.ti.governance.application.DqIssueService;
import com.njuit.ti.governance.application.DqTraceService;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.PostTrace;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.interfaces.dto.DqHandleRequest;
import com.njuit.ti.governance.interfaces.dto.DqIssueVO;
import com.njuit.ti.governance.interfaces.dto.TraceVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 质量问题台账与逐条溯源（tasks 4.3.4；SCN-02、REQ-06~09、AC-12、plan 6.2）。
 *
 * <p><b>两个读端点、一个写端点，权限各不相同</b>（spec 4.4 矩阵）：
 * <ul>
 *   <li>「处理台账查看」→ 系统管理员 ○ / 审计员 ○ / 专业负责人 ○ / 数据分析员 ●，教师 —；
 *       故台账与溯源对前四个角色开放——审计员只读但可读，正是「审计结论需要独立取证」；</li>
 *   <li>「质量检测 / 清洗 / 评分」→ 只有数据分析员 ●，处理（结案）按此归数据分析员。</li>
 * </ul>
 *
 * <p><b>没有删除端点，且这是判据的一部分</b>（4.3.3「无删除端点，断言 404/405」）：
 * 台账只增不删，问题一旦被发现就是既成事实；误报的出口是结案为「已忽略」并写清理由，
 * 那是留痕，删行是留白。
 *
 * <p><b>溯源的主键是发布帖 id</b>（P-60 ① 裁决）：`GET /posts/{id}/trace` 回答「这条记录
 * 被改过什么」，与台账行内展开（按 `dq_issue.id`）不同——后者的入口在台账详情，
 * 不在本组路由里。
 */
@RestController
@RequestMapping("/api/v1/governance")
public class QualityController {

    /** 「处理台账查看」的四个角色：三员中的管理员与审计员、专业负责人只读，数据分析员可写。 */
    private static final RoleCode[] LEDGER_READERS = {
            RoleCode.SYS_ADMIN, RoleCode.AUDITOR, RoleCode.MAJOR_LEADER, RoleCode.DATA_ANALYST
    };

    private final DqIssueService issueService;
    private final DqTraceService traceService;

    public QualityController(DqIssueService issueService, DqTraceService traceService) {
        this.issueService = issueService;
        this.traceService = traceService;
    }

    /**
     * 台账分页。
     *
     * @param status    问题状态；缺省 = 未结案（待处理 + 处理中），不是「全部」
     * @param issueType 问题类型；缺省不筛
     */
    @GetMapping("/dq-issues")
    public ApiResponse<PageResult<DqIssueVO>> issues(
            AuthContext auth,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "issueType", required = false) String issueType,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        auth.requireAnyRole(LEDGER_READERS);
        PageQuery query = PageQuery.of(page, size);
        IssueStatus statusFilter = parseStatus(status);
        QualityIssueType typeFilter = parseType(issueType);

        PageSlice<DqIssue> slice = issueService.page(statusFilter, typeFilter,
                (int) Math.min(query.offset(), (long) Integer.MAX_VALUE), query.size());
        List<DqIssueVO> list = new ArrayList<>(slice.items().size());
        for (DqIssue issue : slice.items()) {
            list.add(toVO(issue));
        }
        return ApiResponse.ok(PageResult.of(list, slice.total(), query));
    }

    /**
     * 处理一条台账（认领或结案）。
     *
     * <p>处理人取自 {@code AuthContext}；结论（`remark`）在结案时必填——「为什么可以不处理」
     * 是下一个人最想知道的事，空结论的「已忽略」与没处理过没有区别。
     */
    @PostMapping("/dq-issues/{id}/handle")
    public ApiResponse<DqIssueVO> handle(AuthContext auth, @PathVariable long id,
                                         @RequestBody(required = false) DqHandleRequest request) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请给出处理动作");
        }
        IssueStatus action = IssueStatus.of(request.action())
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "未知处理动作：%s（可填：处理中 / 已处理 / 已忽略）", request.action()));
        DqIssue handled = issueService.handle(id, action, request.remark(), auth.userId());
        return ApiResponse.ok(toVO(handled));
    }

    /**
     * 逐条溯源：一条发布帖的出处、采集快照与全部治理修复。
     *
     * <p>`snapshots` 本期恒为一条（当前采集版本）：`job_post_history` 已裁撤，
     * 没有历史版本可给，不复制同一条数据冒充历史。
     */
    @GetMapping("/posts/{id}/trace")
    public ApiResponse<TraceVO> trace(AuthContext auth, @PathVariable long id) {
        auth.requireAnyRole(LEDGER_READERS);
        PostTrace trace = traceService.tracePost(id);

        Map<String, Object> source = new LinkedHashMap<>();
        source.put("channel", trace.provenance().channel().code());
        source.put("collectTime", trace.provenance().collectTime());
        source.put("origin", trace.provenance().origin());

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("snapshotVersion", trace.post().snapshotVersion());
        snapshot.put("collectTime", trace.post().collectTime());
        snapshot.put("headcount", trace.post().headcount());
        snapshot.put("salaryMin", trace.post().salaryMin());
        snapshot.put("salaryMax", trace.post().salaryMax());
        snapshot.put("education", trace.post().education().code());
        snapshot.put("experience", trace.post().experience().code());

        List<Map<String, Object>> fixes = new ArrayList<>(trace.fixes().size());
        for (DqIssue issue : trace.fixes()) {
            Map<String, Object> fix = new LinkedHashMap<>();
            fix.put("issueId", issue.id());
            fix.put("issueType", issue.issueType().code());
            fix.put("fieldName", issue.fieldName());
            fix.put("beforeValue", issue.beforeValue());
            fix.put("afterValue", issue.afterValue());
            fix.put("status", issue.status().code());
            fix.put("handleResult", issue.handleResult());
            fix.put("handledAt", issue.handledAt());
            fixes.add(fix);
        }
        return ApiResponse.ok(new TraceVO(source, List.of(snapshot), fixes));
    }

    /** 未知状态回显原值——只说「参数非法」会让调用方不知道是拼错还是值域变了。 */
    private static IssueStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        return IssueStatus.of(status)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "未知问题状态：%s（可填：待处理 / 处理中 / 已处理 / 已忽略）", status));
    }

    private static QualityIssueType parseType(String issueType) {
        if (issueType == null || issueType.isBlank()) {
            return null;
        }
        return QualityIssueType.of(issueType)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "未知问题类型：%s（可填：缺失 / 重复 / 异常）", issueType));
    }

    private static DqIssueVO toVO(DqIssue issue) {
        // ruleId 为 null = 人工发现（db-design §6.2.5），前端据此区分「规则没配」与「没跑规则」
        // foundAt 为 null：detected_at 由 DB 默认值填、聚合层不重复记时（DqIssue 类注释），
        // 本阶段的投影拿不到它；Phase 5 的 Mapper 直接投影该列时补上（登记于 tasks P-60 ⑨）。
        // 不拿 handledAt 顶替——那是「处理时间」，混用会让「检出后 3 天才处理」看起来像当天检出。
        return new DqIssueVO(issue.id(), issue.issueType().code(), issue.fieldName(),
                issue.beforeValue(), issue.afterValue(), issue.ruleId(),
                issue.status().code(), issue.handleResult(), null);
    }
}
