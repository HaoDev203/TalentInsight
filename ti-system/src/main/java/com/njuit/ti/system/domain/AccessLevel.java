package com.njuit.ti.system.domain;

/**
 * 权限矩阵单元格的四种取值（spec 4.4 :151 图例；REQ-33/34、plan 7.2）。
 *
 * <p>与矩阵符号逐字对应：{@code —} → DENY、{@code ○} → READ、{@code ●} → WRITE、
 * {@code △} → PENDING。把符号翻成枚举是为了让判定有类型、不靠字符串比对——矩阵单元格里
 * 还有「○（仅聚合）」「○ + 下载」「●（需复核）」这类带注脚的写法，逐字比对必然漏判。
 *
 * <p><b>PENDING 不是「允许」</b>：△ 表示角色表未列明、待 OI-18 裁定，实现默认拒绝、留配置开关
 * 放开（spec 4.4 读法第 2 条）。默认值取 DENY 由矩阵查询方法保证，不靠调用方记得判断。
 */
public enum AccessLevel {

    /** —：无权限。 */
    DENY,
    /** ○：仅可查看（含「仅聚合」「+下载」「只读」等带注脚形态）。 */
    READ,
    /** ●：可操作（含「需复核」「申请」「审批」等带注脚形态，复核是流程不是权限级别）。 */
    WRITE,
    /** △：待裁定，默认按拒绝处理，可由配置开关放开。 */
    PENDING;

    /** 默认是否放行：只有 DENY / PENDING 默认拒绝。 */
    public boolean allowsByDefault() {
        return this == READ || this == WRITE;
    }
}
