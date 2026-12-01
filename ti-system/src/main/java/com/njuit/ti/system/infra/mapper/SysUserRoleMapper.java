package com.njuit.ti.system.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.system.infra.po.SysUserRolePO;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_user_role 的 Mapper（tasks 5.1.6）。
 *
 * <p>只继承 {@link BaseMapper}：本域的查询条件都简单到能由适配器用列名字符串拼，
 * 没有一条需要 XML。需要聚合 SQL 时再加 {@code @Select}，不要提前建 XML。
 */
@Mapper
public interface SysUserRoleMapper extends BaseMapper<SysUserRolePO> {
}
