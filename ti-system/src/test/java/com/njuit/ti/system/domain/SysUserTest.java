package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.enums.RoleCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.13：账号唯一、密码落 BCrypt（明文不可赋值）、**本层不校验三员分立**。
 *
 * <p>三项各管一段：① 登录名归一化（去空白 + 小写）是「唯一」在领域层的抓手——
 * {@code Admin} 与 {@code admin} 当成两个账号，唯一索引也拦不住这种重复；
 * ② 密码只接受 60 位 BCrypt 串，明文（6 位、32 位散列）会在构造期被拒；
 * ③ 三员分立整块归 2.4.17 校验器，本类**不作任何角色判断**——两个任务互相调用会成环
 * （v4.16 的 C2 订正）。
 */
@DisplayName("2.3.13 账号（sys_user · CK-69/70 · REQ-33/34 · BI-07）")
class SysUserTest {

    private static final String BCRYPT = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    @Test
    @DisplayName("登录名归一化后再比较：去空白 + 小写，避免 Admin 与 admin 并存")
    void usernameIsNormalized() {
        assertThat(user("  Admin ").username()).isEqualTo("admin");
        assertThat(user("admin").username()).isEqualTo(user("ADMIN  ").username());
        assertThatThrownBy(() -> user("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("密码只接受 60 位 BCrypt 串，明文赋值被拒")
    void passwordMustBeBcrypt() {
        assertThatThrownBy(() -> new SysUser(null, "zhang", "张浩", "123456", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SysUser(null, "zhang", "张浩", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        // 60 位但不是 BCrypt 前缀，同样拒绝（长度对得上不代表是哈希）
        assertThatThrownBy(() -> new SysUser(null, "zhang", "张浩", "x".repeat(60), null, null))
                .isInstanceOf(IllegalArgumentException.class);

        SysUser user = new SysUser(null, "zhang", "张浩", BCRYPT, "软件工程系", "南京");
        assertThat(user.passwordHash()).isEqualTo(BCRYPT);
    }

    @Test
    @DisplayName("改密只收 BCrypt 串，并记改密时间")
    void changePassword() {
        SysUser user = user("zhang");
        assertThat(user.pwdUpdatedAt()).isNull();
        assertThatThrownBy(() -> user.changePassword("newpass"))
                .isInstanceOf(IllegalArgumentException.class);
        user.changePassword(BCRYPT);
        assertThat(user.pwdUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("账号只停用不删除（日志要能指回操作人）")
    void disableInsteadOfDelete() {
        SysUser user = user("zhang");
        assertThat(user.status().code()).isEqualTo("启用");
        user.disable();
        assertThat(user.status().code()).isEqualTo("停用");
        user.enable();
        assertThat(user.status().code()).isEqualTo("启用");

        assertThat(Arrays.stream(SysUser.class.getMethods()).map(Method::getName)
                .filter(n -> n.equals("delete") || n.equals("remove")))
                .isEmpty();
    }

    @Test
    @DisplayName("本类不做角色/三员判断（该项归 2.4.17 校验器）")
    void noRoleChecksInThisLayer() {
        assertThat(Arrays.stream(SysUser.class.getMethods())
                .filter(m -> m.getDeclaringClass() == SysUser.class)
                .map(Method::getName)
                .filter(n -> n.toLowerCase().contains("role")))
                .isEmpty();
    }

    @Test
    @DisplayName("五角色（v3.22 删 SEC_ADMIN）+ 角色类别四值 + 数据范围三值域齐备（spec 4.1）")
    void rolesAndScopes() {
        assertThat(RoleCode.values()).hasSize(5);
        // RoleClass 仍是四值：三员分立条款未撤，「安全管理」类别保留但本期无角色使用
        assertThat(RoleClass.values()).hasSize(4);
        assertThat(Arrays.stream(RoleClass.values()).filter(RoleClass::isSeparationOfDuties))
                .hasSize(3);

        SysRole role = new SysRole(null, RoleCode.AUDITOR, "审计员", RoleClass.AUDIT, DataScope.LOG_READONLY);
        assertThat(role.roleClass().code()).isEqualTo("审计");
        assertThat(role.dataScope().code()).isEqualTo("日志只读");

        assertThatThrownBy(() -> new SysRole(null, RoleCode.AUDITOR, "审计员", null, DataScope.LOG_READONLY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SysRole(null, RoleCode.AUDITOR, " ", RoleClass.AUDIT, DataScope.LOG_READONLY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("权限点共 21 个（spec 4.4 矩阵行数，不是历史口径的 24）")
    void permissionPointCount() {
        assertThat(com.njuit.ti.common.enums.PermissionCode.values()).hasSize(21);
    }

    private static SysUser user(String username) {
        return new SysUser(null, username, "张浩", BCRYPT, null, null);
    }
}
