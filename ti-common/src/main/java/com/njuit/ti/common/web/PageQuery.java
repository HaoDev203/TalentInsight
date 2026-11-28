package com.njuit.ti.common.web;

import com.njuit.ti.common.exception.BusinessException;

/**
 * 分页入参（plan 6.1「分页」行）：{@code page} 从 1 起，{@code size} 默认 20、上限 200。
 *
 * <p>越界直接抛 {@code 40001}，不做「静默夹到边界」——静默修正会让前端以为传了 500 条就拿到 500 条，
 * 实际只拿到 200 条却不自知，比报错更难查。
 *
 * <p>不可变类型：分页参数在请求处理过程中不应被改写（改了就出现「翻页翻到别的区间」这类玄学 bug）。
 */
public record PageQuery(int page, int size) {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 200;

    public PageQuery {
        if (page < 1) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "page 必须从 1 开始，收到 %s", page);
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "size 取值 1~%s，收到 %s", MAX_SIZE, size);
        }
    }

    /** 从可空的请求参数构造：{@code null} 视为未传，取默认值。 */
    public static PageQuery of(Integer page, Integer size) {
        return new PageQuery(page == null ? 1 : page, size == null ? DEFAULT_SIZE : size);
    }

    /** 转成 SQL 偏移量；{@code long} 避免深翻页时 int 溢出成负数。 */
    public long offset() {
        return (long) (page - 1) * size;
    }
}
