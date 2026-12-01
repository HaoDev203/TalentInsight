package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.ProjectResourceType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 项目案例（spec 附录 B.7、db-design §6.2.1 {@code project_case}）。
 *
 * <p>三条不变量：
 * <ol>
 *   <li>**至少关联 1 个知识技能点**（DC-09）：零关联的案例进不了覆盖率统计，
 *       也无法回答「这个案例教了什么」，属无效数据。数据库层由触发器 {@code TR-01} 兜底，
 *       领域层在构造期先拒；</li>
 *   <li>一个案例可关联**跨课程**多个技能点（D-30）：这是资源复用的唯一依据；</li>
 *   <li>「可下载」= {@code storagePath} 非空 **且** {@code sizeBytes > 0}（D-32）：
 *       {@code resource_file} 已由 DB-CUT-10 裁撤，文件元信息下沉为四列，
 *       只判路径会漏掉「路径有值但文件 0 字节」（上传中断）的情形。</li>
 * </ol>
 *
 * <p>对应 tasks 2.2.17 / 2.2.18。
 */
public final class ProjectCase {

    private final Long id;
    private final String name;
    private final ProjectResourceType resourceType;
    private final String fileName;
    private final String storagePath;
    private final String contentType;
    private final long sizeBytes;
    private final String industryScene;
    private final Long uploadedBy;
    private final LocalDateTime uploadedAt;
    private final List<CaseKnowledgePoint> knowledgePointLinks;

    public ProjectCase(Long id, String name, ProjectResourceType resourceType,
                       String fileName, String storagePath, String contentType, long sizeBytes,
                       String industryScene, Long uploadedBy, LocalDateTime uploadedAt,
                       List<CaseKnowledgePoint> knowledgePointLinks) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("案例名称不能为空");
        }
        if (knowledgePointLinks == null || knowledgePointLinks.isEmpty()) {
            throw new IllegalArgumentException("项目案例必须关联至少 1 个知识技能点（DC-09）");
        }
        this.id = id;
        this.name = name.trim();
        this.resourceType = Objects.requireNonNull(resourceType, "资源类型不能为空");
        this.fileName = fileName;
        this.storagePath = storagePath;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.industryScene = industryScene;
        this.uploadedBy = Objects.requireNonNull(uploadedBy, "上传人不能为空");
        this.uploadedAt = Objects.requireNonNull(uploadedAt, "上传时间不能为空");
        this.knowledgePointLinks = List.copyOf(new ArrayList<>(knowledgePointLinks));
    }

    /** 是否计入资源覆盖率（D-32：路径非空且字节数 &gt; 0）。 */
    public boolean countable() {
        return storagePath != null && !storagePath.isBlank() && sizeBytes > 0;
    }

    /**
     * 是否关联了给定技能点中的任意一个。
     *
     * <p><b>为什么提到领域里。</b>「案例是否挂在这门课下」有两个调用方：跨课程检索
     * （`ProjectCaseService.search`）与按课程统计覆盖率（`CoverageService`）。两处各写一遍
     * `links.stream().anyMatch(...)` 时，任何一处改了匹配方式（例如将来允许「间接关联」），
     * 另一处不会跟着改，表现是「检索能查到、覆盖率却不算」——同一份数据两个结论。
     *
     * @param knowledgePointIds 目标技能点 id 集合；空集合返回 {@code false}（没给目标就不是「任意一个」）
     */
    public boolean linkedToAny(java.util.Collection<Long> knowledgePointIds) {
        if (knowledgePointIds == null || knowledgePointIds.isEmpty()) {
            return false;
        }
        for (CaseKnowledgePoint link : knowledgePointLinks) {
            if (knowledgePointIds.contains(link.knowledgePointId())) {
                return true;
            }
        }
        return false;
    }

    public Long id() {
        return id;
    }

    public String name() {
        return name;
    }

    public ProjectResourceType resourceType() {
        return resourceType;
    }

    public String fileName() {
        return fileName;
    }

    public String storagePath() {
        return storagePath;
    }

    public String contentType() {
        return contentType;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    public String industryScene() {
        return industryScene;
    }

    public Long uploadedBy() {
        return uploadedBy;
    }

    public LocalDateTime uploadedAt() {
        return uploadedAt;
    }

    public List<CaseKnowledgePoint> knowledgePointLinks() {
        return knowledgePointLinks;
    }
}
