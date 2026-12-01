package com.njuit.ti.governance.interfaces.dto;

import java.util.List;
import java.util.Map;

/**
 * 逐条溯源视图（`GET /posts/{id}/trace`；plan 6.2；tasks 3.10.2）。
 *
 * <p>AC-12：沿「渠道 → 采集时间 → 原始出处」串起一条帖子的一生；snapshots 与 fixes 两段
 * 分别记录采集快照与治理修复，缺一段就无法回答「这个字段谁在什么时候改过」。
 */
public record TraceVO(
        Map<String, Object> source,
        List<Map<String, Object>> snapshots,
        List<Map<String, Object>> fixes) {
}
