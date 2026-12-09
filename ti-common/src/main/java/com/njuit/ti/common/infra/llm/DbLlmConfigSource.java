package com.njuit.ti.common.infra.llm;

import com.njuit.ti.common.crypto.AesGcmCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 读库的模型配置源（tasks 4.4.19 / 5.5.9；spec D-39 v3.0、D-42）。
 *
 * <p><b>解决的问题：</b>{@code ti.llm.*} 原先是启动期绑定的 {@code @ConfigurationProperties}，
 * 页面写库之后进程看不到。本类把「取配置」变成「每 30 秒最多查一次库，再与环境变量合并」。
 *
 * <p><b>为什么在 {@code ti-common} 而不是 {@code ti-analysis}（v0.44 下沉）。</b>
 * 这份配置是**全项目唯一的一份**：管理员在配置页填一次，所有会调模型的服务都读它。
 * v3.0 时只有 `ti-analysis` 调模型，实现就放在它自己的模块里；`ti-collection` 接入
 * 导入字段映射（T-05）之后，同一份实现被两个服务需要，留在任一方的模块里都会造成
 * 「另一份是复制品」——复制品的第一天后就会与原件分叉。因此下沉为公共件，
 * 由 {@code LlmAutoConfiguration} 按开关装配，谁需要谁打开。
 *
 * <p><b>为什么不是 {@code @Repository}。</b>放公共模块后若继续用注解，七个服务的组件扫描
 * 都不会扫到它（它们的 {@code @SpringBootApplication} 只扫 {@code com.njuit.ti.<模块>}），
 * 要么改成「扫描公共包」（等于把所有公共件都变成默认装配），要么放宽扫描范围——
 * 两条路都比「在自动配置里按 {@code ti.llm.config-source=db} 显式装配」更难说清。
 *
 * <p><b>30 秒 TTL 而不是每次调用读库</b>（D-42）：模型调用本来就要几秒到几十秒，
 * 30 秒的配置延迟对验收没有影响；反过来每次调用都查一次库，会让每个分析请求多一次
 * 数据库往返，而配置变更本身一个月也不会发生几次。
 *
 * <p><b>查库失败回落上一份快照</b>，而不是回落空配置：配置读不出来时若把地址清空，
 * 会瞬间让「已接入」变成「未接入」，把一次数据库抖动放大成一次功能中断。
 *
 * <p><b>解密失败按「密钥不可用」处理</b>：换过 {@code TI_SECRET_KEY} 或密文损坏时，
 * **不能把密文当密钥发出去**（那会得到一串 401，看起来像模型拒绝服务）。
 *
 * <p><b>逐字段合并，不是整块覆盖。</b>环境变量固定了地址、页面上只改模型名，是合法组合；
 * 整块覆盖会让「页面改了但没生效」。
 */
public class DbLlmConfigSource implements LlmConfigSource {

    private static final Logger log = LoggerFactory.getLogger(DbLlmConfigSource.class);

    /** 配置生效延迟上限（秒）；页面对外承诺的就是这个数，改这里等于改对外口径。 */
    public static final int TTL_SECONDS = 30;

    static final String KEY_BASE_URL = "ai.llm.base_url";
    static final String KEY_MODEL = "ai.llm.model";
    static final String KEY_API_KEY_ENC = "ai.llm.api_key_enc";
    static final String KEY_ENABLED = "ai.llm.enabled";
    static final String KEY_TIMEOUT = "ai.llm.timeout_ms";

    private static final String ENV_BASE_URL = "ti.llm.base-url";
    private static final String ENV_MODEL = "ti.llm.model";
    private static final String ENV_API_KEY = "ti.llm.api-key";
    private static final String ENV_TIMEOUT = "ti.llm.timeout-ms";
    private static final String ENV_ENABLED = "ti.llm.enabled";

    /**
     * {@code null} = 当前上下文没有 DataSource（测试里排除了自动配置），此时退化为「只用环境变量」。
     *
     * <p><b>为什么允许 null 而不是要求必有库</b>（2026-12-05 真机踩到）：{@code ti-analysis} 的
     * 单测上下文把 {@code DataSourceAutoConfiguration} 排除掉了，而生产恰好相反。
     * 若把「有库」写成构造期硬要求，两个上下文只能活一个。装配处用
     * {@code ObjectProvider<JdbcTemplate>} 惰性取 + 这里运行期判空，两种上下文都能启动；
     * 页面据 {@link #backedByDatabase()} 决定要不要承诺「最长 N 秒生效」。
     */
    private final JdbcTemplate jdbc;
    private final LlmProperties defaults;
    private final Environment environment;
    private final AesGcmCipher cipher;
    private final Clock clock;
    private final Duration ttl;

