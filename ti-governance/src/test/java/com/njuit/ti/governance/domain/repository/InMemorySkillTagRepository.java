package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.SkillTag;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link SkillTagRepository} 的内存替身（tasks 2.5.2 / 4.3.10）。
 *
 * <p>唯一键 `uk_tag_name_norm (name_norm, is_deleted)`：同名（归一后）不建第二行，
 * 冲突按 40901 报。归一算法**复用领域类的静态方法**（`SkillTag.normalizeName`），
 * 不在替身里另写一套——两处口径必然漂移，而漂移只表现为「偶尔能建出重复标签」。
 * 停用行不参与同名判定：唯一键含 `is_deleted`，`(name_norm,1)` 与 `(name_norm,0)`
 * 是两条不同的键，真实库允许停用后重建同名，替身必须同形。
 *
 * <p>`confirmMapping` 复刻条件更新：已有映射返回 false、不覆盖，保证 AC-55
 * 「未确认等同未映射」与「人工改选优先于建议」两条不会互相打架。
 */
public final class InMemorySkillTagRepository implements SkillTagRepository {

    private final Map<Long, SkillTag> rows = new LinkedHashMap<>();
    private final Map<Long, Suggestion> suggestions = new LinkedHashMap<>();
    private final Map<Long, Integer> postCounts = new LinkedHashMap<>();
    private final Set<Long> disabled = new HashSet<>();
    private long sequence = 0;

    public SkillTag insert(SkillTag tag) {
        assertNameAbsent(0L, tag);
        SkillTag saved = new SkillTag(++sequence, tag.name(), tag.tagType(), tag.tagDimension(),
                tag.createdSource());
        rows.put(saved.id(), saved);
        return saved;
    }

    /** 以指定 id 插入（测试夹具：基线词表的 tagId 由导入数据给定）。 */
    public SkillTag insertWithId(long id, String name, TagType type) {
        SkillTag saved = new SkillTag(id, name, type, TagDimension.SKILL,
                TagCreatedSource.COURSE_MAINTAINED);
        assertNameAbsent(id, saved);
        rows.put(id, saved);
        sequence = Math.max(sequence, id);
        return saved;
    }

    @Override
    public PageSlice<SkillTag> findUnmappedExternal(int offset, int limit) {
        if (offset < 0) {
            throw new IllegalArgumentException("跳过行数不能为负：" + offset);
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("未映射取数条数必须为正：" + limit);
        }
        List<SkillTag> matched = new ArrayList<>();
        for (SkillTag tag : rows.values()) {
            if (tag.tagType() == TagType.EXTERNAL && !tag.isMapped()) {
                matched.add(tag);
            }
        }
        int from = Math.min(offset, matched.size());
        int to = Math.min(from + limit, matched.size());
        return new PageSlice<>(matched.subList(from, to), matched.size());
    }

    /**
     * 频次由用例显式声明（{@link #declarePostCount}）：替身没有 `post_skill_tag`，
     * 编一个「引用数 = 1」的默认值会让「按频次排序」的用例永远绿。
     */
    @Override
    public Map<Long, Integer> countPosts(Collection<Long> tagIds) {
        Map<Long, Integer> counts = new LinkedHashMap<>();
        if (tagIds == null) {
            return counts;
        }
        for (Long tagId : tagIds) {
            Integer declared = postCounts.get(tagId);
            if (declared != null) {
                counts.put(tagId, declared);
            }
        }
        return counts;
    }

    /** 用例准备数据：声明某个标签被多少条帖子引用。 */
    public void declarePostCount(long tagId, int postCount) {
        if (postCount < 0) {
            throw new IllegalArgumentException("引用数不能为负：" + postCount);
        }
        postCounts.put(tagId, postCount);
    }

    @Override
    public Optional<SkillTag> findById(long tagId) {
        return Optional.ofNullable(rows.get(tagId));
    }

    @Override
    public boolean confirmMapping(long tagId, long mappedToId, long confirmedBy, LocalDateTime at) {
        SkillTag tag = rows.get(tagId);
        SkillTag target = rows.get(mappedToId);
        if (tag == null) {
            return false;
        }
        if (target == null) {
            throw new IllegalArgumentException("映射目标不存在：" + mappedToId);
        }
        if (tag.isMapped()) {
            return false;
        }
        tag.mapTo(target, confirmedBy, at);
        return true;
    }

    @Override
    public List<SkillTag> findCourseTags(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("候选条数必须为正：" + limit);
        }
        List<SkillTag> result = new ArrayList<>();
        for (SkillTag tag : rows.values()) {
            if (tag.tagType() == TagType.COURSE && !disabled.contains(tag.id())) {
                result.add(tag);
                if (result.size() == limit) {
                    break;
                }
            }
        }
        return result;
    }

    @Override
    public void saveSuggestion(long tagId, long targetTagId, double confidence) {
        SkillTag tag = rows.get(tagId);
        if (tag == null) {
            throw new IllegalArgumentException("标签不存在：" + tagId);
        }
        if (tag.tagType() != TagType.EXTERNAL) {
            throw new IllegalArgumentException("只有外部标签能保存映射建议（DC-06）");
        }
        if (confidence < 0 || confidence > 1) {
            throw new IllegalArgumentException("置信度必须在 0~1：" + confidence);
        }
        // 同步写回聚合，TagQueryService 才能从 findUnmappedExternal 的结果里读出建议列；
        // 真实实现由 SQL 直接写列、toDomain 还原，两条路径读到的必须是同一个事实。
        tag.applySuggestion(targetTagId, confidence);
        suggestions.put(tagId, new Suggestion(targetTagId, confidence));
    }

    /** 已保存的建议，供用例断言「建议不等于确认」。 */
    public java.util.Optional<Suggestion> suggestionOf(long tagId) {
        return java.util.Optional.ofNullable(suggestions.get(tagId));
    }

    public record Suggestion(long targetTagId, double confidence) {
    }

    @Override
    public void saveAll(List<SkillTag> tags) {
        if (tags == null) {
            throw new IllegalArgumentException("标签批次不能为空");
        }
        for (SkillTag tag : tags) {
            if (tag.id() == null) {
                insert(tag);
            } else {
                assertNameAbsent(tag.id(), tag);
                rows.put(tag.id(), tag);
            }
        }
    }

    @Override
    public SkillTag insertCourseTag(SkillTag tag) {
        if (tag == null || tag.tagType() != TagType.COURSE) {
            throw new IllegalArgumentException("基线维护只能新建课程技能标签（DC-06）");
        }
        return insert(tag);
    }

    @Override
    public boolean disableCourseTag(long tagId) {
        SkillTag tag = rows.get(tagId);
        if (tag == null || tag.tagType() != TagType.COURSE || disabled.contains(tagId)) {
            return false;
        }
        disabled.add(tagId);
        return true;
    }

    /** 清空并复位编号：同一 Spring 上下文里多条用例共用这个替身。 */
    public void clear() {
        rows.clear();
        suggestions.clear();
        postCounts.clear();
        disabled.clear();
        sequence = 0;
    }

    private void assertNameAbsent(long selfId, SkillTag candidate) {
        String key = candidate.normalizedName();
        for (SkillTag existing : rows.values()) {
            if (existing.id() == selfId || disabled.contains(existing.id())) {
                continue;
            }
            if (existing.normalizedName().equals(key)) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同名技能标签已存在（UK-27）：" + candidate.name());
            }
        }
    }
}
