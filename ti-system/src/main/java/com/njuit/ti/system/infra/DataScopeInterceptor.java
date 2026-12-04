package com.njuit.ti.system.infra;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.security.AuthContextHolder;
import com.njuit.ti.common.web.ErrorCode;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;

import java.sql.Connection;
import java.util.Locale;

/**
 * 数据范围 MyBatis 拦截器（tasks 5.2.4；plan 7.3「必须在服务端强制」、BI-08、AC-13）。
 *
 * <p>范围<b>只从 {@link AuthContextHolder} 取</b>，不接受请求参数——前端改一个参数就能绕过，
 * 是 BI-08 明令禁止的。上下文由服务侧闸门从网关注入的身份头解析后放入。
 *
 * <p>两条注入路径刻意不同：
 * <ul>
 *   <li><b>教师（校内明细+校外聚合）明细查询</b>：追加 {@code is_internal = 1}，
 *       只保留校内企业明细；</li>
 *   <li><b>聚合查询</b>：不注入（聚合本来就不含企业级明细），改由
 *       {@code FieldMaskAdvice} 在响应层剔除三类字段；</li>
 *   <li><b>审计员（日志只读）</b>：任何非 SELECT 语句直接拒绝。</li>
 * </ul>
 *
 * <p><b>只对命中「带 is_internal 列」的对象改写</b>：V2 里只有 {@code ent_enterprise} 带该列
 * （报告侧视图 {@code v_enterprise_for_report} 也带，但它随 spec v2.8 裁撤、已被 `V8` drop，
 * 故此处不再登记——登记一个不存在的名字不会报错，只会让下一个人以为它还在）；
 * {@code job_post} / {@code v_post_for_analysis} 里没有。
 * 若把后者也算进来，注入条件会让 SQL 直接报 Unknown column——这是「看起来实现了、一跑就炸」的
 * 典型静默错误。判据要的是「教师明细 SQL 被注入」，不是「所有 SQL 都被注入」。
 *
 * <p>SQL 改写逻辑抽成 {@link #rewrite(String, DataScope)} 纯函数，测试可直接抓改写后的
 * SQL 断言条件存在（5.2.3 判据要求「不只看结果集」），不必起真实库。
 */
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare",
        args = {Connection.class, Integer.class}))
public class DataScopeInterceptor implements Interceptor {

    /** 只有这些对象带 {@code is_internal} 列（V2 视图定义实测），命中才允许注入。 */
    private static final String[] DETAIL_TABLES = {
            "ent_enterprise"};

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        StatementHandler handler = (StatementHandler) invocation.getTarget();
        BoundSql boundSql = handler.getBoundSql();
        AuthContext context = AuthContextHolder.get();
        if (context != null) {
            String original = boundSql.getSql();
            if (context.dataScope() == DataScope.LOG_READONLY
                    && !original.trim().toLowerCase(Locale.ROOT).startsWith("select")) {
                throw new BusinessException(ErrorCode.NO_PERMISSION,
                        "审计员为只读角色，禁止执行写操作");
            }
            String rewritten = rewrite(original, context.dataScope());
            if (!rewritten.equals(original)) {
                MetaObject meta = SystemMetaObject.forObject(boundSql);
                meta.setValue("sql", rewritten);
            }
        }
        return invocation.proceed();
    }

    /**
     * 服务端强制的数据范围 SQL 改写。
     *
     * @return 原 SQL（不注入）或注入了 {@code is_internal = 1} 的 SQL
     */
    public static String rewrite(String sql, DataScope scope) {
        if (sql == null || scope != DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE) {
            return sql;
        }
        String lower = sql.toLowerCase(Locale.ROOT);
        // 聚合查询：不注入，字段裁剪交给 FieldMaskAdvice
        if (lower.contains("group by") || lower.contains("count(")
                || lower.contains("sum(") || lower.contains("avg(")) {
            return sql;
        }
        boolean detail = false;
        for (String table : DETAIL_TABLES) {
            if (lower.contains(table)) {
                detail = true;
                break;
            }
        }
        if (!detail || lower.contains("is_internal")) {
            return sql;
        }
        int where = lower.indexOf(" where ");
        if (where >= 0) {
            int insertAt = where + " where ".length();
            return sql.substring(0, insertAt) + "is_internal = 1 AND " + sql.substring(insertAt);
        }
        int tail = firstTail(lower);
        return sql.substring(0, tail) + " WHERE is_internal = 1" + sql.substring(tail);
    }

    private static int firstTail(String lower) {
        int end = lower.length();
        for (String keyword : new String[]{" order by ", " limit ", " for update"}) {
            int idx = lower.indexOf(keyword);
            if (idx >= 0 && idx < end) {
                end = idx;
            }
        }
        return end;
    }
}
