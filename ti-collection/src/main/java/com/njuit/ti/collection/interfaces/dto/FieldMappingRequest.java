package com.njuit.ti.collection.interfaces.dto;

import java.util.List;

/**
 * 提交字段映射请求（`PUT /import-tasks/{id}/field-map`；plan 6.2；tasks 3.10.1）。
 *
 * <p><b>`enterpriseProvince` 为什么在映射请求里</b>：导入时对未建档企业要按「省份 + 城市」建档
 * （P-42 裁决），而模板没有省份列、`ent_enterprise.province` 又非空且只接受 31 省级行政区（D-36）。
 * 省份因此是一个**整批常量**，不是某一列的映射，只能随「人工确认映射」一起提交。
 * 它**不放 `imp_task`**：映射本身就不落库（`imp_field_map` 已按 DB-CUT-02 裁撤），
 * 省份与映射同一生命周期，落库会造出一份与映射口径不一致的孤立字段。
 *
 * @param mappings           源列 → 目标字段的映射清单
 * @param enterpriseProvince 企业所在省份（31 省级行政区简称，如「江苏」）；建档必填
 */
public record FieldMappingRequest(List<Mapping> mappings, String enterpriseProvince) {

    /** @param sourceColumn 模板源列名；@param targetField 系统目标字段名 */
    public record Mapping(String sourceColumn, String targetField) {
    }
}
