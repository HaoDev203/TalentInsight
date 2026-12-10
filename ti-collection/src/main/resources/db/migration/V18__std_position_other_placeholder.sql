-- =============================================================================
-- V18__std_position_other_placeholder.sql — 「其他」分组只留兜底项本身
--
-- 归属：spec v3.20 / plan v0.71 / db-design v0.35 / tasks v5.12（1.3.18）
-- 需求：AS-06（v3.20 续：兜底类下不放具体岗位）
-- 裁决：2026-12-10 人类二次明示——「加上一个可以直接选的类，就叫其他，
--       不需要你在其他类下面加具体的」
--
-- 为什么还要一条 std_position 行：
--   归一页的下拉是 <optgroup label=category> + <option value=std_position.id>
--   （NormalizeView.vue 的 positionGroups 按 category 分组、可选项的值必须是岗位 id）。
--   空分组不会渲染，而「其他」要能被选中就必须有一个 id 交回归一接口。
--   所以这条行的 name 就是「其他」本身——它是兜底项，不是一个具体岗位。
--
-- 为什么不改 V17：
--   V17 已执行，Flyway 按 checksum 校验存量库；改一个字符 collection 就启动失败。
--   V17 插的那条占位岗用了具体职位名（用户当时待归一的原文），本脚本把它改名。
--
-- 为什么 is_ai_related = 0 而不是 NULL：
--   落到「其他」的岗按定义就不是软件研发 / 数据与 AI / 测试运维岗，判 0（非 AI 相关）
--   是结论而非猜测，帖子维度进 MET-03 分母、不进分子，与 MET-10 分子排除「其他」同口径。
--   置 NULL 会被当成「待判定」进 findPendingAiJudge，让模型去判一个非岗位，产出无意义判定。
--
-- 为什么先 UPDATE 再 SELECT 兜底插入：
--   存量库走第 1 段（改名，id 不变，归一引用它的帖子不受影响）；
--   全新库按 V1→V17 建完同样有一行，也走第 1 段；
--   第 2 段只兜住「某些库被手工清理过」这种带外情况，保证任何库跑完都有且仅有一个兜底项。
-- =============================================================================

SET NAMES utf8mb4;

-- 1) 存量库：V17 插入的具体职位名 → 兜底项本身
--    子查询套一层 derived table：MySQL 8 不允许 UPDATE 在子查询里直接引用被更新的表（1093）。
UPDATE `std_position`
SET `name` = '其他', `name_norm` = '其他'
WHERE `name_norm` = '电力市场营销'
  AND `category` = '其他'
  AND `is_deleted` = 0
  AND NOT EXISTS (
    SELECT 1 FROM (
        SELECT `id` FROM `std_position` WHERE `name_norm` = '其他' AND `is_deleted` = 0
    ) `existing_other`
  );

-- 2) 幂等兜底：任何库若「其他」类下没有活行，补一条兜底项
INSERT INTO `std_position` (`name`, `name_norm`, `category`, `is_ai_related`, `status`, `created_source`)
SELECT '其他', '其他', '其他', 0, '启用', '系统基线' FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM (SELECT `id` FROM `std_position` WHERE `name_norm` = '其他' AND `is_deleted` = 0) `no_other`
);
