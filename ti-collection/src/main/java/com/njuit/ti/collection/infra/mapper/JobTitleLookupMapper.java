package com.njuit.ti.collection.infra.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 企业职位的查询与**最小建档**（tasks 5.1.1、P-42 裁决后的 5.1.5）。
 *
 * <p>以 `(enterprise_id, raw_name)` 定位：同名职位在不同企业下是两条记录
 * （db-design 明确「不设业务唯一键，同一企业同名职位可多条」），故企业必须先定位。
 *
 * <p>同一企业下若有同名多条，取 id 最小的一条：它们是不同时期采集的同名职位，
 * 归一到同一标准岗位的概率远高于分属两个岗位。
 *
 * <p><b>建档为什么只有 `raw_name` + `enterprise_id`</b>：这两列是 NOT NULL 且无默认值的全部，
 * 其余列（`std_position_id`、`normalize_mode`…）都由归一化流程后续填充，导入阶段留 NULL
 * 才是诚实的——「尚未归一」不等于「已归一为无」。
 *
 * <p><b>没有唯一键可用</b>：本表只有普通索引 `ix_jt_ent`，故 find-or-create 是
 * 「先查再插」，极端并发下可能建出两条同名职位（已登记为已知限制）。
 */
@Mapper
public interface JobTitleLookupMapper {

    @Select("SELECT id FROM job_title WHERE enterprise_id = #{enterpriseId} AND raw_name = #{rawName} "
            + "AND is_deleted = 0 ORDER BY id LIMIT 1")
    Long findIdByEnterpriseAndName(@Param("enterpriseId") long enterpriseId,
                                   @Param("rawName") String rawName);

    @Insert("INSERT INTO job_title (raw_name, enterprise_id, is_deleted) "
            + "VALUES (#{rawName}, #{enterpriseId}, 0)")
    int insert(@Param("enterpriseId") long enterpriseId, @Param("rawName") String rawName);
}
