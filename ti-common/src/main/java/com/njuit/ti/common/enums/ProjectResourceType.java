package com.njuit.ti.common.enums;

/**
 * 项目案例的资源类型（spec 附录 B.7、db-design §6.2.1 {@code DICT-04}）。
 *
 * <p>对应 tasks 2.2.17。
 */
public enum ProjectResourceType {

    DOCUMENT("案例文档"),
    DATASET("数据集"),
    CODE_PROJECT("代码工程"),
    LAB_GUIDE("实验指导");

    private final String code;

    ProjectResourceType(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<ProjectResourceType> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (ProjectResourceType value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
