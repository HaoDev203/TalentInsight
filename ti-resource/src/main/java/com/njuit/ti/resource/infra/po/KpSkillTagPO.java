package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * kp_skill_tag 的持久化对象（tasks 5.1.4、5.1.7）。
 *
 * <p><b>v4.95（`V14`）起有软删标记</b>：解除关联写成置 1，不是物理删除——运行账号对
 * 这张表只有 `SELECT / INSERT / UPDATE`（plan 4.1 规则 3、D-41 的白名单里只有
 * `sys_user_role`）。改造前这里刻意没有该字段，实现只能「只补不撤」，界面上表现为
 * 「删了标签但覆盖率没变」（tasks P-70）。
 *
 * <p><b>字段刻意叫 {@code deletedFlag}、不叫 {@code isDeleted}</b>：`mybatis-plus.global-config`
 * 配了 `logic-delete-field: isDeleted`，按**属性名**匹配，叫 `isDeleted` 会被框架接管——
 * 查询自动追加 `is_deleted = 0`（于是「恢复已解除的关联」永远看不到那行，只会去 INSERT
 * 并撞 `uk_kp_tag`）、`updateById` 把该字段从 SET 里排除（于是 patch 只剩 id，
 * 生成 `UPDATE kp_skill_tag WHERE id=?`，直接语法错误）。本表要的恰恰是「看得见软删行」，
 * 所以用列名注解把两者解耦。
 *
 * <p><b>唯一键 {@code uk_kp_tag (knowledge_point_id, skill_tag_id)} 不含 {@code is_deleted}</b>：
 * 「解除后再挂回」必须复用原行、把它置 0；插第二行会撞 1062。
 */
@TableName("kp_skill_tag")
public class KpSkillTagPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Long knowledgePointId;
    public Long skillTagId;

    /** 0 = 有效关联；1 = 已解除（软删）。查询侧手动带 `is_deleted = 0`，不交给全局逻辑删除。 */
    @TableField("is_deleted")
    public Integer deletedFlag;
}
