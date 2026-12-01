package com.njuit.ti.system.domain.repository;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.LogEventType;
import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.system.domain.ReviewTask;
import com.njuit.ti.system.domain.SysOpLog;
import com.njuit.ti.system.domain.SysRole;
import com.njuit.ti.system.domain.SysUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.5.2：系统域内存替身的契约。
 *
 * <p>四件事：登录名归一后判重、角色全量替换不留旧授权、日志只增且按时间倒序、
 * 复核留痕不因重建丢失。
 */
@DisplayName("2.5.2 系统域内存替身（登录名归一 · 授权替换 · 只增日志）")
class InMemoryRepositoryContractTest {

    /** 60 位 BCrypt 串（`SysUser` 只接受该格式，明文不可赋值）。 */
    private static final String HASH = "$2a$10$01234567890123456789012345678901234567890123456789012";

    @Nested
    @DisplayName("SysUserRepository")
    class Users {

        @Test
        @DisplayName("登录名归一后可查（大小写与首尾空白不构成两个账号）")
        void usernameIsNormalized() {
            InMemorySysUserRepository repository = new InMemorySysUserRepository();
            SysUser saved = repository.save(user("ZhangHao"));

            assertThat(repository.findByUsername("  ZHANGHAO  ")).contains(saved);
        }

        @Test
        @DisplayName("登录名重复（uk_user_name）抛 40901")
        void duplicateUsernameRejected() {
            InMemorySysUserRepository repository = new InMemorySysUserRepository();
            repository.save(user("ZhangHao"));

            assertThatThrownBy(() -> repository.save(user("zhanghao")))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("全量替换角色：取消勾选即收回，且不受调用方后续修改影响")
        void replaceRolesIsFullAndDefensive() {
            InMemorySysUserRepository repository = new InMemorySysUserRepository();
            SysUser saved = repository.save(user("ZhangHao"));
            Set<RoleCode> first = new LinkedHashSet<>(Set.of(RoleCode.TEACHER, RoleCode.AUDITOR));
            repository.replaceRoles(saved.id(), first);

            first.add(RoleCode.SYS_ADMIN);
            assertThat(repository.findRoles(saved.id())).containsExactlyInAnyOrder(
                    RoleCode.TEACHER, RoleCode.AUDITOR);

            repository.replaceRoles(saved.id(), Set.of(RoleCode.TEACHER));
            assertThat(repository.findRoles(saved.id())).containsExactly(RoleCode.TEACHER);
        }

        @Test
        @DisplayName("角色为空是编程错误（账号至少一个角色）")
        void emptyRolesRejected() {
            InMemorySysUserRepository repository = new InMemorySysUserRepository();
            SysUser saved = repository.save(user("ZhangHao"));

            assertThatThrownBy(() -> repository.replaceRoles(saved.id(), Set.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("SysRoleRepository")
    class Roles {

        @Test
        @DisplayName("六角色码唯一（uk_role_code），重复插入抛 40901")
        void duplicateCodeRejected() {
            InMemorySysRoleRepository repository = new InMemorySysRoleRepository();
            repository.insert(role(RoleCode.TEACHER));

            assertThatThrownBy(() -> repository.insert(role(RoleCode.TEACHER)))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("数据范围从角色行读，不在代码里写死")
        void dataScopeComesFromRow() {
            InMemorySysRoleRepository repository = new InMemorySysRoleRepository();
            repository.insert(role(RoleCode.TEACHER));

            assertThat(repository.findByCode(RoleCode.TEACHER).orElseThrow().dataScope())
                    .isEqualTo(DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE);
        }
    }

    @Nested
    @DisplayName("SysOpLogRepository")
    class OpLogs {

        @Test
        @DisplayName("只增：追加后可查，条数递增")
        void appendOnly() {
            InMemorySysOpLogRepository repository = new InMemorySysOpLogRepository();
            repository.append(log(LogEventType.LOGIN, LogResult.SUCCESS, LocalDateTime.of(2026, 11, 30, 9, 0)));
            repository.append(log(LogEventType.LOGIN, LogResult.FAILURE, LocalDateTime.of(2026, 11, 30, 9, 5)));

            assertThat(repository.size()).isEqualTo(2);
            assertThat(repository.findRecent(10)).hasSize(2);
        }

        @Test
        @DisplayName("最近 N 条按发生时间倒序（与真库 ORDER BY 一致）")
        void recentIsOrderedDesc() {
            InMemorySysOpLogRepository repository = new InMemorySysOpLogRepository();
            repository.append(log(LogEventType.LOGIN, LogResult.SUCCESS, LocalDateTime.of(2026, 11, 30, 9, 0)));
            repository.append(log(LogEventType.BIZ_OPERATION, LogResult.SUCCESS, LocalDateTime.of(2026, 11, 30, 10, 0)));

            assertThat(repository.findRecent(1).get(0).eventType()).isEqualTo(LogEventType.BIZ_OPERATION);
        }
    }

    @Nested
    @DisplayName("ReviewTaskRepository")
    class Reviews {

        @Test
        @DisplayName("复核后留痕：申请人与复核人同时保留")
        void approvalKeepsBothOperators() {
            InMemoryReviewTaskRepository repository = new InMemoryReviewTaskRepository();
            ReviewTask saved = repository.save(review());

            saved.approve(99L);
            repository.save(saved);

            ReviewTask reloaded = repository.findById(saved.id()).orElseThrow();
            assertThat(reloaded.applicantId()).isEqualTo(7L);
            assertThat(reloaded.approverId()).isEqualTo(99L);
            assertThat(reloaded.approvedAt()).isNotNull();
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static SysUser user(String username) {
        return new SysUser(null, username, "张浩", HASH, "软件工程", "南京");
    }

    private static SysRole role(RoleCode code) {
        return new SysRole(null, code, code.displayName(), RoleClass.BUSINESS,
                DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE);
    }

    private static SysOpLog log(LogEventType type, LogResult result, LocalDateTime at) {
        // 登录类事件不得带业务对象（CK-81）；业务操作必须带 bizType + bizId
        boolean login = type == LogEventType.LOGIN || type == LogEventType.LOGOUT;
        return new SysOpLog(null, type, 1L, "zhanghao", login ? "登录" : "确认归一",
                login ? null : "治理", login ? null : "JOB_TITLE", login ? null : "1",
                null, "127.0.0.1", "JUnit", "trace-1", result, at);
    }

    private static ReviewTask review() {
        return new ReviewTask(null, ApprovalBizType.ROLE_GRANT, "1", "{\"role\":\"TEACHER\"}",
                7L, LocalDateTime.of(2026, 11, 30, 9, 0));
    }
}
