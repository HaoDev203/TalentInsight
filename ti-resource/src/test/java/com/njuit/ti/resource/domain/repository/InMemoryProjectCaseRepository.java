package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.CaseKnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link ProjectCaseRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>唯一键 `uk_case_kp (case_id, knowledge_point_id)`：同一案例重复关联同一技能点按 40901 拒。
 * 重复关联本身不改变覆盖率（分子按「案例是否关联了某点」去重），但会让「一个案例关联了几个点」
 * 这类界面计数虚高，且与 DDL 的唯一键不符——替身若放过，Phase 3 用例会给出错误的安全感。
 *
 * <p>没有 `delete`：案例是覆盖率分子，删一条就等于让覆盖率下降；作废应走资源类型/状态变更，
 * 当前任务未定义该路径，故不预留（不预建）。
 */
public final class InMemoryProjectCaseRepository implements ProjectCaseRepository {

    private final Map<Long, ProjectCase> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public Optional<ProjectCase> findById(long caseId) {
        return Optional.ofNullable(rows.get(caseId));
    }

    @Override
    public List<ProjectCase> findAll() {
        return new ArrayList<>(rows.values());
    }

    @Override
    public List<ProjectCase> findByKnowledgePoint(long knowledgePointId) {
        List<ProjectCase> result = new ArrayList<>();
        for (ProjectCase projectCase : rows.values()) {
            for (CaseKnowledgePoint link : projectCase.knowledgePointLinks()) {
                if (link.knowledgePointId() == knowledgePointId) {
                    result.add(projectCase);
                    break;
                }
            }
        }
        return result;
    }

    @Override
    public ProjectCase save(ProjectCase projectCase) {
        if (projectCase == null) {
            throw new IllegalArgumentException("项目案例不能为空");
        }
        assertLinksUnique(projectCase);
        if (projectCase.id() == null) {
            ProjectCase saved = new ProjectCase(++sequence, projectCase.name(), projectCase.resourceType(),
                    projectCase.fileName(), projectCase.storagePath(), projectCase.contentType(),
                    projectCase.sizeBytes(), projectCase.industryScene(), projectCase.uploadedBy(),
                    projectCase.uploadedAt(), projectCase.knowledgePointLinks());
            rows.put(saved.id(), saved);
            return saved;
        }
        rows.put(projectCase.id(), projectCase);
        return projectCase;
    }

    private void assertLinksUnique(ProjectCase candidate) {
        Set<Long> pointIds = new LinkedHashSet<>();
        for (CaseKnowledgePoint link : candidate.knowledgePointLinks()) {
            if (!pointIds.add(link.knowledgePointId())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同一案例重复关联同一技能点（uk_case_kp）：" + link.knowledgePointId());
            }
        }
    }

    /** 清空已存行与自增序号（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public InMemoryProjectCaseRepository clear() {
        rows.clear();
        sequence = 0;
        return this;
    }
}
