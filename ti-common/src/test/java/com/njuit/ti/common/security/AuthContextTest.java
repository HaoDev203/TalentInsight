package com.njuit.ti.common.security;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P-16 补件：`AuthContext`（当前用户 + 数据范围，由 JWT Claims 解析；plan 2.6、7.1、7.3）。
 *
 * <p>为什么需要这个类型：plan 7.1/7.3 要求「数据范围只从 {@code AuthContext} 取（BI-08）」，
 * 而 1.2 公共能力只落了 {@code JwtUtils} 与 {@code JwtProperties}，2.4.19/2.4.20 无类型可用。
 *
 * <p>三条不变量：
 * <ol>
 *   <li>**数据范围以令牌里的 `dataScope` 为准**（登录时按角色折算出的单值），本类不重新推算
 *       「角色 → 范围」——那属登录侧，写两处必然漂移（BI-11 的同款道理）；</li>
 *   <li>**刷新令牌不能当访问令牌用**：它只带 userId、不带角色与数据范围，解析即拒，不能降级成匿名用户；</li>
 *   <li>**未知角色/未知范围一律显式失败**，不静默丢弃——丢一个角色会让「本来该拒的」变成「放行」，
 *       丢一个范围会让 BI-08 直接失效。</li>
 * </ol>
 */
@DisplayName("P-16 AuthContext（当前用户 + 数据范围）")
class AuthContextTest {

    private static final String SECRET = "ti-dev-only-secret-key-please-override-32";

    @Test
    @DisplayName("访问令牌解析出 userId / 角色 / 数据范围三项")
    void parsesAccessToken() {
        Claims claims = accessClaims(1001L, List.of("TEACHER"), DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code());

        AuthContext context = AuthContext.fromClaims(claims);

        assertThat(context.userId()).isEqualTo(1001L);
        assertThat(context.roles()).containsExactly(RoleCode.TEACHER);
        assertThat(context.dataScope()).isEqualTo(DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE);
    }

    @Test
    @DisplayName("多角色令牌解析为角色集合")
    void parsesMultipleRoles() {
        Claims claims = accessClaims(1002L, List.of("MAJOR_LEADER", "TEACHER"), DataScope.SCHOOL_AND_REGION.code());

        AuthContext context = AuthContext.fromClaims(claims);

        assertThat(context.roles()).containsExactlyInAnyOrder(RoleCode.MAJOR_LEADER, RoleCode.TEACHER);
    }

