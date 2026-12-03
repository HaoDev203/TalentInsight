package com.njuit.ti.resource.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.ProjectResourceType;
import com.njuit.ti.resource.domain.CaseKnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.domain.repository.ProjectCaseRepository;
import com.njuit.ti.resource.infra.mapper.CaseKpMapper;
import com.njuit.ti.resource.infra.mapper.ProjectCaseMapper;
import com.njuit.ti.resource.infra.po.CaseKpPO;
import com.njuit.ti.resource.infra.po.ProjectCasePO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link ProjectCaseRepository} 的 MySQL 实现（tasks 5.1.4）。
 *
 * <p>{@code case_kp} 同 {@code kp_skill_tag}：无逻辑删除列、运行账号无 DELETE 授权，
 * 故关联写入同样是「只补不撤」。TR-01 守的是删除最后一个关联，本实现永远不删，天然不撞。
 */
@Profile("!test")
@Repository
public class ProjectCaseRepositoryImpl implements ProjectCaseRepository {

    private final ProjectCaseMapper cases;
    private final CaseKpMapper links;

    public ProjectCaseRepositoryImpl(ProjectCaseMapper cases, CaseKpMapper links) {
        this.cases = cases;
        this.links = links;
    }

    @Override
    public Optional<ProjectCase> findById(long caseId) {
        ProjectCasePO po = cases.selectById(caseId);
        return po == null ? Optional.empty() : Optional.of(toDomain(po, linksOf(List.of(po.id))));
    }

    @Override
    public List<ProjectCase> findAll() {
        return toDomains(cases.selectList(Wrappers.<ProjectCasePO>query().orderByAsc("id")));
    }

    @Override
    public List<ProjectCase> findByKnowledgePoint(long knowledgePointId) {
        List<CaseKpPO> rows = links.selectList(
                Wrappers.<CaseKpPO>query().eq("knowledge_point_id", knowledgePointId));
        if (rows.isEmpty()) {
            return List.of();
        }
        // 按技能点反查案例（AC-60）：走 ix_case_kp_kp 的第二列方向
        return toDomains(cases.selectBatchIds(rows.stream().map(r -> r.caseId).toList()));
    }

    @Override
    @Transactional
    public ProjectCase save(ProjectCase projectCase) {
        ProjectCasePO po = toPo(projectCase);
        if (projectCase.id() == null) {
            cases.insert(po);
        } else {
            cases.updateById(po);
        }
        long caseId = po.id;
        List<CaseKnowledgePoint> existing = linksOf(List.of(caseId)).getOrDefault(caseId, List.of());
        for (CaseKnowledgePoint link : projectCase.knowledgePointLinks()) {
            boolean present = existing.stream()
                    .anyMatch(l -> l.knowledgePointId().equals(link.knowledgePointId()));
            if (!present) {
                CaseKpPO row = new CaseKpPO();
                row.caseId = caseId;
                row.knowledgePointId = link.knowledgePointId();
                links.insert(row);
            }
        }
        return findById(caseId).orElseThrow();
    }

    private List<ProjectCase> toDomains(List<ProjectCasePO> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<CaseKnowledgePoint>> byCase =
                linksOf(rows.stream().map(r -> r.id).toList());
        List<ProjectCase> result = new ArrayList<>(rows.size());
        for (ProjectCasePO row : rows) {
            result.add(toDomain(row, byCase));
        }
        return result;
    }

    private Map<Long, List<CaseKnowledgePoint>> linksOf(Collection<Long> caseIds) {
        Map<Long, List<CaseKnowledgePoint>> byCase = new HashMap<>();
        if (caseIds.isEmpty()) {
            return byCase;
        }
        for (CaseKpPO row : links.selectList(Wrappers.<CaseKpPO>query().in("case_id", caseIds))) {
            byCase.computeIfAbsent(row.caseId, k -> new ArrayList<>())
                    .add(new CaseKnowledgePoint(row.id, row.caseId, row.knowledgePointId));
        }
        return byCase;
    }

    private static ProjectCase toDomain(ProjectCasePO po, Map<Long, List<CaseKnowledgePoint>> byCase) {
        ProjectResourceType type = ProjectResourceType.of(po.resourceType)
                .orElseThrow(() -> new IllegalStateException("project_case.resource_type 取值非法：" + po.resourceType));
        List<CaseKnowledgePoint> links = byCase.get(po.id);
        if (links == null || links.isEmpty()) {
            // DC-09 在库里有 TR-01 与 FK 双重保护；走到这里说明数据被绕过写坏，
            // 而 ProjectCase 的构造器本身就会拒绝空关联——把原因写清楚再抛。
            throw new IllegalStateException("项目案例缺少知识技能点关联（DC-09）：" + po.id);
        }
        return new ProjectCase(po.id, po.name, type, po.fileName, po.storagePath, po.contentType,
                po.sizeBytes == null ? 0L : po.sizeBytes, po.industryScene, po.uploadedBy,
                po.uploadedAt, links);
    }

    private static ProjectCasePO toPo(ProjectCase pc) {
        ProjectCasePO po = new ProjectCasePO();
        po.id = pc.id();
        po.name = pc.name();
        po.resourceType = pc.resourceType().code();
        po.fileName = pc.fileName();
        po.storagePath = pc.storagePath();
        po.contentType = pc.contentType();
        po.sizeBytes = pc.sizeBytes();
        po.industryScene = pc.industryScene();
        po.uploadedBy = pc.uploadedBy();
        po.uploadedAt = pc.uploadedAt();
        po.isDeleted = 0;
        return po;
    }
}
