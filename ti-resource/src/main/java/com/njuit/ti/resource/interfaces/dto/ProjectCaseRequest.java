package com.njuit.ti.resource.interfaces.dto;

import java.util.List;
import java.util.Map;

/**
 * 项目案例请求（`POST/PUT /project-cases`；plan 6.2；tasks 3.10.4）。
 *
 * <p>kpIds 至少关联 1 个技能点（DC-09），零关联由 application 层拒绝；resources 是资源清单，
 * 每项含类型与存储路径（下载走短时令牌，不返回裸路径）。
 */
public record ProjectCaseRequest(
        String name,
        List<Long> kpIds,
        List<Map<String, Object>> resources) {
}
