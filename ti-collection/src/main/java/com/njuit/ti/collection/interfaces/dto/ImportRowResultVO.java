package com.njuit.ti.collection.interfaces.dto;

/**
 * 逐行结果视图（`GET /import-tasks/{id}/rows`；plan 6.2；tasks 3.10.1 / 5.3.10）。
 *
 * <p>前四个字段与 plan 6.2 的 `{rowNo, status, errorField, reason}` 逐字对应——「逐条列出
 * 失败原因」是 AC-02 的验收项，reason 不可省。
 *
 * <p><b>v4.91 追加两个字段，前四个不动</b>（新增列而非替换，老调用方照常工作）：
 * <ul>
 *   <li>{@code tagNames} 非空 → 命中（逗号分隔的标签名）；</li>
 *   <li>{@code tagNames} 空且 {@code tagError} 空 → **未命中**（判定为与岗位无关，是结论）；</li>
 *   <li>{@code tagError} 非空 → **未打标**（模型不可用/解析失败，是故障）。</li>
 * </ul>
 * 三种状态在界面上必须可区分：把后两者都渲染成「—」，就是用空值冒充「AI 判过了」（BI-09）。
 */
public record ImportRowResultVO(
        int rowNo,
        String status,
        String errorField,
        String reason,
        String tagNames,
        String tagError) {
}
