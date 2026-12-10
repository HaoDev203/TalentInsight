package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.enums.ReviewState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.ReviewTask;
import com.njuit.ti.system.domain.SeparationOfDutyValidator;
import com.njuit.ti.system.domain.repository.ReviewTaskRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 授权审批两步生效（tasks 3.9.4；SCN-09、REQ-34、AC-41、BI-07、plan 7.2/3.7）。
 *
 * <p><b>申请与生效分离</b>：系统管理员提交申请（存一条 {@link ReviewTask}），安全管理员二级审批
 * 通过后才把角色写入目标账号。未审批前账号角色表纹丝不动——正反两向可验（AC-41），
 * 直接改角色表绕过审批这条路被堵死。
 *
 * <p><b>三员分立在提交时校验</b>（BI-07）：申请授予后目标账号将持有的角色集若触发持有冲突，
 * 当场拒绝并点名约束码（如 SOF-HOLD-01），不等审批后才炸。执行冲突由
 * {@link SeparationOfDutyValidator} 的同名校验承载，不在本类重写判定。
 *
 * <p>角色授予对象（谁被授权）存在 payload 里而不是单独列：本阶段用 JSON 快照承载（ReviewTask
 * 的既有字段），Phase 5 落库时按 bizType 解释 payload，不改表结构。
 */
@Service
public final class PermissionApprovalService {

    private final SysUserRepository users;
    private final ReviewTaskRepository approvals;
    private final SeparationOfDutyValidator sofValidator;

    public PermissionApprovalService(SysUserRepository users, ReviewTaskRepository approvals,
                                     SeparationOfDutyValidator sofValidator) {
        this.users = Objects.requireNonNull(users, "账号仓储不能为空");
        this.approvals = Objects.requireNonNull(approvals, "审批仓储不能为空");
        this.sofValidator = Objects.requireNonNull(sofValidator, "三员分立校验器不能为空");
    }

    /** 提交授权申请：校验冲突后落一条待复核任务，不改变目标账号角色。 */
    public long apply(long applicantId, long targetUserId, Set<RoleCode> requestedRoles, String reason) {
        if (requestedRoles == null || requestedRoles.isEmpty()) {
            throw new IllegalArgumentException("申请角色不能为空");
        }
        Set<RoleCode> afterGrant = EnumSet.noneOf(RoleCode.class);
        afterGrant.addAll(users.findRoles(targetUserId));
        afterGrant.addAll(requestedRoles);
        sofValidator.validateHolding(permissionSetOf(afterGrant));

        String payload = "targetUserId=" + targetUserId + ";roles="
                + requestedRoles.stream().map(RoleCode::code).sorted().collect(Collectors.joining(","))
                + ";reason=" + (reason == null ? "" : reason);
        ReviewTask task = new ReviewTask(null, ApprovalBizType.ROLE_GRANT, String.valueOf(targetUserId),
                payload, applicantId, LocalDateTime.now());
        return approvals.save(task).id();
    }

    /** 二级审批：通过后把申请里的角色写入目标账号，审批前不生效。 */
    public ApprovalOutcome approve(long approvalId, long approverId) {
        ReviewTask task = approvals.findById(approvalId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "授权申请不存在：%s", approvalId));
        task.approve(approverId); // 自审 40301、终态改判 40901 由聚合保证
        ReviewTask saved = approvals.save(task);

        if (saved.status() == ReviewState.APPROVED) {
            ParsedGrant grant = parsePayload(saved.payloadJson());
            users.replaceRoles(grant.targetUserId, grant.roles);
        }
        return new ApprovalOutcome(saved.id(), saved.status(), saved.approverId(), saved.approvedAt());
    }

    /**
     * roles 是权限点的近似：三员分立按角色所代表的核心权限集判定。
     *
     * <p><b>v3.22 起没有 {@code SEC_ADMIN} 分支</b>：角色已从 {@link RoleCode} 删除（spec 4.1 用户裁决），
     * 于是<b>任何角色都不再产生 {@code GRANT_APPROVE}</b>——本服务的「审批并生效」路径在本期不可达。
     * 这是刻意的结果，不是遗漏：授权审批（REQ-34）从 v2.8 起就不在范围内，端点从未实现，本类本就是
     * 留待恢复的死代码；<b>不要为了让 {@code approve()} 能跑通而给 {@code SYS_ADMIN} 补
     * {@code GRANT_APPROVE}</b>，那会让超管自己批自己的授权，正是 plan 7.2 说超管不该有的提权路径。
     * 恢复顺序：先在 {@code RoleCode} 加回角色，再在这里加回分支。
     */
    private Set<com.njuit.ti.common.enums.PermissionCode> permissionSetOf(Set<RoleCode> roles) {
        Set<com.njuit.ti.common.enums.PermissionCode> permissions = EnumSet.noneOf(com.njuit.ti.common.enums.PermissionCode.class);
        for (RoleCode role : roles) {
            switch (role) {
                case SYS_ADMIN -> {
                    permissions.add(com.njuit.ti.common.enums.PermissionCode.USER_ROLE_MAINTAIN);
                    permissions.add(com.njuit.ti.common.enums.PermissionCode.PARAM_SCHEDULE_BACKUP);
                }
                case AUDITOR -> permissions.add(com.njuit.ti.common.enums.PermissionCode.AUDIT_LOG_VIEW);
                default -> { /* 业务角色不参与三员分立 */ }
            }
        }
        return permissions;
    }

    private static ParsedGrant parsePayload(String payload) {
        // 形如 targetUserId=1;roles=DATA_ANALYST;reason=...
        String[] parts = payload.split(";", 2);
        String targetPart = parts[0];
        String rolesPart = parts.length > 1 && parts[1].startsWith("roles=")
                ? parts[1].substring(6).split(";")[0] : "";
        long targetUserId = Long.parseLong(targetPart.substring("targetUserId=".length()));
        Set<RoleCode> roles = rolesPart.isBlank() ? EnumSet.noneOf(RoleCode.class)
                : java.util.Arrays.stream(rolesPart.split(","))
                        .map(RoleCode::valueOf).collect(Collectors.toCollection(() -> EnumSet.noneOf(RoleCode.class)));
        return new ParsedGrant(targetUserId, roles);
    }

    private record ParsedGrant(long targetUserId, Set<RoleCode> roles) {
    }

    public record ApprovalOutcome(long approvalId, ReviewState status, Long approverId, LocalDateTime approvedAt) {
    }
}
