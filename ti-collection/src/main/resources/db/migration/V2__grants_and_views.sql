-- =============================================================================
-- V2__grants_and_views.sql — 账号、授权与跨服务只读视图（S2 段，M0）
--
-- 归属：tasks 1.3.9（账号与授权）/ 1.3.10（四个视图）
-- 依据：plan 4.1（七个账号与三条规则）、db-design v0.18 §6.4（视图分工）、§12.8（分段）
--
-- 为什么授权与视图写在同一个迁移里：视图是权限边界的载体，不是查询语法糖。
-- 「建视图」与「授视图 SELECT」是同一个决策的两半，拆开会出现「视图存在但没人能读」
-- 或「授了权但视图还没建」的中间态。
--
-- 三条不可让步的规则（plan 4.1）：
--   1. 写权限只给拥有方。谁的实体谁写；跨服务写一律走内部接口，不给表权限。
--   2. 跨服务读只授视图，不授表。视图按「消费目的」划，不按「表」划。
--   3. 任何运行账号都不得持有物理 DELETE —— 业务表只做逻辑删除。
--
-- 账号口径（与 plan 4.1 一致）：ti_migrator + 6 个业务账号 = 7 个。
-- ti_migrator 不在此创建：Flyway 本身要用它连库，迁移脚本不能创建「正在执行自己的账号」。
-- 它由部署引导脚本在首次迁移前创建（1.6.x），并授予全库 DDL/DML。
--
-- 密码一律走 Flyway placeholder，不落版本库：
--   键名形如 ti.db.password.<账号>，值由 application-db.yml 从环境变量注入（1.3.4）。
-- 占位符缺失时 Flyway 直接报错，而不是建出空密码账号——失败显式。
--
-- **只授 V1 的 17 张表。** S3（教学 6 张）/S4（报告 1 张）的表此刻还不存在，
-- MySQL 允许给不存在的表授权，但那会在 mysql.tables_priv 留一批指向空表的记录，
-- SHOW GRANTS 显示"已授权"而实际无对象，审计时误导（db-design §12.8）。
-- =============================================================================

SET NAMES utf8mb4;

-- =============================================================================
-- §A 六个运行账号（tasks 1.3.9）
-- =============================================================================

CREATE USER IF NOT EXISTS 'ti_collection'@'%' IDENTIFIED BY '${ti.db.password.ti_collection}';
CREATE USER IF NOT EXISTS 'ti_governance'@'%' IDENTIFIED BY '${ti.db.password.ti_governance}';
CREATE USER IF NOT EXISTS 'ti_analysis'@'%'   IDENTIFIED BY '${ti.db.password.ti_analysis}';
CREATE USER IF NOT EXISTS 'ti_resource'@'%'   IDENTIFIED BY '${ti.db.password.ti_resource}';
CREATE USER IF NOT EXISTS 'ti_report'@'%'     IDENTIFIED BY '${ti.db.password.ti_report}';
CREATE USER IF NOT EXISTS 'ti_system'@'%'     IDENTIFIED BY '${ti.db.password.ti_system}';

-- =============================================================================
-- §B 表级授权（只授 S1 的 17 张；S3/S4 的表随各自分段自带 GRANT）
--
-- 统一只给 SELECT / INSERT / UPDATE，**不给 DELETE**：
-- 业务表只做逻辑删除（is_deleted=1），物理删除仅由 ti_migrator 在归档场景执行。
-- 日志表（sys_op_log）只增不改，连 UPDATE 都不给。
-- =============================================================================

-- --- B-1 ti_collection：发布帖与导入（plan 4.1「job_post、import_task」）---
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`job_post`       TO 'ti_collection'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`imp_task`       TO 'ti_collection'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`imp_row_result` TO 'ti_collection'@'%';
-- 导入要按企业/职位判重，只读即可（写权限在 governance）
GRANT SELECT ON `${ti.db.name}`.`ent_enterprise` TO 'ti_collection'@'%';
GRANT SELECT ON `${ti.db.name}`.`job_title`      TO 'ti_collection'@'%';

-- --- B-2 ti_governance：企业、岗位、职位、标签与治理（plan 4.1）---
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`ent_enterprise` TO 'ti_governance'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`std_position`   TO 'ti_governance'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`job_title`      TO 'ti_governance'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`skill_tag`      TO 'ti_governance'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`dq_rule`        TO 'ti_governance'@'%';
-- 台账行同时承载「规则命中」与「清洗前后对照」（原 dq_rule_run / dq_fix_log 已并入，DB-CUT-16）
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`dq_issue`       TO 'ti_governance'@'%';
-- 归一与清洗要读帖子和抽取结果
GRANT SELECT ON `${ti.db.name}`.`job_post`       TO 'ti_governance'@'%';
GRANT SELECT ON `${ti.db.name}`.`post_skill_tag` TO 'ti_governance'@'%';

-- --- B-3 ti_analysis：mth_demand 与 post_skill_tag 两张自有表的 DML ---
-- 月度需求由 analysis 在本库物化（plan 4.4 INSERT…SELECT…GROUP BY），故必须给 INSERT/UPDATE。
-- 为什么不给 job_post 任何权限：抽取结果回写走 collection 的内部接口（plan 6.1 E-02），
-- 直接写表会让"分析服务能改发布帖"变成隐式事实，而这正是账号边界要否定的。
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`mth_demand`     TO 'ti_analysis'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`post_skill_tag` TO 'ti_analysis'@'%';
GRANT SELECT ON `${ti.db.name}`.`skill_tag`    TO 'ti_analysis'@'%';
GRANT SELECT ON `${ti.db.name}`.`std_position` TO 'ti_analysis'@'%';

