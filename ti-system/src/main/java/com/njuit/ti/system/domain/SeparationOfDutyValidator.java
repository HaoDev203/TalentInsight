package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 三员分立校验（spec 4.2 第 1 条、BI-07、REQ-34、AC-41、plan 7.2）。
 *
 * <p><b>只回答一个问题：三员的核心权限有没有跨类别。</b>业务权限点的越权（系统管理员能不能看业务数据）
 * 归 3.9.2 的功能权限校验——一个校验器判两套规则，出问题时分不清是谁放过的。
 *
 * <p><b>两类违规、两个错误码，刻意不统一：</b>
 * <ul>
 *   <li>持有冲突（同一账号同时持两类核心权限）→ {@code 40901}：授权数据本身矛盾，换个人来查也是错的；</li>
 *   <li>执行冲突（某类主体执行他类的核心权限）→ {@code 40301}：这是越权，
 *       与 2.3.18 {@code ReviewTask} 自审同码（越权不是状态冲突）。</li>
 * </ul>
 *
 * <p><b>为什么入参是权限点而不是角色类别：</b>spec 4.2 的原文是「不得同时持有三者的<b>核心权限</b>」。
 * 只按角色类别判，业务角色被误授 {@code AUDIT_LOG_VIEW} 这类情形就查不出来——而那正是最危险的授错。
 *
 * <p><b>「申请」不是权限点：</b>spec 4.4 里系统管理员在「授权审批」格是 {@code △}（读法第 1 条解释为「申请」），
 * 但 {@code △} 的图例含义是「待确认 → 实现默认拒绝」（读法第 2 条、OI-18）。两者要能同时成立，
 * 只能把「申请」当成流程动作——入口权限用系统管理员本就有的 {@code USER_ROLE_MAINTAIN}，
 * {@code GRANT_APPROVE} 单归安全管理员。这也是授权审批必须拆两步的由来（D-02）。
 *
 * <p>对应 tasks 2.4.17（红）/ 2.4.18（绿）。
 */
public final class SeparationOfDutyValidator {

    // ------------------------------------------------------------------
    // 数据：三员核心权限归属 = spec 4.4 三员列的「●」，共 5 项
    // ------------------------------------------------------------------

    /**
     * 三员各自的核心权限（spec 4.4 三员列的 {@code ●}）。
     *
     * <p>新增权限点只往这里加一项，判定逻辑一行都不用改——这是 2.4.18「新增冲突项不改代码结构」的落点。
     * 业务角色（{@code BUSINESS}）不在本枚举内：它们本就不参与三员划分。
     */
    enum CoreDuty {

        SYSTEM(RoleClass.SYSTEM, "系统管理员",
                EnumSet.of(PermissionCode.USER_ROLE_MAINTAIN,
                        PermissionCode.PARAM_SCHEDULE_BACKUP)),

        SECURITY(RoleClass.SECURITY, "安全管理员",
                EnumSet.of(PermissionCode.GRANT_APPROVE,
                        PermissionCode.SECURITY_POLICY_CONFIGURE)),

        AUDIT(RoleClass.AUDIT, "审计员",
                EnumSet.of(PermissionCode.AUDIT_LOG_VIEW));

        private final RoleClass roleClass;
        private final String roleLabel;
        private final Set<PermissionCode> permissions;

        CoreDuty(RoleClass roleClass, String roleLabel, Set<PermissionCode> permissions) {
            this.roleClass = roleClass;
            this.roleLabel = roleLabel;
            this.permissions = Collections.unmodifiableSet(permissions);
        }

        /** 该权限点是哪些「员」的核心权限；空集表示业务权限点，不归本校验器。 */
        static List<CoreDuty> ownersOf(PermissionCode permission) {
            List<CoreDuty> owners = new ArrayList<>(1);
            for (CoreDuty duty : values()) {
                if (duty.permissions.contains(permission)) {
                    owners.add(duty);
                }
            }
            return owners;
        }

        /** 角色类别 → 三员之一；{@code BUSINESS} 返回 {@code null}（不参与分立）。 */
        static CoreDuty of(RoleClass roleClass) {
            for (CoreDuty duty : values()) {
                if (duty.roleClass == roleClass) {
                    return duty;
                }
            }
            return null;
        }
    }

    /** 持有冲突的三条两两组合（BI-07「任一账号不得同时持有三者的核心权限」）。 */
    enum Constraint {

        HOLD_SYSTEM_SECURITY("SOF-HOLD-01", CoreDuty.SYSTEM, CoreDuty.SECURITY),
        HOLD_SYSTEM_AUDIT("SOF-HOLD-02", CoreDuty.SYSTEM, CoreDuty.AUDIT),
        HOLD_SECURITY_AUDIT("SOF-HOLD-03", CoreDuty.SECURITY, CoreDuty.AUDIT);

        private final String code;
        private final CoreDuty left;
        private final CoreDuty right;

        Constraint(String code, CoreDuty left, CoreDuty right) {
            this.code = code;
            this.left = left;
            this.right = right;
        }

