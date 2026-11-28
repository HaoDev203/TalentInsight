-- =============================================================================
-- V1__init_schema.sql — TalentInsight 数据库基线 · S1 段（17 张表）
--
-- 归属：tasks 1.3.1（主题库 7）/ 1.3.6（采集 2 + 治理 2）/ 1.3.7（系统 6）/ 1.3.8（索引与外键）
-- 依据：db-design.md v0.18 §6.2（逐表字段）、§8.3（缺失语义逐列）、§8.1（枚举值域）、§12.8（分段）
-- 里程碑：M0 地基 + M1 数据入口。S3（教学 6 张）与 S4（报告 1 张）不在此文件，见 V3/V4。
--
-- 三条铁律（改本文件前先读）：
--   1. S1 一旦发布即冻结。后续结构调整只能在 V3+ 追加，不得编辑本文件（plan 4.5「只前进不修改」）。
--   2. 「可能没有值」的列，逐列照抄 §8.3，**不得自行新增或改写默认值**。
--   3. 枚举列一律 VARCHAR + CHECK，不用 ENUM（§6.0：ENUM 有隐式序号，非法值会静默存空串）。
--
-- v0.15 收敛后**不建**的 8 张（旧版本曾有，现已裁撤或合并，勿凭记忆补回）：
--   job_post_history（DB-CUT-08）· skill_tag_dimension（DB-CUT-09）· resource_file（DB-CUT-10）
--   target_enterprise（DB-CUT-11）· sys_perm + sys_role_perm（DB-CUT-14）
--   sys_param_history（DB-CUT-15）· dq_rule_run + dq_fix_log（DB-CUT-16，并入 dq_issue）
--
-- 建表顺序：先全部表（列 + 列级 CHECK），UNIQUE / INDEX / FOREIGN KEY 统一放在 §D（1.3.8）。
-- 这样做是为了让主题库能先于系统表落地——job_title 引用 sys_user，若把外键写进建表语句，
-- 就得把系统域 6 张提前到主题库之前，与 tasks 的分段叙述顺序相反。
-- =============================================================================

SET NAMES utf8mb4;

