package com.njuit.ti.arch;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 数据库权限边界的连库断言（tasks 1.3.5，依据 plan 4.1 三条规则、db-design §6.4）。
 *
 * <p>为什么这条测试必须存在：账号边界是本项目的<b>架构约束</b>，不是"配置建议"。R1（跨服务写只走内部接口）、
 * 「跨服务读只授视图」这两条一旦被一次误加的表授权破掉，代码评审看不出来——{@code SHOW GRANTS} 才会。
 * 所以把边界写成断言，破界时 CI 直接红，而不是等某天发现 analysis 能改发布帖。
 *
 * <p>三条实现纪律：
 * <ol>
 *   <li><b>只用业务账号连库，不得用 root</b>（tasks 1.3.5 判据）。用 root 测出来的"成功"没有任何意义。</li>
 *   <li><b>只断言 V1 的 17 张表</b>，不碰 V3/V4 的表——那些表此时还不存在，断言会把 M0 卡死（db-design §12.8）。</li>
 *   <li><b>断言"被拒"而不是断言"报表不存在"</b>：{@code ERROR 1142 command denied} 才是权限边界的证据；
 *       查询返回 0 行可能是表空、也可能是没权限，两者不可混为一谈。</li>
 * </ol>
 *
 * <p><b>运行方式</b>：{@code mvn -pl ti-arch-test test -Dtest=DbPrivilegeTest}（需真实 MySQL）。
 * 库连不上时本条测试<b>跳过并打印原因</b>（{@link org.junit.jupiter.api.Assumptions}）——数据库属开发环境的一部分，
 * 让"VM 没开"表现为"构建红"会训练人忽略红。但 M0 验收要求它<b>实际执行</b>：
 * surefire 报告里 skipped 必须为 0，五类断言逐条绿。
 *
 * <p>连接参数全部可用环境变量覆盖，默认值与 application-db.yml 的开发库一致。
 */
@DisplayName("数据库权限边界（plan 4.1 / db-design §6.4）")
class DbPrivilegeTest {

    private static final String HOST = env("TI_DB_HOST", "192.168.74.200");
    private static final String PORT = env("TI_DB_PORT", "3306");
    private static final String DB = env("TI_DB_NAME", "talent_insight");
    private static final String PASSWORD = env("TI_DB_PASSWORD", "TiDev#2026");

    private static final String URL =
            "jdbc:mysql://" + HOST + ":" + PORT + "/" + DB
                    + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
                    + "&useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=3000";

    /** 五个运行账号。ti_migrator 不在其中：它是迁移账号（持有 DDL 与全库 DML），不是业务账号。 */
    private static final String[] RUNTIME_ACCOUNTS = {
            "ti_collection", "ti_governance", "ti_analysis", "ti_resource", "ti_system"
    };

    @BeforeAll
    static void requireDatabase() {
        final String unreachableReason = probeDatabase();
        assumeTrue(unreachableReason == null,
                () -> "开发库不可达，跳过权限边界断言：" + URL + "\n原因：" + unreachableReason
                        + "\n启动方式见 plan 9.1（虚机内 docker compose up mysql），或改 TI_DB_HOST 指向已运行的库。");
    }

    /** 连一次库：可达返回 {@code null}，不可达返回原因。返回值写成单一赋值，供 lambda 捕获。 */
    private static String probeDatabase() {
        try (Connection ignored = connect("ti_collection")) {
            return null;
        } catch (SQLException e) {
            return e.getMessage();
        }
    }

    // ------------------------------------------------------------------
    // 一类：ti_analysis 对 job_post 的三种写/读权限全部被拒
    // 依据：plan 4.1 规则 2「跨服务读只授视图，不授表」；db-design §6.4
    // ------------------------------------------------------------------

    @Test
    @DisplayName("ti_analysis 不能 INSERT job_post（抽取结果回写必须走 collection 内部接口）")
    void analysisCannotInsertJobPost() {
        assertDenied("ti_analysis", """
                INSERT INTO job_post (job_title_id, source_channel, source_url, original_publish_time,
                                      collect_time, enterprise_name_raw, title_name_raw, work_city, jd_text)
                VALUES (1, '行业资料', 'https://example.com/p/1', '2026-01-01 00:00:00',
                        '2026-01-01 00:00:00', '某企业', 'Java 开发工程师', '南京', '岗位描述')
                """);
    }

