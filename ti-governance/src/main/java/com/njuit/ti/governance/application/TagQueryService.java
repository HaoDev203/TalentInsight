package com.njuit.ti.governance.application;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.domain.repository.SkillTagRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 未映射外部标签的列表查询（tasks 4.3.6；SCN-04、REQ-15、AC-20/AC-55、plan 6.2）。
 *
 * <p><b>只读，且只做一件事：把「标签」与「频次」拼在一起。</b>建议的生成与人工确认在
 * {@link TagMappingService}：那边会调模型、会写 `map_suggested_*`，是「改状态」的路径；
 * 这里是页面打开时的取数，调一次模型就为了列个表既慢又贵，还会把建议列刷成同一个批次的产物。
 *
 * <p><b>为什么频次不在 {@link SkillTag} 里。</b>它是 `post_skill_tag` 上的聚合，随采集每天变；
 * 塞进聚合会让「保存标签」顺带写进某个瞬间的数字，第二天就是过期值。故由端口一次取一批，
 * 在本文拼装——零引用的标签在端口返回里没有键，这里按 0 处理（不是「查不到」）。
 *
 * <p><b>不在这里排序。</b>按频次排序是 6.7.4 页面的事（判据只要「带频次」）；若在应用层对**一页**
 * 排序，同一条标签可能在第 1 页和第 2 页各出现一次（页内重排破坏了游标的稳定性）。
 * 跨页按频次排必须把 `ORDER BY` 下推到 SQL，属 Phase 5 适配器。
 */
@Service
public final class TagQueryService {

    private final SkillTagRepository tags;

    public TagQueryService(SkillTagRepository tags) {
        if (tags == null) {
            throw new IllegalArgumentException("技能标签仓储不能为空");
        }
        this.tags = tags;
    }

    /**
     * 未映射外部标签的一页（带引用频次）。
     *
     * @param offset 跳过行数，{@code >= 0}
     * @param limit  本页最多行数，必须为正
     * @return 与端口同序的标签页；`total` 是未映射标签总数
     * @throws BusinessException 40001 当分页参数越界
     */
    public PageSlice<UnmappedTag> unmapped(int offset, int limit) {
        if (offset < 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "未映射跳过行数不能为负：" + offset);
        }
        if (limit <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "未映射取数条数必须为正：" + limit);
        }
        PageSlice<SkillTag> page = tags.findUnmappedExternal(offset, limit);
        List<Long> ids = page.items().stream().map(SkillTag::id).toList();
        Map<Long, Integer> counts = ids.isEmpty() ? Map.of() : tags.countPosts(ids);
        List<UnmappedTag> items = new ArrayList<>(page.items().size());
        for (SkillTag tag : page.items()) {
            items.add(new UnmappedTag(tag, counts.getOrDefault(tag.id(), 0),
                    tag.mapSuggestedId(), tag.mapSuggestedScore()));
        }
        return new PageSlice<>(items, page.total());
    }

    /**
     * 未映射标签 + 频次 + 已落库建议。
     *
     * @param postCount      引用该标签的发布帖数；零引用为 0（不是 null——排序时 null 会排到最前）
     * @param suggestedId    系统建议的目标课程标签 id；无建议为 null
     * @param suggestedScore 建议置信度；无建议为 null（**不填 0**：0 是「算了但完全没把握」，
     *                       与「没算过」不是一回事，AC-55 要求两者可区分）
     */
    public record UnmappedTag(SkillTag tag, int postCount, Long suggestedId, Double suggestedScore) {

        public UnmappedTag {
            if (tag == null) {
                throw new IllegalArgumentException("标签不能为空");
            }
            if (postCount < 0) {
                throw new IllegalArgumentException("引用频次不能为负：" + postCount);
            }
        }
    }
}