        /** 授予后是否同时覆盖了这两类核心权限。 */
        boolean violatedBy(Set<PermissionCode> granted) {
            return holdsAny(granted, left) && holdsAny(granted, right);
        }

        private static boolean holdsAny(Set<PermissionCode> granted, CoreDuty duty) {
            for (PermissionCode permission : duty.permissions) {
                if (granted.contains(permission)) {
                    return true;
                }
            }
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 校验入口
    // ------------------------------------------------------------------

    /**
     * 持有冲突检测（不抛异常，供界面「保存前预校验」逐条展示）。
     *
     * @param afterGrant 保存授权后该账号将持有的<b>权限点全集</b>（不是增量）
     * @return 违规列表，按约束声明顺序；空列表表示合规
     */
    public List<Violation> checkHolding(Set<PermissionCode> afterGrant) {
        if (afterGrant == null) {
            throw new IllegalArgumentException("待校验的权限点集合不能为空（空集合请传 EnumSet.noneOf）");
        }
        List<Violation> violations = new ArrayList<>(3);
        for (Constraint constraint : Constraint.values()) {
            if (constraint.violatedBy(afterGrant)) {
                violations.add(new Violation(constraint.code, describeHolding(constraint, afterGrant)));
            }
        }
        return List.copyOf(violations);
    }

    /** 持有冲突强校验：任一条违反即抛 {@code 40901}，消息逐条列出约束码。 */
    public void validateHolding(Set<PermissionCode> afterGrant) {
        List<Violation> violations = checkHolding(afterGrant);
        if (!violations.isEmpty()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, join(violations));
        }
    }

    /**
     * 执行冲突检测（矩阵非 {@code ●} 即拒）。
     *
     * <p>只对 5 个核心权限点生效：业务权限点返回空列表，交 3.9.2 的功能权限校验；
     * 业务角色一律返回空，三员分立不管业务角色之间的分工。
     *
     * @param actorClass 操作者所属角色类别
     * @param action     要执行的权限点
     */
    public List<Violation> checkAction(RoleClass actorClass, PermissionCode action) {
        if (actorClass == null) {
            throw new IllegalArgumentException("操作者角色类别不能为空");
        }
        if (action == null) {
            throw new IllegalArgumentException("待判定的权限点不能为空");
        }
        CoreDuty actorDuty = CoreDuty.of(actorClass);
        if (actorDuty == null) {
            return List.of();
        }
        List<CoreDuty> owners = CoreDuty.ownersOf(action);
        if (owners.isEmpty() || owners.contains(actorDuty)) {
            return List.of();
        }
        return List.of(new Violation("SOF-ACT-" + action.code(),
                String.format("违反三员分立：%s（%s）不得执行「%s」（%s）——spec 4.4 该格非 ●，plan 7.2 明确不可做（BI-07）",
                        actorDuty.roleLabel, actorClass.code(), action.label(), action.code())));
    }

    /** 执行冲突强校验：越权即抛 {@code 40301}。 */
    public void validateAction(RoleClass actorClass, PermissionCode action) {
        List<Violation> violations = checkAction(actorClass, action);
        if (!violations.isEmpty()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, join(violations));
        }
    }

    // ------------------------------------------------------------------
    // 违规项
    // ------------------------------------------------------------------

    /**
     * 一条违规：约束码 + 可读说明。
     *
     * <p>说明里同时给中文角色名与权限点常量名——界面能直接展示，日志能直接检索，不需要二次翻译。
     */
    public static final class Violation {

        private final String constraintCode;
        private final String detail;

        Violation(String constraintCode, String detail) {
            if (constraintCode == null || constraintCode.isBlank()) {
                throw new IllegalArgumentException("约束码不能为空");
            }
            this.constraintCode = constraintCode;
            this.detail = detail;
        }

        public String constraintCode() {
            return constraintCode;
        }

        public String detail() {
            return detail;
        }

        @Override
        public String toString() {
            return constraintCode + " " + detail;
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private static String describeHolding(Constraint constraint, Set<PermissionCode> granted) {
        return String.format("违反三员分立：同时持有%s（%s）与%s（%s）的核心权限——任意两类同持即应被拒（BI-07）",
                constraint.left.roleLabel, heldWithin(granted, constraint.left),
                constraint.right.roleLabel, heldWithin(granted, constraint.right));
    }

    /** 只列该类里<b>实际持有</b>的权限点，不把该类全部权限都倒出来。 */
    private static String heldWithin(Set<PermissionCode> granted, CoreDuty duty) {
        List<String> held = new ArrayList<>(2);
        for (PermissionCode permission : duty.permissions) {
            if (granted.contains(permission)) {
                held.add(permission.code());
            }
        }
        return String.join("、", held);
    }

    private static String join(List<Violation> violations) {
        List<String> parts = new ArrayList<>(violations.size());
        for (Violation violation : violations) {
            parts.add(violation.constraintCode() + " " + violation.detail());
        }
        return String.join("；", parts);
    }
}
