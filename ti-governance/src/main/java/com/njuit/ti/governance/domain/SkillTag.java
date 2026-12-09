package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;

import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;

/**
 * 技能标签（spec 附录 B.6、db-design §6.2.1 {@code skill_tag}）。
 *
 * <p>两层结构分别建模，**不合并成一个字段**（D-18）：
 * <ul>
 *   <li>{@link TagType}：课程技能标签（锚点）/ 外部技能标签——回答「这个词是哪一侧的」；</li>
 *   <li>{@link TagDimension}：技能 / 工具 / 工程能力——回答「这个词属于哪一类」。</li>
 * </ul>
 * 合并后「课程锚点」与「技能/工具/工程能力」就再也分不开，BI-05 的分类统计与 BI-10 的
 * 紧缺判定都要靠另一个表去补，等于把单值维度又拆回多值。
 *
 * <p>映射方向不可反转（DC-06）：只有**外部标签**可以映射到**课程标签**。
 * 两个方向都拒绝——课程→外部（反向）、外部→外部（同类）。只挡反向会漏掉后者，
 * 而后者同样会让 BI-10 的「未映射即紧缺」失真。
 *
 * <p>对应 tasks 2.2.11 / 2.2.12。
 */
public final class SkillTag {

    private final Long id;
    private final String name;
    private final TagType tagType;
    private final TagDimension tagDimension;
    private final TagCreatedSource createdSource;

    private Long mappedToId;
    private Long mapConfirmedBy;
    private LocalDateTime mapConfirmedAt;
    /** 系统映射建议（未确认不生效，BI-10）；与 mappedToId 严格分两列，绝不互相顶替。 */
    private Long mapSuggestedId;
    private Double mapSuggestedScore;

    public SkillTag(Long id, String name, TagType tagType, TagDimension tagDimension,
                    TagCreatedSource createdSource) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("标签名称不能为空");
        }
        this.id = id;
        this.name = name.trim();
        this.tagType = Objects.requireNonNull(tagType, "标签类型不能为空");
        this.tagDimension = Objects.requireNonNull(tagDimension, "分类维度不能为空（单值，CK-31）");
        this.createdSource = Objects.requireNonNull(createdSource, "创建来源不能为空");
    }

    /**
     * 名称归一：与 {@link Enterprise#normalizeName(String)} 同一套规则（NFKC + 小写 + 压缩空白），
     * 保证「Java」「ＪＡＶＡ」「java」归一出同一个键。
     */
    public static String normalizeName(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("标签名称不能为空");
        }
        return Normalizer.normalize(raw, Normalizer.Form.NFKC)
                .trim()
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
    }

    /**
     * 把本标签映射到一个课程技能标签（DC-06，方向不可反转）。
     *
     * @param target      映射目标，必须是 {@link TagType#COURSE}
     * @param confirmedBy 确认人，不可为空
     * @param at          确认时间，不可为空
     * @throws IllegalArgumentException 本标签不是外部标签、目标不是课程标签、或留痕缺失
     */
    public void mapTo(SkillTag target, Long confirmedBy, LocalDateTime at) {
        if (tagType != TagType.EXTERNAL) {
            throw new IllegalArgumentException("只有外部技能标签可以映射到课程标签（DC-06）");
        }
        if (target == null || target.tagType() != TagType.COURSE) {
            throw new IllegalArgumentException("映射目标必须是课程技能标签（DC-06）");
        }
        if (target.id() == null) {
            throw new IllegalArgumentException("映射目标必须已持久化（id 不能为空）");
        }
        if (confirmedBy == null || at == null) {
            throw new IllegalArgumentException("映射确认人与确认时间必须同时给出（ck_tag_29）");
        }
        this.mappedToId = target.id();
        this.mapConfirmedBy = confirmedBy;
        this.mapConfirmedAt = at;
    }

    public Long id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String normalizedName() {
        return normalizeName(name);
    }

    public TagType tagType() {
        return tagType;
    }

    public TagDimension tagDimension() {
        return tagDimension;
    }

    public TagCreatedSource createdSource() {
        return createdSource;
    }

    public Long mappedToId() {
        return mappedToId;
    }

    public Long mapConfirmedBy() {
        return mapConfirmedBy;
    }

    public LocalDateTime mapConfirmedAt() {
        return mapConfirmedAt;
    }

    /**
     * 写入系统映射建议：只落建议列，`mapped_to_id` 保持 NULL（AC-55 / BI-10）。
     *
     * <p>置信度为 null 不是「零分」而是「没算过」，故这里只接非 null 的 0~1 值；
     * 模型判为无匹配 / 非技能词 / 需拆分时，服务层不调用本方法，建议列保持 NULL。
     */
    public void applySuggestion(long targetTagId, double confidence) {
        if (tagType != TagType.EXTERNAL) {
            throw new IllegalArgumentException("只有外部技能标签能保存映射建议（DC-06）");
        }
        if (confidence < 0 || confidence > 1 || Double.isNaN(confidence)) {
            throw new IllegalArgumentException("置信度必须在 0~1：" + confidence);
        }
        this.mapSuggestedId = targetTagId;
        this.mapSuggestedScore = confidence;
    }

    public Long mapSuggestedId() {
        return mapSuggestedId;
    }

    public Double mapSuggestedScore() {
        return mapSuggestedScore;
    }

    /** 未映射的外部标签计入紧缺（BI-10）。 */
    public boolean isMapped() {
        return mappedToId != null;
    }
}
