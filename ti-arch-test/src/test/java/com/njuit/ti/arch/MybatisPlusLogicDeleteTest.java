package com.njuit.ti.arch;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusProperties;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.njuit.ti.arch.probe.StdPositionProbe;
import com.njuit.ti.arch.probe.StdPositionProbeMapper;
import com.njuit.ti.collection.CollectionApplication;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * tasks 1.2.9 的<b>真实 SQL</b> 用例：插入后审计时间非空、删除为逻辑删（{@code is_deleted=1}）。
 *
 * <p>为什么必须连真库：判据里这两条都是「框架生成并执行了正确的语句」的结论，
 * 用 mock 或只读配置是证明不了的——{@code MybatisPlusConfigTest} 已覆盖离线的填充逻辑、
 * 本类补剩下那一半：{@code MetaObjectHandler} 到底有没有被装配进 SqlSession、
 * 全局 {@code logic-delete-field} 到底有没有把 {@code deleteById} 改写成 UPDATE。
 *
 * <p><b>为什么挂 collection 的上下文、却用 governance 的账号</b>：
 * 上下文沿用 {@link CollectionApplication}，因为七个服务里只有它能跑 Flyway、也只有它带
 * application-db.yml（待验的配置就在那份文件里）。但探针表选 {@code std_position}——
 * 它是外键依赖树的根，插它不需要先造父行；而这张表归治理域，V2 只给 {@code ti_governance}
 * 写权限。待验的 {@code mybatis-plus} 配置与账号无关，换账号不影响结论。
 *
 * <p><b>四条实现纪律</b>：
 * <ol>
 *   <li>不用 root：用真实业务账号，跑出来的绿才代表线上那条路径。</li>
 *   <li>全程 {@code @Transactional}，方法结束回滚：探针数据不落库，跑一百次也不脏开发库。</li>
 *   <li>库不可达时<b>整类跳过</b>（{@link EnabledIf}，在 Spring 上下文创建<b>之前</b>求值）。
 *       用 {@code Assumptions} 没用——那时 @SpringBootTest 已因连不上库抛异常了。</li>
 *   <li>SQL 校验走 {@code JdbcTemplate} 直查：只有绕过 MyBatis-Plus 自己去看库，
 *       才能证明「这一行真的还在、标志位真的变成 1」。</li>
 * </ol>
 *
 * <p><b>运行方式</b>：{@code mvn -o -pl ti-arch-test -am test -Dtest=MybatisPlusLogicDeleteTest -Dsurefire.failIfNoSpecifiedTests=false}。
 * 连接参数可用环境变量覆盖，默认值与 application-db.yml 的开发库一致。
 *
 * <p><b>2026-12-01 起 {@code @Disabled}（tasks P-61）。</b>Phase 4 的 Controller 依赖
 * 应用服务 Bean，而它们的生产装配（`infra` 的 {@code @Configuration}）要等到 Phase 5.1——
 * 于是 {@link CollectionApplication} 的上下文在创建 `importTaskController` 时就因
 * 「没有 {@code ImportTaskService} 这个 Bean」而失败。这不是本类要验的东西（它验的是
 * MyBatis-Plus 的填充与逻辑删），也不该靠给 Controller 加 {@code @MockBean} 掩盖过去——
 * 那样一来「服务能不能启动」这件事就再没有测试盯着了。**Phase 5.1 装配完成后必须删掉本注解并重跑**，
 * 它是「七个服务都能启动」这条判据的先头兵。
 */
@Disabled("Phase 4 的 Controller 尚无生产装配，CollectionApplication 上下文起不来（tasks P-61）；"
        + "Phase 5.1 装配完成后删除本注解并重跑")
@EnabledIf("dbReachable")
@SpringBootTest(
        classes = {CollectionApplication.class, MybatisPlusLogicDeleteTest.ProbeMapperConfig.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                // ti-arch-test 的 test classpath 含全部 7 个模块（ArchUnit 的跨模块断言需要），
                // 于是 ti-gateway 带来的 Spring Cloud Gateway 自动配置也会被激活；
                // 它在 NONE 环境下没有 ServerProperties 可注入，上下文直接起不来。
                // 这与 1.2.9 要验的东西无关，关掉即可。
                "spring.cloud.gateway.enabled=false",
                // 七个模块的 application.yml 都叫 classpath:/application.yml，谁靠前用谁，
                // 而这次排在前面的是 ti-gateway 那份（没有 datasource）——Hikari 因此报
                // 「Failed to determine a suitable driver class」。application-db.yml 只有
                // ti-collection 有，不存在撞名，显式导入它比调整依赖顺序可靠得多
                // （靠 pom 里的声明次序决定读哪份配置，是那种一年后会复发且更难查的写法）。
                "spring.config.import=classpath:application-db.yml",
                // std_position 归治理域：V2 只给 ti_governance 这份 DML 权限。
                // 密码与其余账号同源（同一个 TI_DB_PASSWORD），故不必重复覆盖。
                "spring.datasource.username=ti_governance"
        }
)
@Transactional
@DisplayName("1.2.9 逻辑删除与审计时间（真实 MySQL）")
class MybatisPlusLogicDeleteTest {

    /** 探针 Mapper 不在 CollectionApplication 的扫描根下，单独挂一个 @MapperScan。 */
    @TestConfiguration
    @MapperScan("com.njuit.ti.arch.probe")
    static class ProbeMapperConfig {
    }

