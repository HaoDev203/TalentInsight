package com.njuit.ti.common.web;

import java.util.List;

/**
 * 分页出参（plan 6.1「分页」行）：{@code { list, total, page, size }}。
 *
 * <p>永远是对象、不是裸数组（plan 6.1「禁止」栏）。空结果也要回 {@code list: []} + {@code total: 0}，
 * 让前端只需处理一种形状，不必为「没数据」写第二套分支。
 *
 * @param total 满足条件的总条数，不是本页条数
 */
public record PageResult<T>(List<T> list, long total, int page, int size) {

    public static <T> PageResult<T> of(List<T> list, long total, PageQuery query) {
        return new PageResult<>(list == null ? List.of() : list, total, query.page(), query.size());
    }

    public static <T> PageResult<T> empty(PageQuery query) {
        return new PageResult<>(List.of(), 0L, query.page(), query.size());
    }
}
