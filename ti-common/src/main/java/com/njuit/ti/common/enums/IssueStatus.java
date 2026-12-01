package com.njuit.ti.common.enums;

import java.util.Optional;

/**
 * 质量问题处理状态（`db-design` §6.2.5 {@code dq_issue.status}，约束 {@code ck_dqi_48}）。
 *
 * <p>四值与 {@code ck_dqi_48} 逐字同值，且与 {@code handle_result} 的写入时机绑定：
 * <ul>
 *   <li>待处理 → 处理中：认领，只写 {@code handler_id}，不写处理结论；</li>
 *   <li>待处理/处理中 → 已处理：写结论 {@code handle_result}；</li>
 *   <li>待处理/处理中 → 已忽略：同样要写结论（为什么可以不处理）。</li>
 * </ul>
 *
 * <p><b>本枚举不写转移表</b>：{@code CK-48} 只约束取值、上游没有定义非法边（数据治理允许从
 * 「待处理」直接结案）。对照 {@link ImportTaskState}——那台的转移由 plan 3.5 图 3 逐条给出，
 * 这里没有依据就不编，避免把「没有依据的规则」写成代码后反过来约束业务。
 *
 * <p>对应 tasks 2.3.6。
 */
public enum IssueStatus {

    PENDING("待处理"),
    PROCESSING("处理中"),
    HANDLED("已处理"),
    IGNORED("已忽略");

    private final String code;

    IssueStatus(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_dqi_48} 逐字一致。 */
    public String code() {
        return code;
    }

    /**
     * 按存储值反查（与 {@link DataScope#of(String)} 同形）。
     *
     * <p>接口层的 {@code action} 收中文码（前端只认库里的那四个词），服务层要的是枚举；
     * 查不到返回空而不抛异常——「未知动作」是请求侧问题，由调用方翻译成 40001 并回显原值，
     * 在这里抛异常会让错误消息丢掉用户实际传的内容。
     */
    public static Optional<IssueStatus> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String trimmed = code.trim();
        for (IssueStatus value : values()) {
            if (value.code.equals(trimmed)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    /** 是否已结案（两种结案都要求写处理结论）。 */
    public boolean isSettled() {
        return this == HANDLED || this == IGNORED;
    }
}