    @Autowired
    private StdPositionProbeMapper mapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MybatisPlusProperties mybatisPlusProperties;

    @Test
    @DisplayName("全局配置确实从 application-db.yml 读到了，而不是靠某个注解兜住")
    void globalConfigIsWiredFromYaml() {
        GlobalConfig.DbConfig db = mybatisPlusProperties.getGlobalConfig().getDbConfig();

        assertThat(db.getLogicDeleteField())
                .as("空值意味着配置没被读到，deleteById 会退化成物理 DELETE——数据静默消失且不可恢复")
                .isEqualTo("isDeleted");
        assertThat(db.getLogicDeleteValue()).isEqualTo("1");
        assertThat(db.getLogicNotDeleteValue()).isEqualTo("0");
    }

    @Test
    @DisplayName("插入后 createdAt/updatedAt 由填充器写入实体，主键由自增回填")
    void insertFillsAuditTimestamps() {
        StdPositionProbe position = newProbe("insert");

        assertThat(position.getCreatedAt()).as("前置条件：构造时并未赋值").isNull();
        assertThat(position.getUpdatedAt()).isNull();

        mapper.insert(position);

        // 关键在「实体对象上有值」：DDL 的 DEFAULT CURRENT_TIMESTAMP(3) 只写库、不回填实体，
        // 所以实体非空只能是 MetaObjectHandler 干的
        assertThat(position.getCreatedAt()).isNotNull();
        assertThat(position.getUpdatedAt()).isNotNull();
        assertThat(position.getId()).as("id-type: auto 生效，雪花 id 会是一个 19 位大数").isNotNull().isPositive();

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT created_at, updated_at FROM std_position WHERE id = ?", position.getId());
        assertThat(row.get("created_at")).isNotNull();
        assertThat(row.get("updated_at")).isNotNull();
    }

    @Test
    @DisplayName("填充不覆盖已有时间：回灌历史数据带的原始时间必须原样入库")
    void insertKeepsPresetTimestamp() {
        LocalDateTime preset = LocalDateTime.of(2025, 3, 4, 5, 6);
        StdPositionProbe position = newProbe("preset");
        position.setCreatedAt(preset);

        mapper.insert(position);

        assertThat(position.getCreatedAt()).isEqualTo(preset);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT created_at FROM std_position WHERE id = ?", LocalDateTime.class, position.getId()))
                .isEqualTo(preset);
    }

    @Test
    @DisplayName("deleteById 是逻辑删：行还在、is_deleted 置 1、MP 侧查不到")
    void deleteByIdIsLogical() {
        StdPositionProbe position = newProbe("delete");
        mapper.insert(position);
        Long id = position.getId();

        int affected = mapper.deleteById(id);
        assertThat(affected).isEqualTo(1);

        // 1) 物理行仍在——这是「逻辑」二字唯一的硬证据
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM std_position WHERE id = ?", Integer.class, id))
                .as("物理 DELETE 会让这里变成 0").isEqualTo(1);

        // 2) 标志位被置 1
        assertThat(jdbcTemplate.queryForObject(
                "SELECT is_deleted FROM std_position WHERE id = ?", Integer.class, id))
                .isEqualTo(1);

        // 3) 框架侧自动追加 is_deleted=0，查不到
        assertThat(mapper.selectById(id))
                .as("若 selectById 仍能查到，说明逻辑删除字段没被识别，删除等于没删")
                .isNull();
    }

    @Test
    @DisplayName("已逻辑删除的行不会被 updateById 复活或改写")
    void deletedRowIsInvisibleToUpdate() {
        StdPositionProbe position = newProbe("frozen");
        String originalName = position.getName();
        mapper.insert(position);
        Long id = position.getId();
        mapper.deleteById(id);

        StdPositionProbe patch = new StdPositionProbe();
        patch.setId(id);
        patch.setName("被改过的名字");
        int affected = mapper.updateById(patch);

        assertThat(affected).as("逻辑删除的行对一切 DML 都应不可见").isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM std_position WHERE id = ?", String.class, id))
                .isEqualTo(originalName);
    }

    /** 只为满足 {@code std_position} 的 NOT NULL 与 CHECK 约束；name_norm 走随机值避开唯一键。 */
    private StdPositionProbe newProbe(String tag) {
        String suffix = tag + "-" + UUID.randomUUID();
        StdPositionProbe position = new StdPositionProbe();
        position.setName("探针岗位 " + suffix);
        position.setNameNorm("probe-" + suffix);
        position.setCategory("软件研发");
        position.setStatus("启用");
        position.setCreatedSource("人工新建");
        return position;
    }

    /** 在 Spring 上下文创建之前执行：库不通就整类跳过，而不是让上下文初始化失败。 */
    static boolean dbReachable() {
        String url = "jdbc:mysql://" + env("TI_DB_HOST", "192.168.74.200") + ":" + env("TI_DB_PORT", "3306")
                + "/" + env("TI_DB_NAME", "talent_insight")
                + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
                + "&useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=3000";
        try (Connection ignored = DriverManager.getConnection(
                url, env("TI_DB_USER", "ti_governance"), env("TI_DB_PASSWORD", "TiDev#2026"))) {
            return true;
        } catch (SQLException e) {
            System.out.println("[1.2.9] 跳过：开发库不可达 → " + url + " : " + e.getMessage());
            return false;
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
