package com.njuit.ti.collection.domain;

import com.njuit.ti.common.enums.RowResult;


/**
 * 导入逐行结果（`db-design` §6.2.4 {@code imp_row_result}；AC-01/AC-02/AC-09）。
 *
 * <p><b>整表存成功行，不只存失败行。</b>成功行要指向入库后的 {@code postId}，否则「19 行入库」
 * 无法回溯到具体帖子；且行号是唯一能把「第 4 行缺原始链接」指回原文件的线索——文件不入库、
 * 原文脱敏后只在 {@code job_post.jd_text}，没有行号就无从对读。
 *
 * <p>三要素（行号 / 字段名 / 原因）在构造期强制：
 * <ul>
 *   <li>成功行必须带 {@code postId}，且<b>不得</b>携带任何错误码——成功行挂着错误码，
 *       后续按 {@code error_code IS NOT NULL} 统计失败数时会把成功行算进去；</li>
 *   <li>失败行必须至少给出 {@code errorCode} 或 {@code errorMessage}，且不得挂 {@code postId}
 *       （AC-09：拒收行要能逐条说明原因，而「没入库却有帖子号」是数据矛盾的强信号）。</li>
 * </ul>
 *
 * <p>对应 tasks 2.3.2。
 */
public final class ImportRowResult {

    private final Long id;
    private final Long taskId;
    private final int rowNo;
    private final RowResult result;
    private final String errorCode;
    private final String errorField;
    private final String errorMessage;
    private final Long postId;

    /**
     * @param rowNo     文件内行号，从 1 起（{@code UK-20}）；0 与负数无法指回文件
     * @param errorField AC-09 的「字段名」落点；整行级错误（如文件格式）可为空
     * @param postId    成功时必填；失败时必须为空
     */
    public ImportRowResult(Long id, Long taskId, int rowNo, RowResult result,
                           String errorCode, String errorField, String errorMessage, Long postId) {
        if (rowNo < 1) {
            throw new IllegalArgumentException("行号从 1 起，实际 " + rowNo);
        }
        this.id = id;
        this.taskId = requireArg(taskId, "所属导入任务不能为空（FK-28）");
        this.rowNo = rowNo;
        this.result = requireArg(result, "行结果不能为空（CK-42）");

        String code = trimToNull(errorCode);
        String message = trimToNull(errorMessage);
        if (result == RowResult.SUCCESS) {
            if (postId == null) {
                throw new IllegalArgumentException("成功行必须指向入库的发布帖（post_id）");
            }
            if (code != null || message != null || trimToNull(errorField) != null) {
                throw new IllegalArgumentException("成功行不得携带错误码/字段名/原因");
            }
        } else {
            if (postId != null) {
                throw new IllegalArgumentException("失败行不得挂 post_id：该行没有入库");
            }
            if (code == null && message == null) {
                throw new IllegalArgumentException("失败行必须给出错误码或原因（AC-09）");
            }
        }

        this.postId = postId;
        this.errorCode = code;
        this.errorField = trimToNull(errorField);
        this.errorMessage = message;
    }

    public Long id() {
        return id;
    }

    public Long taskId() {
        return taskId;
    }

    public int rowNo() {
        return rowNo;
    }

    public RowResult result() {
        return result;
    }

    public String errorCode() {
        return errorCode;
    }

    public String errorField() {
        return errorField;
    }

    public String errorMessage() {
        return errorMessage;
    }

    public Long postId() {
        return postId;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
    /** 必填引用缺失按「业务数据不合法」处理（IAE），不抛 NPE：{@code null} 来自调用方漏填，
     *  不是空指针解引用事故，前端应拿到 400 而不是 500。 */
    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

}
