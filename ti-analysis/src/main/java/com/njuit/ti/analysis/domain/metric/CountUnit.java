package com.njuit.ti.analysis.domain.metric;

/**
 * 计数单位（plan :1305 OI-10「接口已按 posts/positions/demands 区分返回」；
 * spec :810 OI-10 建议口径「计数单位取发布帖」）。
 *
 * <p>三个单位对同一时间窗可能给出不同数字，因此必须显式选择、不得由调用方默认：
 * 发布帖（posts）按去重后的帖子计，岗位（positions）按标准岗位计，需求（demands）按
 * 月度需求量计。{@code code()} 与 plan 接口字段同名，取值不依赖 {@code ordinal()}。</p>
 *
 * <p>对应 tasks 2.1.9 / 2.1.10。</p>
 */
public enum CountUnit {

    POSTS("posts"),
    POSITIONS("positions"),
    DEMANDS("demands");

    private final String code;

    CountUnit(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
