-- =============================================================================
-- V13__tagging_on_import.sql — 导入期打标：结果两列 + 候选集两条授权 + 初始词表
--
-- 归属：spec v3.4 / plan v0.52 / db-design v0.28 / tasks v4.91（5.3.8~5.3.10）
-- 需求：REQ-50、AC-72、AC-73；约束：BI-13（打标不越界）、BI-10（映射仍须人工确认）
-- 上游：tasks v4.91 的缺口「抽取链路最后一环抛 UnsupportedOperationException，
--       post_skill_tag 至今空表」的处置——但本段不是修那一条，而是另开一条
--       「导入时先打一层」的路径（T-07 闭集判定），两条路径互不替代。
--
-- 为什么结果落 imp_row_result 而不建 imp_row_tag 明细表：
--   · 要回答的问题是「这一行打了什么」，行号本身就是天然主键；
--   · 标签与帖的多对多关系已由 post_skill_tag 承载，再建一张表只是多一次 join；
--   · 打标失败时不必再造一套错误载体（见下面的 tag_error）。
--
-- 为什么两列而不是一列：
--   tag_names 空 + tag_error 空 = 「判定为与该岗位无关」——这是结论；
--   tag_error 非空              = 「没判成」——这是故障。
--   合成一列就只能用空串同时表达两种含义，正是 BI-09 / BI-12 要防的形态。
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- ① imp_row_result 补两列（不改变任何既有列与行的语义，历史行为 NULL＝未判定）
-- -----------------------------------------------------------------------------
ALTER TABLE `imp_row_result`
    ADD COLUMN `tag_names` VARCHAR(500) NULL COMMENT '命中标签名，逗号分隔（v0.28 / REQ-50）' AFTER `error_message`,
    ADD COLUMN `tag_error` VARCHAR(200) NULL COMMENT '判标失败原因；非空＝未打标，不是「无标签」（v0.28 / AC-73）' AFTER `tag_names`;

-- -----------------------------------------------------------------------------
-- ② 采集域两条授权（都只加，不扩既有边界）
--
--    SELECT skill_tag     ：打标要先读候选集（启用中的外部技能标签）。
--    INSERT post_skill_tag：命中关系与帖子同批入库，出现在采集线程里。
--
--    为什么写权限放给采集域（plan 6.2 原写「标签由 analysis 写」，v0.52 显式改变）：
--    打标发生在导入链路内，若绕回 analysis 要再加一次跨服务调用与一个内部端点，
--    只为守一句已经过时的分工。只授 INSERT——不授 UPDATE（不改他人写入的关联）、
--    不授 DELETE（D-41 白名单不扩）。
--
--    为什么**不**授 skill_tag 的 INSERT：候选集是闭集（BI-13）。给了 INSERT，
--    导入线程就能一边打标一边扩词表，等于让采集侧决定统计口径。
-- -----------------------------------------------------------------------------
GRANT SELECT ON `${ti.db.name}`.`skill_tag`      TO 'ti_collection'@'%';
GRANT INSERT ON `${ti.db.name}`.`post_skill_tag` TO 'ti_collection'@'%';

-- -----------------------------------------------------------------------------
-- ③ 初始候选集（只覆盖软件 / 数据 / 人工智能 / 云计算四个方向）
--
--    为什么必须播种：没有闭集，「不符合就不打」这个分支永远测不到——模型对任何
--    岗位都能抽出词来。种子把「未命中」变成可验证的状态。
--    mapped_to_id 全为 NULL：它们只是原文标签，进标准口径仍要人工映射（BI-10）。
--    create_source='抽取产生'：与人工新建区分，便于追溯这批词从哪来。
--
--    幂等：逐行 WHERE NOT EXISTS，重复执行（换库重放、或与既有测试数据同名）不报错、
--    不产生第二份——name_norm 是 BI-05 的唯一口径。
-- -----------------------------------------------------------------------------
INSERT INTO `skill_tag` (`name`, `name_norm`, `tag_type`, `category`, `create_source`)
SELECT s.`name`, LOWER(s.`name`), '外部技能标签', s.`category`, '抽取产生'
FROM (
    -- 软件
    SELECT 'Java' AS name, '技能' AS category
    UNION ALL SELECT 'Python', '技能'
    UNION ALL SELECT 'C++', '技能'
    UNION ALL SELECT 'Go', '技能'
    UNION ALL SELECT 'JavaScript', '技能'
    UNION ALL SELECT 'TypeScript', '技能'
    UNION ALL SELECT 'Spring Boot', '技能'
    UNION ALL SELECT 'Spring Cloud', '技能'
    UNION ALL SELECT 'MyBatis', '工具'
    UNION ALL SELECT 'Vue', '工具'
    UNION ALL SELECT 'React', '工具'
    UNION ALL SELECT 'Node.js', '工具'
    UNION ALL SELECT '微服务', '工程能力'
    UNION ALL SELECT '分布式系统', '工程能力'
    -- 数据
    UNION ALL SELECT 'MySQL', '工具'
    UNION ALL SELECT 'PostgreSQL', '工具'
    UNION ALL SELECT 'Oracle', '工具'
    UNION ALL SELECT 'Redis', '工具'
    UNION ALL SELECT 'MongoDB', '工具'
    UNION ALL SELECT 'Kafka', '工具'
    UNION ALL SELECT 'Hadoop', '工具'
    UNION ALL SELECT 'Spark', '工具'
    UNION ALL SELECT 'Flink', '工具'
    UNION ALL SELECT '数据仓库', '技能'
    UNION ALL SELECT '数据建模', '工程能力'
    UNION ALL SELECT 'ETL', '工程能力'
    UNION ALL SELECT '数据分析', '技能'
    UNION ALL SELECT 'SQL', '技能'
    -- 人工智能
    UNION ALL SELECT '机器学习', '技能'
    UNION ALL SELECT '深度学习', '技能'
    UNION ALL SELECT '自然语言处理', '技能'
    UNION ALL SELECT '计算机视觉', '技能'
    UNION ALL SELECT '大模型', '技能'
    UNION ALL SELECT 'RAG', '技能'
    UNION ALL SELECT '提示词工程', '技能'
    UNION ALL SELECT 'PyTorch', '工具'
    UNION ALL SELECT 'TensorFlow', '工具'
    -- 云计算
    UNION ALL SELECT 'Docker', '工具'
    UNION ALL SELECT 'Kubernetes', '工具'
    UNION ALL SELECT '云计算', '技能'
    UNION ALL SELECT '容器化', '工程能力'
    UNION ALL SELECT 'CI/CD', '工程能力'
    UNION ALL SELECT 'Linux', '工具'
    UNION ALL SELECT 'Nginx', '工具'
    UNION ALL SELECT '运维', '工程能力'
) s
WHERE NOT EXISTS (
    SELECT 1 FROM `skill_tag` t
    WHERE t.`name_norm` = LOWER(s.`name`) AND t.`is_deleted` = 0
);
