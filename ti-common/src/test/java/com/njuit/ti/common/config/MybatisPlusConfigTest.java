package com.njuit.ti.common.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.njuit.ti.common.web.PageQuery;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * tasks 1.2.9：分页插件与时间字段自动填充（plan 4.2）。
 *
 * <p><b>范围声明：</b>本用例只证明「可离线证明」的部分——插件装配与填充逻辑。
 * 判据里的「插入后两字段非空、删除为逻辑删」需要真实表，由
 * {@code ti-arch-test} 的 {@code MybatisPlusLogicDeleteTest} 连真实 MySQL 证明（tasks 1.2.9），
 * 此处不假装已通过。
 */
@DisplayName("1.2.9 MyBatis-Plus 配置")
class MybatisPlusConfigTest {

    private final MybatisPlusConfig config = new MybatisPlusConfig();

    @Test
    @DisplayName("填充契约的字段名固定为 createdAt/updatedAt，与库列 created_at/updated_at 同源")
    void fillContractUsesAuditColumnNames() {
        // 这条看着像废话，防的是「某次重命名把常量改回 createTime」——那会让全部实体的
        // 自动填充静默失效（hasSetter 返回 false 且不抛异常），而且 DDL 的默认值会把它盖住
        assertThat(MybatisPlusConfig.CREATED_AT).isEqualTo("createdAt");
        assertThat(MybatisPlusConfig.UPDATED_AT).isEqualTo("updatedAt");
    }

    @Test
    @DisplayName("分页插件为 MySQL 方言，且单页上限与 PageQuery 保持一致（200）")
    void registersMysqlPaginationWithSameLimitAsPageQuery() {
        MybatisPlusInterceptor interceptor = config.mybatisPlusInterceptor();
        List<InnerInterceptor> inner = interceptor.getInterceptors();

        assertThat(inner).hasSize(1);
        PaginationInnerInterceptor pagination = (PaginationInnerInterceptor) inner.get(0);
        assertThat(pagination.getDbType()).isEqualTo(DbType.MYSQL);
        // 两处上限必须同源：只靠 PageQuery 校验的话，任何绕过 PageQuery 的调用都能拉全表
        assertThat(pagination.getMaxLimit()).isEqualTo((long) PageQuery.MAX_SIZE);
    }

    @Test
    @DisplayName("插入时 createdAt 与 updatedAt 同时填充，且不覆盖已有值")
    void fillsBothTimestampsOnInsert() {
        PostEntity entity = new PostEntity();
        MetaObject metaObject = SystemMetaObject.forObject(entity);
        LocalDateTime preset = LocalDateTime.of(2026, 11, 1, 8, 0);

        config.tiMetaObjectHandler().insertFill(metaObject);
        assertThat(entity.createdAt).isNotNull();
        assertThat(entity.updatedAt).isNotNull();

        PostEntity withPreset = new PostEntity();
        withPreset.createdAt = preset;
        config.tiMetaObjectHandler().insertFill(SystemMetaObject.forObject(withPreset));
        assertThat(withPreset.createdAt).as("已有值不得被覆盖（补偿导入会带原始采集时间）").isEqualTo(preset);
    }

    @Test
    @DisplayName("更新时只刷新 updatedAt，不动 createdAt")
    void refreshesOnlyUpdatedAt() {
        LocalDateTime created = LocalDateTime.of(2026, 11, 1, 8, 0);
        PostEntity entity = new PostEntity();
        entity.createdAt = created;
        entity.updatedAt = created;

        config.tiMetaObjectHandler().updateFill(SystemMetaObject.forObject(entity));

        assertThat(entity.createdAt).isEqualTo(created);
        assertThat(entity.updatedAt).isAfter(created);
    }

    /** 只为验证填充逻辑的最小实体，无业务语义（真实实体在 1.3 建库后由 5.1.x 落地）。 */
    static class PostEntity {
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        public LocalDateTime getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(LocalDateTime createdAt) {
            this.createdAt = createdAt;
        }

        public LocalDateTime getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(LocalDateTime updatedAt) {
            this.updatedAt = updatedAt;
        }
    }
}
