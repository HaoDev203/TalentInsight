package com.njuit.ti.governance.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.governance.infra.po.CleaningRulePO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code dq_rule} 的 Mapper（tasks 5.1.2）。
 *
 * <p>规则停用走 is_enabled，不做删除。
 */
@Mapper
public interface CleaningRuleMapper extends BaseMapper<CleaningRulePO> {
}
