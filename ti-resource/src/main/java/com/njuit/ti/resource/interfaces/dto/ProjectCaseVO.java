package com.njuit.ti.resource.interfaces.dto;

import com.njuit.ti.resource.domain.ProjectCase;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 项目案例视图（`GET /project-cases`；plan 6.2；tasks 4.5.4、AC-30）。
 *
 * <p><b>刻意不含 `storagePath`</b>（4.5.4 判据「响应不含磁盘绝对路径」）：路径一旦出现在
 * 列表响应里，任何能看列表的人都能推出部署目录结构，而下载本该走短时令牌。
 * 该字段**结构上不存在**，比在每个出口做一次字符串脱敏可靠——脱敏总有遗漏的分支。
 *
 * @param downloadable 是否有可下载文件（D-32：路径非空且字节数 > 0）；false 时下载端点 40901
 * @param knowledgePointIds 关联的技能点（跨课程，D-30）
 */
public record ProjectCaseVO(Long id, String name, String resourceType, String fileName,
                            String contentType, long sizeBytes, String industryScene,
                            Long uploadedBy, LocalDateTime uploadedAt, boolean downloadable,
                            List<Long> knowledgePointIds) {

    public ProjectCaseVO {
        knowledgePointIds = List.copyOf(knowledgePointIds);
    }

    public static ProjectCaseVO of(ProjectCase projectCase) {
        return new ProjectCaseVO(projectCase.id(), projectCase.name(),
                projectCase.resourceType().code(), projectCase.fileName(), projectCase.contentType(),
                projectCase.sizeBytes(), projectCase.industryScene(), projectCase.uploadedBy(),
                projectCase.uploadedAt(), projectCase.countable(),
                projectCase.knowledgePointLinks().stream()
                        .map(link -> link.knowledgePointId()).toList());
    }
}
