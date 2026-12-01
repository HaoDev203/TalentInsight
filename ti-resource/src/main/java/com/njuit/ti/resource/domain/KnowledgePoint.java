package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.TagType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 知识技能点（spec 附录 B.7、db-design §6.2.1 {@code knowledge_point}）。
 *
 * <p>三条不变量：
 * <ol>
 *   <li>编码形如 {@code KP-GE-01}：正则 {@code ^KP-[A-Z]{2,6}-\d{2}$}。db-design §8.2 只给了
 *       「{@code KP-} + 院系/课程缩写 + {@code NN}」而未定缩写长度，经裁决取 2~6 位大写字母，
 *       序号固定 2 位；</li>
 *   <li>关联标签必须是**课程技能标签**（D-18 锚点规则，DC-06 同理）：技能点是课程侧锚点，
 *       挂一个外部标签等于让锚点指向自己，覆盖关系立刻成环；</li>
 *   <li>「未关联标签」是**独立状态**而非空集合（DC-10）：这类技能点不计入覆盖率分母。
 *       若与「维护后删光」共用空列表，统计时分不清「尚未维护」与「已清空」，
 *       分母会随维护进度抖动。</li>
 * </ol>
 *
 * <p>对应 tasks 2.2.15 / 2.2.16。
 */
public final class KnowledgePoint {

    /** 编码规则，与 db-design §8.2 的「KP- + 缩写 + NN」对应。 */
    private static final Pattern CODE_PATTERN = Pattern.compile("^KP-[A-Z]{2,6}-\\d{2}$");

    private final Long id;
    private final Long courseId;
    private final String code;
    private final String name;
    private final List<SkillTagRef> skillTags;

    public KnowledgePoint(Long id, Long courseId, String code, String name, List<SkillTagRef> skillTags) {
        this.id = id;
        this.courseId = Objects.requireNonNull(courseId, "所属课程不能为空");
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new IllegalArgumentException("技能点编码必须形如 KP-GE-01：" + code);
        }
        this.code = code;
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("技能点名称不能为空");
        }
        this.name = name.trim();

        List<SkillTagRef> tags = skillTags == null ? List.of() : new ArrayList<>(skillTags);
        for (SkillTagRef tag : tags) {
            if (tag.type() != TagType.COURSE) {
                throw new IllegalArgumentException(
                        "知识技能点只能关联课程技能标签，实际为 " + tag.type().code());
            }
        }
        this.skillTags = List.copyOf(tags);
    }

    /** 业务唯一键：{@code 课程|编码}，与 UK-14 对应。 */
    public String uniqueKey() {
        return courseId + "|" + code;
    }

    public Long id() {
        return id;
    }

    public Long courseId() {
        return courseId;
    }

    public String code() {
        return code;
    }

    public String name() {
        return name;
    }

    public List<SkillTagRef> skillTags() {
        return skillTags;
    }

    /** 是否已关联课程标签；未关联是独立状态，不是"空集合"的另一个说法。 */
    public boolean isTagged() {
        return !skillTags.isEmpty();
    }

    /** 是否计入覆盖率分母（DC-10：未关联标签者不计入）。 */
    public boolean coverageEligible() {
        return isTagged();
    }
}
