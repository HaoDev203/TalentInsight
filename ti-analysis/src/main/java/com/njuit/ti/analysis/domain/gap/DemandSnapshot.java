package com.njuit.ti.analysis.domain.gap;

import java.util.List;
import java.util.Map;

/**
 * 需求侧标签快照（T-06 输入 {@code demand} 段；tasks 3.11.2、ai-prompts §6.2）。
 *
 * <p><b>为什么需要带 tagId 的快照，而不是直接复用既有结果类：</b>
 * {@code SkillHeatCalculator.SkillHeat} 只有技能名与得分，{@code ShortageSource.ShortageRow}
 * 是帖子级下钻行——两者都拿不到「热度 Top N 标签的 id」。而 T-06 的输出硬要求
 * {@code tagIds} 可回溯到具体标签（AC-33），没有 id 就无法做第 4 条后端校验（逐项与输入求交）。
 * 故在 domain 层补一个带 id 的只读载体，由端口组装；口径仍来自 2.4.12 / MET-02，本类不重算。
 *
 * @param hotTags      需求热度 Top N 标签（MET-07，heat 为 0~100 的热度分）
 * @param shortageTags 紧缺标签（MET-02：未被映射到任何课程技能标签的外部标签）
 * @param dataVersion  数据版本（spec :480 要求缓存键含数据版本，数据变更后旧结论不得复用）
 */
public record DemandSnapshot(List<HotTag> hotTags, List<ShortageTag> shortageTags, String dataVersion) {

    public DemandSnapshot {
        hotTags = hotTags == null ? List.of() : List.copyOf(hotTags);
        shortageTags = shortageTags == null ? List.of() : List.copyOf(shortageTags);
        if (dataVersion == null || dataVersion.isBlank()) {
            throw new IllegalArgumentException("需求侧数据版本不能为空（缓存键须含数据版本）");
        }
    }

    /**
     * 热度标签（MET-07 Top N）。
     *
     * @param tagId 技能标签 id——T-06 的 {@code tagIds} 校验以它为比对键
     * @param name  标签名（展示用）
     * @param heat  热度分，0~100
     */
    public record HotTag(long tagId, String name, double heat) {

        public HotTag {
            if (tagId <= 0) {
                throw new IllegalArgumentException("标签 id 必须为正：" + tagId);
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("标签名不能为空");
            }
            if (heat < 0 || heat > 100) {
                throw new IllegalArgumentException("热度分必须在 0~100：" + heat);
            }
        }
    }

    /**
     * 紧缺标签（MET-02）。
     *
     * @param tagId 技能标签 id
     * @param name  标签名
     */
    public record ShortageTag(long tagId, String name) {

        public ShortageTag {
            if (tagId <= 0) {
                throw new IllegalArgumentException("标签 id 必须为正：" + tagId);
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("标签名不能为空");
            }
        }
    }

    /** 需求侧全部标签 id（热标签 ∪ 紧缺标签，去重）。T-06 第 1 条后端校验的允许集合。 */
    public java.util.Set<Long> allTagIds() {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        hotTags.forEach(t -> ids.add(t.tagId()));
        shortageTags.forEach(t -> ids.add(t.tagId()));
        return java.util.Collections.unmodifiableSet(ids);
    }

    /** 标签 id → 标签名，供回填时把模型给的 id 还原成可读名称。 */
    public Map<Long, String> namesById() {
        Map<Long, String> names = new java.util.LinkedHashMap<>();
        hotTags.forEach(t -> names.putIfAbsent(t.tagId(), t.name()));
        shortageTags.forEach(t -> names.putIfAbsent(t.tagId(), t.name()));
        return java.util.Collections.unmodifiableMap(names);
    }
}
