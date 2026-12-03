package com.njuit.ti.resource.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.SkillTagRef;
import com.njuit.ti.resource.domain.port.SkillTagTypeReader;
import com.njuit.ti.resource.domain.repository.KnowledgePointRepository;
import com.njuit.ti.resource.infra.mapper.KnowledgePointMapper;
import com.njuit.ti.resource.infra.mapper.KpSkillTagMapper;
import com.njuit.ti.resource.infra.po.KnowledgePointPO;
import com.njuit.ti.resource.infra.po.KpSkillTagPO;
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
 * {@link KnowledgePointRepository} 的 MySQL 实现（tasks 5.1.4）。
 *
 * <p><b>技能标签的写入是「只补不撤」</b>：{@code kp_skill_tag} 没有 is_deleted 列，
 * 解除关联只能物理删除，而运行账号没有 DELETE 授权（plan 4.1 规则 3）。
 * 该矛盾已在 tasks.md 登记；当前实现保证「新关联一定写进去」，撤关联留给后续裁决。
 */
@Profile("!test")
@Repository
public class KnowledgePointRepositoryImpl implements KnowledgePointRepository {

    private final KnowledgePointMapper points;
    private final KpSkillTagMapper links;
    private final SkillTagTypeReader tagTypes;

    public KnowledgePointRepositoryImpl(KnowledgePointMapper points, KpSkillTagMapper links,
                                        SkillTagTypeReader tagTypes) {
        this.points = points;
        this.links = links;
        this.tagTypes = tagTypes;
    }

    @Override
    public Optional<KnowledgePoint> findById(long knowledgePointId) {
        KnowledgePointPO po = points.selectById(knowledgePointId);
        return po == null ? Optional.empty() : Optional.of(toDomain(po, tagsOf(List.of(po.id))));
    }

    @Override
    public List<KnowledgePoint> findByCourse(long courseId) {
        List<KnowledgePointPO> rows = points.selectList(
                Wrappers.<KnowledgePointPO>query().eq("course_id", courseId).orderByAsc("code"));
        return toDomains(rows);
    }

    @Override
    public List<KnowledgePoint> findAll() {
        return toDomains(points.selectList(Wrappers.<KnowledgePointPO>query().orderByAsc("id")));
    }

    @Override
    @Transactional
    public KnowledgePoint save(KnowledgePoint knowledgePoint) {
        KnowledgePointPO po = toPo(knowledgePoint);
        if (knowledgePoint.id() == null) {
            points.insert(po);
        } else {
            points.updateById(po);
        }
        long kpId = po.id;
        List<SkillTagRef> existing = tagsOf(List.of(kpId)).getOrDefault(kpId, List.of());
        for (SkillTagRef tag : knowledgePoint.skillTags()) {
            boolean present = existing.stream().anyMatch(t -> t.id().equals(tag.id()));
            if (!present) {
                KpSkillTagPO link = new KpSkillTagPO();
                link.knowledgePointId = kpId;
                link.skillTagId = tag.id();
                links.insert(link);
            }
        }
        return findById(kpId).orElseThrow();
    }

    // --- 关联读取 ---

    private List<KnowledgePoint> toDomains(List<KnowledgePointPO> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<SkillTagRef>> tags = tagsOf(rows.stream().map(r -> r.id).toList());
        List<KnowledgePoint> result = new ArrayList<>(rows.size());
        for (KnowledgePointPO row : rows) {
            result.add(toDomain(row, tags));
        }
        return result;
    }

    private Map<Long, List<SkillTagRef>> tagsOf(Collection<Long> kpIds) {
        Map<Long, List<SkillTagRef>> byKp = new HashMap<>();
        if (kpIds.isEmpty()) {
            return byKp;
        }
        List<KpSkillTagPO> rows = links.selectList(
                Wrappers.<KpSkillTagPO>query().in("knowledge_point_id", kpIds));
        Map<Long, TagType> types = tagTypes.types(rows.stream().map(r -> r.skillTagId).toList());
        for (KpSkillTagPO row : rows) {
            TagType type = types.get(row.skillTagId);
            if (type == null) {
                // 标签已被删除（视图按 is_deleted=0 过滤）却仍挂在技能点上：数据被改坏，
                // 显式失败。静默跳过会让覆盖率悄悄下降，而界面上看起来一切正常。
                throw new IllegalStateException(
                        "kp_skill_tag 指向不存在或已删除的技能标签：" + row.skillTagId);
            }
            byKp.computeIfAbsent(row.knowledgePointId, k -> new ArrayList<>())
                    .add(new SkillTagRef(row.skillTagId, type));
        }
        return byKp;
    }

    private static KnowledgePoint toDomain(KnowledgePointPO po, Map<Long, List<SkillTagRef>> tags) {
        return new KnowledgePoint(po.id, po.courseId, po.code, po.name,
                tags.getOrDefault(po.id, List.of()));
    }

    private static KnowledgePointPO toPo(KnowledgePoint kp) {
        KnowledgePointPO po = new KnowledgePointPO();
        po.id = kp.id();
        po.courseId = kp.courseId();
        po.code = kp.code();
        po.name = kp.name();
        po.isDeleted = 0;
        return po;
    }
}
