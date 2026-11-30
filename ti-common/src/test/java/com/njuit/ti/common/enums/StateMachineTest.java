package com.njuit.ti.common.enums;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 四张状态转移表的逐条对拍（tasks 2.1.5）。
 *
 * <p><b>期望值一律硬编码</b>，抄自 `db-design` 的值域（CK-41 / CK-56 / CK-67 / CK-77）与
 * `plan` 3.5 的图 2/3/4/5，<b>不从被测枚举反推</b>——反推等于「实现写成什么就测出什么」，
 * 转移表写错也照样全绿。</p>
 *
 * <p>矩阵覆盖全部 {@code n²} 组，而不是只挑几对：状态机的 bug 多在「本该禁止却放行」的漏边，
 * 抽样测不出来。合法的边断言放行且返回目标态；其余一律断言抛 {@code 40901}。</p>
 */
class StateMachineTest {

    // ---------------------------------------------------------------------
    // 值域：与 DDL CHECK 逐字一致（顺序也照 DDL，便于与 db-design §8.1 对读）
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("导入任务状态：CK-41 七值逐字一致")
    void importTaskStateCodes() {
        assertThat(Arrays.stream(ImportTaskState.values()).map(ImportTaskState::code).toList())
                .containsExactly("待校验", "校验中", "校验失败", "待入库", "入库中", "成功", "失败");
    }

    @Test
    @DisplayName("建议审批状态：CK-56 三值逐字一致")
    void suggestionStateCodes() {
        assertThat(Arrays.stream(SuggestionState.values()).map(SuggestionState::code).toList())
                .containsExactly("待审批", "已通过", "已驳回");
    }

    @Test
    @DisplayName("报告状态：CK-67 四值逐字一致（含「数据不完整」，非三态）")
    void reportStateCodes() {
        assertThat(Arrays.stream(ReportState.values()).map(ReportState::code).toList())
                .containsExactly("生成中", "已生成", "数据不完整", "失败");
    }

    @Test
    @DisplayName("复核状态：CK-77 四值逐字一致")
    void reviewStateCodes() {
        assertThat(Arrays.stream(ReviewState.values()).map(ReviewState::code).toList())
                .containsExactly("待复核", "已通过", "已驳回", "已过期");
    }

    // ---------------------------------------------------------------------
    // 图 3：导入任务（plan 5.1 六步管道）
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("图 3 导入任务：合法边放行、其余全部 40901")
    void importTaskTransitions() {
        Map<ImportTaskState, Set<ImportTaskState>> legal = Map.of(
                ImportTaskState.PENDING_VALIDATION, Set.of(ImportTaskState.VALIDATING),
                ImportTaskState.VALIDATING,
                Set.of(ImportTaskState.VALIDATION_FAILED, ImportTaskState.PENDING_STORAGE),
                ImportTaskState.PENDING_STORAGE, Set.of(ImportTaskState.STORING),
                ImportTaskState.STORING, Set.of(ImportTaskState.SUCCESS, ImportTaskState.FAILED));

        verifyMatrix(ImportTaskState.values(), legal, ImportTaskState::canTransitTo, ImportTaskState::transitTo);
    }

    // ---------------------------------------------------------------------
    // 图 2：课程更新建议审批（AC-31 / AC-32）
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("图 2 建议审批：待审批 → 已通过/已驳回，终态不可改判")
    void suggestionTransitions() {
        Map<SuggestionState, Set<SuggestionState>> legal = Map.of(
                SuggestionState.PENDING, Set.of(SuggestionState.APPROVED, SuggestionState.REJECTED));
        // 注：Map 只登记有出边的态；终态缺省即「无出边」，由 verifyMatrix 断言其全部非法。

        verifyMatrix(SuggestionState.values(), legal, SuggestionState::canTransitTo, SuggestionState::transitTo);
    }

