package com.njuit.ti.arch.probe;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 验证用实体：映射 V1 的真实表 {@code std_position}（tasks 1.2.9）。
 *
 * <p><b>为什么是 std_position 而不是 collection 自己的 job_post</b>：
 * {@code job_post.job_title_id} 挂着 {@code fk_post_06} 指向 {@code job_title}，而
 * {@code job_title.enterprise_id} 又指向 {@code ent_enterprise}——用 job_post 就得先造两层父行。
 * {@code std_position} 是外键依赖树的根：只被别人引用，自己不引用任何表，插它不需要前置数据。
 * <b>本用例要证明的是逻辑删除与时间填充这两个框架行为，不是外键</b>，所以选一张能把变量降到最少的表。
 *
 * <p><b>账号随之改成 ti_governance</b>：std_position 归治理域，V2 只给 {@code ti_governance}
 * 的 SELECT/INSERT/UPDATE（{@code ti_collection} 对它只有 SELECT）。这不影响结论——
 * 待验的 {@code mybatis-plus} 配置在 application-db.yml 里，与用哪个账号无关。
 *
 * <p><b>属性名与列的对应</b>：靠 {@code map-underscore-to-camel-case} 自动落到蛇形列
 * （{@code nameNorm → name_norm}），实体不写 {@code @TableField}——这同时验证了
 * application-db.yml 里那条配置确实生效：若为 false，插入会报 Unknown column。
 */
@TableName("std_position")
public class StdPositionProbe {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;
    private String nameNorm;

    /** 四值：软件研发 / 数据与 AI / 测试运维 + 其他（归一兜底类；ck_std_07，V17 起四值）。 */
    private String category;

    private String status;
    private String createdSource;

    /**
     * 由 MybatisPlusConfig 的填充器写入。
     *
     * <p><b>{@code @TableField(fill = ...)} 不是可选项</b>：MyBatis-Plus 在
     * {@code MybatisParameterHandler} 里先判 {@code TableInfo.isWithInsertFill()}，
     * 为 false 时**根本不调用** {@code MetaObjectHandler.insertFill}。也就是说填充器注册了、
     * 逻辑也对，只要实体没标 fill，就是一次静默跳过——库里由 DDL 的
     * {@code DEFAULT CURRENT_TIMESTAMP(3)} 兜住，实体上是 null，看起来一切正常。
     *
     * <p>这一条是 1.2.9 连着真库跑才暴露的：离线的 {@code MybatisPlusConfigTest} 直接调
     * {@code insertFill(metaObject)}，绕过了这个触发条件，所以它绿了也说明不了问题。
     */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    /** 插入与更新都刷新，故用 {@code INSERT_UPDATE}。 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    /**
     * 逻辑删除标志。
     *
     * <p>声明了这个属性，{@code logic-delete-field: isDeleted} 才会把本实体当逻辑删除实体。
     * 类型用 {@code Boolean} 而非 {@code boolean}：库里是 {@code TINYINT(1)}，包装类型才能区分
     * 「未设置」与「已设为 false」——插入时留 null 交给 DDL 的 DEFAULT 0，比在 Java 侧猜一个
     * 默认值更贴近事实。
     */
    private Boolean isDeleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getNameNorm() {
        return nameNorm;
    }

    public void setNameNorm(String nameNorm) {
        this.nameNorm = nameNorm;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getCreatedSource() {
        return createdSource;
    }

    public void setCreatedSource(String createdSource) {
        this.createdSource = createdSource;
    }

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

    public Boolean getIsDeleted() {
        return isDeleted;
    }

    public void setIsDeleted(Boolean isDeleted) {
        this.isDeleted = isDeleted;
    }
}
