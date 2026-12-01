package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.application.OpLogService;
import com.njuit.ti.system.application.UserRoleService;
import com.njuit.ti.system.application.UserService;
import com.njuit.ti.system.domain.FunctionPermissionMatrix;
import com.njuit.ti.system.domain.SeparationOfDutyValidator;
import com.njuit.ti.system.domain.SysRole;
import com.njuit.ti.system.domain.repository.InMemorySysOpLogRepository;
import com.njuit.ti.system.domain.repository.InMemorySysRoleRepository;
import com.njuit.ti.system.domain.repository.InMemorySysUserRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 系统域 Controller 测试的公共装配（tasks 4.7.1~4.7.4）。
 *
 * <p><b>为什么应用服务在这里 `new`</b>：Phase 4 的端口实现（MyBatis / Feign / 文件 / LLM）都在
 * Phase 5，P-61 已明确「不在 Phase 4 补生产装配、更不用 `@MockBean` 凑上下文」。故测试用替身把
 * 服务装配起来，生产装配留到 5.1。
 *
 * <p>{@code AuthService} 例外：它带 `@Service`、由组件扫描创建，本类只补它需要的端口与编码器。
 */
@TestConfiguration
public class SystemTestFixtures {

    /** 与 `R__seed.sql` 同值的六角色（名称/类别/数据范围），供授权界面与角色清单用例使用。 */
    @Bean
    public InMemorySysRoleRepository sysRoleRepository() {
        InMemorySysRoleRepository roles = new InMemorySysRoleRepository();
        roles.insert(new SysRole(null, RoleCode.SYS_ADMIN, "系统管理员", RoleClass.SYSTEM, DataScope.ALL));
        roles.insert(new SysRole(null, RoleCode.SEC_ADMIN, "安全管理员", RoleClass.SECURITY, DataScope.ALL));
        roles.insert(new SysRole(null, RoleCode.AUDITOR, "审计员", RoleClass.AUDIT, DataScope.LOG_READONLY));
        roles.insert(new SysRole(null, RoleCode.MAJOR_LEADER, "专业负责人", RoleClass.BUSINESS,
                DataScope.SCHOOL_AND_REGION));
        roles.insert(new SysRole(null, RoleCode.TEACHER, "教师", RoleClass.BUSINESS,
                DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE));
        roles.insert(new SysRole(null, RoleCode.DATA_ANALYST, "数据分析员", RoleClass.BUSINESS,
                DataScope.GRANTED));
        return roles;
    }

    @Bean
    public InMemorySysUserRepository sysUserRepository() {
        return new InMemorySysUserRepository();
    }

    @Bean
    public InMemorySysOpLogRepository sysOpLogRepository() {
        return new InMemorySysOpLogRepository();
    }

    /** 强度 4：测试里要建多个账号，默认 10 会让每个用例多花近 100ms，且与被验证的行为无关。 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(4);
    }

    @Bean
    public FunctionPermissionMatrix functionPermissionMatrix() {
        return new FunctionPermissionMatrix();
    }

    @Bean
    public SeparationOfDutyValidator separationOfDutyValidator() {
        return new SeparationOfDutyValidator();
    }

    @Bean
    public UserService userService(InMemorySysUserRepository users, PasswordEncoder encoder) {
        return new UserService(users, encoder);
    }

    @Bean
    public UserRoleService userRoleService(InMemorySysUserRepository users,
                                           InMemorySysRoleRepository roles,
                                           FunctionPermissionMatrix matrix) {
        // 参数写具体替身类型：按接口注入会与分析域一样，将来被 primary 的实现抢走（P-63）
        return new UserRoleService(users, roles, matrix);
    }

    @Bean
    public OpLogService opLogService(InMemorySysOpLogRepository logs) {
        return new OpLogService(logs);
    }

    @Bean
    public FakeSysParamReader sysParamReader() {
        return new FakeSysParamReader();
    }
}
