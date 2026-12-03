package com.njuit.ti.governance.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.governance.infra.po.StandardPositionPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code std_position} 的 Mapper（tasks 5.1.2）。
 *
 * <p>本服务拥有 DML。
 */
@Mapper
public interface StandardPositionMapper extends BaseMapper<StandardPositionPO> {
}
