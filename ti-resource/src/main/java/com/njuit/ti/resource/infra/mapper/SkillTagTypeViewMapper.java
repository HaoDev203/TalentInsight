package com.njuit.ti.resource.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.resource.infra.po.SkillTagTypeViewPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 视图 {@code v_skill_tag_type_for_resource} 的只读 Mapper（tasks 5.1.4）。
 *
 * <p>视图只读：本接口只应调用 {@code selectList}，任何 insert/update 都会在数据库侧报错。
 */
@Mapper
public interface SkillTagTypeViewMapper extends BaseMapper<SkillTagTypeViewPO> {
}