    @Test
    @DisplayName("刷新令牌缺角色与数据范围 → 拒绝，不降级为匿名用户")
    void refreshTokenIsRejected() {
        JwtUtils jwt = new JwtUtils(props());
        Claims claims = jwt.parse(jwt.issueRefreshToken(1001L));

        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromClaims(claims))
                .satisfies(e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));
    }

    @Test
    @DisplayName("令牌含未知角色码 → 拒绝（不静默丢弃角色）")
    void unknownRoleIsRejected() {
        Claims claims = accessClaims(1003L, List.of("TEACHER", "NOT_A_ROLE"), DataScope.ALL.code());

        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromClaims(claims))
                .satisfies(e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));
    }

    @Test
    @DisplayName("令牌含未知数据范围 → 拒绝（不落到默认全量）")
    void unknownDataScopeIsRejected() {
        Claims claims = accessClaims(1004L, List.of("TEACHER"), "INTERNAL");

        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromClaims(claims))
                .satisfies(e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));
    }

    @Test
    @DisplayName("Claims 为 null → IAE（编程错误，不是业务失败）")
    void nullClaimsRejected() {
        assertThatThrownBy(() -> AuthContext.fromClaims(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("构造器拒绝非法标识、空角色与缺数据范围")
    void constructorValidates() {
        assertThatThrownBy(() -> new AuthContext(0L, Set.of(RoleCode.TEACHER), DataScope.ALL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthContext(1L, Set.of(), DataScope.ALL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthContext(1L, null, DataScope.ALL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthContext(1L, Set.of(RoleCode.TEACHER), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("角色集合不可变：外部修改抛异常")
    void rolesAreImmutable() {
        AuthContext context = AuthContext.fromClaims(
                accessClaims(1005L, List.of("TEACHER"), DataScope.ALL.code()));

        assertThatThrownBy(() -> context.roles().add(RoleCode.SYS_ADMIN))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("hasRole 正反两向")
    void hasRole() {
        AuthContext context = AuthContext.fromClaims(
                accessClaims(1006L, List.of("AUDITOR"), DataScope.LOG_READONLY.code()));

        assertThat(context.hasRole(RoleCode.AUDITOR)).isTrue();
        assertThat(context.hasRole(RoleCode.TEACHER)).isFalse();
    }

    @Test
    @DisplayName("超管短路：SYS_ADMIN 通过任意角色闸门（spec v2.5 / D-37）")
    void superAdminBypassesAnyRoleGate() {
        AuthContext admin = AuthContext.fromClaims(
                accessClaims(1001L, List.of("SYS_ADMIN"), DataScope.ALL.code()));

        assertThat(admin.isSuperAdmin()).isTrue();
        // 三个「只给单人/单域」的闸门都放行，且不抛异常
        admin.requireAnyRole(RoleCode.DATA_ANALYST);
        admin.requireAnyRole(RoleCode.AUDITOR);
        admin.requireAnyRole(RoleCode.TEACHER, RoleCode.MAJOR_LEADER);
    }

    @Test
    @DisplayName("超管不豁免数据范围：仍取令牌里的 dataScope，不因身份改成「全部」")
    void superAdminDoesNotOverrideDataScope() {
        // 若实现把超管短路写进了范围解析，这里会变成 ALL——那就是顺手绕过 BI-08
        AuthContext admin = AuthContext.fromHeaders("1001", "SYS_ADMIN",
                DataScope.LOG_READONLY.name());

        assertThat(admin.isSuperAdmin()).isTrue();
        assertThat(admin.dataScope()).isEqualTo(DataScope.LOG_READONLY);
    }

    @Test
    @DisplayName("非超管仍被闸门拒绝：40301，文案列出白名单（D-37 未扩大其他角色）")
    void nonSuperAdminStillRejected() {
        AuthContext teacher = AuthContext.fromClaims(
                accessClaims(1007L, List.of("TEACHER"),
                        DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code()));

        assertThat(teacher.isSuperAdmin()).isFalse();
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> teacher.requireAnyRole(RoleCode.DATA_ANALYST, RoleCode.AUDITOR))
                .satisfies(ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION);
                    assertThat(ex.getMessage()).contains("DATA_ANALYST", "AUDITOR");
                });
    }

    @Test
    @DisplayName("身份头解析：逗号分隔的角色串与令牌 claim 同义（4.1.1 / 4.1.3）")
    void parsesFromHeaders() {
        AuthContext context = AuthContext.fromHeaders("1007", "TEACHER, MAJOR_LEADER",
                DataScope.SCHOOL_AND_REGION.name());

        assertThat(context.userId()).isEqualTo(1007L);
        assertThat(context.roles()).containsExactlyInAnyOrder(RoleCode.TEACHER, RoleCode.MAJOR_LEADER);
        assertThat(context.dataScope()).isEqualTo(DataScope.SCHOOL_AND_REGION);
    }

    @Test
    @DisplayName("身份头缺失：40301，且文案指向「网关未注入」而不是「令牌」")
    void rejectsMissingHeadersWithGatewayHint() {
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromHeaders(null, "TEACHER", DataScope.ALL.name()))
                .satisfies(ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION);
                    assertThat(ex.getMessage()).contains(AuthHeaders.USER_ID);
                });

        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromHeaders("1007", null, DataScope.ALL.name()))
                .satisfies(ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));

        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromHeaders("1007", "TEACHER", " "))
                .satisfies(ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION);
                    assertThat(ex.getMessage()).contains(AuthHeaders.DATA_SCOPE);
                });
    }

    @Test
    @DisplayName("身份头传中文范围值：40301（真实链路里中文会被 Netty 换成 '?'，必须传枚举名）")
    void rejectsChineseScopeInHeaders() {
        // 2026-12-01 真机抓包：X-User-Data-Scope 传出中文时下游收到 "????+????"（hex 3f3f...）。
        // 这条用例把「头只认枚举名」钉住——若实现改回 DataScope.of(中文)，本用例会红。
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromHeaders("1007", "TEACHER",
                        DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code()))
                .satisfies(ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION);
                    assertThat(ex.getMessage()).contains("枚举名");
                });

        // 更接近线上的形态：已经被替换成问号的值
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromHeaders("1007", "TEACHER", "????+????"))
                .satisfies(ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));
    }

    @Test
    @DisplayName("身份头里的角色码不认识：40301，不降级为匿名")
    void rejectsUnknownRoleInHeaders() {
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> AuthContext.fromHeaders("1007", "TEACHER,ROOT", DataScope.ALL.name()))
                .satisfies(ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));
    }

    private static Claims accessClaims(long userId, List<String> roles, String dataScope) {
        JwtUtils jwt = new JwtUtils(props());
        return jwt.parse(jwt.issueAccessToken(userId, roles, dataScope));
    }

    private static JwtProperties props() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(SECRET);
        return properties;
    }
}
