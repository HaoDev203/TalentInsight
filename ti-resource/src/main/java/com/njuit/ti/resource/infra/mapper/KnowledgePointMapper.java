package com.njuit.ti.resource.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.resource.infra.po.KnowledgePointPO;
import org.apache.ibatis.annotations.Mapper;

/** knowledge_point 的 Mapper（tasks 5.1.4）。 */
@Mapper
public interface KnowledgePointMapper extends BaseMapper<KnowledgePointPO> {
}
