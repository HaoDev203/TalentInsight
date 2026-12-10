-- =============================================================================
-- V17__std_position_other_category.sql — 产业分类增设「其他」归一兜底类
--
-- 归属：spec v3.19 / plan v0.70 / db-design v0.34 / tasks v5.11（1.3.17）
-- 需求：AS-06（v3.19 改口：三类 + 兜底类）、MET-06、MET-10
-- 裁决：2026-12-10 人类明示——归一「电力市场营销」时「再在里面再加一个其他大类」，
--       并选「全链路做」（改文档 → 改库 → 改枚举 → 重建后端）
--
-- 为什么必须动库层：
--   ck_std_07 只认三个值，任何 category='其他' 的岗位插入都会被 3819 拒绝；
--   归一页的标准岗位下拉是按 category 分组的，库里没有第四类的岗位，
--   界面上就永远只有三个分组——这不是前端少写一个 <option>。
--
-- 为什么 DROP 再 ADD：
--   MySQL 不支持直接修改 CHECK 的值域，只能重建约束。
--
-- 为什么不改 V1：
--   V1 已执行过，Flyway 校验 checksum，改一个字符存量库就启动失败。
--   新库按 V1 建三值约束、再按本脚本重建为四值，最终状态与存量库一致（同 V15 撤 ck_cus_57）。
--
-- 为什么不开字典表：「值域走 CHECK、口径走常量类」是 DB-CUT-14 的既有口径，
--   为一个值建表会把 1:1 单值分类拆成两张表，还要配一套维护界面（宪法 §4 极简）。
--
-- 「其他」的口径边界（写在这里是因为最容易读错）：
--   它是「已明确判定不属于前三类」的显式值，不是兜底/未知值——PositionCategory.of()
--   对未知字符串仍返回 empty，不会静默落到 OTHER。
--   它**不进** MET-06 的三类趋势（画进去会稀释趋势），也**不**计入 MET-10 的软件相关分子
--   （落到「其他」的岗按定义就是投放不进前三类的岗，计入会让占比失去判别力）。
--
-- 基线岗位：分类放开后必须至少有一条可选的岗位，否则界面上仍然看不到这个分组
--   （下拉只渲染有数据的分类）。这里补一条「电力市场营销」，来源是用户实际待归一的
--   职位原文；created_source='系统基线' 与既有 11 条一致，seed_demo.py 的
--   STD_POSITIONS 同步收录，重跑演示数据脚本后仍是同一状态。
-- =============================================================================

SET NAMES utf8mb4;

ALTER TABLE `std_position` DROP CHECK `ck_std_07`;

ALTER TABLE `std_position`
    ADD CONSTRAINT `ck_std_07`
        CHECK (`category` IN ('软件研发', '数据与 AI', '测试运维', '其他'));

-- 幂等：name_norm 已存在（且未删）就不重复建，避免在已手工加过该岗的库上撞 uk_std_name_norm
INSERT INTO `std_position` (`name`, `name_norm`, `category`, `is_ai_related`, `status`, `created_source`)
SELECT '电力市场营销', '电力市场营销', '其他', 0, '启用', '系统基线' FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `std_position` WHERE `name_norm` = '电力市场营销' AND `is_deleted` = 0
);