    @Test
    @DisplayName("ti_analysis 不能 UPDATE job_post")
    void analysisCannotUpdateJobPost() {
        assertDenied("ti_analysis", "UPDATE job_post SET work_city = '苏州' WHERE id = 1");
    }

    @Test
    @DisplayName("ti_analysis 连 SELECT job_post 都被拒——这一条才是边界的要害")
    void analysisCannotSelectJobPost() {
        assertDenied("ti_analysis", "SELECT COUNT(*) FROM job_post");
    }

    // ------------------------------------------------------------------
    // 二类：ti_analysis 经视图读得到聚合与抽取所需的数据
    // 若不成立，说明视图被误建为 SQL SECURITY INVOKER（db-design §6.4）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("ti_analysis 可读 v_post_for_analysis（聚合入口）")
    void analysisCanReadAggregationView() {
        assertAllowed("ti_analysis", "SELECT COUNT(*) FROM v_post_for_analysis");
    }

    @Test
    @DisplayName("ti_analysis 可读 v_post_pending_extract（抽取待处理行）")
    void analysisCanReadPendingExtractView() {
        assertAllowed("ti_analysis", "SELECT COUNT(*) FROM v_post_pending_extract");
    }

    @Test
    @DisplayName("ti_analysis 对自有表 mth_demand 有 DML（月度需求在本库物化，plan 4.4）")
    void analysisOwnsMonthlyDemand() {
        assertAllowed("ti_analysis", "SELECT COUNT(*) FROM mth_demand");
    }

    // ------------------------------------------------------------------
    // 三类：ti_collection 能建企业、仍不能删（v4.85 起；P-42 裁决）
    //
    // v4.85 之前这里断言的是「不能 INSERT」——采集侧只授了 SELECT，导入遇到未建档企业
    // 只能逐行拒收，于是「导入」只对存量库有效。裁决后 V11 补了 INSERT（仍不授 UPDATE/DELETE），
    // 断言随之反转。这不是放宽了规矩：**能新建 ≠ 能改写 ≠ 能删除**，
    // 后两条仍由下面第五条（全库零 DELETE）与本条的下半段守着。
    // ------------------------------------------------------------------

    @Test
    @DisplayName("ti_collection 可 INSERT ent_enterprise（导入建档），但仍不能 DELETE")
    void collectionMayInsertEnterpriseButNotDelete() {
        // 不真插：采集账号没有 DELETE，插进去就清理不掉（D-41）。
        // 改成「故意漏掉 NOT NULL 的 name_norm」探测权限：有 INSERT 权限时 MySQL 报 1364
        // （列不能为空），没有权限时先报 1142。两个错误码分得清，且一行都不会落库。
        // 前提是 sql_mode 含 STRICT_TRANS_TABLES（MySQL 8.0 默认，本项目 compose 未改动）。
        assertThatThrownBy(() -> execute("ti_collection", """
                INSERT INTO ent_enterprise (name, province, city, first_seen_at, source_channel)
                VALUES ('权限探测-不落库', '江苏', '南京', '2026-01-01 00:00:00', '行业资料')
                """))
                .as("ti_collection 应有 INSERT 权限：错误码应为约束类 1364，而不是权限类 1142")
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(((SQLException) e).getErrorCode())
                        .as("实际 %d：%s", ((SQLException) e).getErrorCode(), e.getMessage())
                        .isEqualTo(1364));