    // ---------------------------------------------------------------------
    // 图 4：年度报告（一年一份，覆盖重生成）
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("图 4 年度报告：三态均可回到生成中（覆盖重生成），不是单向终态机")
    void reportTransitions() {
        Map<ReportState, Set<ReportState>> legal = Map.of(
                ReportState.GENERATING,
                Set.of(ReportState.GENERATED, ReportState.INCOMPLETE, ReportState.FAILED),
                ReportState.GENERATED, Set.of(ReportState.GENERATING),
                ReportState.INCOMPLETE, Set.of(ReportState.GENERATING),
                ReportState.FAILED, Set.of(ReportState.GENERATING));

        verifyMatrix(ReportState.values(), legal, ReportState::canTransitTo, ReportState::transitTo);
    }

    // ---------------------------------------------------------------------
    // 图 5：关键操作复核（REQ-35、BI-07）
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("图 5 复核：待复核 → 已通过/已驳回/已过期，终态不可逆")
    void reviewTransitions() {
        Map<ReviewState, Set<ReviewState>> legal = Map.of(
                ReviewState.PENDING,
                Set.of(ReviewState.APPROVED, ReviewState.REJECTED, ReviewState.EXPIRED));

        verifyMatrix(ReviewState.values(), legal, ReviewState::canTransitTo, ReviewState::transitTo);
    }

    // ---------------------------------------------------------------------
    // 终态不可逆：显式断言「无出边」，避免只靠矩阵里的 expected=false 隐式覆盖
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("终态无出边：导入 3 个、建议 2 个、复核 3 个；报告不在其列")
    void terminalStatesHaveNoOutbound() {
        List.of(ImportTaskState.VALIDATION_FAILED, ImportTaskState.SUCCESS, ImportTaskState.FAILED)
                .forEach(terminal -> assertThat(Arrays.stream(ImportTaskState.values()).anyMatch(terminal::canTransitTo))
                        .as("导入终态 %s 不应有任何出边", terminal)
                        .isFalse());

        List.of(SuggestionState.APPROVED, SuggestionState.REJECTED)
                .forEach(terminal -> assertThat(Arrays.stream(SuggestionState.values()).anyMatch(terminal::canTransitTo))
                        .as("建议终态 %s 不应有任何出边（不得原地改判，只能新提一条）", terminal)
                        .isFalse());

        List.of(ReviewState.APPROVED, ReviewState.REJECTED, ReviewState.EXPIRED)
                .forEach(terminal -> assertThat(Arrays.stream(ReviewState.values()).anyMatch(terminal::canTransitTo))
                        .as("复核终态 %s 不应有任何出边（需重新提交申请）", terminal)
                        .isFalse());

        // 反例守卫：报告「已生成」必须能回到「生成中」，否则一年一份的覆盖重生成无处落地
        assertThat(ReportState.GENERATED.canTransitTo(ReportState.GENERATING))
                .as("报告已生成态必须允许重新生成（REQ-30 一年一份、覆盖同一版本）")
                .isTrue();
    }

    // ---------------------------------------------------------------------
    // 工具：全矩阵对拍
    // ---------------------------------------------------------------------

    private static <E extends Enum<E>> void verifyMatrix(E[] values,
                                                         Map<E, Set<E>> legal,
                                                         BiPredicate<E, E> canTransit,
                                                         BiFunction<E, E, E> transit) {
        for (E from : values) {
            Set<E> allowed = legal.getOrDefault(from, Set.of());
            for (E to : values) {
                boolean expected = allowed.contains(to);
                String edge = from + " → " + to;

                assertThat(canTransit.test(from, to))
                        .as("%s：canTransitTo 应为 %s（plan 3.5 转移表）", edge, expected)
                        .isEqualTo(expected);

                if (expected) {
                    assertThat(transit.apply(from, to)).as("%s：合法边应放行并返回目标态", edge).isEqualTo(to);
                } else {
                    assertThatThrownBy(() -> transit.apply(from, to))
                            .as("%s：非法边应抛业务异常", edge)
                            .isInstanceOf(BusinessException.class)
                            .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
                }
            }
        }
    }
}
