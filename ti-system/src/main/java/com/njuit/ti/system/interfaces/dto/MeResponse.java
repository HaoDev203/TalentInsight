package com.njuit.ti.system.interfaces.dto;

import java.util.Set;

/**
 * 当前会话（tasks 4.1.1 的 {@code GET /me}；SCN-09、REQ-33）。
 *
 * <p><b>不带令牌</b>：{@code /me} 的用途是「刷新页面后恢复会话」，令牌由客户端保存，
 * 服务端再回传一次只会多一个泄露面。字段与令牌里的三个业务 claim 同源
 * （{@code userId} / {@code roles} / {@code dataScope}），前端据 {@code dataScope}
 * 决定菜单与字段显隐，不自行推算「角色 → 范围」（BI-08 的单值原则）。
 */
public record MeResponse(
        long userId,
        Set<String> roles,
        String dataScope) {
}