        assertDenied("ti_collection", "DELETE FROM ent_enterprise WHERE id = -1");
    }

    // ------------------------------------------------------------------
    // 四类：审计日志只增不改（plan 7.4「只增不改不删」）
    // 依据：db-design 附录「1.3.5 增断言：sys_op_log 无 UPDATE/DELETE 权限」
    // ------------------------------------------------------------------

    @Test
    @DisplayName("ti_system 不能 UPDATE sys_op_log（审计日志只增不改）")
    void systemCannotUpdateOperationLog() {
        assertDenied("ti_system", "UPDATE sys_op_log SET action = 'tampered' WHERE id = 1");
    }

    // ------------------------------------------------------------------
    // 五类：物理 DELETE 的边界（plan 4.1 规则 3 + D-41 的唯一例外）
    //
    // 为什么按账号逐个查 information_schema：任何账号只能看到「自己有权访问的对象」的元数据，
    // 所以六个账号各查一次、合并起来恰好覆盖全部运行账号。走 root 查一次更省事，
    // 但判据明令不得用 root——用 root 验出来的"没有 DELETE"不能证明运行账号没有。
    //
    // sys_user_role 是**唯一**允许 DELETE 的表（D-41）：它是纯连接表，无 is_deleted、
    // 无被引用的外键，全量替换角色只能先删后插。除此之外的表一律零 DELETE。
    // ------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"ti_collection", "ti_governance", "ti_analysis",
            "ti_resource", "ti_system"})
    @DisplayName("运行账号除 sys_user_role 外不持有任何 DELETE 授权（业务表只做逻辑删除；D-41 例外）")
    void noRuntimeAccountHoldsDelete(String account) {
        String sql = "SELECT COUNT(*) FROM information_schema.table_privileges "
                + "WHERE table_schema = '" + DB + "' AND privilege_type = 'DELETE'"
                + " AND table_name <> 'sys_user_role'";
        try (Connection c = connect(account);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1))
                    .as("%s 不应在 sys_user_role 之外被授予任何 DELETE（plan 4.1 规则 3 / D-41）", account)
                    .isZero();
        } catch (SQLException e) {
            // ti_resource 在 S1 阶段没有自有表（course 等归 V3），因此连本库都会被拒（ERROR 1044）。
            // 连不进来 ≡ 该库上一条权限都没有 ≡ 不可能持有 DELETE——这是通过，不是失败。
            // 但必须钉住错误码：若换成 1045（密码错）或 2003（连不上），那是环境问题，不能当通过。
            assertThat(e.getErrorCode())
                    .as("%s 连库失败时的错误码应为 1044（该账号在本库无任何权限）；"
                            + "1045/2003 属配置或环境问题，不应被当作「没有 DELETE」放行。实际：%s",
                            account, e.getMessage())
                    .isEqualTo(1044);
        }
    }

    @Test
    @DisplayName("ti_system 可对 sys_user_role 执行 DELETE（D-41 的唯一例外；删 0 行不留脏数据）")
    void systemMayDeleteUserRoleLinks() {
        // 断言「能执行」而不是「元数据里有授权」：SHOW 出来的授权与实际生效可能因 host 匹配而不同，
        // 而 user_id = -1 不存在，DELETE 命中 0 行，既不脏库也真正触发了权限检查。
        assertAllowed("ti_system", "DELETE FROM sys_user_role WHERE user_id = -1");
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    /** 断言该账号执行该语句会被 MySQL 拒绝（权限错误 1142/1143，SQLState 42000）。 */
    private static void assertDenied(String account, String sql) {
        assertThatThrownBy(() -> execute(account, sql))
                .as("%s 执行 [%s] 应被拒绝", account, firstLine(sql))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> {
                    SQLException se = (SQLException) e;
                    assertThat(se.getErrorCode())
                            .as("应为权限拒绝（1142/1143），实际 %d：%s", se.getErrorCode(), se.getMessage())
                            .isIn(1142, 1143);
                });
    }

    /** 断言该账号能执行该语句（查询类用；写操作不在此断言，避免留下脏数据）。 */
    private static void assertAllowed(String account, String sql) {
        assertThatCode(() -> execute(account, sql))
                .as("%s 执行 [%s] 应成功", account, firstLine(sql))
                .doesNotThrowAnyException();
    }

    private static void execute(String account, String sql) throws SQLException {
        try (Connection c = connect(account); Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private static Connection connect(String account) throws SQLException {
        Properties p = new Properties();
        p.setProperty("user", account);
        p.setProperty("password", PASSWORD);
        return DriverManager.getConnection(URL, p);
    }

    private static String firstLine(String sql) {
        String s = sql.strip();
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl) + " …";
    }

    private static String env(String key, String fallback) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? fallback : v;
    }
}
