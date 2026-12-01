package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.PositionCreatedSource;
import com.njuit.ti.common.enums.PositionStatus;

import java.util.Objects;

/**
 * 标准岗位（spec 附录 B.2、db-design §6.2.1 {@code std_position}）。
 *
 * <p>**{@code aiRelated} 的类型是 {@link Boolean} 而不是 {@code boolean}**，这是本类最重要的一处设计：
 * 判定结果有「是 / 否 / 未判定」三态（D-35），用基本类型会让「未判定」在拆箱时自动变成
 * {@code false}，MET-03 的分子当场偏低，而且这种偏差在代码里看不出来（没有报错，只是少算了）。
 * 可空的包装类型让「把未判定当否」这件事在类型层面就写不出来。
 *
 * <p>停用岗不参与排行，但历史数据仍可查，故 {@link #isRankable()} 只答「能否进排行」，
 * 不答「是否存在」。
 *
 * <p>对应 tasks 2.2.3 / 2.2.4。
 */
public final class StandardPosition {

    private final Long id;
    private final String name;
    private final PositionCategory category;
    private final Boolean aiRelated;
    private final PositionStatus status;
    private final PositionCreatedSource createdSource;

    public StandardPosition(Long id, String name, PositionCategory category, Boolean aiRelated,
                            PositionStatus status, PositionCreatedSource createdSource) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("标准岗位名称不能为空");
        }
        this.id = id;
        this.name = name.trim();
        this.category = Objects.requireNonNull(category, "岗位分类不能为空");
        this.aiRelated = aiRelated;
        this.status = Objects.requireNonNull(status, "状态不能为空");
        this.createdSource = Objects.requireNonNull(createdSource, "来源不能为空");
    }

    public Long id() {
        return id;
    }

    public String name() {
        return name;
    }

    public PositionCategory category() {
        return category;
    }

    /** {@code true}=是、{@code false}=否、{@code null}=未判定；未判定不得计入 MET-03 分子。 */
    public Boolean aiRelated() {
        return aiRelated;
    }

    public PositionStatus status() {
        return status;
    }

    public PositionCreatedSource createdSource() {
        return createdSource;
    }

    /** 停用岗不参与排行（spec B.2）。 */
    public boolean isRankable() {
        return status == PositionStatus.ACTIVE;
    }

    public StandardPosition disable() {
        return new StandardPosition(id, name, category, aiRelated,
                PositionStatus.DISABLED, createdSource);
    }
}
