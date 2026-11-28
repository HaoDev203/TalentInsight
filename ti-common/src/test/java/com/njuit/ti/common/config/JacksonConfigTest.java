package com.njuit.ti.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * tasks 1.2.8：全局序列化约定（plan 6.1「时间」行、spec B.0「未标注」语义）。
 *
 * <p>四条约定各有其存在理由：
 * <ul>
 *   <li>{@code null} 保留——业务上「未标注」与「值为 0」是两回事，剔除 {@code null} 会让前端
 *       无法区分「没有这个字段」和「有字段但没判定」（DB-CF-03 的三态就靠它表达）；</li>
 *   <li>{@code Long} → 字符串——JS 的安全整数上限是 2^53-1，雪花 ID 一旦按数字下发就被抹掉低位；</li>
 *   <li>ISO-8601 而非时间戳数组——plan 6.1 明确 {@code 2026-11-23T10:30:00+08:00} 这种可读形式；</li>
 *   <li>东八区——全员在同一个时区看数据，不能让服务器时区决定统计口径。</li>
 * </ul>
 */
@DisplayName("1.2.8 全局 Jackson 定制")
class JacksonConfigTest {

    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        new JacksonConfig().tiJacksonCustomizer().customize(builder);
        mapper = builder.build();
    }

    @Test
    @DisplayName("null 字段保留，不被序列化器剔除")
    void keepsNullFields() throws Exception {
        String json = mapper.writeValueAsString(
                new Payload(null, 1L, 1, LocalDateTime.of(2026, 11, 23, 10, 30, 0), null));

        assertThat(json).contains("\"rawName\":null");
    }

    @Test
    @DisplayName("Long 输出为带引号字符串，int 仍是数字")
    void serializesLongAsStringButKeepsIntAsNumber() throws Exception {
        long snowflake = 9007199254740993L; // 2^53+1，JS 按 number 解析会变成 ...992
        String json = mapper.writeValueAsString(
                new Payload("Java", snowflake, 3, LocalDateTime.of(2026, 11, 23, 10, 30, 0), null));

        assertThat(json).contains("\"postId\":\"" + snowflake + "\"");
        assertThat(json).contains("\"retryCount\":3");
    }

    @Test
    @DisplayName("时间输出 ISO-8601 字符串而非时间戳数组，且带 +08:00 偏移")
    void serializesTimeAsIso8601WithOffset() throws Exception {
        String json = mapper.writeValueAsString(new Payload("Java", 1L, 1,
                LocalDateTime.of(2026, 11, 23, 10, 30, 0),
                OffsetDateTime.of(2026, 11, 23, 10, 30, 0, 0, ZoneOffset.ofHours(8))));

        assertThat(json).contains("\"collectedAt\":\"2026-11-23T10:30:00\"");
        assertThat(json).contains("\"publishedAt\":\"2026-11-23T10:30:00+08:00\"");
        assertThat(json).doesNotContain("[2026,11,23");
    }

    /** 只为承载上述四种类型，无业务含义。 */
    record Payload(String rawName, Long postId, int retryCount,
                   LocalDateTime collectedAt, OffsetDateTime publishedAt) {
    }
}
