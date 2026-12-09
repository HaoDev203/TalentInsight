package com.njuit.ti.collection.infra.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 企业主数据的查询与**最小建档**（tasks 5.1.1、P-42 裁决后的 5.1.5）。
 *
 * <p><b>v4.85 之前是只读的</b>：`V2__grants_and_views.sql` 只给 `ti_collection` 授了 SELECT，
 * 导入遇到未建档企业只能逐行拒收。`V11` 起补了 INSERT，本 Mapper 才承担建档职责；
 * 仍然**没有 UPDATE**——导入不改写存量企业属性。
 *
 * <p><b>匹配键用 `name_norm` 而不是 `name`</b>：唯一约束是 `uk_ent_name_norm(name_norm, is_deleted)`。
 * 若查询按 `name`、插入按 `name_norm`，就会撞上「查不到 → 插入撞唯一键 → 重查还是查不到」的死循环。
 * 两边用同一个键，命中与冲突的判据才一致。
 *
 * <p><b>`name_norm` 的归一函数刻意从简</b>（去首尾空白）：治理域那份 NFKC + 小写 + 压缩空白
 * 在另一模块的领域层，复制过来必然漂移。简版会让「南京云启」与「南京云启软件科技有限公司」
 * 建成两家——这是已登记并接受的粗糙度（课程项目最小实现），不是遗漏。
 */
@Mapper
public interface EnterpriseLookupMapper {

    /** 按归一名定位企业 id；同名多条取 id 最小（与职位目录的既有取舍一致）。 */
    @Select("SELECT id FROM ent_enterprise WHERE name_norm = #{nameNorm} AND is_deleted = 0 "
            + "ORDER BY id LIMIT 1")
    Long findIdByNameNorm(@Param("nameNorm") String nameNorm);

    /**
     * 建一条企业。只写建档必需的列：
     * `track` 留 NULL（T-04：未判定 ≠「其他」）、`credit_code` 留 NULL（模板没有此列，
     * 编造一个统一社会信用代码比留空更糟）、`is_internal` 留 NULL（未知）。
     *
     * @return 影响行数；并发下可能因 `uk_ent_name_norm` 抛 DuplicateKeyException，由调用方转「重查」
     */
    @Insert("INSERT INTO ent_enterprise "
            + "(name, name_norm, province, city, first_seen_at, source_channel, is_deleted) "
            + "VALUES (#{name}, #{nameNorm}, #{province}, #{city}, #{firstSeenAt}, "
            + "#{sourceChannel}, 0)")
    int insert(@Param("name") String name,
               @Param("nameNorm") String nameNorm,
               @Param("province") String province,
               @Param("city") String city,
               @Param("firstSeenAt") LocalDateTime firstSeenAt,
               @Param("sourceChannel") String sourceChannel);
}
