package com.njuit.ti.governance.interfaces.dto;

/**
 * 确认标签映射请求（`POST /tags/{id}/map`；plan 6.2；tasks 3.10.2）。
 *
 * <p>人工确认优先于系统建议（plan 6.2）；已映射再映射由领域报 40901。
 */
public record TagMappingRequest(Long targetTagId) {
}
