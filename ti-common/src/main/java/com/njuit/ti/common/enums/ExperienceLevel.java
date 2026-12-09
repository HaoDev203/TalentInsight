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

    /**
     * 按 DB 存储值反查（与 {@code code()} 同口径）。
     *
     * <p>集中在这里而不是让每个调用方写 {@code switch}：导入校验（3.1.6）、清洗规则（3.2.6）
     * 都要做「文本 → 枚举」，各写一份必然会出现「一边认『3–5 年』一边不认」的偏差
     * （注意 `–` 是 EN DASH，不是连字符）。
     *
     * <p><b>2026-12-06：先归一排版差异再比对。</b>真机导入实测发现，模板与客户表里写的
     * {@code 5年以上}、{@code 3-5年}、{@code 3 – 5 年} 与库里的 {@code 5 年以上}、{@code 3–5 年}
     * **语义完全相同**，但逐字比对会全部判「无法识别的经验取值」——整批行因此被逐行拒收，
     * 而用户在页面上看不出「只是少了个空格」。故比对前做两步无歧义归一：
     * ① 去掉所有空白（半角/全角）；② 把连字符（{@code -}）、EN DASH（{@code –}）、
     * EM DASH（{@code —}）、全角连字符（{@code －}）、波浪线（{@code ~}/{@code 〜}）
     * 统一成 EN DASH。
     *
     * <p><b>只归一排版，不猜语义</b>：{@code 10年以上}、{@code 三年}、{@code 应届} 仍然返回空，
     * 由调用方拒收（3.1.6 的「不静默兜底」不变）。把「5 年以上」猜成「10 年以上」这种事不能做，
     * 那已经不是格式问题而是数据判断。
     *
     * @return 未知取值返回空，由调用方决定是拒收还是落「未标注」——**不静默兜底**
     */
    public static java.util.Optional<ExperienceLevel> of(String code) {
        String key = canonicalKey(code);
        if (key == null) {
            return java.util.Optional.empty();
        }
        for (ExperienceLevel value : values()) {
            if (key.equals(canonicalKey(value.code))) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }

    /** 去空白 + 统一连接符后的比对键；空白或无内容的输入返回 {@code null}。 */
    private static String canonicalKey(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder key = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch) || ch == '\u3000') {
                continue;
            }
            key.append(switch (ch) {
                case '-', '\u2013', '\u2014', '\uFF0D', '~', '\u301C' -> '\u2013';
                default -> ch;
            });
        }
        return key.isEmpty() ? null : key.toString();
    }
}
