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
-- 1b. 引导账号（tasks 5.1.6，「功能可用」的最小前提）
--
-- **为什么用 INSERT IGNORE，而不像角色那样 ON DUPLICATE KEY UPDATE**：
--   口令哈希是用户资产。若每次部署都刷回种子值，任何一次改密都会在下次启动时被悄悄回滚，
--   而 sys_op_log 里还留着「改密成功」的记录——这类问题事后极难定位。
--   所以口径是「不存在则建，存在则一动不动」。
--
-- 开发环境基线口令（首次登录后应改）：admin/admin123、sec/sec123、auditor/audit123、
--   leader/leader123、teacher/teacher123、analyst/analyst123。
-- 哈希由 BCryptPasswordEncoder（默认强度 10）生成，定长 60（CK-69）。
-- -----------------------------------------------------------------------------
INSERT IGNORE INTO sys_user (username, display_name, password_hash, dept, city, status) VALUES
    ('admin', '系统管理员', '$2a$10$ejPQNWVbx59BvS3eUu1Fkev3s5mqz7xiRFISzR7gBfhM4o3pzb93q', '信息中心', '南京', '启用'),
    ('sec', '安全管理员', '$2a$10$tmGyxluJoz3POtluI9dz2OO3ITATlcecysDcFHz8zxwS0zYznbAtS', '信息中心', '南京', '启用'),
    ('auditor', '审计员', '$2a$10$ROwD5T1cZ/Tjcmow7AMceOlrIfbRKPlKdz6Ww1UeDRzW4bAfAnJ/K', '审计处', '南京', '启用'),
    ('leader', '专业负责人', '$2a$10$n209X0MQ1pcRycF6oTG2GekCYfrD44eDSJBauxKuGPcpmKeVHKiUW', '软件工程系', '南京', '启用'),
    ('teacher', '教师', '$2a$10$O.XDo357cGJUuncLtBUGiOdInaCRQQBKiQkljxPoHzIhUr/b0p2Xm', '软件工程系', '南京', '启用'),
    ('analyst', '数据分析员', '$2a$10$sXfH8WqWroT9OR64xAP0FuWoa9GzlIRxg5RAW90YlaAI85Xei9T22', '发展规划处', '南京', '启用');

-- 账号-角色绑定：按 code 关联，不写死 role_id（角色 id 是自增，换库就变）。
-- 每个账号一条，独立语句比 CROSS JOIN + OR 好读，也方便日后单独追加某个人的第二个角色。
INSERT IGNORE INTO sys_user_role (user_id, role_id)
    SELECT u.id, r.id FROM sys_user u JOIN sys_role r ON r.code = 'SYS_ADMIN'
    WHERE u.username = 'admin';
INSERT IGNORE INTO sys_user_role (user_id, role_id)
    SELECT u.id, r.id FROM sys_user u JOIN sys_role r ON r.code = 'SEC_ADMIN'
    WHERE u.username = 'sec';
INSERT IGNORE INTO sys_user_role (user_id, role_id)
    SELECT u.id, r.id FROM sys_user u JOIN sys_role r ON r.code = 'AUDITOR'
    WHERE u.username = 'auditor';
INSERT IGNORE INTO sys_user_role (user_id, role_id)
    SELECT u.id, r.id FROM sys_user u JOIN sys_role r ON r.code = 'MAJOR_LEADER'
    WHERE u.username = 'leader';
INSERT IGNORE INTO sys_user_role (user_id, role_id)
    SELECT u.id, r.id FROM sys_user u JOIN sys_role r ON r.code = 'TEACHER'
    WHERE u.username = 'teacher';
INSERT IGNORE INTO sys_user_role (user_id, role_id)
    SELECT u.id, r.id FROM sys_user u JOIN sys_role r ON r.code = 'DATA_ANALYST'
    WHERE u.username = 'analyst';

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
--
-- **2026-11-30 订正（tasks v4.31）**：三个权重键原为 `freq` / `recency`（时效项）/ `skill`（技能项），
-- 与 spec :357 的 MET-07 三项「需求频次 / **薪资溢价** / 需求**增速**」不是同一组量。spec 全文无「时效」
-- 一词，而「技能」是被排序的对象、不是权重项。语义错位的键**能读到值、能算出分、全程不报错**，
-- 只有对照 spec 才能发现，故改为 `salary` / `growth`；旧键在同一脚本内删除，避免虚机残留孤儿参数
-- 让管理界面出现「五个权重项只有两个生效」。
-- -----------------------------------------------------------------------------
DELETE FROM sys_param WHERE param_key IN ('met07.weight.recency', 'met07.weight.skill');