-- --- B-4 ti_resource / ti_report：本段无自有表（course 等归 S3、annual_report 归 S4），只授视图 ---

-- --- B-5 ti_system：账号、角色、账号-角色、复核、参数（plan 4.1）---
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`sys_user`      TO 'ti_system'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`sys_role`      TO 'ti_system'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`sys_user_role` TO 'ti_system'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`sys_approval`  TO 'ti_system'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`sys_param`     TO 'ti_system'@'%';
-- 审计日志只增不改不删（plan 7.4）：参数变更的历史也记在这张表里（DB-CUT-15）
GRANT SELECT, INSERT         ON `${ti.db.name}`.`sys_op_log`    TO 'ti_system'@'%';

-- =============================================================================
-- §C 四个跨服务只读视图（tasks 1.3.10）
--
-- 全部 SQL SECURITY DEFINER：视图以创建者（ti_migrator）的权限读底层表，
-- 调用者只需视图上的 SELECT。写成 INVOKER 会让 ti_analysis 因无表权限直接报错，
-- 而最常见的"修复"是给它授表权限——边界当场失守（plan 4.1 规则 2）。
--
-- 第五个视图 v_course_skill_coverage 不在此段：它依赖 course / knowledge_point / kp_skill_tag，
-- 三表到 S3 才存在，给不存在的表建视图会直接报错（db-design §6.4）。
-- =============================================================================

-- --- C-1 v_post_for_analysis：指标聚合入口（MET-01~MET-07）---
-- 列 = 聚合所需 + 判定结果：帖标识、职位、企业、标准岗位、月份、人数、发布时间、抽取状态、AI 协同。
-- is_ai_related 经 job_title.std_position_id 带出（D-35 判定粒度是标准岗位，不在帖上）。
-- LEFT JOIN：未归一的帖（std_position_id IS NULL）仍要计入总量与趋势，只是进不了岗位维度。
-- **无版本过滤**：v0.15 起 job_post 一帖一行、重复采集覆盖更新（BI-02 v2.0），不存在「多版本选最新」。
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_post_for_analysis` AS
SELECT
    p.id                    AS post_id,
    p.job_title_id          AS job_title_id,
    jt.enterprise_id        AS enterprise_id,
    jt.std_position_id      AS std_position_id,
    p.stat_month            AS stat_month,
    p.headcount             AS headcount,
    p.original_publish_time AS original_publish_time,
    p.skill_extract_state   AS skill_extract_state,
    sp.is_ai_related        AS is_ai_related
FROM `job_post` p
JOIN      `job_title`    jt ON jt.id = p.job_title_id
LEFT JOIN `std_position` sp ON sp.id = jt.std_position_id
WHERE p.is_deleted = 0 AND jt.is_deleted = 0;

-- --- C-2 v_title_for_analysis：岗位维度聚合与标准岗位归属 ---
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_title_for_analysis` AS
SELECT
    jt.id              AS job_title_id,
    jt.raw_name        AS raw_name,
    jt.enterprise_id   AS enterprise_id,
    jt.std_position_id AS std_position_id,
    sp.name            AS std_position_name,
    sp.category        AS std_position_category,
    sp.is_ai_related   AS is_ai_related
FROM `job_title` jt
LEFT JOIN `std_position` sp ON sp.id = jt.std_position_id
WHERE jt.is_deleted = 0;

-- --- C-3 v_enterprise_for_report：报告侧企业维度 ---
-- 不含 credit_code：报告只需要展示与分类，统一社会信用代码属归一内部依据，不外泄到报告侧。
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_enterprise_for_report` AS
SELECT
    e.id             AS enterprise_id,
    e.name           AS name,
    e.province       AS province,
    e.city           AS city,
    e.track          AS track,
    e.is_internal    AS is_internal,
    e.first_seen_at  AS first_seen_at,
    e.source_channel AS source_channel
FROM `ent_enterprise` e
WHERE e.is_deleted = 0;

-- --- C-4 v_post_pending_extract：抽取任务的待处理行来源（5.7.5 ExtractJob）---
-- 只有五列，且行集只有待抽取的行：
--   · 不给薪资/企业/城市 —— 聚合才需要它们，抽取不需要，多一列就是多一分权限外溢
--   · 不能挂在 v_post_for_analysis 上 —— 那等于把全量 JD 正文发给所有持有聚合视图的账号
--   · 行过滤命中 ix_post_extract 的前缀列，无需为视图新增索引
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_post_pending_extract` AS
SELECT
    p.id                    AS id,
    p.jd_text               AS jd_text,
    p.skill_extract_state   AS skill_extract_state,
    p.extract_retry_count   AS extract_retry_count,
    p.extract_next_retry_at AS extract_next_retry_at
FROM `job_post` p
WHERE p.skill_extract_state = '未抽取' AND p.is_deleted = 0;

-- =============================================================================
-- §D 视图授权（只授视图，不授底层表）
-- =============================================================================
GRANT SELECT ON `${ti.db.name}`.`v_post_for_analysis`    TO 'ti_analysis'@'%';
GRANT SELECT ON `${ti.db.name}`.`v_title_for_analysis`   TO 'ti_analysis'@'%';
GRANT SELECT ON `${ti.db.name}`.`v_post_pending_extract` TO 'ti_analysis'@'%';
GRANT SELECT ON `${ti.db.name}`.`v_enterprise_for_report` TO 'ti_report'@'%';
