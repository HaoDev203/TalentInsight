package com.njuit.ti.analysis.domain.port;

/**
 * 技能标签存在性读取（tasks 4.4.6 判据「`tagId` 不存在返回 `40401`，不返回空列表」）。
 *
 * <p><b>为什么单独开一个端口，而不塞进 {@link CooccurrenceReader}。</b>共现端口回答的是
 * 「A 和谁一起出现」，它天然允许空集；而这里要回答的是「这个 id 到底是不是一条技能」——
 * 两件事的口径不同：前者空集是**正常结果**（这技能没人共现），后者空集是**请求指错了资源**。
 * 混在一个端口里，实现方很容易把「查不到标签」也返回空列表，接口层就再也分不出 404 与 200。
 *
 * <p><b>为什么必须有这个判断。</b>没有它，`GET /skills/999/cooccurrence` 会返回
 * `{items: []}`——前端只会显示「暂无共现」，用户以为分析跑过了，实际是这个 id 根本不存在。
 * 这类「用合法响应掩盖错误入参」的失败最难排查，因为日志里一行异常都没有。
 *
 * <p>取数落在 `skill_tag`（`ti_analysis` 已授 SELECT，见 `V2__grants_and_views.sql`）。
 */
public interface SkillTagReader {

    /**
     * 该标签是否存在。
     *
     * @param tagId 技能标签 id；非正数一律视为不存在（不查库）
     */
    boolean exists(long tagId);
}
