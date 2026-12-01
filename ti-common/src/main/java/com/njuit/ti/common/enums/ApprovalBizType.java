package com.njuit.ti.common.enums;

import java.util.Optional;

/**
 * 复核申请的业务类型（`db-design` §6.2.7 {@code sys_approval.biz_type}，约束 {@code ck_appr_74}；REQ-35）。
 *
 * <p>五值即「哪些操作必须双人复核」的封闭清单，与 {@code ck_appr_74} 逐字同值：
 * 角色授权、批量删除、数据导出、报告导出、权限回收。
 *
 * <p>清单之外的操作**一律不需要复核**：把「是否走复核」做成可配置项，会让同一次导出
 * 在两次配置之间自由度不同，审计时无法解释差异。要加一类，改 DDL 与本枚举一起改。
 *
 * <p>对应 tasks 2.3.18。
 */
public enum ApprovalBizType {

    ROLE_GRANT("角色授权"),
    BATCH_DELETE("批量删除"),
    DATA_EXPORT("数据导出"),
    REPORT_EXPORT("报告导出"),
    PERMISSION_REVOKE("权限回收");

    private final String code;

    ApprovalBizType(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_appr_74} 逐字一致。 */
    public String code() {
        return code;
    }

    /**
     * 按 DB 存储值反查（中文值与表上的 CHECK 约束逐字一致）。
     *
     * <p>与 {@link DataScope#of(String)} 同一约定：未知取值返回空，由调用方决定拒绝还是兜底。
     */
    public static Optional<ApprovalBizType> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (ApprovalBizType value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
