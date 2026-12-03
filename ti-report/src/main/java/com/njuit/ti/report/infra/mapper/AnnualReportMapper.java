package com.njuit.ti.report.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.report.infra.po.AnnualReportPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * annual_report 的 Mapper（tasks 5.1.5）。
 *
 * <p>不提供「冲突即覆盖」的 upsert 方法：`uk_report_year` 上的冲突必须冒出来，
 * 由业务决定是「重新生成」还是「拒绝」。静默 upsert 会让两次并发生成悄悄合并成一份。
 */
@Mapper
public interface AnnualReportMapper extends BaseMapper<AnnualReportPO> {
}
