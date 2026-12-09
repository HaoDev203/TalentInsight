package com.njuit.ti.system.application;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.PasswordPolicy;
import com.njuit.ti.system.domain.SysOpLog;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.InMemorySysOpLogRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * tasks 3.9.11：本人改密（REQ-51、AC-76/77）。
 *
 * <p><b>本类的重点是「失败时库内什么都没变」</b>（AC-77）。这不是靠「抛出异常」就能证明的：
 * {@link SysUser} 是可变对象，实现只要在校验前调了 {@code changePassword}，异常照样抛得出来，
 * 而内存里、甚至库里已经是新散列。所以失败路径统一断言两件事——
 * **{@code save} 一次都没调**，以及**原对象的散列没变**。
 *
 * <p>审计留痕只断言「不含口令与散列」，不比对整串明细：明细里带时间戳，
 * 断言整串会让用例在跨秒时随机红，而它真正要守的是「别把口令写进只增不删的表」。
 */
@DisplayName("3.9.11 本人改密（REQ-51 · AC-76/77）")
class PasswordChangeServiceTest {

    /** 强度 4：与 `SystemTestFixtures` 同口径（强度 10 只让每个用例多花近 100ms，与行为无关）。 */
    private static final PasswordEncoder ENCODER = new BCryptPasswordEncoder(4);

    private static final long USER_ID = 7L;
    private static final String OLD_PASSWORD = "Passw0rd!";
    private static final String NEW_PASSWORD = "NewPassw0rd!";

    private SysUserRepository users;
    private InMemorySysOpLogRepository logRows;
    private SysUser user;
    private PasswordChangeService service;

    @BeforeEach
    void setUp() {
        users = mock(SysUserRepository.class);
        logRows = new InMemorySysOpLogRepository();
        user = new SysUser(USER_ID, "teacher01", "张老师", ENCODER.encode(OLD_PASSWORD), "计算机学院", "南京");
        when(users.findById(USER_ID)).thenReturn(Optional.of(user));
        service = new PasswordChangeService(users, ENCODER, new OpLogService(logRows));
    }

    @Test
    @DisplayName("成功：写入新散列 + pwd_updated_at，旧口令不再匹配（AC-76）")
    void successWritesNewHashAndTimestamp() {
        service.change(USER_ID, OLD_PASSWORD, NEW_PASSWORD, "trace-0001");

        assertThat(ENCODER.matches(NEW_PASSWORD, user.passwordHash())).isTrue();
        assertThat(ENCODER.matches(OLD_PASSWORD, user.passwordHash())).isFalse();
        assertThat(user.passwordHash()).hasSize(60).startsWith("$2");
        assertThat(user.pwdUpdatedAt()).isNotNull();
        verify(users).save(user);
    }

    @Test
    @DisplayName("成功：审计记一条「修改密码」，明细既无口令也无散列")
    void successLeavesAuditWithoutSecrets() {
        service.change(USER_ID, OLD_PASSWORD, NEW_PASSWORD, "trace-0001");

        List<SysOpLog> rows = logRows.findRecent(10);
        assertThat(rows).hasSize(1);
        SysOpLog row = rows.get(0);
        assertThat(row.action()).isEqualTo(PasswordChangeService.ACTION);
        assertThat(row.bizType()).isEqualTo(PasswordChangeService.BIZ_TYPE);
        assertThat(row.bizId()).isEqualTo(String.valueOf(USER_ID));
        assertThat(row.username()).isEqualTo("teacher01");
        assertThat(row.traceId()).isEqualTo("trace-0001");
        // 审计表只增不删、留存 6 个月：口令或散列一旦写进去就是永久泄漏
        assertThat(row.detailJson())
                .doesNotContain(NEW_PASSWORD)
                .doesNotContain(OLD_PASSWORD)
                .doesNotContain(user.passwordHash());
    }

    @Test
    @DisplayName("原密码错：40001 + 「原密码错误」，且一字未改（AC-77 ①）")
    void wrongOldPasswordChangesNothing() {
        assertThatThrownBy(() -> service.change(USER_ID, "not-my-password", NEW_PASSWORD, "t"))
                .isInstanceOf(BusinessException.class)
                .hasMessage(PasswordChangeService.OLD_PASSWORD_WRONG);

        assertThat(ENCODER.matches(OLD_PASSWORD, user.passwordHash())).isTrue();
        assertThat(user.pwdUpdatedAt()).isNull();
        verify(users, never()).save(any());
        assertThat(logRows.size()).isZero();
    }

    @Test
    @DisplayName("原密码为空：40001 + 「原密码必填」，与「原密码不对」分开说（AC-77）")
    void blankOldPasswordIsToldApart() {
        assertThatThrownBy(() -> service.change(USER_ID, "", NEW_PASSWORD, "t"))
                .isInstanceOf(BusinessException.class)
                .hasMessage(PasswordChangeService.OLD_PASSWORD_REQUIRED);

        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("新口令 7 位 / 65 位：40001 + 长度区间，且不落库（AC-77 ②）")
    void newPasswordLengthIsEnforced() {
        assertThatThrownBy(() -> service.change(USER_ID, OLD_PASSWORD, "1234567", "t"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("新口令长度需在 8~64 之间");

        assertThatThrownBy(() -> service.change(USER_ID, OLD_PASSWORD, "x".repeat(65), "t"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("新口令长度需在 8~64 之间");

        // 边界值必须能过：8 与 64 是「允许」，不是「拒绝」
        service.change(USER_ID, OLD_PASSWORD, "x".repeat(PasswordPolicy.MIN_LENGTH), "t");
        assertThat(ENCODER.matches("x".repeat(PasswordPolicy.MIN_LENGTH), user.passwordHash())).isTrue();
    }

    @Test
    @DisplayName("新口令为空：40001 + 「新口令必填」，不改库（AC-77 ③）")
    void blankNewPasswordIsRejected() {
        assertThatThrownBy(() -> service.change(USER_ID, OLD_PASSWORD, "   ", "t"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("新口令必填");

        assertThat(ENCODER.matches(OLD_PASSWORD, user.passwordHash())).isTrue();
        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("判定顺序：原密码错 + 新口令也不合规 → 先报原密码（REQ-51「须先校验原密码」）")
    void oldPasswordIsCheckedBeforeNewPolicy() {
        assertThatThrownBy(() -> service.change(USER_ID, "wrong", "123", "t"))
                .hasMessage(PasswordChangeService.OLD_PASSWORD_WRONG);
    }

    @Test
    @DisplayName("账号不存在：40401，不报成参数错")
    void unknownUserIsNotFound() {
        when(users.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.change(USER_ID, OLD_PASSWORD, NEW_PASSWORD, "t"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("改密不碰角色：只写账号一行，不动 sys_user_role")
    void rolesAreUntouched() {
        service.change(USER_ID, OLD_PASSWORD, NEW_PASSWORD, "t");

        verify(users, never()).replaceRoles(anyLong(), any());
        verify(users, never()).saveWithRoles(any(), any());
    }
}
