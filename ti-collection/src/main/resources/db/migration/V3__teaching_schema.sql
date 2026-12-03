-- =============================================================================
-- V3__teaching_schema.sql — 教学侧 6 张表 + 触发器 + 课程覆盖视图（S3 段）
--
-- 归属：tasks 1.3.11（原计划在 M3 执行）
-- 依据：db-design.md v0.18 §6.2.1（course / knowledge_point / kp_skill_tag /
--       project_case / case_kp）、§6.2.5（course_update_suggestion）、§6.3（索引）、
--       §7.3（外键）、§7.4（TR-01）、§6.4（v_course_skill_coverage）、§12.8（分段）
--
-- **为何提前到 M1 执行（本段的唯一偏差，已在 tasks.md 登记）**：
--   Phase 5 要让 ti-resource 真正连库可用（课程 / 知识点 / 案例 / 覆盖率四个 Controller），
--   而这些表原本排在 M3。没有表，服务能启动但每个接口都 500——「先把项目跑起来」
--   就成了一句空话。表结构本身未改动，只是执行时机提前；V3 一旦执行即冻结（plan 4.5）。
--
-- 与 V1 的写法差异：本段自带 GRANT（V2 明确「S3/S4 的表随各自分段自带授权」）。
-- 跨段外键全部指向 V1/S1 的既有表（skill_tag、sys_user），因此无需回头 ALTER V1。
-- =============================================================================

SET NAMES utf8mb4;

-- =============================================================================
-- §A 建表（6 张）
-- =============================================================================

