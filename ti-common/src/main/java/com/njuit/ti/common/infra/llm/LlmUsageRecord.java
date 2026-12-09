package com.njuit.ti.common.infra.llm;

/**
 * 一次模型调用的用量记录（tasks 5.5.8；spec REQ-48、D-43）。
 *
 * <p><b>token 三列是装箱类型、允许为 null。</b>部分 OpenAI 兼容实现（含自建推理服务）
 * 根本不回 {@code usage}。写成 0 会让「近 7 日总 token」系统性偏低，而且**看不出偏低**——
 * 这和 BI-12「不可计算不得显示 0」是同一条规矩。null 在聚合时被 {@code SUM()} 忽略，
 * 页面另给一句「N 次调用未返回 token 明细」，这才是可解释的结果。
 *
 * <p><b>{@code scene} 是模板号而非模块名</b>（{@code T-01}~{@code T-06}）：同一个模块可能调
 * 多个模板（抽取与判定是两条链路），按模块归组会把「谁在烧 token」这个问题答错。
 *
 * <p><b>{@code taskId} 可以为 null。</b>同步调用、定时任务、或登记表之外的调用都没有任务号；
 * 它只是排障线索，不是外键——任务本身是进程内的（D-38），重启后该号已不存在。
 *
 * @param scene            模板号（如 {@code T-06}），已去掉 {@code @v1} 后缀
 * @param model            当次调用实际使用的模型名
 * @param promptTokens     提示 token；响应未带 usage 时为 null
 * @param completionTokens 补全 token；同上
 * @param totalTokens      合计 token；同上
 * @param latencyMs        从发请求到拿到响应（含重试累计）的耗时
 * @param success          是否拿到合法内容
 * @param reason           降级原因（含 traceId）；成功时为 null
 * @param taskId           关联的 AI 任务号，可空
 */
public record LlmUsageRecord(
        String scene,
        String model,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        long latencyMs,
        boolean success,
        String reason,
        String taskId) {

    public LlmUsageRecord {
        if (scene == null || scene.isBlank()) {
            throw new IllegalArgumentException("调用场景（模板号）不能为空");
        }
        if (model == null || model.isBlank()) {
            // 未配置模型时也会走到这里（降级路径），此时用固定占位而非空串：
            // 空串会让「模型名」一列出现一片空白，看不出是「没配」还是「写丢了」
            model = "未配置";
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("耗时不能为负：" + latencyMs);
        }
        if (success && reason != null) {
            throw new IllegalArgumentException("成功结果不携带失败原因");
        }
        if (!success && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("降级必须给出原因");
        }
    }

    /** 从 {@code T-06@v1} 取 {@code T-06}；取不到时原样返回（由上游校验拦住）。 */
    public static String sceneOf(String templateId) {
        if (templateId == null || templateId.isBlank()) {
            return "未知";
        }
        int at = templateId.indexOf('@');
        return at > 0 ? templateId.substring(0, at) : templateId;
    }
}
