package com.njuit.ti.common.enums;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.Map;
import java.util.Set;

/**
 * 年度报告状态（`db-design` CK-67 <b>四值</b>；plan 3.5 图 4；REQ-30/31、D-17）。
 *
 * <p><b>必须是四态，不是三态。</b>spec SCN-08 异常场景写死「数据未就绪即生成：报告须标注
 * 『数据不完整』，不得静默输出」——三态里这个状态只能被塞进「成功」，那正是 spec 禁止的
 * 静默输出。plan 6.3 原「生成中/成功/失败三态」的措辞已于 plan v0.31 订正。</p>
 *
 * <p><b>本状态机不是单向的。</b>一年一份、重复生成覆盖同一版本（REQ-30），所以
 * `已生成` / `数据不完整` / `失败` 都能回到 `生成中`。别把导入/复核的「终态不可逆」套过来。</p>
 */
public enum ReportState {

    GENERATING("生成中"),
    GENERATED("已生成"),
    INCOMPLETE("数据不完整"),
    FAILED("失败");

    private static final Map<ReportState, Set<ReportState>> TRANSITIONS = Map.of(
            GENERATING, Set.of(GENERATED, INCOMPLETE, FAILED),
            GENERATED, Set.of(GENERATING),
            INCOMPLETE, Set.of(GENERATING),
            FAILED, Set.of(GENERATING));

    private final String code;

    ReportState(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public boolean canTransitTo(ReportState target) {
        return TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    public ReportState transitTo(ReportState target) {
        if (!canTransitTo(target)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "报告状态不允许 %s → %s", code, target == null ? "null" : target.code);
        }
        return target;
    }
}
