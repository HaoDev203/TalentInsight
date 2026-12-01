package com.njuit.ti.analysis.interfaces.dto;

/**
 * 月度需求重算请求（`POST /monthly-demands:rebuild`；plan 6.2 的手动触发端点、E-02；
 * tasks 4.4.10）。
 *
 * <p><b>为什么是「区间」而不是「月份列表」。</b>重算的典型场景是「某几个月的数据变了，
 * 补一遍」，区间表达最省事；而月份列表允许「2020-01、2026-07」这种不含中间项的选择，
 * 界面上做不出来，接口却要额外解释「中间那几个月算不算」。
 *
 * @param from 起始月 `yyyy-MM`（含），必填
 * @param to   结束月 `yyyy-MM`（含），必填且不早于 {@code from}
 */
public record RebuildRequest(String from, String to) {
}
