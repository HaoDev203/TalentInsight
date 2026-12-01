package com.njuit.ti.common.enums;

/**
 * 课程状态（spec 附录 B.7、db-design §6.2.1 {@code ck_37}）。
 *
 * <p>**只做值域，不实现流转**：课程状态的在用 ↔ 停开 ↔ 拟新增之间如何转移，
 * spec 与 plan 均未定义（spec B.7 只说明「拟新增由课程更新建议产生」）。
 * 没有上游定义的转移表就写 {@code canTransitTo()}，等于编造业务规则；
 * 等课程生命周期真正确定后，再按与导入/报告/复核相同的方式补转移表。
 *
 * <p>对应 tasks 2.2.14。
 */
public enum CourseStatus {

    ACTIVE("在用"),
    SUSPENDED("停开"),
    PLANNED("拟新增");

    private final String code;

    CourseStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
