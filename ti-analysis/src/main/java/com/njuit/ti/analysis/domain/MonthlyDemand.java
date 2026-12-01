package com.njuit.ti.analysis.domain;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.common.enums.HeadcountState;
import com.njuit.ti.common.enums.ValidityState;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 月度需求（spec 附录 B.5、db-design §6.2.1 {@code mth_demand}）。
 *
 * <p>统计的基本单元，唯一键 {@code (企业, 标准岗位, 统计月份)}（BI-03）。
 *
 * <p>本类最关键的一处是**人数与状态的联动**（{@code ck_mth_22}）：
 * {@code headcount == null} **当且仅当** {@code headcountState == 不可计算}。
 * 只判其一会漏——只判 null 会让「0 人」与「没算出来」混为一谈，
 * 只判状态会让「不可计算却有数」通过。
 *
 * <p>{@code validityState} 用三值而非布尔：OI-07 尚未裁决有效期长度，此时应为「未判定」。
 * 布尔装不下「未判定」，只能默认成「否」，等于把所有数据判成已过期。
 * 因此本类**不提供默认有效期天数**，只为 {@code null} 提供默认值 {@link ValidityState#UNDETERMINED}。
 *
 * <p>对应 tasks 2.2.9 / 2.2.10。
 */
public final class MonthlyDemand {

    private final Long id;
    private final Long enterpriseId;
    private final Long stdPositionId;
    private final MonthPeriod statMonth;
    private final Integer headcount;
    private final HeadcountState headcountState;
    private final int validPostCount;
    private final ValidityState validityState;
    private final String calcBatchNo;
    private final LocalDateTime computedAt;

    public MonthlyDemand(Long id, Long enterpriseId, Long stdPositionId, MonthPeriod statMonth,
                         Integer headcount, HeadcountState headcountState, int validPostCount,
                         ValidityState validityState, String calcBatchNo, LocalDateTime computedAt) {
        this.id = id;
        this.enterpriseId = Objects.requireNonNull(enterpriseId, "企业不能为空");
        this.stdPositionId = Objects.requireNonNull(stdPositionId, "标准岗位不能为空");
        this.statMonth = Objects.requireNonNull(statMonth, "统计月份不能为空");
        this.headcountState = Objects.requireNonNull(headcountState, "人数状态不能为空");

        if (headcount == null) {
            if (headcountState != HeadcountState.NOT_COMPUTABLE) {
                throw new IllegalArgumentException(
                        "人数为空时状态必须是「不可计算」（ck_mth_22）");
            }
        } else {
            if (headcountState != HeadcountState.CALCULATED) {
                throw new IllegalArgumentException(
                        "人数有值时状态必须是「已计算」（ck_mth_22）");
            }
            if (headcount < 1) {
                throw new IllegalArgumentException("招聘人数必须 ≥ 1，缺失请走「不可计算」（ck_mth_22）");
            }
        }
        this.headcount = headcount;

        if (validPostCount < 1) {
            throw new IllegalArgumentException("有效发布帖数必须 ≥ 1（ck_mth_24）");
        }
        this.validPostCount = validPostCount;

        this.validityState = validityState == null ? ValidityState.UNDETERMINED : validityState;
        this.calcBatchNo = calcBatchNo;
        this.computedAt = Objects.requireNonNull(computedAt, "计算时间不能为空");
    }

    /** 业务唯一键：{@code 企业|标准岗位|YYYY-MM}，与 UK-09 对应。 */
    public String uniqueKey() {
        return enterpriseId + "|" + stdPositionId + "|" + statMonth.text();
    }

    public Long id() {
        return id;
    }

    public Long enterpriseId() {
        return enterpriseId;
    }

    public Long stdPositionId() {
        return stdPositionId;
    }

    public MonthPeriod statMonth() {
        return statMonth;
    }

    /** 可为 {@code null}：{@code null} = 不可计算，不是 0。 */
    public Integer headcount() {
        return headcount;
    }

    public HeadcountState headcountState() {
        return headcountState;
    }

    public int validPostCount() {
        return validPostCount;
    }

    public ValidityState validityState() {
        return validityState;
    }

    public String calcBatchNo() {
        return calcBatchNo;
    }

    public LocalDateTime computedAt() {
        return computedAt;
    }
}
