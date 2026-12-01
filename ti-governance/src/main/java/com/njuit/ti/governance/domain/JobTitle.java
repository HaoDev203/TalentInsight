package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.NormalizeMode;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 企业职位（spec 附录 B.3、db-design §6.2.1 {@code job_title}）。
 *
 * <p>位于「待归一区」与「已归一」之间：{@code stdPositionId} 为空即未归一，
 * 未归一者不参与排行与趋势（BI-04）。
 *
 * <p>两条不变量：
 * <ol>
 *   <li>{@code rawName} **原样保留、入库后不可改写**（spec B.3）：它是归一错误的唯一追溯依据，
 *       一旦被「顺手修正」，就再也无法判断当初到底归一错了什么。故只读，且不提供 setter；</li>
 *   <li>归一方式 / 操作人 / 时间**三者同为空或同有值**（{@code ck_jt_13}）：有「怎么归的」
 *       就必须有「谁归的、什么时候归的」。半条留痕的害处是审计时答不出责任人与时间，
 *       而数据库层报错离错误来源很远，所以这里在转移期就拒绝。</li>
 * </ol>
 *
 * <p>对应 tasks 2.2.5 / 2.2.6。
 */
public final class JobTitle {

    private final Long id;
    private final String rawName;
    private final Long enterpriseId;

    private Long stdPositionId;
    private NormalizeMode normalizeMode;
    private Long normalizedBy;
    private LocalDateTime normalizedAt;

    /** 新建即「未归一」：三个留痕字段全为空。 */
    public JobTitle(Long id, String rawName, Long enterpriseId) {
        if (rawName == null || rawName.isEmpty()) {
            throw new IllegalArgumentException("职位名称原文不能为空");
        }
        this.id = id;
        this.rawName = rawName;
        this.enterpriseId = Objects.requireNonNull(enterpriseId, "所属企业不能为空");
    }

    /**
     * 名称原文不可改写。保留此方法只为把「不可改写」表达成运行期可验证的行为，
     * 而不是靠「这里没有 setter」这种只能靠人读代码发现的事实。
     *
     * @throws UnsupportedOperationException 任何调用
     */
    public void rename(String newRawName) {
        throw new UnsupportedOperationException("职位名称原文入库后不可改写（spec 附录 B.3）");
    }

    /**
     * 归一：一次写入目标岗位与三条留痕，四者必须同时给出。
     *
     * @param stdPositionId 归一到的标准岗位，不可为空
     * @param mode          归一方式，不可为空
     * @param operatorId    归一操作人，不可为空
     * @param at            归一确认时间，不可为空
     * @throws IllegalArgumentException 任一参数为空
     */
    public void normalizeTo(Long stdPositionId, NormalizeMode mode, Long operatorId, LocalDateTime at) {
        if (stdPositionId == null || mode == null || operatorId == null || at == null) {
            throw new IllegalArgumentException(
                    "归一目标岗位、方式、操作人、时间必须同时给出（ck_jt_13）");
        }
        this.stdPositionId = stdPositionId;
        this.normalizeMode = mode;
        this.normalizedBy = operatorId;
        this.normalizedAt = at;
    }

    public Long id() {
        return id;
    }

    public String rawName() {
        return rawName;
    }

    public Long enterpriseId() {
        return enterpriseId;
    }

    public Long stdPositionId() {
        return stdPositionId;
    }

    public NormalizeMode normalizeMode() {
        return normalizeMode;
    }

    public Long normalizedBy() {
        return normalizedBy;
    }

    public LocalDateTime normalizedAt() {
        return normalizedAt;
    }

    /** 未归一者不参与排行与趋势（BI-04）。 */
    public boolean isNormalized() {
        return stdPositionId != null;
    }
}
