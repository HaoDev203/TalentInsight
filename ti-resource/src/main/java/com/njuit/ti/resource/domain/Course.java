package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.CourseStatus;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 课程（spec 附录 B.7、db-design §6.2.1 {@code course}）。
 *
 * <p>学分用 {@link BigDecimal}：{@code DECIMAL(4,1)} 是十进制定点语义，用 {@code double}
 * 会在「总学分是否达标」这类比较里引入二进制浮点误差。
 *
 * <p>状态只有三个合法值，**不实现 {@code canTransitTo()}**——课程状态的转移规则
 * （在用 ↔ 停开 ↔ 拟新增）在 spec / plan 中均未定义，spec B.7 只说明「拟新增由课程更新建议产生」。
 * 没有上游转移表就写流转判定，等于编造业务规则。
 *
 * <p>对应 tasks 2.2.13 / 2.2.14。
 */
public final class Course {

    private final Long id;
    private final String name;
    private final String major;
    private final BigDecimal credit;
    private final int hours;
    private final CourseStatus status;

    public Course(Long id, String name, String major, BigDecimal credit, int hours, CourseStatus status) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("课程名称不能为空");
        }
        if (major == null || major.trim().isEmpty()) {
            throw new IllegalArgumentException("适用专业不能为空");
        }
        if (credit == null || credit.signum() <= 0) {
            throw new IllegalArgumentException("学分必须 > 0（ck_35）");
        }
        if (hours <= 0) {
            throw new IllegalArgumentException("学时必须 > 0（ck_36）");
        }
        this.id = id;
        this.name = name.trim();
        this.major = major.trim();
        this.credit = credit;
        this.hours = hours;
        this.status = Objects.requireNonNull(status, "课程状态不能为空");
    }

    /** 状态变更产生新实例；停开不是删除，历史数据仍可查。 */
    public Course withStatus(CourseStatus newStatus) {
        return new Course(id, name, major, credit, hours, newStatus);
    }

    public Long id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String major() {
        return major;
    }

    public BigDecimal credit() {
        return credit;
    }

    public int hours() {
        return hours;
    }

    public CourseStatus status() {
        return status;
    }
}
