package com.njuit.ti.collection.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.collection.infra.po.ImpRowResultPO;
import org.apache.ibatis.annotations.Mapper;

/** imp_row_result 的 Mapper（tasks 5.1.1）；只继承 BaseMapper，没有 XML。 */
@Mapper
public interface ImpRowResultMapper extends BaseMapper<ImpRowResultPO> {
}
