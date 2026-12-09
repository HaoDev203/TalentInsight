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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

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

    /**
     * 事务管理器替身：**Phase 4 的 Controller 测试不连库**。
     *
     * <p>为什么需要它：`PasswordChangeService.change` 带 `@Transactional`（改密与审计留痕要么一起成、
     * 要么一起不成）。Spring 一看到 `@Transactional` 就要一个 `TransactionManager`，而 Boot 的
     * 自动配置会给出 `DataSourceTransactionManager`——它一开事务就去拿 JDBC 连接，测试环境没有库，
     * 表现为 `CannotCreateTransactionException: Could not open JDBC Connection`，**HTTP 500**，
     * 看起来像接口写坏了。
     *
     * <p>这里提供一个「拿到事务就返回空状态、提交回滚都不做事」的实现：自动配置因
     * `@ConditionalOnMissingBean` 让位，测试因此不碰数据库。**代价显式登记**：本替身不验证
     * 真实事务语义（回滚是否真的发生），那属 5.8 的集成回归；4.1.5 验的是端点契约。
     */
    @Bean
    public PlatformTransactionManager transactionManager() {
        return new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
                // 无资源可提交
            }

            @Override
            public void rollback(TransactionStatus status) {
                // 无资源可回滚
            }
        };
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
    public InMemoryReviewTaskRepository reviewTaskRepository() {
        return new InMemoryReviewTaskRepository();
    }

    // 三个应用服务（UserService / UserRoleService / OpLogService）不在这里 new 了：
    // tasks 5.1.6 给它们加了 @Service，生产容器已注册。测试里再 @Bean 一份会同名冲突
    // （spring.main.allow-bean-definition-overriding 默认关）。它们依赖的端口仍由上面三个
    // 内存替身提供——生产适配器带 @Profile("!test")，测试用 @ActiveProfiles("test") 排除，
    // 因此按接口注入时只有内存替身一个候选，不会出现 P-63 那种「被 primary 抢走」。
}