-- =============================================================================
-- §A 主题库 7 张（tasks 1.3.1）
-- 注意 mth_demand 在本段：M1 就要物化月度需求。它的两个外键目标都在本段，前移不引入跨段 ALTER。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- A-1 ent_enterprise 企业（PK-01）｜ 来源：附录 B.1、REQ-12/41、MET-04/08
-- track 与 is_internal 都是「三态 + NULL=未判定」，**不得 NOT NULL DEFAULT**：
--   把未知判成「其他」/「校外」会让 AC-48 的目标企业占比与 BI-08 的教师边界同时失真（§8.3 第 13/17 行）。
-- -----------------------------------------------------------------------------
CREATE TABLE ent_enterprise (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '代理主键，对应 B.1「企业标识」',
    name           VARCHAR(200)    NOT NULL                   COMMENT '规范名称（归一后）',
    name_norm      VARCHAR(200)    NOT NULL                   COMMENT '归一化名称，应用层写入',
    credit_code    CHAR(18)            NULL                   COMMENT '统一社会信用代码，归一强依据；NULL=未采到',
    province       VARCHAR(8)      NOT NULL                   COMMENT '江苏/浙江/上海/安徽',
    city           VARCHAR(64)     NOT NULL                   COMMENT '企业所在市',
    track          VARCHAR(8)          NULL                   COMMENT '软件/数据/智能/云计算/其他；NULL=未判定（REQ-41，§8.3 第 17 行）',
    is_internal    TINYINT(1)          NULL                   COMMENT '1=校内企业；0=校外；NULL=未判定（BI-08）',
    first_seen_at  DATETIME(3)     NOT NULL                   COMMENT '首次入库时间，MET-04 季度新增基准',
    source_channel VARCHAR(32)     NOT NULL                   COMMENT '数据来源（BI-01）',
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted     TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_ent_01 CHECK (province IN ('江苏','浙江','上海','安徽')),
    -- track 允许 NULL（未判定）；只约束「非空时必须是五值之一」
    CONSTRAINT ck_ent_02 CHECK (track IS NULL OR track IN ('软件','数据','智能','云计算','其他')),
    CONSTRAINT ck_ent_04 CHECK (is_internal IS NULL OR is_internal IN (0,1)),
    CONSTRAINT ck_ent_05 CHECK (name <> ''),
    CONSTRAINT ck_ent_06 CHECK (credit_code IS NULL OR CHAR_LENGTH(credit_code) = 18),
    CONSTRAINT ck_ent_dict01 CHECK (source_channel IN ('招聘平台公开信息','行业资料','统计公开数据','采购人提供资料','模板导入','接口接入','手工补录'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='企业（附录 B.1）';

-- -----------------------------------------------------------------------------
-- A-2 std_position 标准岗位（PK-03）｜ 来源：附录 B.2、MET-03/06、D-35
-- is_ai_related 是全库唯一「三态 TINYINT NULL」：1=是 / 0=否 / NULL=未判定。
-- **不得 NOT NULL DEFAULT 0**——默认 0 会把「未判定」伪装成「否」，MET-03 占比当场偏低（DB-CF-06）。
-- -----------------------------------------------------------------------------
CREATE TABLE std_position (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '跨企业归一后的岗位',
    name           VARCHAR(120)    NOT NULL                   COMMENT '标准岗位名',
    name_norm      VARCHAR(120)    NOT NULL                   COMMENT '归一化名称',
    category       VARCHAR(16)     NOT NULL                   COMMENT '软件研发/数据与 AI/测试运维（AS-06）',
    is_ai_related  TINYINT(1)          NULL                   COMMENT '1=是/0=否/NULL=未判定（D-35）',
    status         VARCHAR(8)      NOT NULL DEFAULT '启用'    COMMENT '启用/停用；停用不参与排行',
    created_source VARCHAR(16)     NOT NULL                   COMMENT '系统基线/人工新建',
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted     TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_std_07 CHECK (category IN ('软件研发','数据与 AI','测试运维')),
    CONSTRAINT ck_std_08 CHECK (is_ai_related IS NULL OR is_ai_related IN (0,1)),
    CONSTRAINT ck_std_09 CHECK (status IN ('启用','停用')),
    CONSTRAINT ck_std_10 CHECK (created_source IN ('系统基线','人工新建'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标准岗位（附录 B.2）';

-- -----------------------------------------------------------------------------
-- A-3 job_title 企业职位（含待归一区）（PK-04）｜ 来源：附录 B.3、REQ-05、BI-04
-- std_position_id 可空即「未归一」，这是 BI-04 的落地方式，不得用 0 或占位岗位。
-- 不建别名表（DB-CUT-03）：相似度与命中项当场写进 suggestion_reason 即已可解释。
-- -----------------------------------------------------------------------------
CREATE TABLE job_title (
    id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    raw_name               VARCHAR(200)    NOT NULL              COMMENT '职位名称原文，入库后不可改写（弱约束见 §7.4 P-02）',
    enterprise_id          BIGINT UNSIGNED NOT NULL              COMMENT 'FK-02 → ent_enterprise.id',
    std_position_id        BIGINT UNSIGNED     NULL              COMMENT 'FK-03 → std_position.id；NULL 即未归一（BI-04）',
    normalize_mode         VARCHAR(16)         NULL              COMMENT '系统建议采纳/人工指定',
    normalized_by          BIGINT UNSIGNED     NULL              COMMENT 'FK-04 归一操作人',
    normalized_at          DATETIME(3)         NULL              COMMENT '归一确认时间',
    suggestion_position_id BIGINT UNSIGNED     NULL              COMMENT 'FK-05 系统建议的目标岗位',
    suggestion_reason      VARCHAR(200)        NULL              COMMENT '建议依据文本，满足可解释要求',
    created_at             DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at             DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted             TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_jt_11 CHECK (raw_name <> ''),
    CONSTRAINT ck_jt_12 CHECK (normalize_mode IS NULL OR normalize_mode IN ('系统建议采纳','人工指定')),
    -- 归一留痕三列同空同非空：有「怎么归的」就必须有「谁归的、什么时候归的」
    CONSTRAINT ck_jt_13 CHECK (
        (normalize_mode IS NULL AND normalized_by IS NULL AND normalized_at IS NULL)
        OR (normalize_mode IS NOT NULL AND normalized_by IS NOT NULL AND normalized_at IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='企业职位（附录 B.3）';

-- -----------------------------------------------------------------------------
-- A-4 job_post 发布帖（PK-05）｜ 来源：附录 B.4、BI-01/02/09、REQ-03、MET-06/07
-- 这是全库最易错的表，五个要点：
--   ① 不做年度 RANGE 分区（分区表唯一键须含分区列且不支持外键，与 REQ-03/BI-02 冲突，DB-DV-01）
--   ② stat_month 是 STORED 生成列，不由应用写（BI-11 口径唯一）
--   ③ is_ai_related 在 std_position 上，不在此表
--   ④ education/experience 为 NOT NULL DEFAULT '未标注'，不是 NULL（DB-CF-07）
--   ⑤ 薪资双列同空同非空（§8.3 第 2 行），人数 NULL 不得填 0（§8.3 第 1 行）
-- v0.15 起**无 job_post_history**：BI-02 改「一帖一行、重复采集覆盖更新」，snapshot_version 只增计数。
-- -----------------------------------------------------------------------------
CREATE TABLE job_post (
    id                     BIGINT UNSIGNED   NOT NULL AUTO_INCREMENT,
    job_title_id           BIGINT UNSIGNED   NOT NULL              COMMENT 'FK-06 → job_title.id（REL-03）',
    source_channel         VARCHAR(32)       NOT NULL              COMMENT '来源渠道（BI-01，无来源不入库）',
    source_url             VARCHAR(2048)         NULL              COMMENT '原始链接，完整保留供溯源',
    url_hash               BINARY(32)            NULL              COMMENT 'source_url 的 SHA-256，承担唯一性（§4.2）',
    external_no            VARCHAR(128)          NULL              COMMENT '接口接入的外部队列号',
    original_publish_time  DATETIME(3)       NOT NULL              COMMENT '有效期与月度归属基准',
    collect_time           DATETIME(3)       NOT NULL              COMMENT '采集时间，不得早于发布时间',
    stat_month             CHAR(7) GENERATED ALWAYS AS (DATE_FORMAT(original_publish_time,'%Y-%m')) STORED NOT NULL
                                                                   COMMENT '统计月份，生成列（IX-03）',
    enterprise_name_raw    VARCHAR(200)      NOT NULL              COMMENT '企业名称原文，进企业归一',
    title_name_raw         VARCHAR(200)      NOT NULL              COMMENT '职位名称原文',
    work_city              VARCHAR(64)       NOT NULL              COMMENT '工作城市（区域维度，DB-TBD-04）',
    headcount              INT                   NULL              COMMENT '≥1；NULL=未标注，不得填 0（§8.3 第 1 行）',
    salary_min             INT                   NULL              COMMENT '元/月；与 salary_max 同空同非空',
    salary_max             INT                   NULL              COMMENT '元/月；下限 ≤ 上限',
    education              VARCHAR(16)       NOT NULL DEFAULT '未标注' COMMENT '缺失一律「未标注」，不落 NULL（DB-CF-07）',
    experience             VARCHAR(16)       NOT NULL DEFAULT '未标注' COMMENT '同上（DB-CF-07）',
    jd_text                MEDIUMTEXT        NOT NULL              COMMENT '技能抽取唯一输入',
    skill_extract_state    VARCHAR(16)       NOT NULL DEFAULT '未抽取' COMMENT '已抽取/未抽取/无可抽取内容（BI-09，三态不可合并）',
    extract_at             DATETIME(3)           NULL              COMMENT '最近一次抽取完成时间',
    extract_retry_count    TINYINT UNSIGNED  NOT NULL DEFAULT 0    COMMENT '补抽次数，≤5（plan 5.3 指数退避）',
    extract_next_retry_at  DATETIME(3)           NULL              COMMENT '下次补抽时间；NULL=无需补抽',
    snapshot_version       INT UNSIGNED      NOT NULL DEFAULT 1    COMMENT '每采集一次 +1；一帖一行，历史不再单表留存（BI-02 v2.0）',
    created_at             DATETIME(3)       NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at             DATETIME(3)       NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted             TINYINT(1)        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_post_14 CHECK (collect_time >= original_publish_time),
    CONSTRAINT ck_post_15 CHECK (headcount IS NULL OR headcount >= 1),
    CONSTRAINT ck_post_16 CHECK (
        (salary_min IS NULL) = (salary_max IS NULL)
        AND (salary_min IS NULL OR salary_min <= salary_max)
    ),
    CONSTRAINT ck_post_17 CHECK (jd_text <> ''),
    CONSTRAINT ck_post_18 CHECK (skill_extract_state IN ('已抽取','未抽取','无可抽取内容')),
    CONSTRAINT ck_post_19 CHECK (extract_retry_count <= 5),
    CONSTRAINT ck_post_20 CHECK (snapshot_version >= 1),
    -- BI-01：链接与外部队列号至少填一个，缺失即插入失败，不是「入库后再质检」
    CONSTRAINT ck_post_80 CHECK (source_url IS NOT NULL OR external_no IS NOT NULL),
    CONSTRAINT ck_post_dict01 CHECK (source_channel IN ('招聘平台公开信息','行业资料','统计公开数据','采购人提供资料','模板导入','接口接入','手工补录')),
    CONSTRAINT ck_post_dict02 CHECK (education IN ('不限','大专','本科','硕士','博士','未标注')),
    CONSTRAINT ck_post_dict03 CHECK (experience IN ('不限','1 年以下','1–3 年','3–5 年','5 年以上','未标注'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='发布帖（附录 B.4）';

-- -----------------------------------------------------------------------------
-- A-5 mth_demand 月度需求（PK-07）｜ 来源：附录 B.5、BI-03/04/06、D-09
-- 由 analysis 在本库内 INSERT…SELECT…GROUP BY 物化（plan 4.4），
-- 故本表是**派生事实的落库**，不带通用审计列——它的时间语义由 computed_at 承担。
-- 人数与状态联动（§8.3 第 10 行）：两者必须同时成立，否则「不可计算」与 0 会混为一谈。
-- -----------------------------------------------------------------------------
CREATE TABLE mth_demand (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    enterprise_id    BIGINT UNSIGNED NOT NULL              COMMENT 'FK-08 → ent_enterprise.id',
    std_position_id  BIGINT UNSIGNED NOT NULL              COMMENT 'FK-09 → std_position.id；必须已归一（BI-04）',
    stat_month       CHAR(7)         NOT NULL              COMMENT 'YYYY-MM（UK-09、CK-21）',
    headcount        INT                 NULL              COMMENT '≥1；NULL 仅在 headcount_state=不可计算 时成立',
    headcount_state  VARCHAR(16)     NOT NULL DEFAULT '已计算' COMMENT '已计算/不可计算（DC-07）',
    valid_post_count INT UNSIGNED    NOT NULL              COMMENT '参与汇总的帖子数，用于复核人数口径（≥1）',
    validity_state   VARCHAR(16)     NOT NULL DEFAULT '未判定' COMMENT '有效期内/已过期/未判定（BI-06、OI-07）',
    calc_batch_no    VARCHAR(32)         NULL              COMMENT '物化批次（plan 4.4 每日重算），便于回溯',
    computed_at      DATETIME(3)     NOT NULL              COMMENT '本行最近一次计算时间',
    PRIMARY KEY (id),
    CONSTRAINT ck_mth_21 CHECK (stat_month REGEXP '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    -- CK-22 + §8.3 第 10 行联动：人数为 NULL 当且仅当状态是「不可计算」
    CONSTRAINT ck_mth_22 CHECK (
        (headcount IS NULL     AND headcount_state = '不可计算')
        OR (headcount IS NOT NULL AND headcount >= 1 AND headcount_state = '已计算')
    ),
    CONSTRAINT ck_mth_23 CHECK (headcount_state IN ('已计算','不可计算')),
    CONSTRAINT ck_mth_24 CHECK (valid_post_count >= 1),
    CONSTRAINT ck_mth_25 CHECK (validity_state IN ('有效期内','已过期','未判定'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='月度需求（附录 B.5）';

-- -----------------------------------------------------------------------------
-- A-6 skill_tag 技能标签（两层结构）（PK-08）｜ 来源：附录 B.6、BI-05/10、D-18
-- mapped_to_id 为 NULL 即「未映射」，计入紧缺（BI-10）；自引用不得指向自己（CK-27，由触发器守）。
-- category 是 v0.15 新增的单值列：标签与分类维度是 1:1，原 skill_tag_dimension 表已裁撤（DB-CUT-09）。
-- -----------------------------------------------------------------------------
CREATE TABLE skill_tag (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    name                VARCHAR(120)    NOT NULL,
    name_norm           VARCHAR(120)    NOT NULL              COMMENT '同一技能不得两条（BI-05）',
    tag_type            VARCHAR(16)     NOT NULL              COMMENT '课程技能标签/外部技能标签（两层结构 D-18）',
    category            VARCHAR(8)      NOT NULL              COMMENT '技能/工具/工程能力（CK-31，单值）',
    mapped_to_id        BIGINT UNSIGNED     NULL              COMMENT 'FK-10 映射目标；NULL=未映射，计入紧缺',
    map_suggested_id    BIGINT UNSIGNED     NULL              COMMENT 'FK-11 系统映射建议（未确认不生效）',
    map_suggested_score DECIMAL(5,4)        NULL              COMMENT '建议相似度 ∈[0,1]，不参与统计（DV-03）',
    map_confirmed_by    BIGINT UNSIGNED     NULL              COMMENT 'FK-12 映射确认人',
    map_confirmed_at    DATETIME(3)         NULL              COMMENT '人工确认时间',
    create_source       VARCHAR(16)     NOT NULL              COMMENT '课程维护/抽取产生/人工新建',
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted          TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_tag_26 CHECK (tag_type IN ('课程技能标签','外部技能标签')),
    -- CK-27「映射目标不得指向自身」不能用 CHECK 表达：MySQL 8 拒绝 CHECK 引用 AUTO_INCREMENT 列
    -- （实测 ERROR 3818: Check constraint 'ck_tag_27' cannot refer to an auto-increment column）。
    -- 改由触发器 trg_tag_no_self_map_ins / _upd 保证，见 §E。
    CONSTRAINT ck_tag_28 CHECK (map_suggested_score IS NULL OR (map_suggested_score >= 0 AND map_suggested_score <= 1)),
    CONSTRAINT ck_tag_29 CHECK (
        (map_confirmed_by IS NULL AND map_confirmed_at IS NULL)
        OR (map_confirmed_by IS NOT NULL AND map_confirmed_at IS NOT NULL)
    ),
    CONSTRAINT ck_tag_30 CHECK (create_source IN ('课程维护','抽取产生','人工新建')),
    CONSTRAINT ck_tag_31 CHECK (category IN ('技能','工具','工程能力'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='技能标签（附录 B.6，两层结构 D-18）';

-- -----------------------------------------------------------------------------
-- A-7 post_skill_tag 发布帖-技能关联（PK-10）｜ 来源：REQ-14/17/21、MET-02/07、D-31
-- **不含 dimension 列**（v0.15）：维度读 skill_tag.category，同一事实不再存两处。
-- 校正采用「逻辑删旧 + 插新」，统计只读 is_deleted=0，故本表需要 is_deleted 但不需要 updated_at。
-- -----------------------------------------------------------------------------
CREATE TABLE post_skill_tag (
    id             BIGINT UNSIGNED   NOT NULL AUTO_INCREMENT,
    post_id        BIGINT UNSIGNED   NOT NULL              COMMENT 'FK-14 → job_post.id',
    skill_tag_id   BIGINT UNSIGNED   NOT NULL              COMMENT 'FK-15 → skill_tag.id（维度读 skill_tag.category）',
    mention_count  SMALLINT UNSIGNED NOT NULL DEFAULT 1    COMMENT '出现次数，MET-07 频次输入（≥1）',
    evidence_text  VARCHAR(500)          NULL              COMMENT '命中原文片段，供人工回查抽取是否合理',
    extract_source VARCHAR(8)        NOT NULL DEFAULT '系统抽取' COMMENT '系统抽取/人工校正',
    corrected_by   BIGINT UNSIGNED       NULL              COMMENT 'FK-16 校正人（REQ-16 留痕）',
    corrected_at   DATETIME(3)           NULL              COMMENT '校正时间',
    created_at     DATETIME(3)       NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    is_deleted     TINYINT(1)        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_pst_33 CHECK (mention_count >= 1),
    CONSTRAINT ck_pst_34 CHECK (extract_source IN ('系统抽取','人工校正'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='发布帖-技能关联（D-31）';

-- =============================================================================
-- §B 采集 2 张 + 治理 2 张（tasks 1.3.6）
-- 不建：imp_field_map（DB-CUT-02，模板列固定，映射写在解析器常量里）
--       dq_rule_run / dq_fix_log（DB-CUT-16，已并入 dq_issue）
-- =============================================================================

-- -----------------------------------------------------------------------------
-- B-1 imp_task 导入任务（PK-18）｜ 来源：REQ-02、SCN-01、plan 5.1
-- 文件元信息用 file_name + storage_path 两列承载，**无 file_id**（resource_file 已裁撤，DB-CUT-10）。
-- 两列成对：手工补录时同时为 NULL，上传时同时有值。
-- -----------------------------------------------------------------------------
CREATE TABLE imp_task (
    id             BIGINT UNSIGNED  NOT NULL AUTO_INCREMENT,
    task_no        VARCHAR(32)      NOT NULL              COMMENT '业务单号，对外返回 taskId（UK-19）',
    task_type      VARCHAR(16)      NOT NULL              COMMENT '模板导入/接口接入/手工补录',
    source_channel VARCHAR(32)      NOT NULL              COMMENT '来源渠道',
    file_name      VARCHAR(255)         NULL              COMMENT '原始文件名（手工补录为空）',
    storage_path   VARCHAR(500)         NULL              COMMENT '上传文件的存储相对路径；与 file_name 成对',
    status         VARCHAR(16)      NOT NULL DEFAULT '待校验' COMMENT '7 态，见 CK-41',
    total_rows     INT UNSIGNED         NULL              COMMENT '解析出的总行数',
    success_rows   INT UNSIGNED     NOT NULL DEFAULT 0    COMMENT '成功行数（AC-01）',
    failed_rows    INT UNSIGNED     NOT NULL DEFAULT 0    COMMENT '失败行数（AC-01）',
    error_summary  VARCHAR(1000)        NULL              COMMENT '整批失败原因（格式级错误时）',
    started_at     DATETIME(3)          NULL,
    finished_at    DATETIME(3)          NULL,
    created_by     BIGINT UNSIGNED  NOT NULL              COMMENT 'FK-27 发起人',
    created_at     DATETIME(3)      NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)      NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT ck_impt_40 CHECK (task_type IN ('模板导入','接口接入','手工补录')),
    CONSTRAINT ck_impt_41 CHECK (status IN ('待校验','校验中','校验失败','待入库','入库中','成功','失败')),
    CONSTRAINT ck_impt_dict01 CHECK (source_channel IN ('招聘平台公开信息','行业资料','统计公开数据','采购人提供资料','模板导入','接口接入','手工补录'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='导入任务（REQ-02）';

-- -----------------------------------------------------------------------------
-- B-2 imp_row_result 导入逐行结果（PK-19）｜ 来源：REQ-02、AC-01/02/09
-- 不存原始行内容：原文在 job_post.jd_text 且入库前已脱敏，避免同一份个人信息存两处。
-- -----------------------------------------------------------------------------
CREATE TABLE imp_row_result (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    task_id       BIGINT UNSIGNED NOT NULL              COMMENT 'FK-28 → imp_task.id',
    row_no        INT UNSIGNED    NOT NULL              COMMENT '文件内行号（UK-20）',
    result        VARCHAR(8)      NOT NULL              COMMENT '成功/失败',
    error_code    VARCHAR(32)         NULL              COMMENT '如 SOURCE_MISSING',
    error_field   VARCHAR(64)         NULL              COMMENT '缺失字段名（AC-09 逐条列出）',
    error_message VARCHAR(500)        NULL              COMMENT '人可读原因',
    post_id       BIGINT UNSIGNED     NULL              COMMENT 'FK-29 成功时指向入库的发布帖',
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT ck_impr_42 CHECK (result IN ('成功','失败'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='导入逐行结果（AC-01）';

-- -----------------------------------------------------------------------------
-- B-3 dq_rule 清洗/检测规则（PK-21）｜ 来源：REQ-06/07
-- condition_expr 只存受控 DSL，不存可执行 SQL——「规则可配置」与「SQL 注入」只隔一个字符串拼接。
-- -----------------------------------------------------------------------------
CREATE TABLE dq_rule (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    rule_name      VARCHAR(120)    NOT NULL              COMMENT '规则名（UK-22）',
    rule_type      VARCHAR(8)      NOT NULL              COMMENT '缺失/重复/异常/清洗',
    target_table   VARCHAR(64)     NOT NULL              COMMENT '仅允许 4 张白名单表（CK-44）',
    target_field   VARCHAR(64)         NULL              COMMENT '字段级规则时填',
    condition_expr VARCHAR(1000)   NOT NULL              COMMENT '受控条件表达式，禁止拼接进 SQL',
    action         VARCHAR(16)     NOT NULL              COMMENT '标记/置空/替换/合并',
    replacement    VARCHAR(500)        NULL              COMMENT 'action=替换 时的目标值',
    is_enabled     TINYINT(1)      NOT NULL DEFAULT 1,
    created_by     BIGINT UNSIGNED     NULL              COMMENT '创建人',
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT ck_dqr_43 CHECK (rule_type IN ('缺失','重复','异常','清洗')),
    CONSTRAINT ck_dqr_44 CHECK (target_table IN ('job_post','ent_enterprise','job_title','std_position')),
    CONSTRAINT ck_dqr_45 CHECK (action IN ('标记','置空','替换','合并')),
    CONSTRAINT ck_dqr_46 CHECK (is_enabled IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='清洗/检测规则（REQ-06/07）';

-- -----------------------------------------------------------------------------
-- B-4 dq_issue 质量问题台账（PK-24）｜ 来源：REQ-06/07/08/09、BI-01
-- v0.15 吸收 dq_rule_run + dq_fix_log（DB-CUT-16）：
--   · 规则命中数 = GROUP BY rule_id COUNT(*)（**不设 hit_count 列**，无第二次执行事实）
--   · 处理前后对照 = 每行自带 before_value / after_value
--   · rule_id 为 NULL 表示「人工发现」，非规则命中——与「规则命中但值为空」严格区分
-- -----------------------------------------------------------------------------
CREATE TABLE dq_issue (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    task_id       BIGINT UNSIGNED     NULL              COMMENT 'FK-35 来源导入批次；人工巡检发现时为空',
    rule_id       BIGINT UNSIGNED     NULL              COMMENT 'FK-32 → dq_rule.id；NULL=人工发现',
    issue_type    VARCHAR(8)      NOT NULL              COMMENT '缺失/重复/异常',
    target_table  VARCHAR(64)     NOT NULL              COMMENT '问题对象表',
    record_id     BIGINT UNSIGNED     NULL              COMMENT '问题记录；重复问题指向保留帖时为 NULL',
    field_name    VARCHAR(64)         NULL              COMMENT '缺失或异常字段名',
    description   VARCHAR(500)    NOT NULL              COMMENT '问题描述',
    before_value  VARCHAR(1000)       NULL              COMMENT '清洗前（NULL 表示原为空）',
    after_value   VARCHAR(1000)       NULL              COMMENT '清洗后；与 before_value 成对',
    status        VARCHAR(16)     NOT NULL DEFAULT '待处理' COMMENT '待处理/处理中/已处理/已忽略',
    handler_id    BIGINT UNSIGNED     NULL              COMMENT 'FK-36 处理人',
    handled_at    DATETIME(3)         NULL              COMMENT '处理时间',
    handle_result VARCHAR(500)        NULL              COMMENT '处理结果',
    detected_at   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '检出时间（原 dq_rule_run.executed_at）',
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT ck_dqi_47 CHECK (issue_type IN ('缺失','重复','异常')),
    CONSTRAINT ck_dqi_48 CHECK (status IN ('待处理','处理中','已处理','已忽略'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='质量问题台账（REQ-06~09）';

-- =============================================================================
-- §C 系统域 6 张（tasks 1.3.7）
-- 为什么这 6 张整体留在 S1（db-design §12.8 唯一一处按「域完整性」而非「首次写入」划分）：
-- sys_approval 要到 M4 才有数据，本可后移；但它与 sys_user/sys_role 构成同一个权限模型，
-- 拆开会令 M0 的 DbPrivilegeTest 只验一半，省 1 张表的收益远小于权限边界拖到 M4 才闭合的代价。
-- 不建：sys_perm + sys_role_perm（DB-CUT-14，权限走 RoleCode 枚举 + @PreAuthorize）
--       sys_param_history（DB-CUT-15，变更记 sys_op_log）
--       sys_dict / sys_dict_item（DB-CUT-01，值域走 CHECK）· sys_login_log（并入 sys_op_log）
-- =============================================================================

-- -----------------------------------------------------------------------------
-- C-1 sys_user 账号（PK-36）｜ 来源：REQ-33、plan 7.1、AS-05
-- -----------------------------------------------------------------------------
CREATE TABLE sys_user (
    id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username       VARCHAR(64)     NOT NULL              COMMENT '登录名（UK-33）',
    display_name   VARCHAR(64)     NOT NULL              COMMENT '姓名',
    password_hash  CHAR(60)        NOT NULL              COMMENT 'BCrypt，长度固定 60（plan 7.4）',
    dept           VARCHAR(120)        NULL              COMMENT '所属院系（数据范围输入）',
    city           VARCHAR(64)         NULL              COMMENT '账户所属城市，MET-08【本地】标记依据（AS-05）',
    status         VARCHAR(8)      NOT NULL DEFAULT '启用' COMMENT '启用/停用（用户不物理删除）',
    last_login_at  DATETIME(3)         NULL,
    pwd_updated_at DATETIME(3)         NULL,
    created_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    is_deleted     TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT ck_user_69 CHECK (CHAR_LENGTH(password_hash) = 60),
    CONSTRAINT ck_user_70 CHECK (status IN ('启用','停用'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号（REQ-33）';

-- -----------------------------------------------------------------------------
-- C-2 sys_role 角色（PK-37）｜ 来源：spec 4.1 六角色、D-02、REQ-34
-- role_class 是三员分立（BI-07）的物理落点；跨行冲突由应用层 + 巡检 P-04 兜底（§7.4）。
-- -----------------------------------------------------------------------------
CREATE TABLE sys_role (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    code       VARCHAR(32)     NOT NULL              COMMENT 'SYS_ADMIN/SEC_ADMIN/AUDITOR/MAJOR_LEADER/TEACHER/DATA_ANALYST',
    name       VARCHAR(64)     NOT NULL              COMMENT '角色中文名',
    role_class VARCHAR(8)      NOT NULL              COMMENT '系统管理/安全管理/审计/业务',
    data_scope VARCHAR(16)     NOT NULL              COMMENT '5 类数据范围（spec 4.1）',
    created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT ck_role_71 CHECK (role_class IN ('系统管理','安全管理','审计','业务')),
    CONSTRAINT ck_role_72 CHECK (data_scope IN ('全部','本校及区域','校内明细+校外聚合','授权范围','日志只读'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色（spec 4.1）';

-- -----------------------------------------------------------------------------
-- C-3 sys_user_role 账号-角色（REQ-33）
-- 原并列的 sys_role_perm 已随 sys_perm 一并裁撤（DB-CUT-14）——没有权限点表，关联表没有另一端可指。
-- -----------------------------------------------------------------------------
CREATE TABLE sys_user_role (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id    BIGINT UNSIGNED NOT NULL COMMENT 'FK-55 → sys_user.id',
    role_id    BIGINT UNSIGNED NOT NULL COMMENT 'FK-56 → sys_role.id',
    created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号-角色（REQ-33）';

-- -----------------------------------------------------------------------------
-- C-4 sys_approval 复核/授权申请（PK-41）｜ 来源：REQ-35、plan 7.2
-- CK-76 是「双人复核」的物理落地：只靠前端不给按钮，一次直接调用就能绕开。
-- -----------------------------------------------------------------------------
CREATE TABLE sys_approval (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    biz_type     VARCHAR(32)     NOT NULL              COMMENT '角色授权/批量删除/数据导出/报告导出/权限回收',
    biz_id       VARCHAR(64)         NULL              COMMENT '目标对象标识',
    payload_json JSON            NOT NULL              COMMENT '申请内容快照（授权变更前后值，CK-75）',
    applicant_id BIGINT UNSIGNED NOT NULL              COMMENT 'FK-59 第一人（申请人）',
    approver_id  BIGINT UNSIGNED     NULL              COMMENT 'FK-60 第二人，且 ≠ 申请人（CK-76）',
    status       VARCHAR(16)     NOT NULL DEFAULT '待复核' COMMENT '待复核/已通过/已驳回/已过期',
    applied_at   DATETIME(3)     NOT NULL              COMMENT '申请时间',
    approved_at  DATETIME(3)         NULL              COMMENT '审批时间',
    PRIMARY KEY (id),
    CONSTRAINT ck_appr_74 CHECK (biz_type IN ('角色授权','批量删除','数据导出','报告导出','权限回收')),
    CONSTRAINT ck_appr_75 CHECK (JSON_VALID(payload_json)),
    CONSTRAINT ck_appr_76 CHECK (approver_id IS NULL OR approver_id <> applicant_id),
    CONSTRAINT ck_appr_77 CHECK (status IN ('待复核','已通过','已驳回','已过期'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='复核/授权申请（REQ-35）';

-- -----------------------------------------------------------------------------
-- C-5 sys_op_log 操作与登录日志（PK-42）｜ 来源：REQ-36、NFR-10、plan 7.4
-- 只增不改不删：无 updated_at / is_deleted；应用账号仅 INSERT/SELECT（V2 授权）。
-- 原 sys_login_log 已并入（DB-CUT-06），登录行 biz_type IS NULL；参数变更也记在这里（DB-CUT-15）。
-- -----------------------------------------------------------------------------
CREATE TABLE sys_op_log (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_type  VARCHAR(16)     NOT NULL              COMMENT '登录/登出/业务操作（CK-81）',
    user_id     BIGINT UNSIGNED     NULL              COMMENT '可空：未登录事件、登录失败',
    username    VARCHAR(64)         NULL              COMMENT '冗余登录名，便于审计时人可读',
    action      VARCHAR(64)     NOT NULL              COMMENT '动作',
    module      VARCHAR(32)         NULL              COMMENT '模块',
    biz_type    VARCHAR(32)         NULL              COMMENT '业务对象类型；登录行为 NULL',
    biz_id      VARCHAR(64)         NULL              COMMENT '业务对象标识',
    detail_json JSON                NULL              COMMENT '明细（参数变更的前后值也在此，DB-CUT-15）',
    ip          VARCHAR(45)         NULL              COMMENT 'IPv6 最长 45',
    user_agent  VARCHAR(300)        NULL,
    trace_id    VARCHAR(64)         NULL              COMMENT '串联同一次调用（plan 3.3 R4）',
    result      VARCHAR(8)      NOT NULL              COMMENT '成功/失败',
    occurred_at DATETIME(3)     NOT NULL              COMMENT '发生时刻',
    PRIMARY KEY (id),
    CONSTRAINT ck_oplog_81 CHECK (event_type IN ('登录','登出','业务操作')),
    CONSTRAINT ck_oplog_result CHECK (result IN ('成功','失败'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='操作与登录日志（REQ-36）';

-- -----------------------------------------------------------------------------
-- C-6 sys_param 系统参数（PK-44）｜ 来源：OI-07、OI-11、AC-46
-- param_value 为 NULL 表示「未确认」，不是 0；is_confirmed=0 的值不得作为验收依据。
-- -----------------------------------------------------------------------------
CREATE TABLE sys_param (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    param_key    VARCHAR(64)     NOT NULL              COMMENT '如 demand.validity_days、met07.weight.freq（UK-38）',
    param_value  VARCHAR(500)        NULL              COMMENT 'NULL 表示未确认，不是 0',
    value_type   VARCHAR(8)      NOT NULL              COMMENT '字符串/整数/小数/布尔/cron',
    is_confirmed TINYINT(1)      NOT NULL DEFAULT 0    COMMENT '0=建议值/未确认，1=采购人已确认',
    source_note  VARCHAR(300)        NULL              COMMENT '如「spec 11.4 建议值 50/30/20」',
    updated_by   BIGINT UNSIGNED     NULL              COMMENT 'FK-61 最近修改人',
    updated_at   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT ck_param_78 CHECK (value_type IN ('字符串','整数','小数','布尔','cron')),
    CONSTRAINT ck_param_79 CHECK (is_confirmed IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统参数（OI-07/OI-11）';

-- =============================================================================
-- §D 索引、唯一键与外键（tasks 1.3.8）
--
-- 索引原则（db-design §6.3）：每个索引必须能指回一条查询需求，指不回的索引不建——
-- 多余索引会让导入（NFR-07 的 1 万条/5 分钟）持续变慢，而收益为零。
--
-- 外键策略（§7.3）：单库内默认使用外键，ON DELETE RESTRICT / ON UPDATE RESTRICT。
-- 禁用 CASCADE——本系统禁止物理删除业务数据，CASCADE 只会让「删企业顺带删帖子」变得可能。
--
-- 本段只建 S1 范围内的键。以下键随各自分段落地，此刻**不得出现**（否则 V1 执行失败）：
--   · uk_course_name / uk_kp_code / uk_kp_tag / uk_case_kp / uk_pc_path / ix_case_kp_kp → V3
--   · uk_cus_status → V3    · uk_report_year (annual_report) → V4
-- =============================================================================

-- --- D-1 主题库：唯一键 ------------------------------------------------------
ALTER TABLE ent_enterprise
    ADD UNIQUE KEY uk_ent_name_norm (name_norm, is_deleted) COMMENT '企业名称归一后唯一（B.1）',
    ADD UNIQUE KEY uk_ent_credit    (credit_code, is_deleted) COMMENT '信用代码非空则唯一（B.1）';

ALTER TABLE std_position
    ADD UNIQUE KEY uk_std_name_norm (name_norm, is_deleted) COMMENT '岗位名唯一（B.2）';

-- job_title 不设业务唯一键：同企业同名职位可多条（plan 4.2）

ALTER TABLE job_post
    ADD UNIQUE KEY uk_post_url (source_channel, url_hash)    COMMENT '重复导入判重（REQ-03/BI-02），长 URL 用哈希',
    ADD UNIQUE KEY uk_post_ext (source_channel, external_no) COMMENT '接口接入判重（B.4）';

-- BI-03 / DC-03 的唯一键：同企业同岗位同月只有一行
ALTER TABLE mth_demand
    ADD UNIQUE KEY uk_mth_key (enterprise_id, std_position_id, stat_month) COMMENT 'BI-03 月度需求唯一';

ALTER TABLE skill_tag
    ADD UNIQUE KEY uk_tag_name_norm (name_norm, is_deleted) COMMENT '同一技能不得两条（BI-05/DC-05）';

ALTER TABLE post_skill_tag
    ADD UNIQUE KEY uk_pst (post_id, skill_tag_id) COMMENT '同帖同标签不重复（维度单值后无需带 dimension）';

-- --- D-2 主题库：普通索引 ----------------------------------------------------
ALTER TABLE ent_enterprise
    ADD KEY ix_ent_prov_city (province, city) COMMENT 'MET-08 区域对比、MET-04 覆盖城市数';

ALTER TABLE std_position
    ADD KEY ix_std_cat (category, status)   COMMENT 'MET-06 三类归集；停用岗剔除',
    ADD KEY ix_std_ai  (is_ai_related)      COMMENT 'MET-03 分子';

ALTER TABLE job_title
    ADD KEY ix_jt_std (std_position_id, is_deleted) COMMENT '待归一队列（IS NULL 走 range）；岗位维度聚合',
    ADD KEY ix_jt_ent (enterprise_id)               COMMENT '企业维度明细';

ALTER TABLE job_post
    ADD KEY ix_post_month   (stat_month)                                 COMMENT 'MET-01/06 月度序列',
    ADD KEY ix_post_city    (work_city, stat_month)                      COMMENT 'MET-08 各城市岗位数',
    ADD KEY ix_post_extract (skill_extract_state, extract_next_retry_at) COMMENT '补抽队列（plan 5.3）；BI-09 未抽取统计',
    ADD KEY ix_post_title   (job_title_id)                               COMMENT '归一结果回溯到帖子（REL-03）',
    ADD KEY ix_post_orig    (original_publish_time)                      COMMENT '有效期判定、按年归档（BI-06）';

ALTER TABLE mth_demand
    ADD KEY ix_mth_month (stat_month)                     COMMENT '全部时间序列（MET-01/06）',
    ADD KEY ix_mth_pos   (std_position_id, stat_month)    COMMENT '岗位排行与趋势（MET-09）',
    ADD KEY ix_mth_ent   (enterprise_id, stat_month)      COMMENT '企业维度（MET-04）';

ALTER TABLE skill_tag
    ADD KEY ix_tag_type_map (tag_type, mapped_to_id) COMMENT '未映射统计（REQ-17、MET-02）',
    ADD KEY ix_tag_cat      (tag_type, category)     COMMENT '按分类维度筛选与计数（AC-18）',
    ADD KEY ix_tag_suggest  (map_suggested_id)       COMMENT '映射待办列表（REQ-15）';

ALTER TABLE post_skill_tag
    ADD KEY ix_pst_tag (skill_tag_id, post_id) COMMENT 'D-31 共现、MET-02 频次、MET-07 热度（最热路径）';

-- --- D-3 采集与治理 ----------------------------------------------------------
ALTER TABLE imp_task
    ADD UNIQUE KEY uk_imp_no (task_no)              COMMENT '对外 taskId 唯一（REQ-02）',
    ADD KEY ix_imp_status    (status, created_at)   COMMENT '任务列表与进度轮询（REQ-02）';

ALTER TABLE imp_row_result
    ADD UNIQUE KEY uk_row (task_id, row_no) COMMENT '逐行结果唯一（AC-01）';

ALTER TABLE dq_rule
    ADD UNIQUE KEY uk_fix_rule (rule_name) COMMENT '规则名唯一（REQ-07）';

ALTER TABLE dq_issue
    ADD KEY ix_issue_rule   (rule_id, detected_at)              COMMENT '规则命中数 = GROUP BY rule_id COUNT(*)（REQ-07）',
    ADD KEY ix_issue_status (status, issue_type, detected_at)   COMMENT '台账默认视图（待处理优先，REQ-09）',
    ADD KEY ix_issue_rec    (target_table, record_id)           COMMENT '从记录下钻到问题（REQ-08）';

-- --- D-4 系统域 --------------------------------------------------------------
ALTER TABLE sys_user
    ADD UNIQUE KEY uk_user_name (username, is_deleted) COMMENT '登录名唯一（REQ-33）';

ALTER TABLE sys_role
    ADD UNIQUE KEY uk_role_code (code) COMMENT '六角色固定编码（spec 4.1）';

ALTER TABLE sys_user_role
    ADD UNIQUE KEY uk_user_role (user_id, role_id) COMMENT '同账号同角色不重复（UK-36）';

ALTER TABLE sys_approval
    ADD KEY ix_appr (status, applied_at) COMMENT '待复核列表（安全管理员视角，REQ-35）';

ALTER TABLE sys_op_log
    ADD KEY ix_oplog_time  (occurred_at)             COMMENT '审计按时间范围查询（AC-43）',
    ADD KEY ix_oplog_user  (user_id, occurred_at)    COMMENT '按人审计（REQ-36）',
    ADD KEY ix_oplog_biz   (biz_type, biz_id)        COMMENT '按业务对象追溯（REQ-36）',
    ADD KEY ix_oplog_event (event_type, occurred_at) COMMENT '登录审计（原 sys_login_log 的查询路径）';

ALTER TABLE sys_param
    ADD UNIQUE KEY uk_param_key (param_key) COMMENT '参数键唯一（AC-46）';

-- --- D-5 外键（全部 ON DELETE/UPDATE RESTRICT）-------------------------------
-- 本文件按主题库→采集→治理→系统顺序建表，而 job_title 引用 sys_user，
-- 故外键统一放在最后，避开建表顺序耦合。

ALTER TABLE job_title
    ADD CONSTRAINT fk_jt_02 FOREIGN KEY (enterprise_id)          REFERENCES ent_enterprise (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_jt_03 FOREIGN KEY (std_position_id)        REFERENCES std_position (id)   ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_jt_04 FOREIGN KEY (normalized_by)           REFERENCES sys_user (id)       ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_jt_05 FOREIGN KEY (suggestion_position_id)  REFERENCES std_position (id)   ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE job_post
    ADD CONSTRAINT fk_post_06 FOREIGN KEY (job_title_id) REFERENCES job_title (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE mth_demand
    ADD CONSTRAINT fk_mth_08 FOREIGN KEY (enterprise_id)   REFERENCES ent_enterprise (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_mth_09 FOREIGN KEY (std_position_id) REFERENCES std_position (id)   ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE skill_tag
    ADD CONSTRAINT fk_tag_10 FOREIGN KEY (mapped_to_id)     REFERENCES skill_tag (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_tag_11 FOREIGN KEY (map_suggested_id) REFERENCES skill_tag (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_tag_12 FOREIGN KEY (map_confirmed_by) REFERENCES sys_user (id)  ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE post_skill_tag
    ADD CONSTRAINT fk_pst_14 FOREIGN KEY (post_id)      REFERENCES job_post (id)  ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_pst_15 FOREIGN KEY (skill_tag_id) REFERENCES skill_tag (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_pst_16 FOREIGN KEY (corrected_by) REFERENCES sys_user (id)  ON DELETE RESTRICT ON UPDATE RESTRICT;

-- imp_task 无 fk_impt_26：原指向 resource_file（已裁撤，改存 file_name + storage_path）
ALTER TABLE imp_task
    ADD CONSTRAINT fk_impt_27 FOREIGN KEY (created_by) REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE imp_row_result
    ADD CONSTRAINT fk_impr_28 FOREIGN KEY (task_id) REFERENCES imp_task (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_impr_29 FOREIGN KEY (post_id) REFERENCES job_post (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE dq_issue
    ADD CONSTRAINT fk_dqi_32 FOREIGN KEY (rule_id)     REFERENCES dq_rule (id)  ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_dqi_35 FOREIGN KEY (task_id)     REFERENCES imp_task (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_dqi_36 FOREIGN KEY (handler_id)  REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE sys_user_role
    ADD CONSTRAINT fk_ur_55 FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_ur_56 FOREIGN KEY (role_id) REFERENCES sys_role (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE sys_approval
    ADD CONSTRAINT fk_appr_59 FOREIGN KEY (applicant_id) REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT fk_appr_60 FOREIGN KEY (approver_id)  REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE sys_param
    ADD CONSTRAINT fk_param_61 FOREIGN KEY (updated_by) REFERENCES sys_user (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

-- =============================================================================
-- §E 触发器（补充 CHECK 无法表达的不变量）
-- =============================================================================

-- -----------------------------------------------------------------------------
-- CK-27：skill_tag.mapped_to_id 不得指向自身（BI-10 映射单向）
--
-- 为什么不用 CHECK：MySQL 8 拒绝 CHECK 约束引用 AUTO_INCREMENT 列
-- （ERROR 3818），而 id 正是自增主键。插入时 NEW.id 通常尚未生成，自引用不可能发生；
-- 真正的风险在 UPDATE（把 mapped_to_id 改成本行 id），故两个时机都守。
--
-- 为什么不用应用层：BI-10 是数据不变量，一条管理界面的批量导入就能绕过应用层校验。
-- 跨行/不能写成 CHECK 的用触发器，触发器件不便调试的用巡检——本项属前者（db-design §7.4）。
--
-- 部署前置：binlog 开启时，非 SUPER 账号建触发器会报 ERROR 1419，
-- 需服务端 log_bin_trust_function_creators=1（1.6.x 部署引导脚本须落实）。
-- -----------------------------------------------------------------------------
DELIMITER $$

CREATE TRIGGER trg_tag_no_self_map_ins
BEFORE INSERT ON skill_tag
FOR EACH ROW
BEGIN
    IF NEW.mapped_to_id IS NOT NULL AND NEW.id <> 0 AND NEW.mapped_to_id = NEW.id THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'CK-27: skill_tag.mapped_to_id 不得指向自身（BI-10 映射单向）';
    END IF;
END$$

CREATE TRIGGER trg_tag_no_self_map_upd
BEFORE UPDATE ON skill_tag
FOR EACH ROW
BEGIN
    IF NEW.mapped_to_id IS NOT NULL AND NEW.mapped_to_id = NEW.id THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'CK-27: skill_tag.mapped_to_id 不得指向自身（BI-10 映射单向）';
    END IF;
END$$

DELIMITER ;
