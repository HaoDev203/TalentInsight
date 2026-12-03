-- =============================================================================
-- V5__governance_read_grants.sql — 治理侧的补授（Phase 5，tasks 5.1.2）
--
-- 为什么需要新开一段而不是回改 V2：V2 一旦发布即冻结（plan 4.5「只前进不修改」）。
-- 这里只加一条**只读**授权，不改任何表结构与既有授权。
--
-- 缺口原文：质量评分（MET / AC-11）的得分 = 三个分子 ÷ 「参与质检的记录数」，
-- 而分母只能从导入批次的逐行结果 {@code imp_row_result} 数出来。
-- V2 定授权时评分口径（P-26）尚未裁决，故只给了 job_post / post_skill_tag 的 SELECT；
-- Phase 5 落地 {@code DqIssueRepository.countQuality} 时才发现分母无处可取——
-- 若改从 dq_issue 自数（{@code COUNT(DISTINCT record_id)}），分母会等于「有问题的记录数」，
-- 三个比率恒为 1.0，评分永远 0 分且看不出错。
--
-- 边界不变：仍只给 SELECT，不给写、不给 DELETE（plan 4.1 规则 3）。
-- 该补授已登记 tasks.md（Phase 5 缺口登记）。
-- =============================================================================

SET NAMES utf8mb4;

GRANT SELECT ON `${ti.db.name}`.`imp_row_result` TO 'ti_governance'@'%';
