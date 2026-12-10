package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.SeparationOfDutyValidator;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.InMemoryReviewTaskRepository;
import com.njuit.ti.system.domain.repository.InMemorySysUserRepository;
import com.njuit.ti.system.domain.repository.ReviewTaskRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.9.3：授权审批两步生效（SCN-09、REQ-34、AC-41、BI-07、plan 7.2）。
 *
 * <p>系统管理员提交申请 → 安全管理员二级审批 → 才写入角色（生效）。申请与生效分离（plan 3.7）：
 * 未审批前系统里查不到新角色（正反两向断言）；审批后角色才落到账号上。自审被拒（40301），
 * 冲突授权（三员分立）在提交时就点名违反项，不等到审批后才炸。
 */
@DisplayName("3.9.3 授权审批服务（REQ-34 · AC-41）")
class PermissionApprovalServiceTest {

    private static final String HASH = "$2a$10$" + "a".repeat(53);

    private final SysUserRepository users = new InMemorySysUserRepository();
    private final ReviewTaskRepository approvals = new InMemoryReviewTaskRepository();
    private final PermissionApprovalService service = new PermissionApprovalService(
            users, approvals, new SeparationOfDutyValidator());

    @Test
    @DisplayName("两步生效：未审批前角色不生效，二级审批后才写入（AC-41）")
    void approvalRequiredBeforeEffect() {
        long target = user("target01").id();
        long sysAdmin = user("sysadmin").id();
        long secAdmin = user("secadmin").id();

        long requestId = service.apply(sysAdmin, target, EnumSet.of(RoleCode.DATA_ANALYST),
                "授予数据分析员角色");

        // 反向：审批前账号没有这个角色
        assertThat(users.findRoles(target)).doesNotContain(RoleCode.DATA_ANALYST);
        service.approve(requestId, secAdmin);
        // 正向：审批后才生效
        assertThat(users.findRoles(target)).contains(RoleCode.DATA_ANALYST);
    }

    @Test
    @DisplayName("自审被拒 40301，且权限不生效")
    void selfApprovalRejected() {
        long target = user("target02").id();
        long applicant = user("applicant02").id();
        long requestId = service.apply(applicant, target, EnumSet.of(RoleCode.DATA_ANALYST), "申请");

        assertThatThrownBy(() -> service.approve(requestId, applicant))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
        assertThat(users.findRoles(target)).doesNotContain(RoleCode.DATA_ANALYST);
    }

    @Test
    @DisplayName("冲突授权在提交时被拒，消息点名违反的约束码（BI-07）")
    void conflictRejectedWithConstraintCode() {
        long target = user("target03").id();
        long applicant = user("applicant03").id();
        // 让目标账号已有系统管理员核心权限，再申请审计员核心权限 → 持有冲突
        // （v3.22 删「安全管理员」后，SYS × SECURITY 的 SOF-HOLD-01 已无法构造；
        //  剩下可构造的两两组合只有 SYS × AUDIT = SOF-HOLD-02 与 SECURITY × AUDIT = SOF-HOLD-03，
        //  后者同样不可达。断言改 02。）
        users.replaceRoles(target, EnumSet.of(RoleCode.SYS_ADMIN));

        assertThatThrownBy(() -> service.apply(applicant, target, EnumSet.of(RoleCode.AUDITOR), "越权申请"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("SOF-HOLD-02");
    }

    @Test
    @DisplayName("重复审批被拒 40901（终态不可改判）")
    void doubleApprovalRejected() {
        long target = user("target04").id();
        long applicant = user("applicant04").id();
        long secAdmin = user("secadmin04").id();
        long requestId = service.apply(applicant, target, EnumSet.of(RoleCode.DATA_ANALYST), "申请");
        service.approve(requestId, secAdmin);

        assertThatThrownBy(() -> service.approve(requestId, secAdmin))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
    }

    @Test
    @DisplayName("审批记录留痕：审批人与时间非空（AC-41）")
    void approvalTrail() {
        long target = user("target05").id();
        long applicant = user("applicant05").id();
        long secAdmin = user("secadmin05").id();
        long requestId = service.apply(applicant, target, EnumSet.of(RoleCode.DATA_ANALYST), "申请");

        var result = service.approve(requestId, secAdmin);

        assertThat(result.approverId()).isEqualTo(secAdmin);
        assertThat(result.approvedAt()).isNotNull();
        assertThat(result.status().code()).isEqualTo("已通过");
    }

    private SysUser user(String username) {
        return users.save(new SysUser(null, username, username, HASH, null, null));
    }
}
