package com.njuit.ti.common.enums;

/**
 * 标签分类维度（spec 附录 B.8 :1251「技能 / 工具 / 工程能力」；db-design §8.1 CK-31）。
 *
 * <p><b>单值</b>：一个标签只归属一个维度，落在 {@code skill_tag.category} 一列
 * （db-design :338/:902，v0.15 起由多值降为单值，{@code skill_tag_dimension} 表与
 * {@code post_skill_tag.dimension} 列均已裁撤，DB-CUT-09）。类名沿用 spec 术语表
 * 「标签分类维度」（:80）的「Dimension」，不因 DB 列名叫 {@code category} 而改名。</p>
 *
 * <p>对应 tasks 2.1.3 / 2.1.4。</p>
 */
public enum TagDimension {

    SKILL("技能"),
    TOOL("工具"),
    ENGINEERING("工程能力");

    private final String code;

    TagDimension(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<TagDimension> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (TagDimension value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
