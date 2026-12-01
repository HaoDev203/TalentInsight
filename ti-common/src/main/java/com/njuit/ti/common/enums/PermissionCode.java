package com.njuit.ti.common.enums;

/**
 * 功能权限点（spec 4.4 权限矩阵的**21 行功能**；REQ-33/34）。
 *
 * <p><b>不建表</b>：{@code sys_perm} 已由 DB-CUT-14 裁撤——权限点不随业务增长，就是这 21 个，
 * 做成数据表只会多一张需要迁移、备份、校验的表，而换不来任何灵活性。承载方式是
 * 本枚举 + {@code @PreAuthorize}（plan 4.2）。
 *
 * <p><b>数量以矩阵行为准，不是 24</b>：spec v1.4 的历史版本记录写过「24 权限点」，v4.16 已订正为 21
 * （逐行数 4.4 表格得到）。若将来矩阵增行，本枚举与矩阵必须同批改——两边不一致时以 matrix 为准，
 * 因为「谁能做什么」是采购合同附件级的约定，代码只是它的实现。
 *
 * <p>{@code label()} 与矩阵单元格<b>逐字同值</b>（含单元格里的空格与全角括号），
 * 便于脚本对读；{@code code} 是英文常量，用于注解与前端按钮标识。
 *
 * <p>对应 tasks 2.3.14。
 */
public enum PermissionCode {

    DATA_IMPORT("数据导入与批次受理"),
    MANUAL_ENTRY("手工补录"),
    QUALITY_CONTROL("质量检测 / 清洗 / 评分"),
    ISSUE_LEDGER_VIEW("处理台账查看"),
    POSITION_NORMALIZE("岗位归一确认"),
    TAG_MAPPING_CONFIRM("标签映射确认"),
    MULTI_DIM_QUERY("多维查询与统计汇总"),
    INDUSTRY_DASHBOARD("产业看板与趋势"),
    SHORTAGE_VIEW("紧缺结果查看"),
    COURSE_MAINTAIN("课程体系与知识技能点维护"),
    PROJECT_RESOURCE_MANAGE("项目案例与实践资源管理"),
    SUGGESTION_SUBMIT("课程更新建议提交"),
    SUGGESTION_APPROVE("课程更新审批"),
    GAP_ANALYSIS_VIEW("课程缺口分析（查看结论）"),
    REPORT_GENERATE("年度报告生成"),
    REPORT_EXPORT("报告与数据导出"),
    USER_ROLE_MAINTAIN("用户与角色维护"),
    GRANT_APPROVE("授权审批（角色授予与回收）"),
    SECURITY_POLICY_CONFIGURE("安全策略与审计策略配置"),
    PARAM_SCHEDULE_BACKUP("参数配置 / 任务调度 / 备份恢复"),
    AUDIT_LOG_VIEW("审计日志查询与导出");

    private final String label;

    PermissionCode(String label) {
        this.label = label;
    }

    /** 权限点编码，写入注解与前端按钮标识（英文常量）。 */
    public String code() {
        return name();
    }

    /** spec 4.4 矩阵首列原文，逐字同值。 */
    public String label() {
        return label;
    }
}
