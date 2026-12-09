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

    /**
     * 软删时给课名加的墓碑后缀（tasks 4.5.9、db-design DBD-04）：`原名（已删除#id）`。
     *
     * <p><b>为什么删一门课还要改它的名字</b>：`uk_course_name` 是 `(name, is_deleted)`，
     * 同一课名在库里只容**一条**已删记录。原样保留课名，就意味着「删 X → 重建 X → 再删 X」
     * 第二次必撞 `1062`，而运行账号对 `course` 没有 `DELETE`（`D-41`），界面上也没有归档入口
     * ——那门课从此再也删不掉（真机 2026-12-08 实测 `Duplicate entry '1-1'`）。
     * 把名字改成带 id 的墓碑名后：名字立刻可复用，已删行仍留在库里当历史锚点，
     * 且每条已删行的名字互不相同、不会互相撞键。
     *
     * <p><b>为什么按码点截断</b>：`VARCHAR(120)` 限的是**字符**不是字节。`String.length()`
     * 把 4 字节字符（emoji）算成 2 个字符，用它截断会切在代理对中间，存进库成乱码；
     * 而按码点算多出的那 1 个字符又会让 `INSERT/UPDATE` 撞 `1406 Data too long`，
     * 删除动作直接变 50000。
     */
    public static String tombstoneName(String name, long id) {
        String suffix = "（已删除#" + id + "）";
        int room = 120 - suffix.length();
        String base = name;
        if (name.codePointCount(0, name.length()) > room) {
            base = name.substring(0, name.offsetByCodePoints(0, room));
        }
        return base + suffix;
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
