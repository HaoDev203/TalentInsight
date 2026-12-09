package com.njuit.ti.analysis.application;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 提示词正文与解析器的结构契约（ai-prompts v0.16 §6.3 第 6/7 条）。
 *
 * <p><b>这条测试是被真机打出来的。</b>2026-12-05 首次用真实 `deepseek-chat` 调用，
 * 模型返回 {@code {"directions": [...]}}——语义完全正确，结构不合约，`parseGaps` 报
 * 「响应缺少 gaps 数组」，整次分析降级为「分析不可用」，而 {@code ai_call_log} 那一行
 * 记的是「成功」（它记调用成败，不记业务解析）。
 *
 * <p>根因不是模型不听话，是 v1 正文只写了「只输出 JSON」、没写字段名：§6.4 的输出契约
 * 一直存在，但那是写给人看的文档，不是发给模型的正文。**契约写在文档里不等于模型知道它。**
 *
 * <p>所以这里锁三件事：① 正文里确实出现了 {@code gaps} 顶层键与三个元素字段名；
 * ② 空结果也要求显式给 {@code {"gaps": []}} 而不是省略键；③ 模板号已随正文升到 v2。
 * 谁以后改正文把 schema 删掉，这条会红——而不是等下一次真机调用才发现。
 */
class CurriculumGapPromptContractTest {

    private static String promptText() throws IOException {
        return new ClassPathResource("prompts/T-06.md").getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("正文自带输出 schema：顶层键 gaps + 三个元素字段名")
    void promptDeclaresOutputSchema() throws IOException {
        String text = promptText();

        assertThat(text)
                .as("缺少顶层 gaps 键：模型会自行挑一个键名（实测用了 directions）")
                .contains("\"gaps\"");
        assertThat(text).as("缺少 title 字段名").contains("\"title\"");
        assertThat(text).as("缺少 tagIds 字段名").contains("\"tagIds\"");
        assertThat(text)
                .as("缺少 partiallyCoveredCourses 字段名")
                .contains("\"partiallyCoveredCourses\"");
    }

    @Test
    @DisplayName("空结果必须显式输出 {\"gaps\": []}，不得省略键")
    void promptRequiresExplicitEmptyArray() throws IOException {
        // 省略 gaps 键与「本校不缺」在解析层无法区分：一个报不可用，一个报依据不足。
        assertThat(promptText()).contains("{\"gaps\": []}");
    }

    @Test
    @DisplayName("正文里明写「顶层键名必须是 gaps」，不给模型留选择余地")
    void promptPinsTheTopLevelKey() throws IOException {
        assertThat(promptText()).contains("顶层键名必须是");
    }

    @Test
    @DisplayName("模板号随正文升到 T-06@v2（改一个字就要升版本）")
    void templateIdMatchesRevisedPrompt() {
        assertThat(CurriculumGapPrompt.TEMPLATE_ID).isEqualTo("T-06@v2");
    }
}
