package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.common.enums.SourceChannel;

import java.util.Optional;

/**
 * 企业与职位的目录：**查询已建档的 id，必要时建一条**（tasks 5.1.1 / 5.1.5）。
 *
 * <p><b>为什么从「只读」改成「可建档」。</b>v4.85 之前本端口只查不建，理由是
 * `ent_enterprise` / `job_title` 的写权限归 `ti_governance`（`V2__grants_and_views.sql`），
 * 而模板没有「省份」列、`ent_enterprise.province` 又非空且只接受 31 省（D-36）——
 * 省份来源属业务口径，登记为 `tasks.md` §0.1 的 P-42 待裁决。
 *
 * <p>人类裁决（2026-12-06）：**数据导入的语义就是「导入库里没有的数据」**，只查不建
 * 会让全新客户表整批拒收，等于这个功能只对存量库有效。于是：
 * <ul>
 *   <li>`V11` 给 `ti_collection` 补了这两张表的 INSERT（仍不授 UPDATE / DELETE）；</li>
 *   <li>省份改由**人工在字段映射环节选定**（`PUT /field-map` 的 `enterpriseProvince`），
 *       不再从没有依据的列去猜；</li>
 *   <li>建档只发生在本端口，`JobPostFactory` 与入库流程仍只认 `job_title_id`。</li>
 * </ul>
 *
 * <p><b>仍然不做归一化猜测。</b>查重键是 `name_norm`（企业）与 `raw_name`（职位），
 * 归一只做去首尾空白。名字变体（「南京云启」与「南京云启软件科技有限公司」）会建成两家，
 * 这是有意的粗糙度：宁可多一条可人工合并的记录，也不要把两家不同企业认成一个——
 * 后者会直接污染 MET-04 的企业主体数，而前者在列表里看得见。
 */
public interface JobTitleDirectory {

    /**
     * 按「企业名称 + 职位名称原文」查已建档的企业职位 id。
     *
     * <p>匹配用归一名精确相等，**不做同义猜测**：`job_title.raw_name` 按 spec 附录 B.3
     * 原样保留、不可改写，用归一后的名字去比对会把两条不同原文的职位错认成同一条，
     * 而这类错误在界面上看不出来。
     *
     * @return 已建档职位的 id；企业或职位任一未建档则为空
     */
    Optional<Long> findJobTitleId(String enterpriseName, String titleNameRaw);

    /**
     * 取「企业 + 职位」的已建档 id；缺失的企业 / 职位当场建档。
     *
     * <p>两步顺序固定：先定位企业（缺失则按省份 + 城市建），再定位职位（缺失则建）。
     * 同一批次里重复出现的「企业 + 职位」会命中上一步建好的行，不会重复建。
     *
     * @param enterpriseName 企业名称原文（去首尾空白后入库）
     * @param titleNameRaw   职位名称原文（原样入库，不改写）
     * @param city           企业所在城市；为空时退回省份名（`city` 非空）
     * @param province       企业所在省份，必须是 31 个省级行政区之一（D-36）
     * @param channel        新建企业的来源渠道（与 `job_post.source_channel` 同源，BI-01）
     * @return 可写入 `job_post.job_title_id` 的 id
     * @throws IllegalArgumentException 省份非法、或企业 / 职位名称为空
     * @throws IllegalStateException    建档后仍取不到 id（唯一键冲突且重查失败）
     */
    long resolveOrCreate(String enterpriseName, String titleNameRaw, String city,
                         String province, SourceChannel channel);
}