    private volatile Snapshot cached;

    /**
     * 测试构造：可控时钟与 TTL，避免用例真的 sleep 30 秒。
     *
     * <p>生产装配在 {@code LlmAutoConfiguration#llmConfigSource}：那里做
     * {@code ObjectProvider} 取库、按 TTL_SECONDS 传时钟。本类只保留这一个构造器，
     * 是因为「有几种取库方式」是装配层的事，不该在实现里多开一个入口。
     */
    public DbLlmConfigSource(JdbcTemplate jdbc, LlmProperties defaults, Environment environment,
                             AesGcmCipher cipher, Clock clock, Duration ttl) {
        this.jdbc = jdbc;
        this.defaults = Objects.requireNonNull(defaults, "默认配置不能为空");
        this.environment = Objects.requireNonNull(environment, "Environment 不能为空");
        this.cipher = Objects.requireNonNull(cipher, "加解密器不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
        this.ttl = Objects.requireNonNull(ttl, "TTL 不能为空");
        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("TTL 必须为正：" + ttl);
        }
    }

    @Override
    public LlmProperties current() {
        return snapshot().config();
    }

    /**
     * 本实例背后是否真有数据库。
     *
     * <p>控制器据此决定要不要对页面承诺「最长 N 秒生效」：没有库时那个倒计时没有意义
     * （配置只来自环境变量与内置默认，改不了也就没有「多久生效」）。返回 30 会让管理员
     * 以为「刚保存的值正在生效中」，而实际页面上根本保存不进去。
     */
    public boolean backedByDatabase() {
        return jdbc != null;
    }

    /**
     * 取当前快照（含逐字段来源），供配置页展示「这个值是环境变量还是页面配的」。
     *
     * @return 永不为 null；查库失败且有旧快照时返回旧快照
     */
    public Snapshot snapshot() {
        // 没有库（测试上下文排除了 DataSource）：直接用环境变量，不缓存、不告警——
        // 那不是故障，是这个上下文本来就没有参数表
        if (jdbc == null) {
            return fromEnvironmentOnly();
        }
        Snapshot current = cached;
        if (current != null && !expired(current)) {
            return current;
        }
        try {
            Snapshot fresh = load();
            cached = fresh;
            return fresh;
        } catch (Exception e) {
            // 回落而不是清空：一次数据库抖动不该让「已接入」瞬间变成「未接入」
            log.warn("读取模型配置失败，沿用上一份快照（若无快照则仅用环境变量）：{}", e.toString());
            Snapshot fallback = cached;
            if (fallback != null) {
                return fallback;
            }
            Snapshot envOnly = fromEnvironmentOnly();
            cached = envOnly;
            return envOnly;
        }
    }

    private boolean expired(Snapshot snapshot) {
        return snapshot.loadedAt().plus(ttl).isBefore(clock.instant());
    }

