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

    /**
     * 按中文码或枚举名反查（`GET /course-suggestions?status=`；tasks 4.5.6）。
     *
     * <p>查不到返回空而不抛异常：未知取值是请求侧问题，由接口层翻成 40001 并回显原值。
     */
    public static java.util.Optional<SuggestionState> of(String text) {
        if (text == null) {
            return java.util.Optional.empty();
        }
        String trimmed = text.trim();
        for (SuggestionState value : values()) {
            if (value.code.equals(trimmed) || value.name().equalsIgnoreCase(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
