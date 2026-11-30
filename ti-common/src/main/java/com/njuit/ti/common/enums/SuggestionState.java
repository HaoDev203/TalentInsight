package com.njuit.ti.common.enums;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.Map;
import java.util.Set;

/**
 * 课程更新建议审批状态（`db-design` CK-56 三值；plan 3.5 图 2；AC-31/AC-32、REQ-25/26）。
 *
 * <p><b>终态不可原地改判</b>：已通过的结论要改，只能新提一条建议并留痕（图 2 注释）。
 * 若允许 `已通过 → 已驳回`，审批历史会被覆盖，AC-32 的「留痕」失去对象。</p>
 *
 * <p>另有两道约束不在本枚举内、而在库层：`basis` 非空（REQ-25）、`approver_id &lt;&gt; proposer_id`
 * （CK-57）——同一人自批由数据库拦住，不是靠界面不给按钮。</p>
 */
public enum SuggestionState {

    PENDING("待审批"),
    APPROVED("已通过"),
    REJECTED("已驳回");

    private static final Map<SuggestionState, Set<SuggestionState>> TRANSITIONS = Map.of(
            PENDING, Set.of(APPROVED, REJECTED));

    private final String code;

    SuggestionState(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public boolean canTransitTo(SuggestionState target) {
        return TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    public SuggestionState transitTo(SuggestionState target) {
        if (!canTransitTo(target)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "建议审批状态不允许 %s → %s", code, target == null ? "null" : target.code);
        }
        return target;
    }
}
