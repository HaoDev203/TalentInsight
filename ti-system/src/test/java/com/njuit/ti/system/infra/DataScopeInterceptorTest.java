package com.njuit.ti.system.infra;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.security.AuthContextHolder;
import com.njuit.ti.common.web.ErrorCode;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 5.2.3 / 5.2.4 精简验证：抓<b>实际改写后的 SQL</b> 断言条件存在（判据明确禁止只看结果集）。
 * 不连库——用真实 {@link BoundSql} + mock {@link Invocation}，断言 SQL 文本本身。
 */
@DisplayName("5.2.3/5.2.4 数据范围拦截器（AC-13 · BI-08）")
class DataScopeInterceptorTest {

    private final DataScopeInterceptor interceptor = new DataScopeInterceptor();

    @AfterEach
    void clean() {
        AuthContextHolder.clear();
    }

    /** 走一次真实的 intercept，返回改写后 BoundSql 里的 SQL。 */
    private String interceptSql(String sql, AuthContext context) throws Throwable {
        AuthContextHolder.set(context);
        MyBatisConfiguration cfg = new MyBatisConfiguration();
        BoundSql boundSql = new BoundSql(cfg, sql, Collections.<ParameterMapping>emptyList(), new Object());
        StatementHandler handler = mock(StatementHandler.class);
        when(handler.getBoundSql()).thenReturn(boundSql);
        Invocation invocation = mock(Invocation.class);
        when(invocation.getTarget()).thenReturn(handler);
        when(invocation.proceed()).thenReturn(null);
        interceptor.intercept(invocation);
        return boundSql.getSql();
    }

    // MyBatis 的 Configuration 是具体类，BoundSql 构造需要它；单独别名只为可读性
    private static class MyBatisConfiguration extends Configuration {
    }

    @Test
    @DisplayName("教师明细查询：SQL 被注入 is_internal = 1")
    void teacherDetailSqlInjected() throws Throwable {
        String rewritten = interceptSql(
                "SELECT * FROM ent_enterprise WHERE city = '南京'",
                new AuthContext(1L, Set.of(RoleCode.TEACHER),
                        DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE));
        assertThat(rewritten).contains("is_internal = 1");
        assertThat(rewritten).contains("city = '南京'");
    }

    @Test
    @DisplayName("教师聚合查询：不注入条件；sys_* 表不含该列，也不注入")
    void aggregateAndSysTablesNotInjected() throws Throwable {
        AuthContext teacher = new AuthContext(1L, Set.of(RoleCode.TEACHER),
                DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE);
        String aggregate = "SELECT city, COUNT(*) FROM ent_enterprise GROUP BY city";
        assertThat(interceptSql(aggregate, teacher)).isEqualTo(aggregate);
        String sysQuery = "SELECT * FROM sys_user WHERE username = 'admin'";
        assertThat(interceptSql(sysQuery, teacher)).isEqualTo(sysQuery);
    }

    @Test
    @DisplayName("审计员只读：写操作被拒 40301；非教师/无上下文不受影响")
    void auditorReadOnlyAndOthersUnaffected() throws Throwable {
        AuthContext auditor = new AuthContext(3L, Set.of(RoleCode.AUDITOR), DataScope.LOG_READONLY);
        assertThatThrownBy(() -> interceptSql("DELETE FROM sys_user WHERE id = 1", auditor))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.NO_PERMISSION));

        String sql = "SELECT * FROM ent_enterprise WHERE city = '南京'";
        assertThat(interceptSql(sql, new AuthContext(2L, Set.of(RoleCode.DATA_ANALYST), DataScope.ALL)))
                .isEqualTo(sql);
        AuthContextHolder.clear();
        assertThat(interceptSql(sql, null)).isEqualTo(sql);
    }
}
