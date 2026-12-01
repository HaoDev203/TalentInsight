package com.njuit.ti.analysis.infra.client;

import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.analysis.infra.client.dto.ExtractStateWriteRequest;
import com.njuit.ti.common.enums.SkillExtractState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PutMapping;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Feign 适配器的静态契约（tasks 3.4.15；plan 6.2、S-06）。 */
class FeignSkillExtractStateWriterTest {

    @Test
    @DisplayName("@FeignClient 指向 ti-collection；PUT 路径与 plan 6.2 逐字一致")
    void annotationsMatchContract() throws Exception {
        FeignClient feign = FeignSkillExtractStateWriter.class.getAnnotation(FeignClient.class);
        assertThat(feign).isNotNull();
        assertThat(feign.name()).isEqualTo("ti-collection");

        PutMapping put = FeignSkillExtractStateWriter.class.getMethod("send", ExtractStateWriteRequest.class)
                .getAnnotation(PutMapping.class);
        assertThat(put).isNotNull();
        assertThat(put.value()).containsExactly("/api/v1/collection/posts/skill-extract-status");
    }

    @Test
    @DisplayName("报文恰为四字段，不含 extractAt（服务端置时间）")
    void payloadHasExactlyFourFields() {
        assertThat(Arrays.stream(ExtractStateWriteRequest.Item.class.getRecordComponents())
                .map(c -> c.getName()).toList())
                .containsExactly("postId", "state", "retryCount", "nextRetryAt");
    }

    @Test
    @DisplayName("值对象→报文：状态取中文码、nextRetryAt 转 ISO 串，null 原样留空")
    void translatesFourFields() {
        AtomicReference<ExtractStateWriteRequest> sent = new AtomicReference<>();
        FeignSkillExtractStateWriter writer = new FeignSkillExtractStateWriter() {
            @Override
            public void send(ExtractStateWriteRequest request) {
                sent.set(request);
            }
        };

        writer.writeBatch(List.of(
                new ExtractStateChange(1001L, SkillExtractState.NOT_EXTRACTED, 2,
                        Instant.parse("2026-11-30T02:01:00Z")),
                new ExtractStateChange(1002L, SkillExtractState.EXTRACTED, 0, null)));

        assertThat(sent.get().items()).hasSize(2);
        assertThat(sent.get().items().get(0)).isEqualTo(new ExtractStateWriteRequest.Item(
                1001L, "未抽取", 2, "2026-11-30T02:01:00Z"));
        assertThat(sent.get().items().get(1).nextRetryAt()).isNull();
    }

    @Test
    @DisplayName("空批不发请求，直接拒绝")
    void rejectsEmptyBatch() {
        FeignSkillExtractStateWriter writer = request -> {
            throw new AssertionError("空批不应发请求");
        };
        assertThatThrownBy(() -> writer.writeBatch(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("S-06：源码不引用 interfaces.dto、不硬编码 Authorization（令牌由 common 拦截器注入）")
    void noDtoReuseOrHardcodedToken() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/njuit/ti/analysis/infra/client"
                + "/FeignSkillExtractStateWriter.java"), StandardCharsets.UTF_8);
        assertThat(source.lines().filter(line -> line.startsWith("import ")))
                .noneMatch(line -> line.contains("interfaces.dto"));
        assertThat(source).doesNotContain("Authorization", "Bearer ");
    }
}
