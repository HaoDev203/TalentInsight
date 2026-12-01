package com.njuit.ti.analysis.application;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * T-06 课程缺口归纳提示词的资源化加载（tasks 3.11.2；ai-prompts §6.3）。
 *
 * <p>全文在 {@code prompts/T-06.md}，代码里不拼长字符串——ai-prompts §0.5 明写「模板正文以文档为准，
 * 代码里不得内联硬编码 Prompt」。与 {@link ExtractPrompt} 同一手法。
 *
 * <p><b>模板版本随资源走</b>：{@code T-06@v1} 写进每次调用的 {@code templateId}，改一个字就要升版本
 * （ai-prompts §0.5）——同一批数据半年后重算结论不同，必须能回答「是哪一版模板产出的」。
 */
final class CurriculumGapPrompt {

    static final String TEMPLATE_ID = "T-06@v1";
    static final String TEXT = load();

    private CurriculumGapPrompt() {
    }

    private static String load() {
        try {
            return new ClassPathResource("prompts/T-06.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            // 显式失败：模板缺失时不能退化成「内联一段差不多的提示词」，那会让口径无声漂移。
            throw new IllegalStateException("缺少提示词资源 prompts/T-06.md", e);
        }
    }
}
