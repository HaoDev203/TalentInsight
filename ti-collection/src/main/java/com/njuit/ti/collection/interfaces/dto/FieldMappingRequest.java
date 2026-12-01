package com.njuit.ti.collection.interfaces.dto;

import java.util.List;

/**
 * 提交字段映射请求（`PUT /import-tasks/{id}/field-map`；plan 6.2；tasks 3.10.1）。
 *
 * @param mappings 源列 → 目标字段的映射清单
 */
public record FieldMappingRequest(List<Mapping> mappings) {

    /** @param sourceColumn 模板源列名；@param targetField 系统目标字段名 */
    public record Mapping(String sourceColumn, String targetField) {
    }
}