    private Snapshot load() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT param_key, param_value FROM v_ai_config");
        Map<String, String> db = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object key = row.get("param_key");
            Object value = row.get("param_value");
            if (key != null && value != null) {
                db.put(String.valueOf(key), String.valueOf(value));
            }
        }
        return merge(db);
    }

    private Snapshot fromEnvironmentOnly() {
        return merge(Map.of());
    }

    /** 逐字段合并：环境变量显式设置且非空则锁定，否则用库值，再否则用默认。 */
    private Snapshot merge(Map<String, String> db) {
        Map<String, String> sources = new LinkedHashMap<>();
        LlmProperties resolved = new LlmProperties();

        resolved.setBaseUrl(pick(ENV_BASE_URL, defaults.getBaseUrl(), KEY_BASE_URL, db, sources));
        resolved.setModel(pick(ENV_MODEL, defaults.getModel(), KEY_MODEL, db, sources));

        String envKey = environment.getProperty(ENV_API_KEY, defaults.getApiKey());
        if (envKey != null && !envKey.isBlank()) {
            resolved.setApiKey(envKey);
            sources.put("apiKey", "环境变量");
        } else {
            String encrypted = db.get(KEY_API_KEY_ENC);
            if (encrypted == null || encrypted.isBlank()) {
                resolved.setApiKey("");
                sources.put("apiKey", "未配置");
            } else {
                try {
                    resolved.setApiKey(cipher.decrypt(encrypted));
                    sources.put("apiKey", "数据库");
                } catch (Exception e) {
                    // 不把密文当密钥发出去：那会得到一串 401，看起来像模型拒绝服务
                    log.warn("已存密钥无法解密（TI_SECRET_KEY 变更或密文损坏），按不可用处理");
                    resolved.setApiKey("");
                    sources.put("apiKey", "密钥不可用");
                }
            }
        }

        resolved.setTimeoutMs(pickTimeout(db, sources));
        resolved.setEnabled(pickEnabled(db, sources));
        resolved.setMaxRetries(defaults.getMaxRetries());
        resolved.setCircuitThreshold(defaults.getCircuitThreshold());
        resolved.setCircuitCooldownMs(defaults.getCircuitCooldownMs());
        resolved.setFakeResponse(defaults.getFakeResponse());

        return new Snapshot(resolved, Map.copyOf(sources), clock.instant(), cipher.isAvailable());
    }

    private String pick(String envKey, String envValue, String dbKey, Map<String, String> db,
                        Map<String, String> sources) {
        // 用 Environment 取值而不是读绑定对象：application.yml 与真正的环境变量都在这里，
        // 而 defaults 可能还没被 Spring 绑定（单测里尤其如此），读它会得到空串而误判「未锁定」
        String pinned = environment.getProperty(envKey);
        boolean envPinned = pinned != null && !pinned.isBlank();
        if (envPinned) {
            sources.put(sourceNameOf(dbKey), "环境变量");
            return pinned;
        }
        String fromDb = db.get(dbKey);
        if (fromDb != null && !fromDb.isBlank()) {
            sources.put(sourceNameOf(dbKey), "数据库");
            return fromDb;
        }
        sources.put(sourceNameOf(dbKey), envValue != null && !envValue.isBlank()
                ? "环境变量" : "未配置");
        return envValue == null ? "" : envValue;
    }

    private long pickTimeout(Map<String, String> db, Map<String, String> sources) {
        Long envTimeout = environment.getProperty(ENV_TIMEOUT, Long.class);
        if (envTimeout != null && envTimeout > 0) {
            sources.put("timeoutMs", "环境变量");
            return envTimeout;
        }
        String raw = db.get(KEY_TIMEOUT);
        if (raw != null && !raw.isBlank()) {
            try {
                long parsed = Long.parseLong(raw.trim());
                // 非正数视为无效配置：退回默认并留一句日志，而不是让每次请求瞬间超时
                if (parsed > 0) {
                    sources.put("timeoutMs", "数据库");
                    return parsed;
                }
                log.warn("ai.llm.timeout_ms 非法（{}），退回默认 {}ms", raw, defaults.getTimeoutMs());
            } catch (NumberFormatException e) {
                log.warn("ai.llm.timeout_ms 非法（{}），退回默认 {}ms", raw, defaults.getTimeoutMs());
            }
        }
        sources.put("timeoutMs", "默认");
        return defaults.getTimeoutMs();
    }

    private boolean pickEnabled(Map<String, String> db, Map<String, String> sources) {
        Boolean envEnabled = environment.getProperty(ENV_ENABLED, Boolean.class);
        if (envEnabled != null) {
            sources.put("enabled", "环境变量");
            return envEnabled;
        }
        String raw = db.get(KEY_ENABLED);
        if (raw != null && !raw.isBlank()) {
            sources.put("enabled", "数据库");
            return Boolean.parseBoolean(raw.trim());
        }
        sources.put("enabled", "默认");
        return defaults.isEnabled();
    }

    /** 把键名映射成前端看得懂的字段名（与 VO 的字段同名，避免页面自己再维护一份对照表）。 */
    private static String sourceNameOf(String dbKey) {
        return switch (dbKey) {
            case KEY_BASE_URL -> "baseUrl";
            case KEY_MODEL -> "model";
            default -> dbKey;
        };
    }

    /**
     * 一次解析结果的快照。
     *
     * @param config              合并后的生效配置（调用方不得修改）
     * @param sources             逐字段来源：字段名 → 环境变量 / 数据库 / 默认 / 未配置 / 密钥不可用
     * @param loadedAt            解析时刻（用于 TTL 判断）
     * @param secretKeyConfigured 是否具备解密能力（{@code TI_SECRET_KEY} 是否配置）
     */
    public record Snapshot(LlmProperties config, Map<String, String> sources,
                           Instant loadedAt, boolean secretKeyConfigured) {
    }
}
