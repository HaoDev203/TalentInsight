package com.njuit.ti.common.enums;

/**
 * 经验要求（spec 附录 B.8「经验要求」；db-design §8.1）。
 *
 * <p>{@code code()} 与 {@code V1__init_schema.sql} 的 {@code ck_post_dict03} 逐字一致。
 * 区间里的连接符是 U+2013 EN DASH（源码写作 Unicode 转义），不是 hyphen-minus——
 * 写成 {@code 1-3 年} 会被 CHECK 直接拒绝，且这种错在编译期看不出来。
 * 「未标注」是缺失的唯一表达（DB-CF-07，{@code NOT NULL DEFAULT '未标注'}）。
 * 按 Q2 裁决，中文映射与 DB 存储值是同一个值，取值只认 {@code code}，不依赖
 * {@code ordinal()}。
 *
 * <p>对应 tasks 2.1.2。
 */
public enum ExperienceLevel {

    UNLIMITED("不限"),
    UNDER_ONE_YEAR("1 年以下"),
    ONE_TO_THREE_YEARS("1\u20133 年"),
    THREE_TO_FIVE_YEARS("3\u20135 年"),
    OVER_FIVE_YEARS("5 年以上"),
    UNMARKED("未标注");

    private final String code;

    ExperienceLevel(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
