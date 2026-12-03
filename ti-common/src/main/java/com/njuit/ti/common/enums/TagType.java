package com.njuit.ti.common.enums;

/**
 * 标签类型两层结构（spec 附录 B.8 :1250「课程技能标签 / 外部技能标签」；D-18）。
 *
 * <p>课程技能标签是系统内的<b>锚点</b>，外部技能标签必须经映射才进入标准口径（BI-10）；
 * 因此两层不可互换，也不设「其他」兜底值。对应 tasks 2.1.3 / 2.1.4。</p>
 */
public enum TagType {

    COURSE("课程技能标签"),
    EXTERNAL("外部技能标签");

    private final String code;

    TagType(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。
     *
     * <p>查不到返回空而不抛异常：这一层拿到的值来自库或视图，属于「数据被改坏」而非
     * 「请求传错」，由调用方决定退回哪一种显式失败，这里不替它选。
     */
    public static java.util.Optional<TagType> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (TagType value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
