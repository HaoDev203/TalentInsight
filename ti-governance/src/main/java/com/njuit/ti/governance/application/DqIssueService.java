package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.repository.DqIssueRepository;
import com.njuit.ti.governance.domain.repository.PageSlice;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 台账列表与处理（tasks 4.3.3；SCN-02、REQ-06/09、AC-12、plan 6.2）。
 *
 * <p>为什么与 {@link DqTraceService} 分开：那边回答「这条问题出自哪条采集记录」，
 * 这边回答「有哪些问题待处理、把它们结掉」。合并后一个类同时长着「读一页」与「翻溯源链」
 * 两副骨架，改任一处都要重读全部。本文只做两件事——分页取数、把结案动作交给聚合。
 *
 * <p><b>结案逻辑不在本类。</b>「已结案不得二次结案」「结案必须写结论」是
 * {@link DqIssue#handle} 的不变量，本类读出来、调用、回写，不做二次判定——
 * 在这里再判一遍，等于给同一条规则留两个实现，早晚一个放宽一个收紧。
 *
 * <p><b>回写走 {@code saveAll} 而不是新增 update 端口。</b>仓储注释已写明
 * 「处理结论走聚合自身的 handle() 再整行回写（saveAll）」，端口因此不提供「改一条」的入口——
 * 那等于允许绕过领域规则改状态。代价是适配层要按 id 判断 insert/update，
 * 但那是 SQL 语义，属于 Phase 5 的映射器，不该泄漏成端口方法。
 *
 * <p>「质量问题」的写动作在 spec 4.4 矩阵里没有单独一行，按「质量检测 / 清洗 / 评分」
 * 归数据分析员（仅该角色为 ●）；查看按「处理台账查看」那一行的 ○ 四角色。
 */
@Service
public final class DqIssueService {

    /** 单次认领/结案的结论上限，与 `dq_issue.handle_result` 的列宽（VARCHAR(500)）对齐。 */
    static final int MAX_REMARK_LENGTH = 500;

    private final DqIssueRepository issues;

    public DqIssueService(DqIssueRepository issues) {
        if (issues == null) {
            throw new IllegalArgumentException("质量问题仓储不能为空");
        }
        this.issues = issues;
    }

    /**
     * 台账分页。
     *
     * @param status    目标状态；{@code null} = 未结案（待处理 + 处理中）
     * @param issueType 问题类型；{@code null} = 不筛
     * @throws BusinessException 40001 当分页参数越界
     */
    public PageSlice<DqIssue> page(IssueStatus status, QualityIssueType issueType,
                                   int offset, int limit) {
        if (offset < 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "台账跳过行数不能为负：" + offset);
        }
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "台账取数条数必须为正：" + limit);
        }
        return issues.findPage(status, issueType, offset, limit);
    }

    /**
     * 处理一条台账：认领（处理中）或结案（已处理 / 已忽略）。
     *
     * @param issueId   台账问题 id
     * @param action    目标状态：处理中 / 已处理 / 已忽略；「待处理」是初态，不接受
     * @param remark    处理结论；认领时可为空，结案时必填（聚合会拒）
     * @param handlerId 当前操作人，取自 {@code AuthContext}，不接受前端传参
     * @return 回写后的聚合（`handledAt` 由领域在结案时置）
     * @throws BusinessException 40001 当 id 非正、问题不存在、动作不可识别或结论超长；
     *                           40901 当问题已结案（聚合拒二次结案）
     */
    public DqIssue handle(long issueId, IssueStatus action, String remark, long handlerId) {
        if (issueId <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "台账问题 id 必须为正：" + issueId);
        }
        if (action == null || action == IssueStatus.PENDING) {
            // 「待处理」是检出时的初态：接受它等于允许把一条处理中的问题退回队列，而 3.2.6 的
            // 状态机没有这条边（CK-48 只约束取值，上游没有定义回退）
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "处理动作只能是「处理中」「已处理」「已忽略」，实际：%s",
                    action == null ? "空" : action.code());
        }
        String text = trimToNull(remark);
        if (text != null && text.length() > MAX_REMARK_LENGTH) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "处理结论不得超过 %d 字，实际 %d 字", MAX_REMARK_LENGTH, text.length());
        }
        DqIssue issue = issues.findById(issueId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "台账问题不存在：" + issueId));

        try {
            if (action == IssueStatus.PROCESSING) {
                issue.startProcessing(handlerId);
            } else {
                issue.handle(handlerId, action, text);
            }
        } catch (IllegalStateException e) {
            // 领域用 ISE 表达「已结案」；这一条对应 40901（状态冲突），不是 40001
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "%s", e.getMessage());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
        issues.saveAll(List.of(issue));
        return issue;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
