package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 看板筛选栏的下拉选项（tasks 4.4.21；REQ-10、AC-13、BI-08、plan v0.67）。
 *
 * <p><b>三组分开而不是一个通用的 `options[{type, id, name}]`</b>：前端要分别塞进三个
 * `select`，合并后每个消费方都得先按 `type` 过滤一遍——过滤条件写错时表现为「某个下拉
 * 混进了别组的项」，而接口本身完全合法，排查只能靠肉眼。
 *
 * <p><b>企业组的字段名是 `enterpriseId` / `enterpriseName`</b>：与
 * `FieldMaskAdvice.MASKED_FIELDS` 对齐。正常路径上教师根本拿不到企业组
 * （`enterpriseReason` 说明原因）；万一哪条路径漏了判断，脱敏会先把这两个字段剥掉，
 * 而不是让「能定位到某校外企业」的明文出现在聚合响应里。
 *
 * @param positions        启用中的标准岗位
 * @param tags             启用中的**外部**技能标签（`post_skill_tag` 关联的那一层）
 * @param enterprises      启用企业；教师为空列表
 * @param enterpriseReason 企业组不可用的原因（人话）；可用时为 {@code null}
 */
public record FilterOptionsVO(List<PositionOption> positions,
                              List<TagOption> tags,
                              List<EnterpriseOption> enterprises,
                              String enterpriseReason) {

    public FilterOptionsVO {
        positions = positions == null ? List.of() : List.copyOf(positions);
        tags = tags == null ? List.of() : List.copyOf(tags);
        enterprises = enterprises == null ? List.of() : List.copyOf(enterprises);
    }

    /** 岗位项：`category` 是「软件研发 / 数据与 AI / 测试运维」中文码值，可直接作分组标题。 */
    public record PositionOption(String id, String name, String category) {
    }

    /** 技能项：`category` 是「技能 / 工具 / 工程能力」。 */
    public record TagOption(String id, String name, String category) {
    }

    /** 企业项：字段名与脱敏集合一致，见类注释。 */
    public record EnterpriseOption(String enterpriseId, String enterpriseName) {
    }
}
