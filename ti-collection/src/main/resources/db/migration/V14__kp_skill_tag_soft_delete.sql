-- =============================================================================
-- V14__kp_skill_tag_soft_delete.sql — 知识技能点标签关联可解除：一列 + 一条视图重写
--
-- 归属：spec v3.7 / plan v0.56 / db-design v0.29 / tasks v4.95（5.1.7、4.5.7）
-- 需求：REQ-23「维护知识技能点与课程技能标签的多值对应关系」；约束：D-41（物理删除白名单
--       只有 sys_user_role）、DC-10（「未关联标签」是独立状态）、D-32（覆盖率口径）
-- 上游：关闭 tasks P-70 的教学侧一半。原文——「kp_skill_tag / case_kp 两表无 is_deleted 列，
--       撤关联只能物理删除，而运行账号一律无 DELETE（plan 4.1 规则 3）。当前实现为
--       「只补不撤」，界面上会表现为「删了标签但覆盖率没变」」。
--
-- 为什么加列而不是补 DELETE 授权：
--   · D-41 的物理删除白名单只有 sys_user_role，业务表一律置位删除；给 ti_resource 开
--     kp_skill_tag 的 DELETE，会把这条从「一处例外」变成「按需可开」，下次就没人记得
--     当初为什么不开；
--   · 关联行承载的是「这门课覆盖了这个标签」的事实，删掉之后连「以前覆盖过没有」都答不出。
--
-- 为什么 uk_kp_tag 不把 is_deleted 加进去：
--   加了之后「解除 → 再挂回」会在唯一键下变成两行（一行删、一行活），同一对关系出现两条
--   历史，所有 JOIN 侧都要额外去重才能不重复计数。复用一行只需一次 UPDATE。
--   代价：恢复必须走 UPDATE ... SET is_deleted = 0，插第二行会直接撞 1062。
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- ① 关联表补软删列（既有行全为 0，语义与改造前一致：全部是「有效关联」）
-- -----------------------------------------------------------------------------
ALTER TABLE `kp_skill_tag`
    ADD COLUMN `is_deleted` TINYINT(1) NOT NULL DEFAULT 0
        COMMENT '软删标记：解除关联置 1，恢复置 0（v0.29 / P-70；账号无 DELETE）' AFTER `created_at`;

-- -----------------------------------------------------------------------------
-- ② 覆盖率视图同步过滤（与 V3 定义只差 `AND ks.is_deleted = 0`）
--
--    不过滤的后果不是「多几行」而是「结论反了」：v_course_skill_coverage 是 ti_analysis
--    读课程覆盖的唯一入口（ti_analysis 对三张表连 SELECT 都没有，见 V3 §E），
--    撤销掉的关联会继续被算成「已覆盖」——REQ-27 于是会在「我们已经解除了」的地方
--    说「已覆盖」，与 resource 侧 CoverageCalculator 的 isTagged()（只看当前有效标签）
--    直接冲突。
--
--    列不变、DEFINER 不变、授权不变（视图授权按名字保留），视图计数仍为 6 个。
-- -----------------------------------------------------------------------------
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_course_skill_coverage` AS
SELECT
    c.id      AS course_id,
    c.name    AS course_name,
    kp.id     AS knowledge_point_id,
    kp.code   AS knowledge_point_code,
    st.id     AS skill_tag_id,
    st.name   AS skill_tag_name
FROM `course` c
JOIN `knowledge_point` kp ON kp.course_id = c.id AND kp.is_deleted = 0
JOIN `kp_skill_tag`    ks ON ks.knowledge_point_id = kp.id AND ks.is_deleted = 0
JOIN `skill_tag`       st ON st.id = ks.skill_tag_id AND st.is_deleted = 0
WHERE c.is_deleted = 0;
