package com.njuit.ti.resource.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.resource.infra.po.CoursePO;
import org.apache.ibatis.annotations.Mapper;

/** course 的 Mapper（tasks 5.1.4）。只用 BaseMapper 的通用方法，不写 XML。 */
@Mapper
public interface CourseMapper extends BaseMapper<CoursePO> {
}
