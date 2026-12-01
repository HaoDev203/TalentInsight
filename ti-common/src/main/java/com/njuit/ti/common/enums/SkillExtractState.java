package com.njuit.ti.common.enums;

/**
 * 技能抽取状态（spec 附录 B.8 :1248「已抽取 / 未抽取 / 无可抽取内容」；BI-09；db-design §8.1 CK-18）。
 *
 * <p>三态<b>不可合并</b>：JD 过短确实没有技术词（无可抽取内容，正常终态）与「抽取服务失败」
 * （未抽取，待补抽）是两件事；合并会让指标系统性偏低且不可察觉（BI-09）。按 db-design :1038，
 * 抽取失败时状态落「未抽取」且<b>不写任何标签行</b>。</p>
 *
 * <p>{@code code()} 与 DDL CHECK、spec B.8 逐字同值。对应 tasks 2.1.3 / 2.1.4。</p>
 */
public enum SkillExtractState {

    NOT_EXTRACTED("未抽取"),
    EXTRACTED("已抽取"),
    NO_CONTENT("无可抽取内容");

    private final String code;

    SkillExtractState(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 按 DB 值反查（tasks 4.2.3 的回写报文解析：{@code state} 传中文码，与 {@code job_post} 列值同源）。
     *
     * <p>查不到返回空，由调用方报 40001——三态是封闭集合（{@code CK-18}），
     * 出现第四种取值只可能是调用方拼错或用了别的口径，静默落到「未抽取」会把脏值藏起来。
     */
    public static java.util.Optional<SkillExtractState> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (SkillExtractState state : values()) {
            if (state.code.equals(trimmed)) {
                return java.util.Optional.of(state);
            }
        }
        return java.util.Optional.empty();
    }
}
