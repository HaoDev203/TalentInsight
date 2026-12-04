-- =============================================================================
-- V8__drop_report_schema.sql — 裁撤报告侧（SCN-08 年度报告，spec v2.8）
--
-- 归属：spec v2.8 / plan v0.38 / tasks v4.72（§0.8 裁撤登记）
--
-- 为什么新开一段而不回改 V1~V7：迁移只前进不修改（plan 4.5）。V4 建表、V2 授视图
-- 都是已执行过的事实，改动它们只会让「新库」与「老库」的 flyway_schema_history
-- 分叉——同一个版本号在两台机器上代表不同的 DDL，是比多一张表严重得多的问题。
--
-- 为什么三件事一起做（账号 → 视图 → 表），顺序不可调换：
--   ① 先 DROP USER：`DROP DATABASE` 不清表级授权，而本项目的 `ti_report` 是**账号**
--      不是库（业务库共用一个 `${ti.db.name}`）。账号留着，等于留一把还能开旧锁的钥匙，
--      只是锁暂时拿走了——下次谁再建同名表，它立刻又有权限。
--   ② 再 DROP VIEW：`v_enterprise_for_report` 从建出来那天起只授给 `ti_report` 一个
--      账号（V2 §D）。账号删掉后它没有任何持有者，留着没有任何读者，却会在
--      `information_schema.views` 里继续冒充「一个有人用的视图」。
--   ③ 最后 DROP TABLE：`annual_report` 有三格式路径列与 `snapshot_meta`，删除即
--      放弃历史报告的口径追溯（spec v2.8 已把这条代价显式登记，不是本脚本自行决定）。
--
-- 不删的东西（刻意的）：
--   · `V4__report_schema.sql` 原样保留——它是历史迁移，是「这张表当初怎么设计的」唯一记录；
--   · `ti-collection/src/main/resources/application-db.yml` 里的
--     `ti.db.password.ti_report` 占位符保留——从零重建库时 V2 仍要 `CREATE USER`，
--     缺了它 Flyway 会在 V2 报「占位符未解析」，那比留一个没用的密码更难查；
--   · `deploy/prod/backup.sh` 的 `REPORT_ROOT` 保留——历史报告文件仍在宿主机上，
--     脚本「存在则备份、不存在则跳过」，删了脚本反而丢数据。
-- =============================================================================

SET NAMES utf8mb4;

-- ① 账号：连带回收它对业务库的全部 GRANT
DROP USER IF EXISTS 'ti_report'@'%';

-- ② 报告侧专用视图（只有 ti_report 持有过 SELECT）
DROP VIEW IF EXISTS `${ti.db.name}`.`v_enterprise_for_report`;

-- ③ 报告表（三格式路径列 + snapshot_meta 一并消失）
DROP TABLE IF EXISTS `${ti.db.name}`.`annual_report`;
