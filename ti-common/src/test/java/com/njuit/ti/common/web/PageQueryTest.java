package com.njuit.ti.common.web;

import com.njuit.ti.common.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 1.2.6：分页入参边界与出参形状（plan 6.1「分页」行）。
 *
 * <p>该任务原定由 4.3.3 覆盖，但它的完成判据点明了两个必须当场证明的边界
 * （{@code size=201} 与 {@code page=0} 都要抛 {@code 40001}），且这两条与后续接口无关，
 * 属于本类自身的不变量，故在此先行落地。
 */
@DisplayName("1.2.6 分页入参与出参")
class PageQueryTest {

    @Test
    @DisplayName("缺省值：page=1、size=20")
    void appliesDefaultsWhenAbsent() {
        PageQuery query = PageQuery.of(null, null);

        assertThat(query.page()).isEqualTo(1);
        assertThat(query.size()).isEqualTo(PageQuery.DEFAULT_SIZE).isEqualTo(20);
    }

    @Test
    @DisplayName("page 从 1 起：0 与负数都抛 40001")
    void rejectsPageBelowOne() {
        assertThatThrownBy(() -> PageQuery.of(0, 20))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);

        assertThatThrownBy(() -> PageQuery.of(-1, 20))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("size 上限 200：201 抛 40001，200 放行")
    void rejectsSizeAboveLimit() {
        assertThatThrownBy(() -> PageQuery.of(1, 201))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);
        assertThatThrownBy(() -> PageQuery.of(1, 0))
                .isInstanceOf(BusinessException.class);

        assertThat(PageQuery.of(1, 200).size()).isEqualTo(200);
    }

    @Test
    @DisplayName("offset 按 1 起算：第 3 页每页 20 条 → 偏移 40")
    void computesOffsetFromOneBasedPage() {
        assertThat(PageQuery.of(3, 20).offset()).isEqualTo(40L);
        assertThat(PageQuery.of(1, 20).offset()).isZero();
    }

    @Test
    @DisplayName("出参形状为 list/total/page/size，与 plan 6.1 一致")
    void pageResultCarriesQueryShape() {
        PageResult<String> result = PageResult.of(List.of("a", "b"), 42L, PageQuery.of(2, 20));

        assertThat(result.list()).containsExactly("a", "b");
        assertThat(result.total()).isEqualTo(42L);
        assertThat(result.page()).isEqualTo(2);
        assertThat(result.size()).isEqualTo(20);
    }

    @Test
    @DisplayName("空结果仍是四个字段齐全的对象，不是裸数组——plan 6.1 明令禁止裸数组")
    void emptyResultIsStillAnObject() {
        PageResult<String> result = PageResult.empty(PageQuery.of(1, 20));

        assertThat(result.list()).isEmpty();
        assertThat(result.total()).isZero();
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(20);
    }
}
