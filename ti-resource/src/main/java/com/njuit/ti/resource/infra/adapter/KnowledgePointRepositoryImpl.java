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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link KnowledgePointRepository} 的 MySQL 实现（tasks 5.1.4、5.1.7）。
 *
 * <p><b>v4.95（`V14`）起标签的写入是「对齐目标集合」</b>，既不是「只补不撤」，也不是
 * 增删两个独立方法：解除关联写 `is_deleted=1`（运行账号对这张表只有
 * `SELECT / INSERT / UPDATE`，D-41 的物理删除白名单里只有 `sys_user_role`），
 * 重新挂回把原行置 0——`uk_kp_tag` 不含 `is_deleted`，插第二行会撞 1062。
 *
 * <p>为什么按「目标集合」而不是「增加 / 移除」两个动作：调用方提交的是「这个技能点最后
 * 该有哪些标签」，仓储算出要插入的、要软删的、要恢复的三类。写成增量接口时，
 * 并发两次提交后「页面上看到的状态」与「库里的状态」会悄悄分叉，而这种分叉不会报错。
 *
 * <p>改造前的注释曾写「撤关联留给后续裁决」——那个裁决在 v4.95 给出了：撤，但用软删。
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
        syncTags(kpId, knowledgePoint.skillTags());
        return findById(kpId).orElseThrow();
    }

    /**
     * 删课程时级联软删该课程下的技能点（tasks 4.5.9；AC-74）。
     *
     * <p>同样借全局逻辑删除：`delete(wrapper)` 生成
     * `UPDATE knowledge_point SET is_deleted=1 WHERE course_id=? AND is_deleted=0`。
     *
     * <p><b>`kp_skill_tag` 不跟着置位</b>：{@link #tagsOf} 与 `v_course_skill_coverage`
     * 都按「技能点未删」过滤，孤儿关联行既不进统计也查不出来；逐行 UPDATE 只是多一次全表写，
     * 还得额外维护一条「什么时候清理孤儿」的口径。
     */
    @Override
    public int softDeleteByCourse(long courseId) {
        return points.delete(Wrappers.<KnowledgePointPO>query().eq("course_id", courseId));
    }

    /**
     * 把关联表对齐到目标集合（tasks 5.1.7）。
     *
     * <p>三类动作：目标里没有的既有行置 1（解除）、目标里有的已删行置 0（恢复）、
     * 目标里有而库里没有的插一行（新增）。**恢复必须走 UPDATE**——`uk_kp_tag`
     * 不含 `is_deleted`，插第二行会撞 1062，而这条路径正是「先解除、再挂回」这种
     * 最普通的操作。
     */
    private void syncTags(long kpId, List<SkillTagRef> wanted) {
        Set<Long> wantedIds = new LinkedHashSet<>();
        for (SkillTagRef tag : wanted) {
            wantedIds.add(tag.id());
        }
        List<KpSkillTagPO> existing = links.selectList(
                Wrappers.<KpSkillTagPO>query().eq("knowledge_point_id", kpId));
        Set<Long> known = new HashSet<>();
        for (KpSkillTagPO row : existing) {
            known.add(row.skillTagId);
            int target = wantedIds.contains(row.skillTagId) ? 0 : 1;
            if (row.deletedFlag == null || row.deletedFlag != target) {
                // 只带主键与目标值：MyBatis-Plus 默认跳过 null 字段，
                // 这样不会把 knowledge_point_id / skill_tag_id 一并回写
                KpSkillTagPO patch = new KpSkillTagPO();
                patch.id = row.id;
                patch.deletedFlag = target;
                links.updateById(patch);
            }
        }
        for (Long tagId : wantedIds) {
            if (!known.contains(tagId)) {
                KpSkillTagPO link = new KpSkillTagPO();
                link.knowledgePointId = kpId;
                link.skillTagId = tagId;
                link.deletedFlag = 0;
                links.insert(link);
            }
        }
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
                Wrappers.<KpSkillTagPO>query()
                        .in("knowledge_point_id", kpIds)
                        .eq("is_deleted", 0));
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
