package com.njuit.ti.governance.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.governance.infra.po.JobTitlePO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code job_title} 的 Mapper（tasks 5.1.2）。
 *
 * <p>待归一队列与归一确认都走它；部分索引 ix_jt_std 在 Phase 1 已建。
 */
@Mapper
public interface JobTitleMapper extends BaseMapper<JobTitlePO> {
}
