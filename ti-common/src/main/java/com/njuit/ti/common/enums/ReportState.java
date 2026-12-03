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

    /**
     * 是否可导出（tasks 4.6.2；AC-38、BI-12）。
     *
     * <p>`已生成` 与 `数据不完整` 都有可用快照——后者带缺项标注导出正是 spec SCN-08 要求的
     * 「不静默输出」；`生成中` 与 `失败` 没有可用快照，导出即 `40901`。
     *
     * <p>判定放在枚举上，是因为接口层要据它决定「给不给下载入口」、服务层要据它决定「拒不拒导出」。
     * 两处各写一份 `status == X || status == Y`，将来加状态时必有一处漏改。
     */
    public boolean canExport() {
        return this == GENERATED || this == INCOMPLETE;
    }

    /** 按存储值反查（Phase 5 读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<ReportState> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (ReportState value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
