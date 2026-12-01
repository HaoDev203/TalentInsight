package com.njuit.ti.common.enums;

/**
 * 学历要求（spec 附录 B.8「学历要求」；db-design §8.1）。
 *
 * <p>{@code code()} 与 {@code V1__init_schema.sql} 的 {@code ck_post_dict02} 逐字一致。
 * 「未标注」是缺失的唯一表达：该列 {@code NOT NULL DEFAULT '未标注'}（DB-CF-07），
 * 不落 NULL、不落空串；它也不等价于「不限」，两者是不同的取值。
 * 按 Q2 裁决，中文映射与 DB 存储值是同一个值，取值只认 {@code code}，不依赖
 * {@code ordinal()}。
 *
 * <p>对应 tasks 2.1.2。
 */
public enum EducationLevel {

    UNLIMITED("不限"),
    COLLEGE("大专"),
    BACHELOR("本科"),
    MASTER("硕士"),
    DOCTOR("博士"),
    UNMARKED("未标注");

    private final String code;

    EducationLevel(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 按 DB 存储值反查（与 {@code code()} 同口径）。
     *
     * <p>集中在这里而不是让每个调用方写 {@code switch}：导入校验（3.1.6）、清洗规则（3.2.6）
     * 都要做「文本 → 枚举」，各写一份必然会出现「一边认『本科 』一边不认」的偏差。
     *
     * @return 未知取值返回空，由调用方决定是拒收还是落「未标注」——**不静默兜底**
     */
    public static java.util.Optional<EducationLevel> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (EducationLevel value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
