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
}
