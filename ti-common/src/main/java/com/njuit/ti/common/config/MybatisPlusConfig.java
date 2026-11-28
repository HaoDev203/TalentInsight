package com.njuit.ti.common.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.njuit.ti.common.web.PageQuery;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;

/**
 * 持久层公共配置（tasks 1.2.9、plan 4.2）。
 *
 * <p>只做三件事：分页插件、时间字段自动填充、以及把「逻辑删除」的约定写清楚。
 *
 * <p><b>⚠ 实体的时间字段必须标 {@code @TableField(fill = ...)}，否则本类形同虚设。</b>
 * MyBatis-Plus 在 {@code MybatisParameterHandler} 里先判 {@code TableInfo.isWithInsertFill()}，
 * 为 false 时根本不调用 {@link MetaObjectHandler#insertFill}。只注册 handler 而不标 fill，
 * 是一次静默跳过：库里由 DDL 的 {@code DEFAULT CURRENT_TIMESTAMP(3)} 兜住、实体上是 null，
 * 表面完全正常。这条是 1.2.9 连真库跑才暴露的——离线的单测直接调 {@code insertFill}，
 * 绕过了触发条件，所以它绿了也不算数。
 *
 * <p><b>逻辑删除不在本类里写死</b>：它靠 {@code mybatis-plus.global-config.db-config.logic-delete-field}
 * 这类全局配置生效，写在代码里会让「哪些表有 is_deleted 列」隐式依赖注解，评审时看不出来。
 * 该配置随各业务模块的 {@code application-db.yml} 落地（见该文件的 {@code mybatis-plus} 段）。
 *
 * <p><b>本类被 {@code ti-common} 以 optional 方式声明依赖</b>：业务模块自己引 starter 才生效，
 * 网关不引，所以不会被拖进 DataSource 自动配置。也因此<b>不进自动配置</b>（tasks 1.2.12），
 * 由需要数据库的模块在启动类上显式 {@code @Import(MybatisPlusConfig.class)}。
 */
@Configuration(proxyBeanMethods = false)
public class MybatisPlusConfig {

    /**
     * 审计时间字段的<b>Java 属性名</b>，不是列名。
     *
     * <p>取 {@code createdAt/updatedAt} 而非 {@code createTime/updateTime}：库里的列就叫
     * {@code created_at/updated_at}（db-design「通用审计列」，13 张表统一），属性同名后
     * 靠默认的驼峰映射直接落到列上，实体不必写 {@code @TableField}——少一层注解就少一处
     * 「注解漏了但启动不报错」的隐患。
     *
     * <p><b>命名不一致是静默失败</b>：属性若叫 {@code createTime}，{@code hasSetter("createdAt")}
     * 为 false，填充器直接跳过且不抛异常；插入时被 DDL 的 {@code DEFAULT CURRENT_TIMESTAMP(3)}
     * 兜住，表面看是好的，等到补偿导入带原始时间才暴露。
     */
    public static final String CREATED_AT = "createdAt";
    public static final String UPDATED_AT = "updatedAt";

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        // 与 PageQuery.MAX_SIZE 同源：入参校验可能被绕过（内部调用、脚本），
        // 插件这层是最后一道，防止一次查询把全表捞进内存。
        pagination.setMaxLimit((long) PageQuery.MAX_SIZE);
        // 越界页返回空列表，而不是跳回第一页——后者会让前端以为「还有数据」而无限翻页
        pagination.setOverflow(false);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }

    @Bean
    public MetaObjectHandler tiMetaObjectHandler() {
        return new TiMetaObjectHandler();
    }

    /**
     * 时间字段填充。
     *
     * <p>用 {@code getFieldValByName/setFieldValByName} 而不是 {@code strictInsertFill}：
     * 后者要求实体已注册 {@code TableInfo}（启动期扫描 {@code @TableName} 后才有），
     * 在单元测试与跨模块复用时容易踩空。字段名是本类的公开约定（{@link #CREATED_AT}/{@link #UPDATED_AT}），
     * 有 setter 才填、没有就跳过，对关联表这类无审计字段的实体也安全。
     *
     * <p>但「跳过」只发生在本方法<b>被调用之后</b>：方法本身是否被调用，取决于实体字段有没有
     * 标 {@code @TableField(fill = ...)}，见类注释的警告。
     *
     * <p>插入时 {@code createdAt} 只在为空时填充：补偿导入/历史数据回灌会带原始采集时间，
     * 用当前时间覆盖等于伪造数据来源。
     */
    static class TiMetaObjectHandler implements MetaObjectHandler {

        @Override
        public void insertFill(MetaObject metaObject) {
            LocalDateTime now = LocalDateTime.now();
            fillIfAbsent(metaObject, CREATED_AT, now);
            fillIfAbsent(metaObject, UPDATED_AT, now);
        }

        @Override
        public void updateFill(MetaObject metaObject) {
            // 更新一律刷新为当前时间；createdAt 不参与，改它等于篡改记录起点
            if (metaObject.hasSetter(UPDATED_AT)) {
                setFieldValByName(UPDATED_AT, LocalDateTime.now(), metaObject);
            }
        }

        private void fillIfAbsent(MetaObject metaObject, String field, LocalDateTime value) {
            if (metaObject.hasSetter(field) && getFieldValByName(field, metaObject) == null) {
                setFieldValByName(field, value, metaObject);
            }
        }
    }
}
