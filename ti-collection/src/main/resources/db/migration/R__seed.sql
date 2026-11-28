-- =============================================================================
-- R__seed.sql — 基线种子数据（tasks 1.3.2）
--
-- 改名说明：v2.9 由 `R__seed_dict.sql` 改名。字典表已在 db-design v0.10 裁撤（DB-CUT-01），
-- 值域改由 CHECK 承担，本文件不再有字典种子。
--
-- 三条纪律：
--   1. 可重复执行：全部用 INSERT ... ON DUPLICATE KEY UPDATE，靠唯一键收敛，不靠「先删后插」。
--   2. 不写建议值冒充已确认：sys_param 的 param_value 一律 NULL + is_confirmed = 0。
--      这些值（有效期天数、热度权重）属 spec 11.4 的待确认项（OI-07/OI-11），
--      在采购人确认前填入任何数字，都会让「参数可配」变成「参数假装已定」。
--   3. 不播权限点：`sys_perm` / `sys_role_perm` 已于 db-design v0.15 裁撤（DB-CUT-14），
--      功能权限由 `RoleCode` 枚举 + `@PreAuthorize` 注解承载，没有种子可播。
-- =============================================================================

SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- 1. 六个角色（spec 4.1、D-02）
-- role_class 是三员分立（BI-07）的判定依据；data_scope 取 spec 4.1「数据范围」列。
-- -----------------------------------------------------------------------------
INSERT INTO sys_role (code, name, role_class, data_scope) VALUES
    ('SYS_ADMIN',     '系统管理员', '系统管理', '全部'),
    ('SEC_ADMIN',     '安全管理员', '安全管理', '授权范围'),
    ('AUDITOR',       '审计员',     '审计',     '日志只读'),
    ('MAJOR_LEADER',  '专业负责人', '业务',     '本校及区域'),
    ('TEACHER',       '教师',       '业务',     '校内明细+校外聚合'),
    ('DATA_ANALYST',  '数据分析员', '业务',     '授权范围')
AS new ON DUPLICATE KEY UPDATE
    name       = new.name,
    role_class = new.role_class,
    data_scope = new.data_scope;

-- -----------------------------------------------------------------------------
-- 2. 系统参数（AC-46、OI-07、OI-11）
--
-- param_value 全部 NULL + is_confirmed = 0 —— 这是「未确认」的显式表达（§8.3 第 16 行），
-- 不是漏填。读取方必须先判 is_confirmed，未确认时按 BI-12 返回「不可计算」，不得回落到默认值。
--
-- 只播**有消费方**的 key：
--   · demand.validity_days  → BI-06 有效期判定（OI-07）
--   · met07.weight.*        → MET-07 技能热度三项权重（OI-11）
-- **不播 `forecast.cron`**：SCN-05 预测场景已于 spec v2.0 裁撤，该参数没有任何读取方；
-- 播一个指向已删功能的参数，等于把「今年要做的功能」清单里多写一行不存在的功能。
-- （db-design §6.2.7 的 param_key 举例仍写着它，属举例未随需求回收，已在交付说明中登记。）
-- -----------------------------------------------------------------------------
INSERT INTO sys_param (param_key, param_value, value_type, is_confirmed, source_note) VALUES
    ('demand.validity_days',    NULL, '整数', 0, '发布帖有效期天数（OI-07）；未确认前 BI-06 按「未判定」处理'),
    ('met07.weight.freq',       NULL, '小数', 0, 'MET-07 热度权重：频次项；spec 11.4 建议值 50/30/20'),
    ('met07.weight.recency',    NULL, '小数', 0, 'MET-07 热度权重：时效项；spec 11.4 建议值 50/30/20'),
    ('met07.weight.skill',      NULL, '小数', 0, 'MET-07 热度权重：技能项；spec 11.4 建议值 50/30/20')
AS new ON DUPLICATE KEY UPDATE
    source_note = new.source_note;
-- 注意：ON DUPLICATE 刻意**不更新** param_value 与 is_confirmed。
-- 重复执行时若把已确认的值覆盖回 NULL，等于把采购人填的参数悄悄抹掉——
-- 种子只负责「把 key 建出来」，值归管理界面维护。
