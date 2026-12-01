package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.common.web.PageQuery;
import com.njuit.ti.common.web.PageResult;
import com.njuit.ti.governance.application.NormalizeService;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.interfaces.dto.NormalizeRequest;
import com.njuit.ti.governance.interfaces.dto.NormalizeResponse;
import com.njuit.ti.governance.interfaces.dto.PendingTitleVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 岗位归一接口（tasks 4.3.2；SCN-02、REQ-05、AC-06、plan 6.2）。
 *
 * <p><b>两个端点都只对数据分析员开放。</b>spec 4.4 的「岗位归一确认」一行只有该角色为 ●，
 * 其余五角色为 —（含专业负责人——他能看多维查询，但归一改的是岗位库的归属，属数据治理动作）。
 * 角色判定走 {@link AuthContext#requireAnyRole}，待 5.2 的 {@code @PreAuthorize} 接管后判据不变。
 *
 * <p><b>归一方式不由前端传。</b>「系统建议采纳 / 人工指定」用来评估建议质量，让前端自报等于
 * 让被评估方填答案；{@link NormalizeService} 重算一次建议后自己判定，本类只做搬运。
 *
 * <p><b>`note` 只校验不落库</b>（P-60 ⑦）：`job_title` 没有承接它的列，补列属 DDL 变更。
 * 故此处只挡超长与空白，不假装存了一份依据——真要留依据，得先走 DB-ADD 加列。
 */
@RestController
@RequestMapping("/api/v1/governance/job-titles")
public class NormalizeController {

    /** 归一说明的可接受长度；`note` 无列可落，但仍要挡住「整段 JD 当理由」的请求。 */
    static final int MAX_NOTE_LENGTH = 200;

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final NormalizeService normalizeService;
    private final Clock clock;

    public NormalizeController(NormalizeService normalizeService, Clock clock) {
        this.normalizeService = normalizeService;
        this.clock = clock;
    }

    /**
     * 待归一队列（带建议与理由）。
     *
     * @param page    页码，从 1 起（越界抛 40001，不夹边界）
     * @param size    每页条数，1~200
     * @param keyword 职位名称模糊匹配；缺省不筛选
     */
    @GetMapping("/pending")
    public ApiResponse<PageResult<PendingTitleVO>> pending(
            AuthContext auth,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size,
            @RequestParam(value = "keyword", required = false) String keyword) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        PageQuery query = PageQuery.of(page, size);
        PageSlice<NormalizeService.PendingSuggestion> slice = normalizeService.suggestPending(
                keyword, offsetOf(query), query.size());

        List<PendingTitleVO> list = new ArrayList<>(slice.items().size());
        for (NormalizeService.PendingSuggestion suggestion : slice.items()) {
            List<PendingTitleVO.Suggestion> options = new ArrayList<>(suggestion.matches().size());
            for (com.njuit.ti.governance.domain.NormalizeMatcher.Match match : suggestion.matches()) {
                options.add(new PendingTitleVO.Suggestion(match.positionId(), match.positionName(),
                        match.score(), match.reason().describe()));
            }
            list.add(new PendingTitleVO(suggestion.titleId(), suggestion.rawName(),
                    options, suggestion.noMatchReason()));
        }
        return ApiResponse.ok(PageResult.of(list, slice.total(), query));
    }

    /**
     * 确认归一。
     *
     * <p>幂等语义：**重复确认返回 40901，不覆盖前一次的选择与留痕**。归一是条件更新
     * （`WHERE std_position_id IS NULL`），两个管理员同时确认同一条时，后到的那个是失败方——
     * 静默覆盖会让「谁把它归到了哪里」只剩最后一个人的名字。
     *
     * <p>确认时间取服务端时钟：前端回传时间会让「归一发生在哪一天」可被倒填，
     * 而三个留痕字段正是追溯依据。
     */
    @PostMapping("/{id}/normalize")
    public ApiResponse<NormalizeResponse> normalize(AuthContext auth, @PathVariable long id,
                                                    @RequestBody(required = false) NormalizeRequest request) {
        auth.requireAnyRole(RoleCode.DATA_ANALYST);
        if (request == null || request.stdPositionId() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请选择要归一到哪个标准岗位");
        }
        if (request.note() != null && request.note().trim().length() > MAX_NOTE_LENGTH) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "归一说明不得超过 %d 字，实际 %d 字", MAX_NOTE_LENGTH, request.note().trim().length());
        }
        LocalDateTime at = LocalDateTime.ofInstant(clock.instant(), clock.getZone());
        normalizeService.confirm(id, request.stdPositionId(), auth.userId(), at);
        return ApiResponse.ok(new NormalizeResponse(ISO.format(at)));
    }

    /**
     * 页码折成端口要的 `int` 偏移，超出 int 范围的页按「最后一页之后」处理。
     *
     * <p>直接强转会在 `page` 极大时回绕成负数，服务层随即报「跳过行数不能为负」——
     * 那是在责怪用户输入了一个合法的大页码。夹到上限只会返回空页，翻页器自然显示「没有更多」。
     */
    private static int offsetOf(PageQuery query) {
        return (int) Math.min(query.offset(), (long) Integer.MAX_VALUE);
    }
}
