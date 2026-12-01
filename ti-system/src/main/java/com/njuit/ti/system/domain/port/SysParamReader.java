package com.njuit.ti.system.domain.port;

import java.util.List;

/**
 * 系统参数读取端口（tasks 4.7.4；SCN-09、AC-46、plan 6.2；P-66 最小前置）。
 *
 * <p>只读：本期只有 {@code GET /system/params}，写入（`PUT`）牵动「确认人 + 留痕 + 生效时机」
 * 三件事——`sys_param_history` 已被 DB-CUT-15 裁掉，变更只记 `sys_op_log`，而 `sys_op_log`
 * 的写入在 Phase 5 才由 `@AuditLog` 切面统一接。现在先造一个只会写的端口，等于把留痕做成两套。
 *
 * <p>**未确认是独立状态**（{@code sys_param.is_confirmed=0}，`param_value` 可为 NULL）：
 * 不能因为读不到值就报错，也不能把 NULL 转成 0——「采购人还没拍板」与「参数值就是 0」是两件事
 * （AC-46、BI-12）。
 */
public interface SysParamReader {

    /**
     * 按参数键批量读取。
     *
     * @param keys 参数键（如 {@code met07.weight.freq}）；空集合返回空列表，不返回全表——
     *             「没指定」不等于「全都要」，那会让一次误调用把整张参数表吐到前端
     * @return 命中的参数行；不存在的键不出现在结果里（由调用方按请求键做差集判断）
     */
    List<ParamEntry> findByKeys(List<String> keys);

    /**
     * @param value       参数值；未确认时可能为 {@code null}
     * @param isConfirmed 是否已由采购人确认（{@code is_confirmed}）
     */
    record ParamEntry(String key, String value, boolean isConfirmed) {
        public ParamEntry {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("参数键不能为空");
            }
        }
    }
}
