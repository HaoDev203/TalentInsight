package com.njuit.ti.common.infra.llm;

import com.njuit.ti.common.crypto.AesGcmCipher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * tasks 4.4.17 / D-42：配置热加载的 TTL、逐字段合并与两类降级（spec AC-67）。
 *
 * <p><b>用可控时钟，不 sleep。</b>真的等 30 秒会让这条用例在 CI 里变成一个没人跑的慢测试；
 * 而「到期后重查」正是这段代码唯一值得测的分支。
 *
 * <p>四条判据：① TTL 内不重复查库；② 过期后重查并拿到新值（这就是「改完 30 秒生效」）；
 * ③ 环境变量锁定的字段不被库值覆盖，且来源标「环境变量」；④ 解密失败按「密钥不可用」降级，
 * **不把密文当密钥发出去**。
 */
@DisplayName("4.4.17 配置热加载（AC-67 · D-42）")
class DbLlmConfigSourceTest {

    private static final String SECRET = "reload-test-secret";

    /** 可推进的时钟：TP 通过 advancing() 推 31 秒，替代 sleep。 */
    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-05T04:00:00Z"));

        void advance(Duration duration) {
            now.updateAndGet(current -> current.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Shanghai");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    private static Map<String, Object> row(String key, String value) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("param_key", key);
        row.put("param_value", value);
        return row;
    }

    private static DbLlmConfigSource source(JdbcTemplate jdbc, MockEnvironment environment,
                                            AesGcmCipher cipher, MutableClock clock) {
        LlmProperties defaults = new LlmProperties();
        return new DbLlmConfigSource(jdbc, defaults, environment, cipher, clock,
                Duration.ofSeconds(DbLlmConfigSource.TTL_SECONDS));
    }

    @Test
    @DisplayName("TTL 内复用缓存：连续取两次只查一次库")
    void cachesWithinTtl() {
        AtomicInteger queries = new AtomicInteger();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenAnswer(invocation -> {
            queries.incrementAndGet();
            return List.of(row("ai.llm.model", "model-a"));
        });

        DbLlmConfigSource source = source(jdbc, new MockEnvironment(),
                AesGcmCipher.fromSecret(SECRET), new MutableClock());

        assertThat(source.current().getModel()).isEqualTo("model-a");
        assertThat(source.current().getModel()).isEqualTo("model-a");
        assertThat(queries.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("超过 30 秒：重新查库并拿到新值（「保存后最长 30 秒生效」的机制证据）")
    void reloadsAfterTtl() {
        List<List<Map<String, Object>>> responses = new ArrayList<>();
        responses.add(List.of(row("ai.llm.model", "old-model")));
        responses.add(List.of(row("ai.llm.model", "new-model")));
        AtomicInteger queries = new AtomicInteger();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenAnswer(invocation -> {
            int index = Math.min(queries.getAndIncrement(), responses.size() - 1);
            return responses.get(index);
        });

        MutableClock clock = new MutableClock();
        DbLlmConfigSource source = source(jdbc, new MockEnvironment(),
                AesGcmCipher.fromSecret(SECRET), clock);

        assertThat(source.current().getModel()).isEqualTo("old-model");
        clock.advance(Duration.ofSeconds(31));
        assertThat(source.current().getModel()).isEqualTo("new-model");
        assertThat(queries.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("环境变量锁定的字段不被库值覆盖，来源标「环境变量」")
    void environmentWins() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(
                row("ai.llm.base_url", "http://from-db/v1"),
                row("ai.llm.model", "model-from-db")));

        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("ti.llm.base-url", "http://from-env/v1");

        DbLlmConfigSource.Snapshot snapshot = source(jdbc, environment,
                AesGcmCipher.fromSecret(SECRET), new MutableClock()).snapshot();

        assertThat(snapshot.config().getBaseUrl()).isEqualTo("http://from-env/v1");
        assertThat(snapshot.sources().get("baseUrl")).isEqualTo("环境变量");
        // 未锁定的字段仍吃库值——逐字段合并，不是整块覆盖
        assertThat(snapshot.config().getModel()).isEqualTo("model-from-db");
        assertThat(snapshot.sources().get("model")).isEqualTo("数据库");
    }

    @Test
    @DisplayName("密钥解密失败：按「密钥不可用」降级，apiKey 置空（绝不把密文发出去）")
    void undecryptableKeyDegrades() {
        // 用另一把密钥加密，再用本进程的密钥解 → GCM 校验必然失败
        String encryptedElsewhere = AesGcmCipher.fromSecret("another-secret").encrypt("sk-real");
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(
                row("ai.llm.model", "m"),
                row("ai.llm.api_key_enc", encryptedElsewhere)));

        DbLlmConfigSource.Snapshot snapshot = source(jdbc, new MockEnvironment(),
                AesGcmCipher.fromSecret(SECRET), new MutableClock()).snapshot();

        assertThat(snapshot.config().getApiKey()).isEmpty();
        assertThat(snapshot.sources().get("apiKey")).isEqualTo("密钥不可用");
    }

    @Test
    @DisplayName("查库异常：沿用上一份快照，而不是把地址清空变成「未接入」")
    void fallsBackToPreviousSnapshot() {
        AtomicInteger queries = new AtomicInteger();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenAnswer(invocation -> {
            if (queries.getAndIncrement() == 0) {
                return List.of(row("ai.llm.base_url", "http://llm.local/v1"),
                        row("ai.llm.model", "model-a"));
            }
            throw new IllegalStateException("连接池耗尽");
        });

        MutableClock clock = new MutableClock();
        DbLlmConfigSource source = source(jdbc, new MockEnvironment(),
                AesGcmCipher.fromSecret(SECRET), clock);

        assertThat(source.current().getModel()).isEqualTo("model-a");
        clock.advance(Duration.ofSeconds(31));
        assertThat(source.current().getModel()).isEqualTo("model-a");
        assertThat(source.current().isConfigured()).isTrue();
    }

    @Test
    @DisplayName("未配 TI_SECRET_KEY：secretKeyConfigured=false（页面据此禁用密钥输入框）")
    void reportsSecretKeyAvailability() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of());

        DbLlmConfigSource.Snapshot snapshot = source(jdbc, new MockEnvironment(),
                AesGcmCipher.fromSecret(null), new MutableClock()).snapshot();

        assertThat(snapshot.secretKeyConfigured()).isFalse();
    }
}
