package com.njuit.ti.governance.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.governance.infra.po.EnterprisePO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code ent_enterprise} 的 Mapper（tasks 5.1.2）。
 *
 * <p>本服务拥有 DML（V2 的 B-2 段）。
 */
@Mapper
public interface EnterpriseMapper extends BaseMapper<EnterprisePO> {
}
