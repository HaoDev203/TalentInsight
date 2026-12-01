package com.njuit.ti.governance.domain.repository;

import java.util.List;

/**
 * 一页数据 + 总数（治理域列表端口的统一返回类型；tasks 4.3、P-60 ⑥）。
 *
 * <p><b>为什么不用 `ti-common.web.PageResult`。</b>那是 web 层 DTO（带 `page`/`size` 回显，
 * 供 `ApiResponse` 直接序列化）；域层一旦引用它，「数据库怎么分页」就跟着「HTTP 怎么回显」
 * 一起变——某天接口改成分页游标，域层也要跟着改签名。故这里只表达端口能给出的两件事：
 * 这一页有哪些行、满足条件的一共多少行。
 *
 * <p><b>总数由端口一次给全，不靠「取全量再数」。</b>列表页的 `total` 若在应用层用
 * `list.size()` 顶替，就必须让端口返回整表（`ImportTaskController` 对行结果那样做，
 * 因为行结果本就按批次取、量级可控）；`dq_issue` 是只增的台账，全量取回来再切片的代价
 * 随运行时间线性上升，而 SQL 侧一条 `COUNT(*)` 就能给出同一个数。
 *
 * @param items 当前页的行；越界页返回空列表（不报错——翻到末页之后是正常操作）
 * @param total 满足筛选条件的总行数（与分页参数无关）
 */
public record PageSlice<T>(List<T> items, long total) {

    public PageSlice {
        items = items == null ? List.of() : List.copyOf(items);
        if (total < 0) {
            throw new IllegalArgumentException("总数不能为负：" + total);
        }
    }

    public static <T> PageSlice<T> empty() {
        return new PageSlice<>(List.of(), 0L);
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }
}
