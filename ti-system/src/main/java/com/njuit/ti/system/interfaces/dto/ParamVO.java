package com.njuit.ti.system.interfaces.dto;

import com.njuit.ti.system.domain.port.SysParamReader;

/**
 * 系统参数视图（`GET /system/params`；plan 6.2 的 `{key, value, isConfirmed}`；tasks 4.7.4）。
 *
 * <p>`value` 可空，`isConfirmed=false` 表示「采购人尚未确认」（`sys_param.is_confirmed=0`）。
 * **不把 NULL 值改写成 0 或空串**：AC-46 要求「未确认参数不得作为验收依据」，而 0 是个合法取值，
 * 前端拿 0 就会当成「已确认且为 0」（BI-12）。
 */
public record ParamVO(String key, String value, boolean isConfirmed) {

    public static ParamVO of(SysParamReader.ParamEntry entry) {
        return new ParamVO(entry.key(), entry.value(), entry.isConfirmed());
    }
}