INSERT INTO sys_param (param_key, param_value, value_type, is_confirmed, source_note) VALUES
    ('demand.validity_days',    NULL, '整数', 0, '发布帖有效期天数（OI-07）；未确认前 BI-06 按「未判定」处理'),
    ('met07.weight.freq',       NULL, '小数', 0, 'MET-07 热度权重：需求频次项；spec 11.4 建议值 50%，非验收基准（OI-11）'),
    ('met07.weight.salary',     NULL, '小数', 0, 'MET-07 热度权重：薪资溢价项；spec 11.4 建议值 20%，非验收基准（OI-11）'),
    ('met07.weight.growth',     NULL, '小数', 0, 'MET-07 热度权重：需求增速项；spec 11.4 建议值 30%，非验收基准（OI-11）')
AS new ON DUPLICATE KEY UPDATE
    source_note = new.source_note;
-- 注意：ON DUPLICATE 刻意**不更新** param_value 与 is_confirmed。
-- 重复执行时若把已确认的值覆盖回 NULL，等于把采购人填的参数悄悄抹掉——
-- 种子只负责「把 key 建出来」，值归管理界面维护。

-- -----------------------------------------------------------------------------
-- 3. 基线数据质量规则（tasks 3.2.4；REQ-06、AC-09、P-47 裁决 A）
--
-- 为什么把检测口径播成数据而不是写在代码里：
--   `dq_issue.rule_id` 为 NULL 的语义是「**人工发现**」（DDL 注释 + db-design §6.2.5）。
--   缺失/重复若内置在代码里，检出结果只能记 NULL —— 系统发现被记成人工发现，
--   而 REQ-07 的「命中数」又被定义为 GROUP BY rule_id COUNT(*)，必然恒为 0。
--   故把 DC-07 的四类缺失表达与 P-18 的判重范围落成 5 行规则。
--
-- 5 行分别是什么：
--   1~2 缺失·人数 / 薪资下限 → `字段 IS NULL`（DC-07：数值列装不下「未标注」，缺失记空值）；
--       薪资只判下限：`ck_post_16` 保证上下限同空同非空，判两列是重复条件。
--   3~4 缺失·学历 / 经验     → `字段 = '未标注'`（DC-07：枚举列 NOT NULL DEFAULT，判 IS NULL 永不命中）；
--   5   重复·来源键          → `sourceUrl != ''` 选出「有链接的帖」参与判重。`!=` 遇 NULL 不命中
--       （SQL 三值逻辑），而入库时已把空串归一成 NULL，故它恰好等价于 P-18 的「无链接不判重」。
--
-- **与 ti-governance 的 `BaselineRules`（测试夹具）逐条同值**：改这里必须同步改那里，
-- 否则「测试绿、生产不报」——两边都不会报错，只有对照才看得出。
--
-- 幂等：`dq_rule` 在 V1 里没有 `rule_name` 唯一键（db-design 的 UK-22 未落 DDL），
-- 故不能用 ON DUPLICATE KEY UPDATE；改用「LEFT JOIN 目标表 + 只插缺失者」。
-- 目标表出现在 SELECT 的 FROM 子句里是允许的（不能出现在子查询里），重复执行不会插出第二份。
--
-- 账号：本脚本由 Flyway 以 **ti_migrator** 执行（不是 ti_collection，见 application-db.yml），
-- 所以往 governance 拥有的 `dq_rule` 写基线行不构成运行期越权；服务运行账号仍只有 governance 能写。
-- -----------------------------------------------------------------------------
INSERT INTO dq_rule (rule_name, rule_type, target_table, target_field, condition_expr, action,
                     replacement, is_enabled)
SELECT v.rule_name, v.rule_type, v.target_table, v.target_field, v.condition_expr, v.action, NULL, 1
FROM (
              SELECT '缺失检测·招聘人数' AS rule_name, '缺失' AS rule_type, 'job_post' AS target_table,
                     'headcount' AS target_field,    'headcount IS NULL' AS condition_expr,
                     '标记' AS action
    UNION ALL SELECT '缺失检测·薪资下限', '缺失', 'job_post', 'salaryMin',  'salaryMin IS NULL',  '标记'
    UNION ALL SELECT '缺失检测·学历要求', '缺失', 'job_post', 'education',  'education = ''未标注''',  '标记'
    UNION ALL SELECT '缺失检测·经验要求', '缺失', 'job_post', 'experience', 'experience = ''未标注''', '标记'
    UNION ALL SELECT '重复检测·来源键',   '重复', 'job_post', NULL,         'sourceUrl != ''''',  '标记'
) v
LEFT JOIN dq_rule d ON d.rule_name = v.rule_name
WHERE d.id IS NULL;
