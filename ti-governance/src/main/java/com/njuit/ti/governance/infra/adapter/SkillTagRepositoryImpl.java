package com.njuit.ti.governance.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.domain.repository.SkillTagRepository;
import com.njuit.ti.governance.infra.mapper.DqIssueMapper;
import com.njuit.ti.governance.infra.mapper.SkillTagMapper;
import com.njuit.ti.governance.infra.po.SkillTagPO;
import com.njuit.ti.governance.infra.po.TagPostCountPO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link SkillTagRepository} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p><b>映射方向由数据库触发器再守一次</b>（{@code trg_tag_no_self_map_upd}）：
 * 本类不做「目标 ≠ 自身」的校验，因为那条不变量在 V1 已落到触发器上，
 * 应用层再写一遍只会出现两份规则、改一处漏一处。
 */
@Profile("!test")
@Repository
public class SkillTagRepositoryImpl implements SkillTagRepository {

    private final SkillTagMapper tags;
    private final DqIssueMapper issues;

    public SkillTagRepositoryImpl(SkillTagMapper tags, DqIssueMapper issues) {
        this.tags = tags;
        this.issues = issues;
    }

    @Override
    public PageSlice<SkillTag> findUnmappedExternal(int offset, int limit) {
        var query = Wrappers.<SkillTagPO>query()
                .eq("tag_type", TagType.EXTERNAL.code())
                .isNull("mapped_to_id");
        long total = tags.selectCount(query);
        if (total == 0) {
            return PageSlice.empty();
        }
        List<SkillTag> items = tags.selectList(query.orderByAsc("id")
                        .last("LIMIT " + Math.max(1, limit) + " OFFSET " + Math.max(0, offset)))
                .stream().map(SkillTagRepositoryImpl::toDomain).toList();
        return new PageSlice<>(items, total);
    }

    @Override
    public Map<Long, Integer> countPosts(Collection<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> result = new HashMap<>();
        for (TagPostCountPO row : issues.countPostsByTag(tagIds)) {
            result.put(row.skillTagId, row.postCount == null ? 0 : row.postCount);
        }
        return result;
    }

    @Override
    public Optional<SkillTag> findById(long tagId) {
        return Optional.ofNullable(tags.selectById(tagId)).map(SkillTagRepositoryImpl::toDomain);
    }

    @Override
    public boolean confirmMapping(long tagId, long mappedToId, long confirmedBy, LocalDateTime at) {
        // 只认「尚未映射」的外部标签：并发确认时后者影响 0 行，不覆盖前者的留痕
        int affected = tags.update(null, Wrappers.<SkillTagPO>update()
                .set("mapped_to_id", mappedToId)
                .set("map_confirmed_by", confirmedBy)
                .set("map_confirmed_at", at)
                .eq("id", tagId)
                .isNull("mapped_to_id"));
        return affected > 0;
    }

    @Override
    public List<SkillTag> findCourseTags(int limit) {
        return tags.selectList(Wrappers.<SkillTagPO>query()
                        .eq("tag_type", TagType.COURSE.code())
                        .orderByAsc("id").last("LIMIT " + Math.max(1, limit)))
                .stream().map(SkillTagRepositoryImpl::toDomain).toList();
    }

    @Override
    public void saveSuggestion(long tagId, long targetTagId, double confidence) {
        tags.update(null, Wrappers.<SkillTagPO>update()
                .set("map_suggested_id", targetTagId)
                .set("map_suggested_score", BigDecimal.valueOf(confidence))
                .eq("id", tagId));
    }

    @Override
    @Transactional
    public void saveAll(List<SkillTag> newTags) {
        for (SkillTag tag : newTags) {
            SkillTagPO po = toPo(tag);
            if (tag.id() == null) {
                tags.insert(po);
            } else {
                tags.updateById(po);
            }
        }
    }

    private static SkillTag toDomain(SkillTagPO po) {
        TagType type = TagType.of(po.tagType)
                .orElseThrow(() -> new IllegalStateException("skill_tag.tag_type 取值非法：" + po.tagType));
        TagDimension dimension = TagDimension.of(po.category)
                .orElseThrow(() -> new IllegalStateException("skill_tag.category 取值非法：" + po.category));
        TagCreatedSource source = TagCreatedSource.of(po.createSource)
                .orElseThrow(() -> new IllegalStateException("skill_tag.create_source 取值非法：" + po.createSource));
        SkillTag tag = new SkillTag(po.id, po.name, type, dimension, source);
        if (po.mappedToId != null) {
            // mapTo 要求「映射目标已持久化且是课程标签」。还原时手里只有目标 id，
            // 于是用一个只带 id 的占位目标走领域方法——名称与维度不会被写回库，
            // 目的只是让 mappedToId / 确认人 / 确认时间三列按领域规则成组赋值。
            SkillTag placeholder = new SkillTag(po.mappedToId, "（映射目标）", TagType.COURSE,
                    TagDimension.SKILL, TagCreatedSource.COURSE_MAINTAINED);
            tag.mapTo(placeholder, po.mapConfirmedBy, po.mapConfirmedAt);
        }
        return tag;
    }

    private static SkillTagPO toPo(SkillTag tag) {
        SkillTagPO po = new SkillTagPO();
        po.id = tag.id();
        po.name = tag.name();
        po.nameNorm = tag.normalizedName();
        po.tagType = tag.tagType().code();
        po.category = tag.tagDimension().code();
        po.mappedToId = tag.mappedToId();
        po.mapConfirmedBy = tag.mapConfirmedBy();
        po.mapConfirmedAt = tag.mapConfirmedAt();
        po.createSource = tag.createdSource().code();
        po.isDeleted = 0;
        return po;
    }
}
