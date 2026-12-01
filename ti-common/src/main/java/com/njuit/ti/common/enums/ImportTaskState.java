package com.njuit.ti.common.enums;

import java.util.Optional;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.Map;
import java.util.Set;

/**
 * 导入任务状态（`db-design` CK-41 七值；plan 5.1 六步管道、3.5 图 3；REQ-02、AC-01/AC-02）。
 *
 * <p><b>`成功` ≠ 100% 入库。</b>行级受理下「部分行拒收」仍是成功任务——拒收明细在
 * `imp_row_result`，不靠回滚保证「要么全有要么全无」（plan 5.1「为什么不能整批原子」）。
 * 把「有拒收行」判成 `失败`，会让 AC-02 的「3 行拒收、17 行入库」这一屏永远显示失败。</p>
 *
 * <p><b>三个终态不可逆</b>：重传走新任务（`imp_task` 新行），不原地复活——否则
 * `imp_row_result` 会混入两批不同文件的行，行号再也对不回原文件。格式级错误落
 * `校验失败`，与「入库阶段不可恢复错误」的 `失败` 分开，二者处置不同（前者改文件重传，后者查故障）。</p>
 *
 * <p>转移规则只写在本类内（`TRANSITIONS`），服务层不得再写 `if`/`switch` 判状态（tasks 2.1.6）。</p>
 */
public enum ImportTaskState {

    PENDING_VALIDATION("待校验"),
    VALIDATING("校验中"),
    VALIDATION_FAILED("校验失败"),
    PENDING_STORAGE("待入库"),
    STORING("入库中"),
    SUCCESS("成功"),
    FAILED("失败");

    /**
     * 合法转移表（缺省即无出边）。写成 {@code Map} 而不是 {@code switch}：表就是文档，
     * 与 plan 3.5 图 3 的行一一对应，评审时可逐行对读。
     */
    private static final Map<ImportTaskState, Set<ImportTaskState>> TRANSITIONS = Map.of(
            PENDING_VALIDATION, Set.of(VALIDATING),
            VALIDATING, Set.of(VALIDATION_FAILED, PENDING_STORAGE),
            PENDING_STORAGE, Set.of(STORING),
            STORING, Set.of(SUCCESS, FAILED));

    private final String code;

    ImportTaskState(String code) {
        this.code = code;
    }

    /** DB 存储值，与 CK-41 逐字同值（不设第二套英文码，见 tasks v4.8 的 Q2 裁决）。 */
    public String code() {
        return code;
    }

    /** 纯判定：供界面置灰、批量校验等不需要中断流程的场合。 */
    public boolean canTransitTo(ImportTaskState target) {
        return TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    /**
     * 强制转移：非法边抛 {@code 40901}（{@code STATE_CONFLICT}），由全局异常处理器转成 HTTP 409。
     *
     * @return 目标状态，便于链式赋值 {@code task.setStatus(state.transitTo(next))}
     */
    public ImportTaskState transitTo(ImportTaskState target) {
        if (!canTransitTo(target)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "导入任务状态不允许 %s → %s", code, target == null ? "null" : target.code);
        }
        return target;
    }

    /** 按 DB 存储值反查；未知取值返回空，由调用方决定拒绝还是兜底。 */
    public static Optional<ImportTaskState> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (ImportTaskState value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
