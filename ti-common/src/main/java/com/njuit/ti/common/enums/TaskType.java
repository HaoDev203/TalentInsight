package com.njuit.ti.common.enums;

/**
 * 导入任务类型（`db-design` §6.2.3 {@code imp_task.task_type}，`V1__init_schema.sql` 约束 {@code ck_impt_40}）。
 *
 * <p>三值与 {@code ck_impt_40} 逐字同值。取值与 {@link SourceChannel} 后三项字面相同但**语义不同**：
 * 后者描述「数据从哪来」，本枚举描述「这一批是怎么进来的」，同一渠道既可走模板导入也可走接口接入，
 * 故不复用、不合并（写库时两列各存各的）。
 *
 * <p>对应 tasks 2.3.2。
 */
public enum TaskType {

    TEMPLATE_IMPORT("模板导入"),
    API_INTEGRATION("接口接入"),
    MANUAL_ENTRY("手工补录");

    private final String code;

    TaskType(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_impt_40} 逐字一致。 */
    public String code() {
        return code;
    }
}
