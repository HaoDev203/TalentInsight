-- =============================================================================
-- V9__ai_config_and_usage.sql — 模型配置读通道 + 调用用量表（spec v3.0）
--
-- 归属：spec v3.0 / plan v0.40 / db-design v0.23 / tasks v4.75（1.3.13）
-- 决策：D-39（配置落 sys_param、密钥加密）、D-42（热加载 30 秒）、D-43（用量一表一行）
--
-- 为什么新开一段而不回改 V1/V2：迁移只前进不修改（plan 4.5）。V1 建表、V2 授权都是
-- 已执行过的事实；回改会让「新库」与「老库」的 flyway_schema_history 分叉——同一个
-- 版本号在两台机器上代表不同的 DDL，比多一张表严重得多。
--
-- 三件事（表 → 视图 → 授权），顺序不可调换：
--   ① 先建表 ai_call_log：视图不依赖它，但授权必须落在已存在的对象上；
--   ② 再建视图 v_ai_config：以 ti_migrator（DEFINER）读 sys_param，
--      让 ti_analysis 在不持有 sys_param 表权限的前提下读到 ai.llm.* 五个键；
--   ③ 最后授权：只授 ti_analysis，且**只给 SELECT/INSERT**——用量表与日志表同规矩，
--      只增不改不删；180 天清理由 ti_migrator 承担，运行账号永不持有 DELETE。
--
-- 不做什么（刻意的）：
--   · 不给 ti_analysis 授 sys_param 的表权限。走视图是为了把可读范围钉死在
--     `ai.llm.%` 这一行过滤上；授表权限等于同时放开预测周期、有效期、热度权重等
--     业务口径的读口子，跨服务边界当场失守（db-design §6.4）。
--   · 不把密钥明文写进任何列。ai.llm.api_key_enc 存的是 AES-GCM 密文（Base64），
--     解密所需的 TI_SECRET_KEY 只在部署环境，不入库、不进本脚本。
--   · 不建 sys_param 的写接口。通用参数写入仍是 P-66，本段只解决 AI 配置这一组键。
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- ① ai_call_log 模型调用用量（spec REQ-48、D-43）
-- 只增不改不删：无 updated_at / 无 is_deleted；应用账号仅 SELECT/INSERT。
-- token 三列允许 NULL 且 NULL ≠ 0：部分 OpenAI 兼容实现不回 usage，
-- 写成 0 会让「近 7 日总 token」系统性偏低，而且看不出偏低（BI-12 同一口径）。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `${ti.db.name}`.`ai_call_log` (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    scene             VARCHAR(16)     NOT NULL          COMMENT '模板号 T-01~T-06；不是模块名，同模块可能调多个模板（CK-82）',
    model             VARCHAR(64)     NOT NULL          COMMENT '当次调用实际使用的模型名，不是配置页当前值',
    prompt_tokens     INT UNSIGNED        NULL          COMMENT 'NULL=响应未带 usage，不是 0',
    completion_tokens INT UNSIGNED        NULL          COMMENT '同上',
    total_tokens      INT UNSIGNED        NULL          COMMENT '同上',
    latency_ms        INT UNSIGNED    NOT NULL          COMMENT '发请求到拿到响应（含重试累计）的耗时',
    result            VARCHAR(8)      NOT NULL          COMMENT '成功/降级（CK-83）',
    reason            VARCHAR(300)        NULL          COMMENT '降级原因（含 traceId）；成功行为 NULL',
    task_id           VARCHAR(64)         NULL          COMMENT 'AI 任务号，仅作线索不作外键：任务是进程内的（D-38）',
    occurred_at       DATETIME(3)     NOT NULL          COMMENT '调用发生时刻，用量查询按它过滤',
    PRIMARY KEY (id),
    CONSTRAINT ck_ai_call_82 CHECK (scene IN ('T-01','T-02','T-03','T-04','T-05','T-06')),
    CONSTRAINT ck_ai_call_83 CHECK (result IN ('成功','降级')),
    KEY ix_ai_call_time  (occurred_at),                  -- IX-14：按时间窗汇总
    KEY ix_ai_call_scene (scene, occurred_at),           -- IX-15：按场景分组 + 任务号线索
    KEY ix_ai_call_task  (task_id)                       -- 任务重查时定位若干行
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模型调用用量（REQ-48）';

-- -----------------------------------------------------------------------------
-- ② v_ai_config 模型配置只读视图（spec REQ-47、db-design §6.4）
-- SQL SECURITY DEFINER：以 ti_migrator 的权限读 sys_param，调用者只需视图 SELECT。
-- 写成 INVOKER 会让 ti_analysis 因无表权限直接报错，而最常见的「修复」是给它授
-- 表权限——边界当场失守（plan 4.1 规则 2 的同一个坑）。
-- 行过滤硬写在视图里，不是「先暴露整表再在 Java 里挑」。
-- -----------------------------------------------------------------------------
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `${ti.db.name}`.`v_ai_config` AS
SELECT
    p.param_key   AS param_key,
    p.param_value AS param_value
FROM `${ti.db.name}`.`sys_param` p
WHERE p.param_key LIKE 'ai.llm.%';

-- -----------------------------------------------------------------------------
-- ③ 授权
-- ai_call_log：ti_analysis 写入与汇总查询的唯一持有者。
-- v_ai_config：ti_analysis 只读；不授 ti_system（它本来就直读 sys_param 表）。
-- 不授 DELETE：清理走 ti_migrator，与 sys_op_log 同规矩（D-41 白名单不扩）。
-- -----------------------------------------------------------------------------
GRANT SELECT, INSERT ON `${ti.db.name}`.`ai_call_log` TO 'ti_analysis'@'%';
GRANT SELECT         ON `${ti.db.name}`.`v_ai_config` TO 'ti_analysis'@'%';

-- -----------------------------------------------------------------------------
-- ④ 种子：五个 ai.llm.* 键一次性建出来（值为 NULL = 未配置，不是空串）
-- 为什么不留给写入接口首次保存时再插：v_ai_config 与写入都按「行存在」判断，
-- 缺行会让「未配置」与「键不存在」两种状态分叉，页面要从两处拼真相。
-- is_confirmed=1：这五个键不是「待采购人拍板的业务口径」，是运维配置，
-- 不进 AC-46 的「未确认不得作为验收依据」范围。
-- source_note 写明来源，避免后来者把它当成业务参数去找确认人。
-- -----------------------------------------------------------------------------
INSERT INTO `${ti.db.name}`.`sys_param`
    (param_key, param_value, value_type, is_confirmed, source_note)
VALUES
    ('ai.llm.base_url',   NULL, '字符串', 1, 'spec v3.0 REQ-47：模型接口地址（页面可写，环境变量优先）'),
    ('ai.llm.model',      NULL, '字符串', 1, 'spec v3.0 REQ-47：模型名（页面可写，环境变量优先）'),
    ('ai.llm.api_key_enc',NULL, '字符串', 1, 'spec v3.0 REQ-47/NFR-12：AES-GCM 密文 Base64，密钥来自 TI_SECRET_KEY'),
    ('ai.llm.enabled',    'false', '布尔', 1, 'spec v3.0 REQ-47：总开关；false 时客户端直接降级不发请求'),
    ('ai.llm.timeout_ms', NULL, '整数', 1, 'spec v3.0 REQ-47：单次请求超时毫秒；NULL 时用内置默认')
ON DUPLICATE KEY UPDATE param_key = param_key;   -- 幂等：重复执行不覆盖已保存的值