-- -----------------------------------------------------------------------------
-- A-1 course 课程（PK-11）｜ 来源：附录 B.7、REQ-23
-- credit / hours 的正数约束是 CK-35 / CK-36：0 学分或 0 学时的课程在覆盖率里
-- 与「未录入」无法区分，只能靠约束挡在入口。
-- -----------------------------------------------------------------------------
CREATE TABLE course (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '课程标识',
    name       VARCHAR(120)    NOT NULL                   COMMENT '课程名称（UK-13）',
    major      VARCHAR(120)    NOT NULL                   COMMENT '适用专业（年度调整建议维度）',
    credit     DECIMAL(4,1)    NOT NULL                   COMMENT '学分',
    hours      INT UNSIGNED    NOT NULL                   COMMENT '学时',
    status     VARCHAR(8)      NOT NULL DEFAULT '在用'    COMMENT '在用/停开/拟新增（CK-37）',
    created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_course_35 CHECK (credit > 0),
    CONSTRAINT ck_course_36 CHECK (hours > 0),
    CONSTRAINT ck_course_37 CHECK (status IN ('在用','停开','拟新增')),
    CONSTRAINT ck_course_name CHECK (name <> '')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='课程（附录 B.7）';

-- -----------------------------------------------------------------------------
-- A-2 knowledge_point 知识技能点（PK-12）｜ 来源：附录 B.7、REQ-23、plan 4.2
-- 一个技能点归属一门课程；编码形如 KP-GE-01，业务唯一键是 (course_id, code)，
-- 不是 code 单列——不同课程可以有同名编号的章节技能点。
-- -----------------------------------------------------------------------------
CREATE TABLE knowledge_point (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '技能点标识',
    course_id  BIGINT UNSIGNED NOT NULL                   COMMENT '所属课程（FK-17）',
    code       VARCHAR(32)     NOT NULL                   COMMENT '形如 KP-GE-01（UK-14）',
    name       VARCHAR(200)    NOT NULL                   COMMENT '技能点名称',
    created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_kp_38 CHECK (name <> '')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='知识技能点（附录 B.7）';

-- -----------------------------------------------------------------------------
-- A-3 kp_skill_tag 知识技能点-技能标签（PK-13）｜ 来源：D-32、REQ-23
-- 纯关联表：只增删、不改，故无 updated_at / is_deleted（删除即物理删除关联行）。
-- 引用目标必须是课程技能标签——跨行约束，由应用层 + 巡检 P-03 保证（DC-06）。
-- -----------------------------------------------------------------------------
CREATE TABLE kp_skill_tag (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    knowledge_point_id BIGINT UNSIGNED NOT NULL              COMMENT 'FK-18',
    skill_tag_id      BIGINT UNSIGNED NOT NULL               COMMENT 'FK-19，必须是课程技能标签',
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='知识技能点-技能标签（多对多）';

-- -----------------------------------------------------------------------------
-- A-4 project_case 项目案例（PK-14）｜ 来源：D-30、D-32、REQ-24
-- 文件元信息是四列而不是 file_id：resource_file 已裁撤（DB-CUT-10）。
-- size_bytes > 0 且 storage_path 非空才算「可下载」——覆盖率的前置条件（D-32）。
-- -----------------------------------------------------------------------------
CREATE TABLE project_case (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '案例标识',
    name          VARCHAR(200)    NOT NULL                   COMMENT '案例名称',
    resource_type VARCHAR(16)     NOT NULL                   COMMENT '案例文档/数据集/代码工程/实验指导',
    file_name     VARCHAR(255)    NOT NULL                   COMMENT '原始文件名',
    storage_path  VARCHAR(500)    NOT NULL                   COMMENT '文件存储相对路径（UK-17）',
    content_type  VARCHAR(120)    NOT NULL                   COMMENT 'MIME',
    size_bytes    BIGINT UNSIGNED NOT NULL                   COMMENT '字节数',
    industry_scene VARCHAR(500)       NULL                   COMMENT '适用产业场景',
    uploaded_by   BIGINT UNSIGNED NOT NULL                   COMMENT '上传人（FK-21）',
    uploaded_at   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted    TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_pc_39 CHECK (name <> ''),
    CONSTRAINT ck_pc_dict04 CHECK (resource_type IN ('案例文档','数据集','代码工程','实验指导')),
    CONSTRAINT ck_pc_size CHECK (size_bytes > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目案例（附录 B.7）';

-- -----------------------------------------------------------------------------
-- A-5 case_kp 项目案例-知识技能点（PK-15）｜ 来源：D-30、AC-60
-- DC-09「案例至少关联 1 个技能点」由 TR-01 守住（见 §C）。
-- -----------------------------------------------------------------------------
CREATE TABLE case_kp (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    case_id            BIGINT UNSIGNED NOT NULL              COMMENT 'FK-22',
    knowledge_point_id BIGINT UNSIGNED NOT NULL              COMMENT 'FK-23',
    created_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目案例-知识技能点（多对多）';

-- -----------------------------------------------------------------------------
-- A-6 course_update_suggestion 课程更新建议（PK-30）｜ 来源：REQ-25/26、AC-31/32
-- basis 必填（REQ-25「须附依据」）：无依据的建议在审批时无法判断，只能退回。
-- CK-57 让「教师自批」在数据库层就报错，不必等业务流程兜底。
-- -----------------------------------------------------------------------------
CREATE TABLE course_update_suggestion (
    id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '建议标识',
    course_id             BIGINT UNSIGNED NOT NULL                   COMMENT 'FK-43',
    proposer_id           BIGINT UNSIGNED NOT NULL                   COMMENT '提交人（教师，FK-44）',
    content               TEXT            NOT NULL                   COMMENT '建议内容',
    basis                 VARCHAR(1000)   NOT NULL                   COMMENT '依据（REQ-25 必填）',
    related_skill_tag_id  BIGINT UNSIGNED     NULL                   COMMENT '关联技能标签（FK-45）',
    related_metric_code   VARCHAR(8)          NULL                   COMMENT '关联数据结论（MET 编号）',
    status                VARCHAR(16)     NOT NULL DEFAULT '待审批'   COMMENT '待审批/已通过/已驳回',
    approver_id           BIGINT UNSIGNED     NULL                   COMMENT '审批人（FK-46）',
    approved_at           DATETIME(3)         NULL                   COMMENT '审批时间',
    reject_reason         VARCHAR(500)        NULL                   COMMENT '驳回理由（SCN-06 要求保留）',
    created_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted            TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_cus_54 CHECK (content <> ''),
    CONSTRAINT ck_cus_55 CHECK (basis <> ''),
    CONSTRAINT ck_cus_56 CHECK (status IN ('待审批','已通过','已驳回')),
    CONSTRAINT ck_cus_57 CHECK (approver_id IS NULL OR approver_id <> proposer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='课程更新建议（REQ-25/26）';

-- =============================================================================
-- §B 索引（db-design §6.3）
-- =============================================================================

ALTER TABLE course
    ADD UNIQUE KEY uk_course_name (name, is_deleted) COMMENT '课程名唯一（UK-13）';

ALTER TABLE knowledge_point
    ADD UNIQUE KEY uk_kp_code (course_id, code, is_deleted) COMMENT '业务唯一键（plan 4.2）';

ALTER TABLE kp_skill_tag
    ADD UNIQUE KEY uk_kp_tag (knowledge_point_id, skill_tag_id) COMMENT '多对多去重（REQ-23）';

ALTER TABLE project_case
    ADD UNIQUE KEY uk_pc_path (storage_path) COMMENT '文件路径唯一（UK-17）';

ALTER TABLE case_kp
    ADD UNIQUE KEY uk_case_kp (case_id, knowledge_point_id)     COMMENT '多对多去重（D-30）',
    ADD KEY ix_case_kp_kp (knowledge_point_id, case_id)          COMMENT '按技能点反查案例（AC-60）';

ALTER TABLE course_update_suggestion
    ADD KEY ix_cus_status (status, proposer_id) COMMENT '待审批列表（AC-31）';

-- =============================================================================
-- §C 外键（全部 ON DELETE/UPDATE RESTRICT，与 V1 §D-5 同口径）
-- =============================================================================

ALTER TABLE knowledge_point
    ADD CONSTRAINT fk_kp_17 FOREIGN KEY (course_id) REFERENCES course (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE kp_skill_tag
    ADD CONSTRAINT fk_kpt_18 FOREIGN KEY (knowledge_point_id) REFERENCES knowledge_point (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_kpt_19 FOREIGN KEY (skill_tag_id)       REFERENCES skill_tag (id)       ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE project_case
    ADD CONSTRAINT fk_pc_21 FOREIGN KEY (uploaded_by) REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE case_kp
    ADD CONSTRAINT fk_ck_22 FOREIGN KEY (case_id)            REFERENCES project_case (id)   ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_ck_23 FOREIGN KEY (knowledge_point_id) REFERENCES knowledge_point (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE course_update_suggestion
    ADD CONSTRAINT fk_cus_43 FOREIGN KEY (course_id)            REFERENCES course (id)    ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_cus_44 FOREIGN KEY (proposer_id)          REFERENCES sys_user (id)  ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_cus_45 FOREIGN KEY (related_skill_tag_id) REFERENCES skill_tag (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_cus_46 FOREIGN KEY (approver_id)          REFERENCES sys_user (id)  ON DELETE RESTRICT ON UPDATE RESTRICT;

-- =============================================================================
-- §D 触发器 TR-01（db-design §7.4）
--
-- DC-09「案例必须关联至少 1 个技能点」是跨行计数约束，CHECK 看不到其他行。
-- 守的是**删除关联**这个入口：把最后一个技能点摘掉后，案例就没有承接对象了。
-- 案例本身删除时先删 case_kp 会撞这条——正确顺序是先删案例（外键 RESTRICT 已挡住
-- 反向操作），故触发器只在「删除后计数为 0 且案例仍存活」时阻止。
-- =============================================================================
DELIMITER $$

CREATE TRIGGER trg_case_kp_keep_one
BEFORE DELETE ON case_kp
FOR EACH ROW
BEGIN
    IF (SELECT COUNT(*) FROM case_kp WHERE case_id = OLD.case_id) <= 1
       AND EXISTS (SELECT 1 FROM project_case WHERE id = OLD.case_id AND is_deleted = 0) THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'DC-09: 项目案例必须保留至少 1 个知识技能点';
    END IF;
END$$

DELIMITER ;

-- =============================================================================
-- §E 跨服务只读视图 v_course_skill_coverage（db-design §6.4）
--
-- REQ-27 的「覆盖对比」要在 analysis 侧判断「课程已覆盖哪些技能标签」，
-- 而 course / knowledge_point / kp_skill_tag 属 ti_resource，ti_analysis 连表的
-- SELECT 都没有。按 plan 4.1 规则 2「跨服务读只授视图」，建这条三表投影。
--
-- SQL SECURITY DEFINER：以创建者（ti_migrator）的权限读底层表，
-- 调用者只需视图上的 SELECT。写成 INVOKER 会让 ti_analysis 直接报无权限，
-- 而最常见的「修复」是反过来给它授表权限——边界当场失守。
-- =============================================================================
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
JOIN `kp_skill_tag`    ks ON ks.knowledge_point_id = kp.id
JOIN `skill_tag`       st ON st.id = ks.skill_tag_id AND st.is_deleted = 0
WHERE c.is_deleted = 0;

-- =============================================================================
-- §F 授权（本段自带，V2 已声明「S3/S4 的表随各自分段自带 GRANT」）
--
-- 只给 SELECT / INSERT / UPDATE，不给 DELETE：业务表只做逻辑删除（plan 4.1）。
-- ti_analysis 只拿视图，不拿三张表的任何权限——这正是建视图的全部理由。
-- =============================================================================

GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`course`                   TO 'ti_resource'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`knowledge_point`          TO 'ti_resource'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`kp_skill_tag`             TO 'ti_resource'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`project_case`             TO 'ti_resource'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`case_kp`                  TO 'ti_resource'@'%';
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`course_update_suggestion` TO 'ti_resource'@'%';

-- 知识点—技能标签的写路径要校验「目标必须存在且是课程技能标签」，
-- 这一步需要读 skill_tag 的 (id, tag_type)。按规则 2 不给表读权限，改授窄视图：
--   v_skill_tag_type_for_resource(id, tag_type)
-- 它与 §6.4 的五个视图不同——那五个是「聚合/报表」通道，这条是「引用完整性校验」通道。
-- 只暴露两列，不暴露名称、映射关系与分类维度。
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `v_skill_tag_type_for_resource` AS
SELECT st.id AS skill_tag_id, st.tag_type AS tag_type
FROM `skill_tag` st
WHERE st.is_deleted = 0;

GRANT SELECT ON `${ti.db.name}`.`v_skill_tag_type_for_resource` TO 'ti_resource'@'%';

GRANT SELECT ON `${ti.db.name}`.`v_course_skill_coverage` TO 'ti_analysis'@'%';
