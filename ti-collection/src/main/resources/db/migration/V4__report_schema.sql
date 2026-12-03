-- =============================================================================
-- V4__report_schema.sql — 报告侧 1 张表（S4 段）
--
-- 归属：tasks 1.3.12（原计划在 M4 执行，同 V3 提前到 M1，理由见 V3 头注）
-- 依据：db-design.md v0.18 §6.2.6、§6.3（uk_report_year）、§7.3（fk_report_52）、§12.8
--
-- 列清单严格按 §6.2.6（§12.8：「DDL 中不得出现本节之外的默认值/列」）。
-- 本表**不带 §6.0 的通用审计列**：报告是「一年一份、重新生成即覆盖」的聚合产物，
-- 生命周期由 generated_at / archived_at / report_version 表达，is_deleted 语义
-- 与 D-17「一年一份」相互抵触（逻辑删掉一份后唯一键仍占位）。
-- 该偏差已登记待裁决（tasks.md Phase 5 缺口登记）。
-- =============================================================================

SET NAMES utf8mb4;

CREATE TABLE annual_report (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '报告标识',
    report_year      SMALLINT UNSIGNED NOT NULL               COMMENT '报告年度（UK-31 一年一份）',
    title            VARCHAR(200)    NOT NULL                 COMMENT '标题',
    report_version   INT UNSIGNED    NOT NULL DEFAULT 1       COMMENT '每次重新生成 +1',
    data_start_month CHAR(7)         NOT NULL                 COMMENT '数据范围起始月，形如 2026-01',
    data_end_month   CHAR(7)         NOT NULL                 COMMENT '数据范围结束月',
    snapshot_meta    JSON            NOT NULL                 COMMENT '口径版本/参数取值/生成时数据口径（REQ-32）',
    docx_path        VARCHAR(500)        NULL                 COMMENT 'docx 相对路径，NULL=该格式尚未导出',
    pdf_path         VARCHAR(500)        NULL                 COMMENT 'pdf 相对路径',
    xlsx_path        VARCHAR(500)        NULL                 COMMENT 'xlsx 相对路径',
    status           VARCHAR(16)     NOT NULL DEFAULT '生成中' COMMENT '生成中/已生成/数据不完整/失败',
    generated_by     BIGINT UNSIGNED     NULL                 COMMENT '生成人（FK-52）',
    generated_at     DATETIME(3)         NULL                 COMMENT '生成时间',
    archived_at      DATETIME(3)         NULL                 COMMENT '归档时间',
    PRIMARY KEY (id),
    CONSTRAINT ck_report_65 CHECK (report_version >= 1),
    CONSTRAINT ck_report_67 CHECK (status IN ('生成中','已生成','数据不完整','失败')),
    CONSTRAINT ck_report_21 CHECK (data_start_month LIKE '____-__' AND data_end_month LIKE '____-__')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='年度报告（附录 B.9）';

ALTER TABLE annual_report
    ADD UNIQUE KEY uk_report_year (report_year) COMMENT 'D-17 一年一份';

ALTER TABLE annual_report
    ADD CONSTRAINT fk_report_52 FOREIGN KEY (generated_by) REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

-- 本段自带授权（V2 已声明「S3/S4 的表随各自分段自带 GRANT」）。
-- ti_report 的读通道另有 v_enterprise_for_report（V2 段已授）。
GRANT SELECT, INSERT, UPDATE ON `${ti.db.name}`.`annual_report` TO 'ti_report'@'%';
