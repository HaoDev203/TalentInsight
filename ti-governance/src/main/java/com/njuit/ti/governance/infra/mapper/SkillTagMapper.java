package com.njuit.ti.governance.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.governance.infra.po.SkillTagPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code skill_tag} 的 Mapper（tasks 5.1.2）。
 *
 * <p>映射建议、确认与去重都在这一张表上。
 */
@Mapper
public interface SkillTagMapper extends BaseMapper<SkillTagPO> {
}
