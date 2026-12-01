package com.njuit.ti.analysis.application;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** T-01 提示词的资源化加载：全文在 `prompts/T-01.md`，代码里不拼长字符串。 */
final class ExtractPrompt {

    static final String TEMPLATE_ID = "T-01@v1";
    static final String TEXT = load();

    private ExtractPrompt() {
    }

    private static String load() {
        try {
            return new ClassPathResource("prompts/T-01.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            // 显式失败：模板缺失时不能退化成「内联一段差不多的提示词」，那会让口径无声漂移。
            throw new IllegalStateException("缺少提示词资源 prompts/T-01.md", e);
        }
    }
}
