package com.njuit.ti.analysis.domain.port;

import java.util.List;

/**
 * 看板筛选栏的下拉选项（tasks 4.4.21；REQ-10、AC-13、BI-08）。
 *
 * <p><b>为什么需要这个端口</b>：`FilterBar` 的企业 / 岗位 / 技能三个 `select` 一直有
 * prop 入口，但 `DashboardView` 没有任何地方能取到候选值，页面上只剩写死的「不限」。
 * 后端 `query/summary` 的三个筛选参数早已打通（四条聚合 SQL 都带这三个条件），
 * 缺的只是「有哪些可选值」这一条只读通道。
 *
 * <p><b>不复用 governance 的两个下拉端点</b>：`/governance/std-positions` 的读白名单
 * 只有数据分析员，教师与专业负责人打开看板会 403；`/governance/tags/course-tags`
 * 返回课程标签，而本系统的技能筛选落在 `post_skill_tag.skill_tag_id`（外部技能标签）上，
 * 接错闭集不会报错、只会永远筛出 0 行。跨模块复用还会把看板可用性绑到另一个模块的
 * 权限上，故在分析域内只读自己的三张已授权对象。
 *
 * <p><b>id 用字符串</b>：前端筛选态是 `string | null`，而 `BIGINT` 直接序列化成 JSON
 * number 后，`'3' !== 3` 会让「选中的值」与「要传的值」静默不匹配——界面看起来选中了，
 * 请求却没带上。
 *
 * <p>**只读**：三条查询都落在 `ti_analysis` 已有 SELECT 权限的对象上
 * （`std_position`、`skill_tag`、`v_enterprise_for_analysis`），不新增授权、不建视图。
 */
public interface FilterOptionReader {

    /** 启用中的标准岗位全集，按产业分类与名称排序（与归一页下拉同源）。 */
    List<Option> enabledPositions();

    /**
     * 启用中的**外部**技能标签全集（`tag_type='外部技能标签'`）。
     *
     * <p>口径必须与 `post_skill_tag.skill_tag_id` 一致：`query/summary` 的 `tagId`
     * 就是按它过滤的，列课程标签进来只会让用户选到一个必然 0 行的值。
     */
    List<Option> externalTags();

    /**
     * 启用的企业全集（`v_enterprise_for_analysis`）。
     *
     * <p><b>调用方必须先按数据范围判断</b>：教师（`校内明细 + 校外聚合`）不得取企业列表，
     * 见 `QueryController#filterOptions`。把判断放在端口里会让「谁不能看」散落到 SQL 层，
     * 而 SQL 不认识角色。
     */
    List<Enterprise> enabledEnterprises();

    /** 下拉项：`id` 为字符串，`category` 是中文码值（可直接作分组标题）。 */
    record Option(String id, String name, String category) {
    }

    /**
     * 企业项：字段名刻意用 `enterpriseId` / `enterpriseName`。
     *
     * <p>与 `FieldMaskAdvice.MASKED_FIELDS` 对齐——万一某条路径漏了按角色的判断，
     * 教师拿到的是被剥掉字段的对象而不是「能定位到校外企业」的明文。
     */
    record Enterprise(String enterpriseId, String enterpriseName) {
    }
}
