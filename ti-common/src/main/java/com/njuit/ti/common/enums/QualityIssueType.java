package com.njuit.ti.common.enums;

/**
 * 质量问题类型（`db-design` §6.2.5 {@code dq_issue.issue_type}，约束 {@code ck_dqi_47}）。
 *
 * <p>三值与 {@code ck_dqi_47} 逐字同值，并与 AC-07/08/09 的三类检测一一对应：
 * 缺失（必填字段为空）、重复（同企业同岗位同月多条）、异常（值域/格式越界）。
 * 三类之外不加第四类——「其他」会把无法归类的脏数据兜进来，统计时变成一个永远查不清的黑洞。
 *
 * <p>对应 tasks 2.3.6。
 */
public enum QualityIssueType {

    MISSING("缺失"),
    DUPLICATE("重复"),
    ABNORMAL("异常");

    private final String code;

    QualityIssueType(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_dqi_47} 逐字一致。 */
    public String code() {
        return code;
    }
}
