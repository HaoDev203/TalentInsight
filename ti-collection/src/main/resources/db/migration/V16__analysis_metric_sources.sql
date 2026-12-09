-- =============================================================================
-- V16__analysis_metric_sources.sql — 三个指标数据源视图（MET-04 / MET-08 / MET-10）
--
-- 归属：spec v3.14 / plan v0.63 / db-design v0.33 / tasks v5.04（1.3.16、5.1.8）
-- 需求：REQ-40（企业主体数与季度新增）、REQ-44（区域岗位需求对比）、REQ-46（数据覆盖与质量）
-- 约束：plan 4.1 规则 2（跨服务读只授视图、不授表）、D-41（物理删除白名单只有 sys_user_role）、
--       BI-11（同一指标口径唯一）、BI-12（不可计算不得用 0 冒充）
--
-- 本段为什么存在：看板九项里 MET-04 / MET-08 / MET-10 长期显示「暂不可计算」，
--   原因不是算法缺失——MetricCalculator.calcEnterpriseCount / calcRegionRange /
--   calcDataQuality 三个方法连同用例在 Phase 2 就已全绿，MetricBatchService 也早把三处
--   接进批量取数。真机上三项返回 value=null 的唯一原因，是 MetricQueryRepositoryImpl
--   里三行 `throw unsupported`：ti_analysis 对 ent_enterprise / job_post / imp_row_result
--   连 SELECT 都没有，取数通道根本不存在。
--
-- 为什么是「一指标一视图」而不是下面两种做法：
--   · 授表权限（GRANT SELECT ON job_post …）→ analysis 一次拿到全量列，含 jd_text 正文与
--     导入原文，而三个指标只需要聚合列。这是 V2 建立这条边界时就否掉的形态。
--   · 给 v_post_for_analysis 加 work_city / province → 该视图被 MET-01/02/03/09 与缺口分析
--     的支撑数读取，加列等于给所有持有它的账号一并扩权（db-design §6.4 开头那句
--     「给既有视图加列 = 一次越权评审」），且每条既有聚合都要多背一个 ent_enterprise 的 join。
--
-- 为什么 v_enterprise_for_analysis 不复活 v_enterprise_for_report：
--   后者已随报告侧裁撤由 V8 drop（只授过 ti_report，账号已删）。沿用旧名会把一个
--   已经不存在的消费目的留在视图名里，读 schema 的人还得查历史才知道它归谁用。
--
-- 不做什么：不改 V1~V15（迁移只前进）、不动任何表的列与索引、不给运行账号 DELETE、
--   不给 ti_analysis 任何表权限。表数仍 24 张，视图 6 → 9 个。
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- ① 企业维度（MET-04 主体数与季度新增；同时供「覆盖城市数」与 REQ-41 赛道分布）
--
--    first_seen_at 是季度新增的基准（附录 B.1「首次入库时间」）：新增量 = 本期入库家数
--    − 上期入库家数，相减发生在 MetricCalculator，不在 SQL 里（BI-11）。
--    track 本版不读（赛道分布仍待 REQ-41 的判定链路落地），但它同属企业维度，
--    分两次建只会多走一次越权评审，故一次给全。
-- -----------------------------------------------------------------------------
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_enterprise_for_analysis` AS
SELECT
    e.id            AS enterprise_id,
    e.name          AS name,
    e.province      AS province,
    e.city          AS city,
    e.track         AS track,
    e.first_seen_at AS first_seen_at
FROM `ent_enterprise` e
WHERE e.is_deleted = 0;

-- -----------------------------------------------------------------------------
-- ② 区域维度（MET-08 各城市岗位数 → 极差与倍数）
--
--    work_city 是附录 B.4 的「所在市」，也是 MET-08 的城市维度来源——不是企业的注册城市
--    （企业可能在外地招人）。province 只能经 ent_enterprise 带出（job_post 无省份列），
--    故对它是 LEFT JOIN：企业已软删时 province 为 NULL，该帖仍计入城市维度，
--    只是进不了省级下钻。用内连接会把这类帖整条丢掉，城市合计与总量对不上而看不出原因。
--
--    三个 id 与 stat_month 让「企业 / 岗位 / 技能 / 时间」四维筛选与 v_post_for_analysis
--    完全同源（BI-11），否则「各市之和」与「岗位需求总数」会出现两个分母。
-- -----------------------------------------------------------------------------
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_post_region_for_analysis` AS
SELECT
    p.id               AS post_id,
    jt.enterprise_id   AS enterprise_id,
    jt.std_position_id AS std_position_id,
    p.stat_month       AS stat_month,
    p.work_city        AS work_city,
    e.province         AS province
FROM `job_post` p
JOIN      `job_title`      jt ON jt.id = p.job_title_id AND jt.is_deleted = 0
LEFT JOIN `ent_enterprise` e  ON e.id = jt.enterprise_id AND e.is_deleted = 0
WHERE p.is_deleted = 0;

-- -----------------------------------------------------------------------------
-- ③ 导入行（MET-10 数据质量的分母与分子）
--
--    行过滤 result = '成功' 写死在视图里：「导入数据」在 spec 里指成功入库的那批
--    （AC-53「导入 1000 条，其中 800 条软件相关 → 80%」），失败行属于导入质量、
--    不属于数据覆盖——留着它会让分母把被拒收的行也算成数据，比值凭空变低。
--
--    只说「成功」而不筛 post_id：成功行理论上都有 post_id，若哪天真出现 NULL，
--    它应当计入分母（确实是一条导入数据）、但不计入分子（落不到任何岗位上），
--    这个偏差在比值上可见；在这里提前过滤掉就等于把数据缺陷藏起来（失败显式原则）。
-- -----------------------------------------------------------------------------
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_import_row_for_analysis` AS
SELECT
    r.post_id    AS post_id,
    r.created_at AS created_at
FROM `imp_row_result` r
WHERE r.result = '成功';

-- -----------------------------------------------------------------------------
-- ④ 授权：三个视图各授 ti_analysis SELECT，一条表权限都不给
--
--    DEFINER 必须留在 ti_migrator（视图由 Flyway 以它执行）：写成 INVOKER 会让
--    ti_analysis 因无底层表权限直接报 1142，而那时最常见的「修复」就是顺手授表权限，
--    边界当场失守（plan 4.1 规则 2）。
-- -----------------------------------------------------------------------------
GRANT SELECT ON `${ti.db.name}`.`v_enterprise_for_analysis` TO 'ti_analysis'@'%';
GRANT SELECT ON `${ti.db.name}`.`v_post_region_for_analysis` TO 'ti_analysis'@'%';
GRANT SELECT ON `${ti.db.name}`.`v_import_row_for_analysis` TO 'ti_analysis'@'%';
