package com.njuit.ti.common.enums;

/**
 * 技能标签创建来源（spec 附录 B.6、db-design §6.2.1 {@code ck_tag_30}）。
 *
 * <p>用于区分课程锚点词与外部词：课程技能标签只能由「课程维护」产生，
 * 外部技能标签由「抽取产生」或「人工新建」产生（D-18 两层结构）。
 * 该来源与 {@link TagType} 不重复——类型回答「是锚点还是外部词」，
 * 来源回答「这个词是谁、通过什么动作放进来的」。
 *
 * <p>对应 tasks 2.2.11。
 */
public enum TagCreatedSource {

    COURSE_MAINTAINED("课程维护"),
    EXTRACTED("抽取产生"),
    MANUAL("人工新建");

    private final String code;

    TagCreatedSource(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<TagCreatedSource> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (TagCreatedSource value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
