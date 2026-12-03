package com.njuit.ti.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.8.1 集成测试的<b>环境基线登记</b>（tasks 5.8.1；plan 2.5 / 4.5 / 9.1 / 10.1、SDD 5.8 检查点）。
 *
 * <p><b>本类不起容器、不连数据库、不跑 {@code @Sql}，更不伪造「容器已就绪」的绿灯。</b>
 * SDD 5.8.1 原判据要求 Testcontainers 起 {@code mysql:8.0} + {@code redis:7}、Flyway 迁移、
 * {@code @Sql} 准备数据，但本机无 Docker（Phase 5.1 的 MySQL 在虚机 {@code 192.168.74.200} 上），
 * 引入 Testcontainers 只会让全量 {@code mvn package} 在本机必红；而写一个「假连上」的
 * 断言把构建刷绿，比不测更糟——它会让后来者以为集成环境已被验证过。故本类只做两件事：
 * <b>把环境基线如实登记成常量</b>、<b>把「没有 Testcontainers」这件事变成可失败的断言</b>。
 *
 * <p><b>环境基线（Phase 5.1 虚机，事实来源而非代码发明）</b>：
 * <ul>
 *   <li>MySQL 8.0（{@code mysql:8.0}，db-design NFR-DB-06 / plan 表 1），
 *       Redis 7（{@code redis:7-alpine}，plan DV-03）——两者是虚机内已存在的镜像，不在本机起容器；</li>
 *   <li>连接参数默认 {@code 192.168.74.200:3306/talent_insight}，与
 *       {@code ti-arch-test} 的 {@code DbPrivilegeTest}、各服务 {@code application-db.yml} 同口径，
 *       可用 {@code TI_DB_*} 环境变量覆盖；</li>
 *   <li>建表与授权由迁移账号 {@code ti_migrator} 经 <b>Flyway</b> 执行（plan 4.5「迁移执行者唯一」，
 *       只有 ti-collection 启用 Flyway；{@code V2__grants_and_views.sql} 建账号与视图）；</li>
 *   <li>真实库的可达性由 {@code DbPrivilegeTest} 用 {@code Assumptions.assumeTrue} 探测：
 *       虚机没开就<b>跳过并打印原因</b>，不把环境问题伪装成构建红，也不伪装成通过。</li>
 * </ul>
 *
 * <p><b>5.8 的 7 个 {@code *IT} 全部是纯 JVM 测试</b>：导入流/指标/权限/报告用各模块已有的
 * {@code InMemory*} 替身与真实应用服务，仓储契约与回写契约用反射，均不需要 DataSource、Spring
 * 上下文或第二服务进程。因此它们不 {@code extends} 本类——跨模块继承基类需要 {@code ti-common}
 * 发布 test-jar 并给 5 个模块各加一条 test 依赖，为一个用不上的容器基类付这个代价不符合
 * 「课程项目、精简」的约束。本类保留 {@code protected} 常量与
 * {@link #requireRealDatabase()} 作为将来真库 IT 的入口：一旦要加连库用例，显式开关 +
 * {@code assumeTrue} 跳过，不得用假对象蒙混。
 *
 * <p>对应 tasks 5.8.1（按用户裁决以「登记环境基线」替代「Testcontainers 起容器」）。
 */
@DisplayName("5.8.1 集成测试环境基线（Phase 5.1 虚机 MySQL · 无容器）")
class BaseIntegrationTest {

    /** 虚机地址；与 DbPrivilegeTest 默认值一致，可用环境变量指向已运行的库。 */
    protected static final String DB_HOST = env("TI_DB_HOST", "192.168.74.200");
    protected static final String DB_PORT = env("TI_DB_PORT", "3306");
    protected static final String DB_NAME = env("TI_DB_NAME", "talent_insight");

    /** plan 2.5 实现层库表：本机/虚机已有镜像，不在本机另起容器。 */
    protected static final String MYSQL_VERSION = "8.0";
    protected static final String REDIS_VERSION = "7";

    /** plan 4.5 / 9.1：迁移执行者唯一，ti_migrator 仅在部署期持有全库 DDL+DML。 */
    protected static final String MIGRATOR_ACCOUNT = "ti_migrator";
    protected static final String MIGRATION_TOOL = "Flyway";

    @Test
    @DisplayName("环境基线登记齐全：MySQL 8.0 / Redis 7 / ti_migrator+Flyway / 虚机地址")
    void registersPhase51EnvironmentBaseline() {
        assertThat(MYSQL_VERSION).as("SDD 5.8.1 判据：mysql:8.0").isEqualTo("8.0");
        assertThat(REDIS_VERSION).as("SDD 5.8.1 判据：redis:7").isEqualTo("7");
        assertThat(MIGRATOR_ACCOUNT).isEqualTo("ti_migrator");
        assertThat(MIGRATION_TOOL).isEqualTo("Flyway");
        assertThat(DB_HOST).isNotBlank();
        assertThat(DB_PORT).isNotBlank();
        assertThat(dbUrl()).startsWith("jdbc:mysql://").contains("/" + DB_NAME);
    }

    @Test
    @DisplayName("不引入 Testcontainers、不启上下文、不伪造容器通过")
    void doesNotRunOrFakeAnyContainer() {
        // 本机无 Docker：classpath 上出现这两个类，就说明有人把 5.8.1 的容器方案又引了回来
        assertThat(classPresent("org.testcontainers.containers.MySQLContainer")).isFalse();
        assertThat(classPresent("org.testcontainers.junit.jupiter.Testcontainers")).isFalse();
        // 本类不启 Spring 上下文、不跑 @Sql：这两件都依赖「容器里的库已就绪」这一前提
        assertThat(Arrays.stream(BaseIntegrationTest.class.getAnnotations())
                .map(a -> a.annotationType().getName())
                .toList())
                .noneMatch(name -> name.startsWith("org.testcontainers")
                        || name.endsWith("SpringBootTest")
                        || name.endsWith(".Sql"));
    }

    /** 登记的 JDBC URL（只登记，不连接）。 */
    protected static String dbUrl() {
        return "jdbc:mysql://" + DB_HOST + ":" + DB_PORT + "/" + DB_NAME;
    }

    /**
     * 供将来「确需真实库」的 IT 调用：<b>默认跳过</b>，只有显式置
     * {@code TI_INTEGRATION_DB=1} 且虚机可用时才继续。
     *
     * <p>刻意不在这里写 {@code DriverManager.getConnection} 后 {@code assertTrue(true)}——
     * 那正是「伪造容器通过」。真实库的可达性探测与权限断言已在
     * {@code ti-arch-test/DbPrivilegeTest} 用 {@code assumeTrue} 实现，本入口只做开关登记。
     */
    protected static void requireRealDatabase() {
        Assumptions.assumeTrue("1".equals(env("TI_INTEGRATION_DB", "0")),
                () -> "真实库集成未启用：置 TI_INTEGRATION_DB=1 并确保 Phase 5.1 虚机 " + dbUrl()
                        + " 可达后再跑；本机无 Docker，不启容器、不伪造通过。"
                        + " 5.8 的 *IT 均基于内存替身/反射，不需要本开关。");
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false, BaseIntegrationTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
