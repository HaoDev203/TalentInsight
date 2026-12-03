package com.njuit.ti.common.enums;

import java.util.Optional;

/**
 * 数据范围（`db-design` §6.2.7 {@code sys_role.data_scope}，约束 {@code ck_role_72}；spec 4.1）。
 *
 * <p>五值与 spec 4.1 的「数据范围」列一一对应，与 {@code ck_role_72} 逐字同值：
 * 系统配置数据 → {@code 全部}；全量日志（只读）→ {@code 日志只读}；
 * 本校及区域（v2.4 起地域为全国，见 spec D-36）→ {@code 本校及区域}；校内明细 + 校外聚合 → {@code 校内明细+校外聚合}；
 * 授权范围 → {@code 授权范围}。
 *
 * <p>{@code 校内明细+校外聚合} 是教师专属的混合口径（spec 4.3）：同一账号对校内看明细、
 * 对校外只看聚合。它不是「授权范围」的一个子集——授权范围按数据集勾选，这条按**明细/聚合**分层，
 * 二者不可互相替代，故各占一值。
 *
 * <p>对应 tasks 2.3.14。
 */
public enum DataScope {

    ALL("全部"),
    SCHOOL_AND_REGION("本校及区域"),
    CAMPUS_DETAIL_OUTSIDE_AGGREGATE("校内明细+校外聚合"),
    GRANTED("授权范围"),
    LOG_READONLY("日志只读");

    private final String code;

    DataScope(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_role_72} 逐字一致。 */
    public String code() {
        return code;
    }

    /**
     * 按存储值反查（令牌里的 {@code dataScope} 存的就是这个中文值）。
     *
     * <p>反查写成方法而不是让调用方 switch 字符串：五值只有这一份定义，
     * 新增取值时漏改一处就会让「能签出、读不回」，而这种错在运行期只表现为「令牌无效」，
     * 很难反推到枚举上。
     *
     * @return 未知取值返回空，由调用方决定拒绝还是兜底（{@code AuthContext} 选择拒绝）
     */
    public static Optional<DataScope> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (DataScope value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
