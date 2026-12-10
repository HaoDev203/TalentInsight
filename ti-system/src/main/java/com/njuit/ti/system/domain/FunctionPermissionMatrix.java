package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleCode;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * 功能权限矩阵：spec 4.4 的 21 行 × 5 角色，逐格转录（REQ-33/34、AC-40、plan 7.2）。
 *
 * <p><b>v3.22 起「安全管理员」列已删除</b>（spec 4.1 用户裁决 2026-12-10）：矩阵由 21×6 收缩为
 * 21×5，{@code row(...)} 随之由 6 参变 5 参——留成 6 参会让每次调用都要补一个无意义的占位值，
 * 也留不住「那一列曾属于谁」。{@code SECURITY_POLICY_CONFIGURE} 一行<b>保留、五列全 DENY</b>：
 * 权限点与 {@link SeparationOfDutyValidator} 的 SECURITY 核心权限集不撤（三员分立条款未撤），
 * 撤的只是「有角色能持有它」。将来恢复角色只补一列，不必重新引入权限点。
 *
 * <p><b>事实来自 spec，不来自代码发明</b>：本类只是把 spec 4.4 表格从「●/○/△/—」翻译成
 * {@link AccessLevel}，单元格里的注脚（仅聚合 / +下载 / 需复核 / 申请 / 审批 / 只读）不改变基础
 * 级别——它们描述的是流程或形态约束，归 3.9.5 复核与 2.4.20 数据范围承载，不在这里重复判定。
 * 本类回答的只有一个问题：<b>这个角色对这项功能，默认能不能进</b>。
 *
 * <p><b>△ 的默认拒绝</b>（读法第 2 条、OI-18）：两格 PENDING（教师·紧缺查看、教师·技能点维护）
 * 在 {@link #allows(RoleCode, PermissionCode, Set)} 里默认拒绝；只有调用方显式把对应权限点
 * 放进 {@code pendingOverrides} 才放开——开关由外部配置提供，矩阵本身不内置放开值，
 * 否则「默认拒绝」就只是注释里的承诺。
 *
 * <p>三员分立的持有/执行冲突不在这里：那是 {@link SeparationOfDutyValidator} 的职责（5 个核心
 * 权限点）。本类管的是全部 21 个功能点的细粒度级别，两者互不重复。
 *
 * <p><b>为什么 D-37 之后 SYS_ADMIN 列仍然是 DENY 为主</b>（2026-12-02，别"顺手修正"）：
 * 超管的放行发生在 {@code AuthContext.requireAnyRole}，管的是**接口能不能进**；本类管的是
 * **授权动作合不合法**——谁能申请某个权限点、谁能批。两者的语义不同，硬把它们对齐会把
 * 「超管能看业务数据」升级成「超管能自己批自己的授权」，那正是 plan 7.2 说超管不该有的
 * 新提权路径。所以本类保持 spec 4.4 原样，{@code GRANT_APPROVE} 对 SYS_ADMIN 仍是 PENDING。
 */
public final class FunctionPermissionMatrix {

    private final Map<PermissionCode, Map<RoleCode, AccessLevel>> cells;

    public FunctionPermissionMatrix() {
        Map<PermissionCode, Map<RoleCode, AccessLevel>> table = new EnumMap<>(PermissionCode.class);
        // 每行顺序与 spec 4.4 表格逐格一致：sys / audit / leader / teacher / analyst（v3.22 删 sec 列）
        table.put(PermissionCode.DATA_IMPORT, row(DENY, DENY, DENY, DENY, WRITE));
        table.put(PermissionCode.MANUAL_ENTRY, row(DENY, DENY, DENY, DENY, WRITE));
        table.put(PermissionCode.QUALITY_CONTROL, row(DENY, DENY, DENY, DENY, WRITE));
        table.put(PermissionCode.ISSUE_LEDGER_VIEW, row(READ, READ, READ, DENY, WRITE));
        table.put(PermissionCode.POSITION_NORMALIZE, row(DENY, DENY, DENY, DENY, WRITE));
        table.put(PermissionCode.TAG_MAPPING_CONFIRM, row(DENY, DENY, DENY, DENY, WRITE));
        table.put(PermissionCode.MULTI_DIM_QUERY, row(DENY, DENY, WRITE, READ, WRITE));
        table.put(PermissionCode.INDUSTRY_DASHBOARD, row(DENY, DENY, WRITE, READ, WRITE));
        table.put(PermissionCode.SHORTAGE_VIEW, row(DENY, DENY, WRITE, PENDING, WRITE));
        table.put(PermissionCode.COURSE_MAINTAIN, row(DENY, DENY, WRITE, PENDING, DENY));
        table.put(PermissionCode.PROJECT_RESOURCE_MANAGE, row(DENY, DENY, WRITE, READ, DENY));
        table.put(PermissionCode.SUGGESTION_SUBMIT, row(DENY, DENY, DENY, WRITE, DENY));
        table.put(PermissionCode.SUGGESTION_APPROVE, row(DENY, DENY, WRITE, DENY, DENY));
        table.put(PermissionCode.GAP_ANALYSIS_VIEW, row(DENY, DENY, WRITE, READ, READ));
        table.put(PermissionCode.REPORT_GENERATE, row(DENY, DENY, READ, DENY, WRITE));
        table.put(PermissionCode.REPORT_EXPORT, row(DENY, DENY, WRITE, DENY, WRITE));
        table.put(PermissionCode.USER_ROLE_MAINTAIN, row(WRITE, DENY, DENY, DENY, DENY));
        // GRANT_APPROVE 与 SECURITY_POLICY_CONFIGURE 本期无持有者（v3.22 撤「安全管理员」列）。
        // 仍保留行：PermissionCode 是三员分立的定义来源，删行等于让 CoreDuty.SECURITY 失去落点。
        table.put(PermissionCode.GRANT_APPROVE, row(PENDING, DENY, DENY, DENY, DENY));
        table.put(PermissionCode.SECURITY_POLICY_CONFIGURE, row(DENY, DENY, DENY, DENY, DENY));
        table.put(PermissionCode.PARAM_SCHEDULE_BACKUP, row(WRITE, DENY, DENY, DENY, DENY));
        table.put(PermissionCode.AUDIT_LOG_VIEW, row(DENY, WRITE, DENY, DENY, DENY));

        if (table.size() != PermissionCode.values().length) {
            throw new IllegalStateException("权限矩阵行数与 PermissionCode 不一致：矩阵必须逐行覆盖 spec 4.4");
        }
        this.cells = Collections.unmodifiableMap(table);
    }

    // 静态别名让上表的行读起来接近 spec 原符号，减少转录看错的机会
    private static final AccessLevel DENY = AccessLevel.DENY;
    private static final AccessLevel READ = AccessLevel.READ;
    private static final AccessLevel WRITE = AccessLevel.WRITE;
    private static final AccessLevel PENDING = AccessLevel.PENDING;

    private static Map<RoleCode, AccessLevel> row(AccessLevel sys, AccessLevel audit,
                                                  AccessLevel leader, AccessLevel teacher, AccessLevel analyst) {
        Map<RoleCode, AccessLevel> cells = new EnumMap<>(RoleCode.class);
        cells.put(RoleCode.SYS_ADMIN, sys);
        cells.put(RoleCode.AUDITOR, audit);
        cells.put(RoleCode.MAJOR_LEADER, leader);
        cells.put(RoleCode.TEACHER, teacher);
        cells.put(RoleCode.DATA_ANALYST, analyst);
        return cells;
    }

    /** 查某角色对某功能点的级别；两者非空且矩阵已全覆盖，不会返回 null。 */
    public AccessLevel levelOf(RoleCode role, PermissionCode permission) {
        if (role == null || permission == null) {
            throw new IllegalArgumentException("角色与权限点不能为空");
        }
        return cells.get(permission).get(role);
    }

    /**
     * 默认是否放行：READ / WRITE 放行，DENY 拒绝，PENDING 默认拒绝（除被调用方显式放开）。
     *
     * @param pendingOverrides 显式放开的 △ 权限点集合（对应 OI-18 的配置开关）；可为空
     */
    public boolean allows(RoleCode role, PermissionCode permission, Set<PermissionCode> pendingOverrides) {
        AccessLevel level = levelOf(role, permission);
        if (level == AccessLevel.PENDING) {
            return pendingOverrides != null && pendingOverrides.contains(permission);
        }
        return level.allowsByDefault();
    }
}
