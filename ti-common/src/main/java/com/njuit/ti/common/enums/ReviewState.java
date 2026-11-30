package com.njuit.ti.common.enums;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.Map;
import java.util.Set;

/**
 * 关键操作复核状态（`db-design` CK-77 四值；plan 3.5 图 5、7.2；REQ-35、BI-07）。
 *
 * <p>双人复核：系统管理员提交（申请人），安全管理员审批（第二人）。`approver_id &lt;&gt; applicant_id`
 * 由 CK-76 在库层保证——前端不给自批按钮只能挡手滑，挡不住直接调接口。</p>
 *
 * <p><b>`已过期` 的期限长度未定义</b>（plan 12.2 OI-20，本文提出），故本枚举<b>只声明这条边合法、
 * 不设默认天数、也不提供触发器</b>：将来期限确认后加一个定时任务调用 {@code transitTo} 即可，
 * 表结构与枚举都不用改。把边删掉会让 CK-77 的第四个值成为永不产生的死值。</p>
 *
 * <p>三个终态不可逆：要改结论只能重新提交新申请（新 `sys_approval` 行），不改判原单。</p>
 */
public enum ReviewState {

    PENDING("待复核"),
    APPROVED("已通过"),
    REJECTED("已驳回"),
    EXPIRED("已过期");

    private static final Map<ReviewState, Set<ReviewState>> TRANSITIONS = Map.of(
            PENDING, Set.of(APPROVED, REJECTED, EXPIRED));

    private final String code;

    ReviewState(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public boolean canTransitTo(ReviewState target) {
        return TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    public ReviewState transitTo(ReviewState target) {
        if (!canTransitTo(target)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "复核状态不允许 %s → %s", code, target == null ? "null" : target.code);
        }
        return target;
    }
}
