package com.njuit.ti.system.interfaces.dto;

import java.util.Set;

/**
 * 登录响应（tasks 3.10.6 判据：含 token / 角色 / 数据范围三项）。
 *
 * <p>dataScope 是登录时按角色折算出的单值（plan 2.6），下游数据范围判定只消费它（BI-08），
 * 不在业务服务里重新算「角色 → 范围」，否则两处口径必漂移。
 */
public record LoginResponse(
        String token,
        Set<String> roles,
        String dataScope,
        Long userId) {
}
