package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ErrorCode;

import java.util.Set;

/**
 * 数据范围解析（plan 7.3 注入条件表；spec REQ-33、AC-13、BI-08）。
 *
 * <p>把 {@link AuthContext#dataScope()} 翻译成查询层可执行的三件事：是否只查校内、是否只读、
 * 以及聚合结果里要剔除哪些字段。**范围只从令牌来**，本类不读请求参数、不读库，
 * 也不做「角色 → 范围」的二次折算（那是登录侧的事，写两处必漂移）。
 *
 * <p>三个刻意的不作为：
 * <ol>
 *   <li>**不写 {@code default} 分支**：{@link DataScope} 新增取值时在编译期就暴露，
 *       而不是运行期安静落到某个兜底分支上多看或少看数据；</li>
 *   <li>**{@code 全部} 不解成「业务数据全部」**：该取值在 spec 4.1 里是「系统配置数据」，
 *       系统管理员对业务数据行本就没有权限（spec 4.4 :182、plan 7.2），故直接拒
 *       {@link ErrorCode#NO_PERMISSION}；</li>
 *   <li>**{@code 授权范围} 不猜**：plan 7.3 要求「按授权数据源过滤」，但库中没有授权表
 *       （{@code sys_perm} / {@code sys_role_perm} 已 DB-CUT-14 裁撤），没有可执行的过滤条件。
 *       既不当作「全可见」（越权）也不当作「全不可见」（安全管理员与数据分析员会用不了任何数据），
 *       而是显式失败并指向缺口 P-29。</li>
 * </ol>
 *
 * <p>{@link QueryShape} 由**服务端接口**决定（明细接口传 {@code DETAIL}、聚合接口传
 * {@code AGGREGATE}），绝不能从请求参数取：否则教师自报「聚合」就能跳过
 * {@code enterprise.is_internal = 1} 去看校外明细，BI-08 当场失效。
 *
 * <p>对应 tasks 2.4.20（用例 2.4.19）。
 */
public class DataScopeResolver {

    /** 查询形态：决定同一数据范围在明细与聚合两种接口下的不同约束（plan 7.3）。 */
    public enum QueryShape {
        /** 明细查询：结果可唯一定位到某条帖子/某家企业（spec 4.3）。 */
        DETAIL,
        /** 聚合查询：结果只到统计量，不得携带企业级明细字段。 */
        AGGREGATE
    }

    /**
     * 查询约束（值对象；tasks 2.4.20 原文写作「{@code DataScope} 值对象」，与 2.3.14 的
     * {@link DataScope} 枚举重名，按 P-30 改名）。
     *
     * @param internalOnly 是否只查校内企业（{@code enterprise.is_internal = 1}）
     * @param readOnly     是否只读（写操作须拒绝）
     * @param hiddenFields 聚合结果中要剔除的字段名，空集合表示不剔除
     */
    public record DataScopeConstraint(boolean internalOnly, boolean readOnly, Set<String> hiddenFields) {

        public DataScopeConstraint {
            if (hiddenFields == null) {
                throw new IllegalArgumentException("剔除字段集合不能为 null，无剔除时应传空集合");
            }
            for (String field : hiddenFields) {
                if (field == null || field.isBlank()) {
                    throw new IllegalArgumentException("剔除字段名不能为空");
                }
            }
            hiddenFields = Set.copyOf(hiddenFields);
        }
    }

    /** 专业负责人：本校 + 区域，不加企业过滤、不剔字段、可写。 */
    private static final DataScopeConstraint UNFILTERED = new DataScopeConstraint(false, false, Set.of());

    /** 审计员：全量只读（plan 7.2「全部只读」，无任何写权限）。 */
    private static final DataScopeConstraint READ_ONLY = new DataScopeConstraint(false, true, Set.of());

    /** 教师·明细：只查校内，校内企业名称与链接本就在可见范围内，无需剔字段。 */
    private static final DataScopeConstraint INTERNAL_ONLY =
            new DataScopeConstraint(true, false, Set.of());

    /**
     * 解析当前请求的数据范围约束。
     *
     * @throws IllegalArgumentException 入参为 null（编程错误，40001）
     * @throws BusinessException        {@code NO_PERMISSION}：该范围不参与业务数据查询，
     *                                  或该范围缺少可执行的过滤依据（P-29）
     */
    public DataScopeConstraint resolve(AuthContext auth, QueryShape shape) {
        if (auth == null) {
            throw new IllegalArgumentException("当前用户上下文不能为空");
        }
        if (shape == null) {
            throw new IllegalArgumentException("查询形态不能为空（明细接口传 DETAIL，聚合接口传 AGGREGATE）");
        }
        return switch (auth.dataScope()) {
            case CAMPUS_DETAIL_OUTSIDE_AGGREGATE -> shape == QueryShape.DETAIL
                    ? INTERNAL_ONLY
                    // 每次新建集合：不把同一实例交给不同调用方，避免日后有人往共享常量上打补丁
                    : new DataScopeConstraint(false, false,
                            Set.of("enterpriseName", "postUrl", "enterpriseId"));
            case SCHOOL_AND_REGION -> UNFILTERED;
            case LOG_READONLY -> READ_ONLY;
            case ALL -> throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "系统管理员不参与业务数据查询（spec 4.4「所有业务数据行均为 — 或 ○」）");
            case GRANTED -> throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "「授权范围」缺少授权数据载体，无法确定可见数据（缺口 P-29，待授权表落地）");
        };
    }
}
