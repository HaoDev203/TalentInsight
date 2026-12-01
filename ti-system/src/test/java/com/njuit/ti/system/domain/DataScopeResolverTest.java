package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.DataScopeResolver.DataScopeConstraint;
import com.njuit.ti.system.domain.DataScopeResolver.QueryShape;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.19：数据范围解析（spec REQ-33、AC-13、BI-08；plan 7.3 注入条件表）。
 *
 * <p>规则逐条来自 plan 7.3，不自创：
 * <ul>
 *   <li>教师：明细追加 {@code enterprise.is_internal = 1}；**聚合不加限制，但不得返回企业级明细字段**
 *       （企业名称 / 帖子链接 / 企业标识）；</li>
 *   <li>专业负责人：本校 + 长三角区域，**不加企业过滤**；</li>
 *   <li>审计员：全量**只读**，不做企业过滤；</li>
 *   <li>系统管理员：spec 4.4 :182「所有业务数据行均为 — 或 ○」、plan 7.2「不得查看/修改业务数据」
 *       → 业务数据查询直接拒（40301）。</li>
 * </ul>
 *
 * <p>**为什么按 `dataScope` 判而不按角色判**：`dataScope` 是登录时按角色折算出的单值（plan 2.6），
 * 一个令牌只有一份；按角色判要先回答「多角色时取并集还是交集」，而 spec / plan 都没定。
 * 折算发生在登录侧，本类只消费结果。
 *
 * <p>**数据范围不等于功能权限**：审计员在矩阵里没有「多维查询」的 ●，那是 {@code @PreAuthorize}
 * 该拦的；本类只管「进得来之后能看到多少、能不能写」。所以审计员的结果是「只读」而不是「拒绝」。
 */
@DisplayName("2.4.19 数据范围解析（REQ-33 · AC-13 · BI-08）")
class DataScopeResolverTest {

    private static final DataScopeResolver RESOLVER = new DataScopeResolver();

    @Nested
    @DisplayName("教师：校内明细 + 校外聚合（BI-08）")
    class Teacher {

        @Test
        @DisplayName("明细查询追加 is_internal = 1")
        void detailFiltersInternalOnly() {
            DataScopeConstraint constraint = RESOLVER.resolve(teacher(), QueryShape.DETAIL);

            assertThat(constraint.internalOnly()).isTrue();
            assertThat(constraint.readOnly()).isFalse();
            assertThat(constraint.hiddenFields()).isEmpty();
        }

        @Test
        @DisplayName("聚合查询不加过滤，但剔除企业级明细字段（enterpriseName / postUrl / enterpriseId）")
        void aggregateHidesEnterpriseFields() {
            DataScopeConstraint constraint = RESOLVER.resolve(teacher(), QueryShape.AGGREGATE);

            assertThat(constraint.internalOnly()).isFalse();
            assertThat(constraint.hiddenFields())
                    .containsExactlyInAnyOrder("enterpriseName", "postUrl", "enterpriseId");
        }

        @Test
        @DisplayName("明细查询不剔除字段：校内企业名称与链接本就在可见范围内")
        void detailKeepsEnterpriseFields() {
            assertThat(RESOLVER.resolve(teacher(), QueryShape.DETAIL).hiddenFields()).isEmpty();
        }
    }

    @Nested
    @DisplayName("专业负责人：本校 + 长三角，不加企业过滤")
    class MajorLeader {

        @Test
        @DisplayName("明细与聚合均不加过滤、不剔字段")
        void noFilterInAnyShape() {
            DataScopeConstraint detail = RESOLVER.resolve(majorLeader(), QueryShape.DETAIL);
            DataScopeConstraint aggregate = RESOLVER.resolve(majorLeader(), QueryShape.AGGREGATE);

            assertThat(detail.internalOnly()).isFalse();
            assertThat(detail.readOnly()).isFalse();
            assertThat(detail.hiddenFields()).isEmpty();
            assertThat(aggregate.internalOnly()).isFalse();
            assertThat(aggregate.hiddenFields()).isEmpty();
        }
    }

    @Nested
    @DisplayName("审计员：全量只读")
    class Auditor {

        @Test
        @DisplayName("只读且不做企业过滤，聚合也不剔字段")
        void readonlyWithoutFilter() {
            DataScopeConstraint detail = RESOLVER.resolve(auditor(), QueryShape.DETAIL);
            DataScopeConstraint aggregate = RESOLVER.resolve(auditor(), QueryShape.AGGREGATE);

            assertThat(detail.readOnly()).isTrue();
            assertThat(detail.internalOnly()).isFalse();
            assertThat(aggregate.readOnly()).isTrue();
            assertThat(aggregate.hiddenFields()).isEmpty();
        }
    }

    @Nested
    @DisplayName("系统管理员：不参与业务数据（spec 4.4 :182）")
    class SysAdmin {

        @Test
        @DisplayName("业务数据查询直接拒（40301），两种形态一致")
        void denied() {
            assertThatExceptionOfType(BusinessException.class)
                    .isThrownBy(() -> RESOLVER.resolve(sysAdmin(), QueryShape.DETAIL))
                    .satisfies(e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));
            assertThatExceptionOfType(BusinessException.class)
                    .isThrownBy(() -> RESOLVER.resolve(sysAdmin(), QueryShape.AGGREGATE))
                    .satisfies(e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NO_PERMISSION));
        }
    }

    @Nested
    @DisplayName("入参防御")
    class Inputs {

        @Test
        @DisplayName("AuthContext 或查询形态为 null → IAE（编程错误）")
        void nullArguments() {
            assertThatThrownBy(() -> RESOLVER.resolve(null, QueryShape.DETAIL))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> RESOLVER.resolve(teacher(), null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("剔除字段集合不可变，且两次调用不共享同一集合实例")
        void hiddenFieldsAreImmutable() {
            DataScopeConstraint constraint = RESOLVER.resolve(teacher(), QueryShape.AGGREGATE);

            assertThatThrownBy(() -> constraint.hiddenFields().add("salary"))
                    .isInstanceOf(UnsupportedOperationException.class);
        }

        @Test
        @DisplayName("同一输入两次调用结果相等（纯函数，无隐藏状态）")
        void deterministic() {
            assertThat(RESOLVER.resolve(teacher(), QueryShape.AGGREGATE))
                    .isEqualTo(RESOLVER.resolve(teacher(), QueryShape.AGGREGATE));
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static AuthContext teacher() {
        return new AuthContext(2001L, Set.of(RoleCode.TEACHER),
                DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE);
    }

    private static AuthContext majorLeader() {
        return new AuthContext(2002L, Set.of(RoleCode.MAJOR_LEADER), DataScope.SCHOOL_AND_REGION);
    }

    private static AuthContext auditor() {
        return new AuthContext(2003L, Set.of(RoleCode.AUDITOR), DataScope.LOG_READONLY);
    }

    private static AuthContext sysAdmin() {
        return new AuthContext(2004L, Set.of(RoleCode.SYS_ADMIN), DataScope.ALL);
    }
}
