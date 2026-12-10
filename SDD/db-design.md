# db-design.md — 南京工业职业技术大学产业数据库与人才需求预测系统（数据库设计）

> **状态：** 草案 v0.36（待评审）
> **上游依据：** `spec.md` v3.22（业务事实唯一来源）、`plan.md` v0.72（技术方案）、`tasks.md` v5.13（数据库基线任务）
> **优先级链：** `constitution.md` > `AGENTS.md` > `spec.md` > `plan.md` > `tasks.md` > 本文件 > 既有代码
> **本文件不做的事：** 不新增、不修改业务需求；不选择 ORM、不写代码、不做性能优化实现与运维实施方案。凡与 `spec.md` 冲突，一律以 `spec.md` 为准，冲突登记于 §12.2。

---

## 1. 文档元信息

| 项 | 内容 |
| --- | --- |
| 项目代号 | TalentInsight |
| 文档版本 | v0.33 |
| 状态 | 草案，待评审（评审签署规则沿用 `spec.md` 14.2） |
| 作者 | 数据库架构师（AI 协作产出，**需人类评审签署**；签署人待定） |
| 日期 | 2026-12-08 |
| 关联需求文档版本 | `spec.md` **v3.3**（**v3.3 是本文件当前对齐的版本**；它相对 v3.0 有三处订正：① 模型配置的读者由 `ti_analysis` 一个扩到 `ti_analysis` + `ti_collection` 两个（T-05），故 v0.25 补 `V10` 的 `v_ai_config` 授权；② 导入时对未建档企业/职位按「省份 + 城市」建档，`ti_collection` 因此取得 `ent_enterprise` / `job_title` 的 **INSERT**（v0.26 补 `V11`）；③ **v3.3 关闭 OI-13**、SCN-04 第 0 步改为「基线由使用者自行录入」（`spec` 4.4 新增「课程技能标签基线维护」一行），并因 T-02 标签映射建议要读**同一份**模型配置而给 `ti_governance` 授 `v_ai_config` 的 SELECT（v0.27 补 `V12`）——**三处都不改表结构，24 张表不变**。v3.0 的实质内容如下：：新增 REQ-47/48/49 与 AC-67~AC-71、NFR-12，模型配置可写 + 调用用量计量，对应本文件 `sys_param` 复用与新增 `ai_call_log`；v2.0 范围收窄删 SCN-05/07 两场景、REQ 46→37、AC 64→50、MET 10→9；v2.1 补齐 BI-02/BI-05 的 6 处表述不一致——分类维度由多值降为单值、DC-02 改「一帖一行」、AC-20 随之改写；**v2.2 恢复 REQ-41 与 AC-48**（复用既有 `ent_enterprise.track`，不建表、不恢复 MET-05）；**v2.3 恢复 REQ-27 与 AC-33/34/35**（结论是派生值，见 §6.2.4）；v2.8 裁撤报告侧、v2.9 立 D-39 只读探针——两者均已在 v0.22/v0.23 落账） |
| 关联技术方案版本 | `plan.md` **v0.41**（4.5 迁移基线为**分段建表**：`V1` 17 张 + `V3` 6 张 + `V9` 1 张，`V4` 已 drop；v0.40 承 spec v3.0 新增 5.3.2「模型配置与调用用量」并加两条接口，v0.41 订正 4.5 基线行与 2.6 目录树漏列 `V9`；v0.29 订正 4.5/8.4 中基于 Hibernate `ddl-auto` 的三处假设，v0.28 恢复 T-06 缺口分析口径并新增 `v_course_skill_coverage`） |
| 关联任务清单版本 | `tasks.md` **v4.76**（数据库基线 = 1.3.0 语义核对与签署 + **S1** 的 1.3.1/1.3.6~1.3.10 + **S3** 的 1.3.11 + **S4** 的 1.3.12（已随 `V8` 作废）+ **S5** 的 **1.3.14**（`V9` 迁移）；**1.3.13 已废止、执行时跳过**，建表分段见 §12.8。v4.76 把 `V9` 迁移由 1.3.13 改号到 1.3.14——原号是废止占位号，同一 ID 不能既「跳过」又「必做」） |
| 数据库 | MySQL 8.0 / InnoDB，单实例单库 |
| 覆盖范围 | spec 附录 B 全部 9 个业务实体（ENTITY-01~09）＋ **15 张支撑/关联表 = 24 张**（v0.22 裁撤 `annual_report`；v0.23 新增 `ai_call_log`）；REQ-01~REQ-49（现存 39 条）、BI-01~BI-12、DC-01~DC-10、MET-01~MET-04/06~10（现存 9 项）、NFR-12 全部落点；**建表分段 S1 17 / S3 6 / S4 0（已 drop）/ S5 1 = 24 张**（§12.8），`V1` 只建 **17 张**；**跨服务只读视图现存 9 个**（3 个随 `V2`、2 个随 `V3`、`v_ai_config` 随 `V9`、**3 个随 `V16`**；`v_enterprise_for_report` 已随 `V8` 删除） |

**本轮已裁决的三项结构取舍（人类裁决，2026-11-24）：**

| 编号 | 议题 | 裁决 | 后果 |
| --- | --- | --- | --- |
| DBD-01 | `job_post` 年度 RANGE 分区 ↔ 唯一约束冲突 | **不分区，保留唯一约束** | 与 plan 4.3 / tasks 1.3.1 形成偏差 DB-DV-01；**已回改**（plan v0.9 4.3、tasks v1.2 1.3.1）；归档改用「逻辑删除 + 授权账号定期物理清理」（§10） |
| DBD-02 | 「标识」文本 vs BIGINT 主键 | **BIGINT 自增代理主键 + 业务唯一键** | 附录 B.0 的「文本标识」按业务概念理解，物理主键统一 BIGINT（§4.3） |
| DBD-03 | 附录 B 未覆盖但实现必需的结构 | **在本文档补齐，逐项标注「归纳/待确认」，并输出回补 spec 的 CR 清单** | 见 §12.4 DBCR-01~DBCR-06 |
| DBD-04 | 逻辑删除（无物理 `DELETE` 授权）与唯一键冲突 | **`is_deleted` 并入唯一键**：`(业务键, is_deleted)`；**删除时把业务键腾出**（课程：`name` → `原名（已删除#id）`，v0.31） | 同一业务键最多一条已删记录；不腾键的话同一业务键只能删一次。`course` 已按此实现；`enterprise` / `job_title` / `skill_tag` 仍是老状态（第二次同名删除撞键），处置见 §10 DB-R-02 |
| DBD-05 | 紧缺/关联分析结果是否落库 | **不落库，实时计算**（原裁决中的「仅预测结果落库」已随 SCN-05 裁撤失效，v0.15） | 对 plan 4.4 的偏差（DB-CF-05）；理由见 §12.1 DB-TBD-02 |

---

## 2. 设计背景与目标

### 2.1 业务背景（摘自 spec 2.1，不重复论证）

系统聚焦全国软件和信息技术服务业，贯通「采集—岗位与技能分析—需求预测—课程与资源建设—报告输出」闭环，为软件工程专业动态调整提供数据支撑。数据的可信度取决于三件事：**来源可追溯**（BI-01）、**口径唯一**（BI-11）、**未就绪可辨识**（BI-09、BI-12）。数据库设计因此不是"把字段存下来"，而是把这三条不变量变成结构性保证。

### 2.2 设计目标与原则

| 编号 | 原则 | 在本文件中的落地方式 |
| --- | --- | --- |
| DP-01 | **口径唯一**：同一指标只有一个数据来源 | 派生指标（同比/环比/PP/热度分/质量分）不落库（DC-08）；紧缺与关联分析实时计算，不建快照表（DBD-05） |
| DP-02 | **缺失显式**：不得用 0 或空串伪装"无" | 「未标注 / 不可计算 / 未判定」用独立状态列或 NULL + 显式约定表达，禁止填 0（DC-07） |
| DP-03 | **口径唯一的下游要求**：同一业务键只有一条有效记录 | 业务唯一键由数据库唯一索引保证，不依赖应用层判重（UK-01~UK-12） |
| DP-04 | **归属唯一**：一张表只归一个服务写 | 表名与归属严格沿用 plan 4.2/3.2；跨服务读只走视图，写只走接口（plan 4.1 / 3.3 R1） |
| DP-05 | **可追溯**：任一结论可回到需求条目 | 每张表标注 ENTITY 来源，每项约束/索引标注 `REQ-*` / 归纳 / 假设 / 待确认 |
| DP-06 | **极简**：不为假想需求建表 | 未在 spec/plan 出现的能力（工作台、报告评审状态、数据源凭证管理、置信度打分等，见 spec 附录 C.3）一律不建表 |

---

## 3. 术语表（数据模型专用）

| 术语 | 含义 | 与 spec 术语的关系 |
| --- | --- | --- |
| 代理主键 | 系统生成的 `BIGINT UNSIGNED` 自增列，不承载业务含义 | 对应附录 B.0 的「标识」，物理实现取 DBD-02 |
| 业务唯一键 | 由业务规则决定的唯一性组合，用唯一索引实现 | 附录 B 各表「约束」列 |
| 归一化名称 | 名称经 NFKC 全半角折叠、大小写折叠、首尾空白裁剪后的结果，用于判重 | 附录 B.1「不区分大小写与全半角」 |
| 逻辑删除 | 置 `is_deleted = 1`，行保留；业务账号无物理 `DELETE` 权限 | tasks 1.3.9 |
| 三态字段 | 除"是/否"外还有「未判定」的字段，用 `NULL` 或独立状态列表达 | 附录 B.5「有效期未定义时全为未判定」 |
| 状态列 | 与数值列配对的枚举列，用于区分「有值」「缺失」「不可计算」 | DC-07 |
| 视图（跨服务） | `SQL SECURITY DEFINER` 的只读视图，仅暴露聚合所需列 | plan 4.1 |
| 物化批次 | 月度需求的每日全量重算（plan 4.4），以 `calc_batch_id` 标识 | 非 spec 术语，属实现说明 |
| 派生指标 | 同比、环比、PP、热度分、质量分 | DC-08 明确不落库 |

---

## 4. 数据库选型说明

### 4.1 已确认的选型（上游指定，本文件只说明适配约束）

| 项 | 取值 | 来源 |
| --- | --- | --- |
| 数据库类型 | 关系型 | plan 4.1 |
| 引擎 / 方言 | MySQL 8.0 / InnoDB | 原文表1、表3；plan 2.5 |
| 部署形态 | 单实例、单库、不分库分表 | plan 4.1（「8 GiB 单机跑 7 个实例不现实」） |
| 字符集 / 排序规则 | `utf8mb4` / `utf8mb4_0900_ai_ci` | 归纳：区域、企业名、JD 含中文与生僻字，需 4 字节 |
| 时区 | 存储 `DATETIME(3)`，会话固定 `+08:00` | spec B.0「统一按东八区存储」 |
| 迁移 | Flyway，`V*.sql` 只前进不修改 | plan 4.5；**目录落点** `ti-collection/src/main/resources/db/migration/`，唯一执行者（plan 2.6 S-04、E-01） |
| 主键 | `BIGINT UNSIGNED AUTO_INCREMENT` | DBD-02 |

**为什么不用 `TIMESTAMP`：** `TIMESTAMP` 会按会话时区隐式换算，同一行在不同连接下读出不同值，与 B.0「统一东八区」的确定性要求相悖。`DATETIME(3)` 存的是字面值，毫秒精度够 `collect_time` / `original_publish_time` 的先后判定。

**为什么排序规则取 `ai_ci` 仍需应用层归一：** `utf8mb4_0900_ai_ci` 只折叠大小写与重音，**不折叠全半角**（`Ｊａｖａ` 与 `Java` 在它眼里仍是两个值）。附录 B.1 要求"不区分大小写与全半角"，故判重列统一由应用层写入归一化结果（`*_norm`），数据库只负责在其上建唯一索引。这不是冗余，是把"无法用排序规则表达的业务约束"落到显式列上。

### 4.2 能力边界与已知适配点

| 需求侧约束 | MySQL 8.0 事实 | 处理 |
| --- | --- | --- |
| plan 4.3 要求 `job_post` 年度 RANGE 分区 | 分区表的唯一键必须包含全部分区列，且**分区表不支持外键** | 不做分区，保唯一约束（DBD-01、DB-DV-01） |
| plan 4.3 要求 `job_title` 部分索引（`WHERE std_position_id IS NULL`） | MySQL **无部分索引** | 用普通索引 `(std_position_id)`；`IS NULL` 走索引 range，效果等价（DB-DV-03） |
| 唯一键含长 URL（`source_url` 可达 2 KB） | InnoDB 单列索引前缀上限 3072 字节（utf8mb4 ≈ 768 字符） | 增 `url_hash BINARY(32)`（SHA-256）承担唯一性，原文完整保留（§6.2.2） |
| 附录 B.1/B.5 的「未判定」三态 | 布尔列只有两种取值 | 用 `NULL` 表示「未判定」，或独立状态列；不新增布尔列（DB-CF-03） |
| 业务表禁物理 `DELETE`（tasks 1.3.9） | 唯一索引不含删除标记时，删除后同键无法重建 | `is_deleted` 并入唯一键（DBD-04，§7.2） |

### 4.3 主键与标识的统一约定（DBD-02 落地）

1. 所有表主键为 `id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT`，与附录 B「标识」一一对应。
2. 附录 B.0 声明「标识不承载业务含义」，故不使用业务字段（如企业名、企业职位名）作主键。
3. 对外接口沿用 plan 6.1，`id` 以字符串形式序列化，业务侧无感知；**不另建 UUID 或雪花码列**（本期无跨系统交换标识的需求，YAGNI）。

---

## 5. 概念数据模型（CDM）

### 5.1 核心 ERD（9 个业务实体）

```mermaid
erDiagram
    ent_enterprise ||--o{ job_title : "发布职位"
    std_position   ||--o{ job_title : "归一目标(可空=未归一)"
    job_title      ||--o{ job_post  : "被采集为帖子"
    job_post       ||--o{ post_skill_tag : "抽取出的标签"
    skill_tag      ||--o{ post_skill_tag : "被要求"
    skill_tag      ||--o{ skill_tag : "映射(外部→课程)"
    ent_enterprise ||--o{ mth_demand : "月度需求"
    std_position   ||--o{ mth_demand : "月度需求"
    course         ||--o{ knowledge_point : "包含"
    knowledge_point||--o{ kp_skill_tag : "关联标签"
    skill_tag      ||--o{ kp_skill_tag : "被覆盖"
    project_case   ||--o{ case_kp : "覆盖技能点"
    knowledge_point||--o{ case_kp : "被覆盖"
```

**读图要点（三条决定了后续表结构）：**

1. `job_title.std_position_id` **可空**是 BI-04 的结构表达——未归一即不参与排行，靠"没有值"而不是靠状态位加过滤条件。
2. `job_post` 与 `skill_tag` 之间**必须是关联表**：一条帖子可要求多个标签（MET-02 频次）、一个标签出现在多条帖子（D-31 共现）。这层关联在附录 B 中未列字段，属归纳（ENTITY-11，DBCR-02）。
3. **`skill_tag` 不挂维度关联表**（v0.15）：BI-05 v2.1 已把「分类维度」定为**单值**（技能 / 工具 / 工程能力），落在 `skill_tag.category` 一列上；标签自身的唯一性仍由 `name_norm` 一条唯一索引保证——若为维度单独建关联表，同一个词就会有多行，"同一技能不得两条"当场失效。

### 5.2 实体清单

| ENTITY | 实体 | 表 | 归属服务 | 来源 | 状态 |
| --- | --- | --- | --- | --- | --- |
| ENTITY-01 | 企业 | `ent_enterprise` | governance | 附录 B.1 | 已确认 |
| ENTITY-02 | 标准岗位 | `std_position` | governance | 附录 B.2 | 已确认 |
| ENTITY-03 | 企业职位 | `job_title` | governance | 附录 B.3 | 已确认 |
| ENTITY-04 | 发布帖 | `job_post` | collection | 附录 B.4 | 已确认 |
| ENTITY-05 | 月度需求 | `mth_demand` | analysis | 附录 B.5 | 已确认 |
| ENTITY-06 | 技能标签 | `skill_tag` | governance | 附录 B.6 | 已确认 |
| ENTITY-07 | 课程 | `course` | resource | 附录 B.7 | 已确认 |
| ENTITY-08 | 知识技能点 | `knowledge_point` | resource | 附录 B.7 | 已确认 |
| ENTITY-09 | 项目案例 | `project_case` | resource | 附录 B.7 | 已确认 |
| ENTITY-11 | 发布帖-技能关联 | `post_skill_tag` | analysis | REQ-14/17、plan 3.2 | 归纳（DBCR-02） |
| ENTITY-13 | 知识技能点-标签关联 | `kp_skill_tag` | resource | 附录 B.7 多值、REQ-23 | 归纳 |
| ENTITY-14 | 项目案例-技能点关联 | `case_kp` | resource | D-30、plan 4.2 | 已确认（plan 列名） |
| ENTITY-19 | 导入任务 | `imp_task` | collection | REQ-02、plan 4.2 | 归纳 |
| ENTITY-20 | 导入逐行结果 | `imp_row_result` | collection | REQ-02、AC-01/AC-02 | 归纳 |
| ENTITY-22 | 清洗规则 | `dq_rule` | governance | REQ-07 | 归纳 |
| ENTITY-25 | 质量问题台账（含规则执行与前后对照） | `dq_issue` | governance | REQ-06/07/08/09、plan 4.2 | 归纳 |
| ENTITY-30 | 课程更新建议 | `course_update_suggestion` | resource | REQ-25/26 | 归纳 |
| ~~ENTITY-34~~ | ~~年度报告~~ | ~~`annual_report`~~ | ~~report~~ | **v0.22 裁撤**（spec v2.8；表由 `V8__drop_report_schema.sql` drop，REQ-30~32 空号） | — |
| ENTITY-36 | 账号 | `sys_user` | system | REQ-33、plan 4.2 | 归纳 |
| ENTITY-37 | 角色 | `sys_role` | system | spec 4.1 角色（v3.22 起 5 个，安全管理员不设） | 归纳 |
| ENTITY-39 | 账号-角色 | `sys_user_role` | system | REQ-33 | 归纳 |
| ENTITY-41 | 复核/授权申请 | `sys_approval` | system | REQ-35、spec 4.4 授权审批 | 归纳 |
| ENTITY-42 | 操作日志 | `sys_op_log` | system | REQ-36、plan 4.2 | 归纳 |
| ENTITY-44 | 系统参数 | `sys_param` | system | OI-07/OI-11、AC-46 | 归纳 |

**计数：9 个业务实体 + 14 张支撑/关联表 = 23 张表**（v0.10 由 48 → 40，v0.15 由 40 → 24，v0.22 由 24 → 23；三轮裁撤与合并明细见 §12.7 与版本记录）。

编号 **ENTITY-10/12/15/16/17/18/21/23/24/26/27/28/29/31/32/33/35/38/40/43/45/46/47/48 为空号**：v0.10 裁撤 7 张、合并 1 张，v0.15 再裁 14 张、合并 2 张。编号一律**不重排**——重排会打断本文数十处 `ENTITY-xx` / `PK/UK/FK/CK` 编号引用以及 tasks 对建表任务的引用，收益为零、代价全是断链。同理，`PK/UK/FK/CK` 中被裁撤对象占用的号段也保留为空号。

### 5.3 关系清单

| REL | 关系 | 基数 | 实现 | 来源 |
| --- | --- | --- | --- | --- |
| REL-01 | 企业—企业职位 | 1:N | `job_title.enterprise_id` FK NOT NULL | 附录 B.3 |
| REL-02 | 标准岗位—企业职位 | 1:N（可空） | `job_title.std_position_id` FK NULL | 附录 B.3、BI-04 |
| REL-03 | 企业职位—发布帖 | 1:N | `job_post.job_title_id` FK NOT NULL | **归纳**（附录 B 未定义；无此关联则归一结果无法回溯到帖子，AC-06 不可验，DBCR-01） |
| REL-05 | 发布帖—技能标签 | M:N | `post_skill_tag` | REQ-14/17、MET-02/07、D-31 |
| REL-06 | 企业—月度需求 | 1:N | `mth_demand.enterprise_id` | 附录 B.5、BI-03 |
| REL-07 | 标准岗位—月度需求 | 1:N | `mth_demand.std_position_id` | 附录 B.5、BI-03 |
| REL-08 | 技能标签—技能标签 | 自引用 1:N | `skill_tag.mapped_to_id` | 附录 B.6、BI-10 |
| REL-10 | 课程—知识技能点 | 1:N | `knowledge_point.course_id` | 附录 B.7 |
| REL-11 | 知识技能点—课程技能标签 | M:N | `kp_skill_tag` | 附录 B.7「多值」、REQ-23 |
| REL-12 | 项目案例—知识技能点 | M:N | `case_kp` | D-30、AC-60 |
| REL-14 | 导入任务—逐行结果 | 1:N | `imp_row_result.task_id` | REQ-02、AC-01/02 |
| REL-18 | 导入任务—质量问题 | 1:N | `dq_issue.task_id` | REQ-06/09 |
| REL-31 | 清洗规则—质量问题 | 1:N（可空） | `dq_issue.rule_id`；NULL = 人工发现 | REQ-07（v0.15 合并后新增，替代原 REL-16/17） |
| REL-22 | 课程—课程更新建议 | 1:N | `course_update_suggestion.course_id` | REQ-25 |
| REL-27 | 账号—角色 | M:N | `sys_user_role` | REQ-33 |
| REL-29 | 账号—复核申请 | 1:N | `sys_approval.applicant_id / approver_id` | REQ-35 |

> **已随表一并消失的关系（v0.15）：** REL-04 发布帖—快照历史（`job_post_history`，DB-CUT-08）、REL-09 标签—分类维度（`skill_tag_dimension`，DB-CUT-09）、REL-13 案例—资源文件（`resource_file`，DB-CUT-10）、REL-16/17 规则执行与前后对照（并入 `dq_issue`，由 REL-31 替代）、REL-19/20/21 预测相关（DB-CUT-12）、REL-23/24 调整建议（DB-CUT-13）、REL-28 角色—权限点（DB-CUT-14）、REL-30 目标企业清单（DB-CUT-11）、REL-25 报告—文件（改由 `annual_report` 三个路径列承载，已不是关系）。

### 5.4 待确认关系

| 编号 | 待确认关系 | 影响 | 处理 |
| --- | --- | --- | --- |
| DB-TBD-01 | 发布帖与企业职位是否 1:1（REL-03） | 若是 1:N（同帖多条职位），`job_post.job_title_id` 需改为关联表 | 按 1:N 设计（一帖一职位），表结构调整成本低；登记 DBCR-01 |
| DB-TBD-02 | 紧缺/关联分析是否需要结果快照表 | 若要求"历史快照可复核"，需增 `shortage_snapshot` | 本期不建（DBD-05），见 §12.1 DB-TBD-02 |
| DB-TBD-03 | 「校内企业」的判定依据 | BI-08 教师数据边界的落地方式 | 暂用 `ent_enterprise.is_internal`（归纳自 plan 7.3），登记 DBCR-03 |

---

## 6. 逻辑数据模型（LDM）

### 6.0 建模约定

| 约定 | 内容 |
| --- | --- |
| 命名 | 表名小写蛇形，前缀按域：`ent_` / `std_` / `job_` / `skill_` / `mth_` / `course` / `imp_` / `dq_` / `sys_`；字段名直接映射附录 B 业务字段，不自造同义词 |
| 主键 | `id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT`（DBD-02） |
| 通用审计列 | 业务表统一带 `created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)`、`updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)`、`is_deleted TINYINT(1) NOT NULL DEFAULT 0`；日志表不设（只增不改） |
| 枚举列 | 统一 `VARCHAR`，不用 `ENUM` 类型：① `ENUM` 有隐式序号，插入非法值在非严格模式下会静默存空串，与"失败显式"相悖；② 值域写在 `CHECK` 里可被 grep、可被评审 diff。**本项目的枚举全部封闭（附录 B.8），一律用 `CHECK`**——v0.10 起不再有字典表兜底"可扩展枚举"（§12.7 DB-CUT-01）；若将来真出现需要运行时可改的值域，那是新需求，先走 spec CR |
| 时间 | `DATETIME(3)`，会话 `time_zone = '+08:00'`；统计月份 `CHAR(7)` 形如 `2026-11` |
| 缺失 | **数值列 `NULL`，枚举列取「未标注」**；第三态用状态列或三态 `TINYINT NULL`，**禁止 0 / 空串**（DC-07，逐列答案见 §8.3） |
| 外键 | 单库内**默认使用外键**（`ON DELETE RESTRICT` / `ON UPDATE RESTRICT`）。理由：单库单实例、无分库分表前提，引用完整性用数据库保证成本最低。不使用外键的例外只有两处，均已在 §7.3 说明 |
| 删除 | 业务表只做逻辑删除；物理删除仅由 `ti_migrator` 在归档场景执行（tasks 1.3.9、§10） |
| 派生列 | 仅 `job_post.stat_month` 使用 STORED 生成列（由 `original_publish_time` 推导），保证统计月份与发布时间不会各写一份 |

### 6.1 分域总览（24 张表；v0.22 起 `annual_report` 已 drop，v0.23 起新增 `ai_call_log`）

| 域 | 表数 | 表 | 归属服务（写权限） | 建表段（§12.8） |
| --- | --- | --- | --- | --- |
| 主题库 | 12 | 企业、标准岗位、企业职位、发布帖、月度需求、技能标签、发布帖-技能关联、课程、知识技能点、KP-标签关联、项目案例、案例-KP 关联 | governance / collection / analysis / resource（按表） | **S1** 7（企业～发布帖-技能关联、含月度需求）· **S3** 5（课程、知识技能点、KP-标签关联、项目案例、案例-KP 关联） |
| 采集 | 2 | 导入任务、逐行结果 | collection | **S1** 2 |
| 治理 | 2 | 清洗规则、问题台账（含执行与前后对照） | governance | **S1** 2 |
| 教学 | 1 | 课程更新建议 | resource | **S3** 1 |
| 报告 | 0 | **v0.22 裁撤**：原 `annual_report` 1 张（三格式文件以三列路径承载）已 drop | — | — |
| 系统 | 7 | 账号、角色、账号-角色、复核申请、操作日志（含登录事件）、参数、**调用用量（v0.23 新增）** | system（前 6 张）/ analysis（`ai_call_log`） | **S1** 6 · **V9** 1 |
| **合计** | **24** | 9 业务实体 + 15 支撑/关联 | — | **S1 17 · S3 6 · V9 1**（S4 的 `annual_report` 已由 `V8` drop，现存 0 张） |

> **v0.23 的两处订正。** ① 原表「系统 6 行 / 合计 24」自相矛盾（分项相加为 23，合计却写 24）——v2.8 删 `annual_report` 时只改了标题与报告行，合计未减；v0.23 新增 `ai_call_log` 后二者恰好一致，故一并把口径钉死为 **24**。② `ai_call_log` 的写权限归 **`ti_analysis`** 而不是 `ti_system`：它是模型调用的旁路记录，唯一调用方是 analysis；若挂到 system，每次调用都要跨服务写一次日志，多一跳网络就多一种失败方式。

> **「分析」域不再单列。** 原设计有独立的分析域 4 张表（预测批次/结果/模型版本/模型评估），随 SCN-05 裁撤一并消失（DB-CUT-12）。`ti_analysis` 服务仍在，但它拥有的两张表——`mth_demand` 与 `post_skill_tag`——都是**需求侧事实**，归主题库更准确；把它们单列成"分析域"只会让分域图出现一个只有 0~2 张表的空壳域。
>
> **按段看这张表**：`V1` 只建 S1 的 17 张（M0 就能跑起来并验证权限边界），S3 的 6 张要等 M3、S4 的 1 张要等 M4。切分依据与门禁见 §12.8。

### 6.2.1 主题库（ENTITY-01 ~ ENTITY-14，空号 10/12）

**`ent_enterprise` 企业** ｜ 来源：附录 B.1、REQ-12、MET-04/08；`is_internal` 为归纳（DB-TBD-03）

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-01 | 代理主键，对应 B.1「企业标识」 |
| `name` | VARCHAR(200) | 否 | — | CK-05 非空串 | 规范名称（归一后） |
| `name_norm` | VARCHAR(200) | 否 | — | UK-01 | 归一化名称，应用层写入 |
| `credit_code` | CHAR(18) | 是 | NULL | UK-02、CK-06 长度=18 | 统一社会信用代码，归一强依据 |
| `province` | VARCHAR(8) | 否 | — | CK-01 | 中国大陆 31 个省级行政区（v0.21 由四值放宽，见 `V6`） |
| `city` | VARCHAR(64) | 否 | — | IX-01 | 企业所在市 |
| `track` | VARCHAR(8) | 是 | NULL | CK-02 | 软件 / 数据 / 智能 / 云计算 / 其他；**NULL = 未判定**（无足够岗位文本可判，REQ-41），与「其他」（判过但不属四类）严格区分 |
| `is_internal` | TINYINT(1) | 是 | NULL | CK-04 | 1=校内企业；0=校外；NULL=未判定（BI-08 落地依据） |
| `first_seen_at` | DATETIME(3) | 否 | — | — | 首次入库时间，MET-04 季度新增基准 |
| `source_channel` | VARCHAR(32) | 否 | — | DICT-01 | 数据来源（BI-01） |
| 通用列 | — | — | — | — | 见 §6.0 |

**`std_position` 标准岗位** ｜ 来源：附录 B.2、MET-03/06

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-03 | |
| `name` | VARCHAR(120) | 否 | — | — | 跨企业归一后的岗位名 |
| `name_norm` | VARCHAR(120) | 否 | — | UK-04 | |
| `category` | VARCHAR(16) | 否 | — | CK-07 | 软件研发 / 数据与 AI / 测试运维 / 其他（AS-06；v0.34 起「其他」为归一兜底类，由 `V17` 重建 CHECK） |
| `is_ai_related` | TINYINT(1) | 是 | NULL | CK-08 | **1=是 / 0=否 / NULL=未判定**。判定粒度为标准岗位（附录 B.2、D-35），输入为该岗位下代表 JD 的聚合结果；NULL **不得**被当作 0：MET-03 分子不含 NULL，占比不可计算时按 BI-12 显式返回 |
| `status` | VARCHAR(8) | 否 | '启用' | CK-09 | 启用 / 停用；停用不参与排行 |
| `created_source` | VARCHAR(16) | 否 | — | CK-10 | 系统基线 / 人工新建 |
| 通用列 | — | — | — | — | 见 §6.0 |

**`job_title` 企业职位（含待归一区）** ｜ 来源：附录 B.3、REQ-05、BI-04

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-04 | |
| `raw_name` | VARCHAR(200) | 否 | — | CK-11 非空 | 职位名称原文，**入库后不可改写** |
| `enterprise_id` | BIGINT UNSIGNED | 否 | — | FK-02 | → `ent_enterprise.id` |
| `std_position_id` | BIGINT UNSIGNED | 是 | NULL | FK-03 | → `std_position.id`；**NULL 即未归一**（BI-04） |
| `normalize_mode` | VARCHAR(16) | 是 | NULL | CK-12 | 系统建议采纳 / 人工指定 |
| `normalized_by` | BIGINT UNSIGNED | 是 | NULL | FK-04 | 归一操作人（→ `sys_user.id`） |
| `normalized_at` | DATETIME(3) | 是 | NULL | CK-13 | 归一确认时间 |
| `suggestion_position_id` | BIGINT UNSIGNED | 是 | NULL | FK-05 | 系统建议的目标岗位 |
| `suggestion_reason` | VARCHAR(200) | 是 | NULL | — | 建议依据文本（如「名称相似度 0.87 命中『Java 开发工程师』」），满足 plan 5.2 的可解释要求。**不建别名表**：相似度与命中项当场写成文本即已可解释，别名是"事后沉淀"的优化，spec 无此要求（§12.7 DB-CUT-03） |
| 通用列 | — | — | — | — | 见 §6.0 |

> **`raw_name` 不可改写的落地方式：** 数据库层不做列级防更新（MySQL 无此能力），由应用层约束 + 代码评审保证；校验 SQL 见 §7.4 巡检项 P-02。这是有意接受的弱约束，风险登记为 DB-R-06。

**`job_post` 发布帖** ｜ 来源：附录 B.4、BI-01/02/09、REQ-03、MET-06/07

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-05 | |
| `job_title_id` | BIGINT UNSIGNED | 否 | — | FK-06 | → `job_title.id`（REL-03，归纳） |
| `source_channel` | VARCHAR(32) | 否 | — | DICT-01 | 来源渠道（BI-01） |
| `source_url` | VARCHAR(2048) | 是 | NULL | — | 原始链接，完整保留供溯源 |
| `url_hash` | BINARY(32) | 是 | NULL | UK-06 | `source_url` 的 SHA-256；承担唯一性（§4.2） |
| `external_no` | VARCHAR(128) | 是 | NULL | UK-07、CK-80 | 接口接入的外部队列号 |
| `original_publish_time` | DATETIME(3) | 否 | — | IX-02 | 有效期与月度归属基准 |
| `collect_time` | DATETIME(3) | 否 | — | CK-14 | 不得早于发布时间 |
| `stat_month` | CHAR(7) | 否 | 生成列 | IX-03 | `DATE_FORMAT(original_publish_time,'%Y-%m')` STORED |
| `enterprise_name_raw` | VARCHAR(200) | 否 | — | — | 企业名称原文，进企业归一 |
| `title_name_raw` | VARCHAR(200) | 否 | — | — | 职位名称原文 |
| `work_city` | VARCHAR(64) | 否 | — | IX-04 | 工作城市（区域维度，见 DB-TBD-04） |
| `headcount` | INT | 是 | NULL | CK-15 | ≥1；NULL=未标注，**不得填 0** |
| `salary_min` / `salary_max` | INT | 是 | NULL | CK-16（含 §8.3 第 2 行联动：`(salary_min IS NULL) = (salary_max IS NULL)`） | 元/月；下限 ≤ 上限；NULL=未标注；**禁止单边非空** |
| `education` | VARCHAR(16) | 否 | '未标注' | DICT-02 | 缺失一律落「未标注」，**不落 NULL、不落空串**（DB-CF-07） |
| `experience` | VARCHAR(16) | 否 | '未标注' | DICT-03 | 同上（DB-CF-07） |
| `jd_text` | MEDIUMTEXT | 否 | — | CK-17 非空 | 技能抽取唯一输入 |
| `skill_extract_state` | VARCHAR(16) | 否 | '未抽取' | CK-18 | 已抽取 / 未抽取 / 无可抽取内容（BI-09，三态不可合并） |
| `extract_at` | DATETIME(3) | 是 | NULL | — | 最近一次抽取完成时间 |
| `extract_retry_count` | TINYINT UNSIGNED | 否 | 0 | CK-19 ≤5 | 补抽次数（plan 5.3 指数退避，超 5 次转人工） |
| `extract_next_retry_at` | DATETIME(3) | 是 | NULL | IX-05 | 下次补抽时间，补抽任务扫描依据 |
| `snapshot_version` | INT UNSIGNED | 否 | 1 | CK-20 ≥1 | 每采集一次 +1；仅最新版本参与统计（BI-02） |
| 通用列 | — | — | — | — | 见 §6.0 |

> **为什么用生成列而不是让应用填 `stat_month`：** 该列是 MET-01/06 的时间轴与 BI-03 唯一键的一部分。若由应用写入，一旦与 `original_publish_time` 不一致，趋势图与月度需求会各说一套（BI-11 当场失效）。生成列让不一致在物理上不可能存在。

**`job_post_history` 发布帖快照历史 —— 不建表（v0.15 裁撤，DB-CUT-08）** ｜ 原来源：plan 4.2、BI-02

BI-02 在 spec v2.0 已改为「一帖一记录、重复采集覆盖更新」，主表只保留一行，快照表失去存在理由。覆盖动作由 `job_post.snapshot_version` 自增 + `sys_op_log` 留痕（`biz_type=job_post`），**代价是丢失「这条帖子历史上改成什么样」的字段级追溯**——课程项目接受。若后续需要审计级追溯，按 §12.7「可恢复项」重新建表并回补迁移。

**`mth_demand` 月度需求** ｜ 来源：附录 B.5、BI-03/04/06、D-09

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-07 | |
| `enterprise_id` | BIGINT UNSIGNED | 否 | — | FK-08、UK-09 | |
| `std_position_id` | BIGINT UNSIGNED | 否 | — | FK-09、UK-09 | 必须已归一（BI-04） |
| `stat_month` | CHAR(7) | 否 | — | UK-09、CK-21 | `YYYY-MM` |
| `headcount` | INT | 是 | NULL | CK-22 + §8.3 第 10 行联动：`(headcount IS NULL) = (headcount_state = '不可计算')` | ≥1，或与 `headcount_state` 联动的 NULL |
| `headcount_state` | VARCHAR(16) | 否 | '已计算' | CK-23 | 已计算 / 不可计算（DC-07） |
| `valid_post_count` | INT UNSIGNED | 否 | — | CK-24 ≥1 | 参与汇总的帖子数，用于复核人数口径 |
| `validity_state` | VARCHAR(16) | 否 | '未判定' | CK-25 | 有效期内 / 已过期 / **未判定**（BI-06、OI-07） |
| `calc_batch_no` | VARCHAR(32) | 是 | NULL | IX-06 | 物化批次（plan 4.4 每日重算），便于回溯"这批数是什么时候算的" |
| `computed_at` | DATETIME(3) | 否 | — | — | 本行最近一次计算时间 |

**`skill_tag` 技能标签（两层结构）** ｜ 来源：附录 B.6、BI-05/10、D-18、REQ-15

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-08 | |
| `name` | VARCHAR(120) | 否 | — | — | 标签名 |
| `name_norm` | VARCHAR(120) | 否 | — | UK-10 | 同一技能不得两条（BI-05） |
| `tag_type` | VARCHAR(16) | 否 | — | CK-26 | **两层结构**：课程技能标签（锚点） / 外部技能标签（D-18） |
| `category` | VARCHAR(8) | 否 | — | CK-31 | **分类维度单值**：技能 / 工具 / 工程能力（BI-05 v2.1、DC-05）。v0.15 起落在本列，替代原 `skill_tag_dimension` 关联表与 `post_skill_tag.dimension` 列；标签与维度是 1:1，单列即可，不必为它建表 |
| `mapped_to_id` | BIGINT UNSIGNED | 是 | NULL | FK-10、CK-27 | 映射目标；**NULL=未映射**，计入紧缺（BI-10） |
| `map_suggested_id` | BIGINT UNSIGNED | 是 | NULL | FK-11 | 系统映射建议（未确认不生效） |
| `map_suggested_score` | DECIMAL(5,4) | 是 | NULL | CK-28 ∈[0,1] | 建议的相似度，仅供人工参考，不参与统计（DV-03） |
| `map_confirmed_by` | BIGINT UNSIGNED | 是 | NULL | FK-12 | 映射确认人 |
| `map_confirmed_at` | DATETIME(3) | 是 | NULL | CK-29 | 人工确认时必填 |
| `create_source` | VARCHAR(16) | 否 | — | CK-30 | 课程维护 / 抽取产生 / 人工新建 |
| 通用列 | — | — | — | — | 见 §6.0 |

**`skill_tag_dimension` 标签分类维度 —— 不建表（v0.15 裁撤，DB-CUT-09）** ｜ 原来源：BI-05、AC-20

BI-05 在 spec v2.0 已改为「一词一条、`tag_type` 单类型」：一个标签只归属一个类型（技能 / 工具 / 工程能力），单列即可表达，不需要维度表。原 AC-20「一词可挂两个分类维度」随之废止。

**`post_skill_tag` 发布帖-技能关联** ｜ 来源：REQ-14/17/21、MET-02/07、D-31、plan 3.2；**归纳（DBCR-02）**

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-10 | |
| `post_id` | BIGINT UNSIGNED | 否 | — | FK-14、UK-12 | → `job_post.id` |
| `skill_tag_id` | BIGINT UNSIGNED | 否 | — | FK-15、UK-12 | → `skill_tag.id`；**维度不再挂在本表**，读 `skill_tag.category`（AC-18 三类可区分，见 5.1 读图要点 3） |
| `mention_count` | SMALLINT UNSIGNED | 否 | 1 | CK-33 ≥1 | 出现次数，MET-07 频次输入 |
| `evidence_text` | VARCHAR(500) | 是 | NULL | — | 命中原文片段，供人工回查抽取是否合理。**原 `AC-26`「下钻追溯到原文」已随 spec v2.0 裁撤**，此列现属可用性设计，不是可验条款——保留它是因为没有原文片段的标签无法被人核对 |
| `extract_source` | VARCHAR(8) | 否 | '系统抽取' | CK-34 | 系统抽取 / 人工校正 |
| `corrected_by` | BIGINT UNSIGNED | 是 | NULL | FK-16 | 校正人（REQ-16 留痕） |
| `corrected_at` | DATETIME(3) | 是 | NULL | — | 校正时间 |
| `is_deleted` / `created_at` | — | — | — | — | 校正采用"逻辑删旧 + 插新"，统计只读 `is_deleted=0` |

**`course` 课程** ｜ 来源：附录 B.7、REQ-23

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-11 | |
| `name` | VARCHAR(120) | 否 | — | UK-13 | 课程名称 |
| `major` | VARCHAR(120) | 否 | — | — | 适用专业（年度调整建议维度） |
| `credit` | DECIMAL(4,1) | 否 | — | CK-35 >0 | 学分 |
| `hours` | INT UNSIGNED | 否 | — | CK-36 >0 | 学时 |
| `status` | VARCHAR(8) | 否 | '在用' | CK-37 | 在用 / 停开 / 拟新增 |
| 通用列 | — | — | — | — | 见 §6.0 |
> **v0.30 补删除语义（零 DDL、零授权变更）**：删除课程＝`is_deleted=1`，并**在同一事务内**把该 `course_id` 下全部 `knowledge_point` 一并置 1。零 DDL 的理由是 `course` / `knowledge_point` 早已带通用列 `is_deleted`，`ti_resource` 对两张表也早已有 `SELECT/INSERT/UPDATE`（`V3` §F）——不需要新列，更不需要给运行账号开 `DELETE`（`D-41` 白名单只有 `sys_user_role`）。
> **为什么要级联**：`knowledge_point.course_id` 非空，课程退出体系后这些点既无入口可维护，又会继续躺在 `is_deleted=0` 里被 `CoverageService` 算进分母（它取全表技能点），而 `v_course_skill_coverage` 按 `c.is_deleted=0` 过滤——只删课程行，两处口径当场分叉：界面分母 120、AI 侧 118。
> **为什么不动 `kp_skill_tag`**：视图与 `tagsOf` 都经 `kp.is_deleted=0` 过滤，孤儿关联行查不出来、也不进任何统计；逐行置位只是一次多余的全表写。
> **同名课名的边界（v0.31 改写，真机实测推翻了 v0.30 的结论）**：`uk_course_name (name, is_deleted)` 上活行 `(X,0)` 与已删行 `(X,1)` 是两行，所以删掉「X」后能再建一门叫「X」的课；但同一课名**只容一条已删记录**，于是再删那门重建的同名课程会撞 `Duplicate entry 'X-1'`——而 `ti_resource` 对 `course` 没有 `DELETE`（`D-41`），界面上也没有归档入口，这门课从此再也删不掉。**因此软删必须同时腾名**：把该行 `name` 改成「原名（已删除#id）」再置 `is_deleted=1`（`VARCHAR(120)` 装不下时按码点截断原名、保留后缀）。改名后 `(X,0)` 与 `(原名（已删除#id）,1)` 互不阻塞，同名课可以反复建、反复删；已删行的名字自带「已删除#id」，比原样保留更不容易被误读成一门活课程。**没有为此加列、加索引、改授权**——变的是删除时的写入值，`uk_course_name` 的定义一个字没动。`409/40901` 只剩一种极端边界：腾名后的课名恰好与另一门**活**课程重名。

**`knowledge_point` 知识技能点** ｜ 来源：附录 B.7、REQ-23、plan 4.2

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-12 | |
| `course_id` | BIGINT UNSIGNED | 否 | — | FK-17 | 一个技能点归属一门课程 |
| `code` | VARCHAR(32) | 否 | — | UK-14 | 形如 `KP-GE-01` |
| `name` | VARCHAR(200) | 否 | — | CK-38 非空 | |
| 通用列 | — | — | — | — | 见 §6.0 |

**`kp_skill_tag` 知识技能点-课程标签** ｜ 来源：附录 B.7「多值」、REQ-23、D-32
`id`(PK-13)、`knowledge_point_id`(FK-18)、`skill_tag_id`(FK-19)、`created_at`、`is_deleted`（**v0.29 新增，`V14`**）；UK-15(`knowledge_point_id`,`skill_tag_id`)。
> 引用目标必须是课程技能标签（`tag_type='课程技能标签'`）——该约束跨行，由应用层 + 巡检 P-03 保证（DC-06 同理）。
> **v0.29 为什么补 `is_deleted`（而不是物理删除关联行）**：REQ-23 要求标签关联可持续维护（增挂与解除），而 `ti_resource` 对这张表只有 `SELECT/INSERT/UPDATE`——`D-41` 的物理删除白名单里只有 `sys_user_role`，运行账号根本没有 `DELETE`。原设计「纯关联表只增删、删除即物理删」在授权边界下无法落地，实现只能停在「只补不撤」，界面上取消勾选保存后不生效。补 `is_deleted` 后：解除＝置 1、恢复＝置 0。**注意 UK-15 不含 `is_deleted`**，所以恢复必须复用原行，插第二行会撞唯一键——这一条是实现必须遵守的，漏了会在「先解除、再挂回」这条最普通的操作路径上撞 1062。

**`project_case` 项目案例** ｜ 来源：附录 B.7、D-30、D-32、REQ-24

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-14 | |
| `name` | VARCHAR(200) | 否 | — | CK-39 非空 | 案例名称 |
| `resource_type` | VARCHAR(16) | 否 | — | DICT-04 | 案例文档 / 数据集 / 代码工程 / 实验指导 |
| `file_name` | VARCHAR(255) | 否 | — | — | 原始文件名 |
| `storage_path` | VARCHAR(500) | 否 | — | UK-17 | 文件存储相对路径，唯一（原 `resource_file.storage_path`） |
| `content_type` | VARCHAR(120) | 否 | — | — | MIME |
| `size_bytes` | BIGINT UNSIGNED | 否 | — | — | 字节数；`size_bytes>0` 且路径非空才算「可下载」（D-32 覆盖率前置条件） |
| `industry_scene` | VARCHAR(500) | 是 | NULL | — | 适用产业场景 |
| `uploaded_by` | BIGINT UNSIGNED | 否 | — | FK-21 | 上传人 |
| `uploaded_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | 上传时间 |
| 通用列 | — | — | — | — | 见 §6.0 |

**`case_kp` 项目案例-知识技能点** ｜ 来源：D-30、plan 4.2、AC-60
`id`(PK-15)、`case_id`(FK-22)、`knowledge_point_id`(FK-23)、`created_at`；UK-16(`case_id`,`knowledge_point_id`)。
> DC-09「案例必须关联至少 1 个技能点」是跨行约束，由触发器 TR-01 保证（§7.4）。

**`resource_file` 资源文件 —— 不建表（v0.15 裁撤，DB-CUT-10）** ｜ 原来源：附录 B.7「资源文件」、REQ-31

文件元信息下沉为各业务表的列：`project_case.storage_path` / `file_name` / `content_type` / `size_bytes`（见 §6.2.1），`annual_report` 的三格式文件同样存路径。**收益是少一张表与四处外键**，代价是「同一文件被多处引用」时会重复登记——课程项目的文件都挂在单一业务对象下，不存在共享文件。

**`target_enterprise` 目标企业清单 —— 不建表（v0.15 裁撤，DB-CUT-11）** ｜ 原来源：MET-05 分母、OI-12

随 MET-05「软数智云覆盖率」一并裁撤（spec v2.0 删除该指标与 REQ-41）。原表唯一的职责是提供覆盖率分母，指标不存在则分母无意义。

### 6.2.2 采集侧（ENTITY-19 ~ ENTITY-20）

**`imp_task` 导入任务** ｜ 来源：REQ-02、SCN-01、plan 5.1

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-18 | |
| `task_no` | VARCHAR(32) | 否 | — | UK-19 | 业务单号，对外返回 `taskId` |
| `task_type` | VARCHAR(16) | 否 | — | CK-40 | 模板导入 / 接口接入 / 手工补录 |
| `source_channel` | VARCHAR(32) | 否 | — | DICT-01 | 来源渠道 |
| `file_name` | VARCHAR(255) | 是 | NULL | — | 原始文件名（手工补录为空） |
| `storage_path` | VARCHAR(500) | 是 | NULL | — | 上传文件的存储相对路径；与 `file_name` 成对（`resource_file` 已裁撤，DB-CUT-10，FK-26 随之为空号） |
| `status` | VARCHAR(16) | 否 | '待校验' | CK-41 | 待校验 / 校验中 / 校验失败 / 待入库 / 入库中 / 成功 / 失败 |
| `total_rows` | INT UNSIGNED | 是 | NULL | — | 解析出的总行数 |
| `success_rows` / `failed_rows` | INT UNSIGNED | 否 | 0 | — | 逐行结果计数（AC-01） |
| `error_summary` | VARCHAR(1000) | 是 | NULL | — | 整批失败原因（格式级错误时） |
| `started_at` / `finished_at` | DATETIME(3) | 是 | NULL | — | |
| `created_by` | BIGINT UNSIGNED | 否 | — | FK-27 | 发起人 |
| `created_at` / `updated_at` | — | — | — | — | |

**`imp_row_result` 导入逐行结果** ｜ 来源：REQ-02、AC-01/AC-02/AC-09

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-19 | |
| `task_id` | BIGINT UNSIGNED | 否 | — | FK-28、UK-20 | |
| `row_no` | INT UNSIGNED | 否 | — | UK-20 | 文件内行号 |
| `result` | VARCHAR(8) | 否 | — | CK-42 | 成功 / 失败 |
| `error_code` | VARCHAR(32) | 是 | NULL | — | 如 `SOURCE_MISSING` |
| `error_field` | VARCHAR(64) | 是 | NULL | — | 缺失字段名（AC-09 逐条列出） |
| `error_message` | VARCHAR(500) | 是 | NULL | — | 人可读原因 |
| `post_id` | BIGINT UNSIGNED | 是 | NULL | FK-29 | 成功时指向入库的发布帖 |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

> **不存原始行内容：** 原始 JD 可能含联系方式，spec 有脱敏要求（plan 7.4）。逐行结果只保留"哪一行、错在哪"，原文在 `job_post.jd_text` 中且入库前已脱敏，避免同一份个人信息存两处、只脱敏一处。

> **字段映射不建表（v0.10 裁撤）：** 导入模板由系统提供、列集合固定，字段对应关系属"实现细节"，spec 附录 C.3 已明确原型里的字段映射「属 SCN-01 的实现方式，**非业务要求**」。故 `imp_field_map` 裁撤，映射规则写在解析器的列定义常量里（§12.7 DB-CUT-02）。

### 6.2.3 治理侧（ENTITY-22 ~ ENTITY-25，空号 23/24）

**`dq_rule` 清洗/检测规则** ｜ 来源：REQ-06/07

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-21 | |
| `rule_name` | VARCHAR(120) | 否 | — | UK-22 | |
| `rule_type` | VARCHAR(8) | 否 | — | CK-43 | 缺失 / 重复 / 异常 / 清洗 |
| `target_table` | VARCHAR(64) | 否 | — | CK-44 白名单 | 仅允许 `job_post`、`ent_enterprise`、`job_title`、`std_position` |
| `target_field` | VARCHAR(64) | 是 | NULL | — | 字段级规则时填 |
| `condition_expr` | VARCHAR(1000) | 否 | — | — | 受控条件表达式（见下） |
| `action` | VARCHAR(16) | 否 | — | CK-45 | 标记 / 置空 / 替换 / 合并 |
| `replacement` | VARCHAR(500) | 是 | NULL | — | `action=替换` 时的目标值 |
| `is_enabled` | TINYINT(1) | 否 | 1 | CK-46 | |
| `created_by` / `created_at` | — | — | — | — | |

> **`condition_expr` 的安全边界：** 不存储可执行 SQL，只存受控 DSL。**v0.20 起语法收敛为「单字段三形态」**（tasks P-44 裁决 ①）：`字段 IS NULL`、`字段 = '值'`、`字段 != '值'`；`AND`/`OR` 组合、比较运算、具名谓词**一律拒收（40001），不静默放行**——放行等于「规则存进去了、执行时跳过」，命中数恒为 0 而界面上看不出任何异常。**原举例 `headcount IS NULL AND education='未标注'` 随本次收敛作废**，改为两条单字段规则（`R__seed.sql` §3 的基线 `缺失检测·招聘人数` 与 `缺失检测·学历要求` 即其落地形态）。求值按 SQL 语义：`IS NULL` 不认空串（DC-07 里两者不同）；`!=` 遇 `NULL` 不命中（`NULL != 'x'` 是 unknown 而非 true，否则「把非未标注的学历改成某值」会把未标注行一起扫走）。执行时由 governance 侧解析成参数化条件，**禁止字符串拼接进 SQL**。这一条写进数据字典（§8.3），因为"清洗规则可配置"与"SQL 注入"之间只隔一个字符串拼接。

**`dq_issue` 质量问题台账（v0.15 吸收 `dq_rule_run` 与 `dq_fix_log`，DB-CUT-16）** ｜ 来源：REQ-06/07/08/09、BI-01、plan 4.2

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-24 | |
| `task_id` | BIGINT UNSIGNED | 是 | NULL | FK-35 | 来源导入批次；人工巡检发现时为空 |
| `rule_id` | BIGINT UNSIGNED | 是 | NULL | FK-32、IX-09 | → `dq_rule.id`；**为 NULL 表示人工发现**，非规则命中 |
| `issue_type` | VARCHAR(8) | 否 | — | CK-47 | 缺失 / 重复 / 异常 |
| `target_table` | VARCHAR(64) | 否 | — | — | 问题对象表 |
| `record_id` | BIGINT UNSIGNED | 是 | NULL | IX-10 | 问题记录（重复问题指向保留帖时为 NULL） |
| `field_name` | VARCHAR(64) | 是 | NULL | — | 缺失或异常字段名 |
| `description` | VARCHAR(500) | 否 | — | — | 问题描述 |
| `before_value` | VARCHAR(1000) | 是 | NULL | — | **清洗前**（NULL 表示原为空）——原 `dq_fix_log` 的职责 |
| `after_value` | VARCHAR(1000) | 是 | NULL | — | **清洗后**；与 `before_value` 成对出现 |
| `status` | VARCHAR(16) | 否 | '待处理' | CK-48 | 待处理 / 处理中 / 已处理 / 已忽略 |
| `handler_id` / `handled_at` | BIGINT UNSIGNED / DATETIME(3) | 是 | NULL | FK-36 | 处理人与时间（REQ-09） |
| `handle_result` | VARCHAR(500) | 是 | NULL | — | 处理结果 |
| `detected_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | IX-11 | 检出时间（原 `dq_rule_run.executed_at` 的替代） |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

> **为什么三张表能合成一张。** REQ-07 要的两件事——「规则命中数可查」与「处理前后对照」——在原设计里分别是 `dq_rule_run`（一次执行 = 一行，带 `hit_count`）与 `dq_fix_log`（一行 = 一个字段的改前改后）。合成后：**命中数** = `GROUP BY rule_id COUNT(*)`，**前后对照** = 每行自带 `before_value` / `after_value`。少两张表、少两个外键，且**消除了「台账说已处理、对照表里却没有对应记录」的不一致可能**——原设计要求 `dq_issue.fix_log_id` 指向 `dq_fix_log`，两者可能对不上。
>
> **代价**：失去「一次执行的元信息」（执行人、执行范围描述、整体成功/失败）。这些信息在 `sys_op_log` 里有（`biz_type=dq_rule`、`biz_id=rule_id`），排查时按时间窗口关联即可。**AC-10 仍可验**：规则命中数可查、处理前后差异可对照。

### 6.2.4 分析侧（无独立表）

**分析侧 4 张表（`forecast_batch` / `forecast_result` / `model_version` / `model_eval`）—— 全部不建（v0.15 裁撤，DB-CUT-12）** ｜ 原来源：REQ-18~22、D-34、AC-23~28/62~64

整个预测场景（SCN-05）已在 spec v2.0 裁撤，四张表随之消失。**为什么不保留「简化版」**：没有多期评估与版本管理的预测只是把历史增长率外推一格，信息量不多于趋势图，却要多维护一套口径与界面。分析侧在本期只做**统计**（`mth_demand` 聚合 + 指标计算），不落任何预测结果。

**`metric_catalog` 指标口径目录 —— 不建表（v0.10 裁撤）** ｜ 原来源：BI-11、plan 5.4/6.2

9 个指标是封闭集合（MET-01~04、MET-06~10；MET-05 已随 SCN-05 裁撤），口径版本 `calculatorVersion` 由 `ti-common` 的 `MetricCatalog` 常量类承载（plan 2.6 允许的"编译期常量"落点）；REQ-32 要求的"可追溯当时口径"由 `annual_report.snapshot_meta` 存**口径版本 + 参数取值**满足（`CK-66` 已承担该职责），无需第二处存储。理由与裁撤依据见 §12.7 DB-CUT-04。

**`curriculum_gap` 课程缺口结论 —— 不建表（v0.18 决定，DB-ADD-01）** ｜ 来源：REQ-27、AC-33/34/35

spec v2.3 恢复了 SCN-07 的分析能力（AI 对比岗位需求与本校课程体系，指出缺哪方面的课），但**结论不落库**，理由是三条判据各自独立成立：

1. **它是派生值（DC-08）。** 输入侧（MET-02 紧缺标签、MET-07 热度 Top N）来自 `skill_tag` / `post_skill_tag`，供给侧（课程 → 知识技能点 → 课程技能标签）来自 `course` / `knowledge_point` / `kp_skill_tag`——两侧数据全在既有表里，结论本身不含**任何人工作出、需要留存的状态**。
2. **没有生命周期。** 结论不需要审批、不需要归档：REQ-28（审批）与 REQ-29（年度归档）在 v2.3 仍为空号。没有状态流转，就没有需要行级主键的对象。
3. **硬塞进 `course_update_suggestion` 装不下。** 该表 `course_id` 是 `NOT NULL`（FK-43），而缺口恰恰指「本校**没有**这门课」，无课可关联——把 `course_id` 放宽为可空去迁就它，等于用一个外键的语义妥协换取一张表的节省，代价更大。

**落点：** `ti-analysis` 侧计算 + 缓存（与 plan 5.4 的看板缓存同一套机制），缓存键含筛选条件与数据版本，不写库。

**代价与补救：** 不保留「上次分析过什么」的历史。若将来需要（例如对比两个季度的缺口变化），再补一张 `curriculum_gap`（`batch_code` / `gap_title` / `basis_tag_ids` JSON / `support_post_count` / `support_enterprise_count` / `analyzed_at`），届时走 DB-ADD 流程登记。

### 6.2.5 教学侧（ENTITY-30，空号 31~33）

**`course_update_suggestion` 课程更新建议** ｜ 来源：REQ-25/26、AC-31/32、AS-02

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-30 | |
| `course_id` | BIGINT UNSIGNED | 否 | — | FK-43 | |
| `proposer_id` | BIGINT UNSIGNED | 否 | — | FK-44 | 提交人（教师） |
| `content` | TEXT | 否 | — | CK-54 非空 | 建议内容 |
| `basis` | VARCHAR(1000) | 否 | — | CK-55 非空 | **依据**（REQ-25「须附依据」，无依据不允许提交） |
| `related_skill_tag_id` | BIGINT UNSIGNED | 是 | NULL | FK-45 | 关联技能标签 |
| `related_metric_code` | VARCHAR(8) | 是 | NULL | — | 关联数据结论（MET 编号） |
| `status` | VARCHAR(16) | 否 | '待审批' | CK-56 | 待审批 / 已通过 / 已驳回 |
| `approver_id` / `approved_at` | — | 是 | NULL | FK-46 | 审批人与时间（REQ-26） |
| `reject_reason` | VARCHAR(500) | 是 | NULL | CK-58 | 驳回理由（SCN-06 要求保留） |
| 通用列 | — | — | — | — | 见 §6.0 |

> `CK-57`（`approver_id IS NULL OR approver_id <> proposer_id`）**已于 v0.32 撤销（`V15`）**：库里只有两个 id，看不见「谁是超管」，而 v3.12 人类裁决要求**超管可审批包括自己提交的建议**。自批判断因此退回领域层（`CourseUpdateSuggestion.decide`，由接口层传 `AuthContext.isSuperAdmin()`）：超管放行、专业负责人仍 `40301`。代价是本表少了一条库层兜底——`CK-54/55/56/58` 仍在库里，只有这一条退到业务层。

**教学侧 3 张表（`adj_package` / `adj_suggestion` / `adj_case`）—— 仍不建（v0.15 裁撤 DB-CUT-13；v0.18 复核维持）** ｜ 原来源：REQ-28/29、D-16、AC-36（REQ-27 与 AC-33~35 已于 v2.3 恢复，但结论不落库——见 §6.2.4）

spec v2.3 恢复了 SCN-07 的**分析能力**（REQ-27），但**没有恢复审批流与年度归档**（REQ-28/29 仍为空号），因此三张表各自失去对象：

- `adj_package`（年度建议包 + `item_count` ≥4）装的是「每年≥4 条」这条数量线——D-16 仍不适用，无包可装；
- `adj_suggestion`（建议正文 + 优先级 + 分类）装的是「建议包」形态——v2.3 的缺口结论不落库（理由见 §6.2.4），且不区分优先级；
- `adj_case`（配套项目清单）装的是「每条建议附配套项目」——REQ-27 只要求「依据技能标签 + 支撑岗位数与企业数 + 覆盖对比」，不需要项目清单关联。

课程层面的调整动作仍由 `course_update_suggestion` 承载（REQ-25/26）。

### 6.2.6 报告侧（ENTITY-34）（v0.22 已裁撤，本节仅存档）

> **v0.22 裁撤**：`annual_report` 随 spec v2.8 / SCN-08 一并删除（`V8__drop_report_schema.sql`），下表与逐列语义**不再对应任何存在的表**。保留原文是为了让 `V4__report_schema.sql`（历史迁移，只前进不修改）仍有可对照的设计依据。

**`annual_report` 年度报告** ｜ 来源：REQ-30~32、D-17、plan 5.5

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-34 | |
| `report_year` | SMALLINT UNSIGNED | 否 | — | UK-31 | **一年一份**（D-17）；重复生成走 UPSERT |
| `title` | VARCHAR(200) | 否 | — | — | |
| `report_version` | INT UNSIGNED | 否 | 1 | CK-65 ≥1 | 每次重新生成 +1 |
| `data_start_month` / `data_end_month` | CHAR(7) | 否 | — | CK-21 | 数据范围快照 |
| `snapshot_meta` | JSON | 否 | — | CK-66 非空 | 口径版本、参数取值、生成时的数据口径（REQ-32） |
| `docx_path` / `pdf_path` / `xlsx_path` | VARCHAR(500) | 是 | NULL | — | REQ-31 三种格式各一份，同源生成；**存文件存储相对路径**（`resource_file` 已裁撤，DB-CUT-10），NULL 表示该格式尚未导出（plan 5.5） |
| `status` | VARCHAR(16) | 否 | '生成中' | CK-67 | 生成中 / 已生成 / 数据不完整 / 失败 |
| `generated_by` / `generated_at` | — | 是 | NULL | FK-52 | |
| `archived_at` | DATETIME(3) | 是 | NULL | — | 归档时间 |

> **为什么三格式用列而不是 `report_file` 表（v0.10 裁撤）：** 格式是封闭枚举（docx / pdf / xlsx，`CK-68`），一份报告最多 3 行、无增长可能；`report_file` 的唯一约束 `(report_id, format)` 想守的"同一格式只有一份"，在列结构下由**列本身单值**天然保证，比唯一索引更强。三分拆表换来的是每次读报告要 join 三行再拼装，收益为负。登记 §12.7 DB-CUT-05。

### 6.2.7 系统侧（ENTITY-36 ~ ENTITY-44，空号 38/40/43/45/46/47）

**`sys_user` 账号** ｜ 来源：REQ-33、plan 7.1、AS-05

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-36 | |
| `username` | VARCHAR(64) | 否 | — | UK-33 | 登录名 |
| `display_name` | VARCHAR(64) | 否 | — | — | 姓名 |
| `password_hash` | CHAR(60) | 否 | — | CK-69 长度=60 | BCrypt（plan 7.4） |
| `dept` | VARCHAR(120) | 是 | NULL | — | 所属院系（数据范围输入） |
| `city` | VARCHAR(64) | 是 | NULL | — | 账户所属城市，MET-08【本地】标记依据（AS-05） |
| `status` | VARCHAR(8) | 否 | '启用' | CK-70 | 启用 / 停用（用户不物理删除） |
| `last_login_at` / `pwd_updated_at` | DATETIME(3) | 是 | NULL | — | |
| 通用列 | — | — | — | — | 见 §6.0 |

**`sys_role` 角色** ｜ 来源：spec 4.1 角色（v3.22 起 5 个）、D-02、REQ-34

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-37 | |
| `code` | VARCHAR(32) | 否 | — | UK-34 | **5 个固定值**（v3.22 前为 6 个，`SEC_ADMIN` 已随角色撤销删除），见 §8.1 |
| `name` | VARCHAR(64) | 否 | — | — | 系统管理员 / 审计员 / 专业负责人 / 教师 / 数据分析员 |
| `role_class` | VARCHAR(8) | 否 | — | CK-71 | 系统管理 / 安全管理 / 审计 / 业务。**「安全管理」类别保留**（`CK-71` 四值不变）——v3.22 起无角色使用该类别，但三员分立条款未撤，保留类别以便角色恢复时不必再改约束 |
| `data_scope` | VARCHAR(16) | 否 | — | CK-72 | 全部 / 本校及区域 / 校内明细+校外聚合 / 授权范围 / 日志只读 |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

**`sys_perm` 权限点 —— 不建表（v0.15 裁撤，DB-CUT-14）** ｜ 原来源：spec 4.4 矩阵（24 行）

6 个角色的功能权限是**封闭集合**，与「封闭枚举加 CHECK」同理：用 `RoleCode` 枚举 + Spring Security `@PreAuthorize` 注解承载，比「权限点表 + 角色权限表 + 运行时 join」少两张表、少一次查询，且权限边界在编译期就能被 ArchUnit 检查。**代价是改权限要改代码发版**——课程项目没有运营期改权限的需求。（v3.22 起实际为 5 个角色，见 §6.2.7 `sys_role`。）

**`sys_user_role` 账号-角色** ｜ 来源：REQ-33
`id`(PK-39)、`user_id`(FK-55)/`role_id`(FK-56)、`created_at`；UK-36(`user_id`,`role_id`)。
> 原并列的 `sys_role_perm` 已随 `sys_perm` 一并裁撤（DB-CUT-14，PK-40 / FK-57 / FK-58 / UK-37 均为空号）——没有权限点表，角色-权限关联也就没有另一端可指。

**`sys_approval` 复核/授权申请** ｜ 来源：REQ-35、spec 4.4「系统管理员申请 / 安全管理员审批」（**v3.22 起安全管理员角色不设，该流程随 REQ-34 一并挂空**，表结构不动）、plan 7.2

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-41 | |
| `biz_type` | VARCHAR(32) | 否 | — | CK-74 | 角色授权 / 批量删除 / 数据导出 / 报告导出 / 权限回收 |
| `biz_id` | VARCHAR(64) | 是 | NULL | IX-12 | 目标对象标识 |
| `payload_json` | JSON | 否 | — | CK-75 非空 | 申请内容快照（授权变更前后值） |
| `applicant_id` | BIGINT UNSIGNED | 否 | — | FK-59 | 第一人 |
| `approver_id` | BIGINT UNSIGNED | 是 | NULL | FK-60、CK-76 | 第二人，且 ≠ 申请人 |
| `status` | VARCHAR(16) | 否 | '待复核' | CK-77 | 待复核 / 已通过 / 已驳回 / 已过期 |
| `applied_at` / `approved_at` | DATETIME(3) | 否 / 是 | — | — | |

> `CK-76`：`approver_id IS NULL OR approver_id <> applicant_id`。REQ-35 的"双人复核"若只靠前端不给按钮，后端一次直接调用就能绕开；写进约束后，同一人自批在数据库层面报错。

**`sys_op_log` 操作与登录日志（v0.10 合并登录事件）** ｜ 来源：REQ-36、NFR-10、plan 7.4
`id`(PK-42)、`event_type VARCHAR(16)`(CK-81：登录 / 登出 / 业务操作)、`user_id`(可空：未登录事件、登录失败)、`username VARCHAR(64)`、`action VARCHAR(64)`、`module VARCHAR(32)`、`biz_type VARCHAR(32)`、`biz_id VARCHAR(64)`、`detail_json JSON`、`ip VARCHAR(45)`、`user_agent VARCHAR(300)`、`trace_id VARCHAR(64)`、`result VARCHAR(8)`（成功/失败）、`occurred_at DATETIME(3)`。
> 无 `updated_at`、无 `is_deleted`：本表只增不改（plan 7.4「只增不改不删」），应用账号仅 `INSERT`/`SELECT`（V2 授权）。保留 ≥6 个月（NFR-10）。
>
> **为什么合并（v0.10）：** 原分表理由是"查询路径与保留策略不同"，但两者的查询入口都是「按人 / 按时间」，保留期同为 NFR-10 的 ≥6 个月；真正的差异只在 `biz_type` 是否为空，加一个 `event_type` 即可区分。登录行 `biz_type IS NULL`，不会进入 `ix_oplog_biz`，原担心的"拖慢业务对象检索"不成立。登记 §12.7 DB-CUT-06。

**`sys_param` 系统参数** ｜ 来源：REQ-22 预测周期可配、OI-07 有效期、OI-11 热度权重、AC-64

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-44 | |
| `param_key` | VARCHAR(64) | 否 | — | UK-38 | 如 `forecast.cron`、`demand.validity_days`、`met07.weight.freq` |
| `param_value` | VARCHAR(500) | 是 | NULL | — | **NULL 表示未确认**，不是 0 |
| `value_type` | VARCHAR(8) | 否 | — | CK-78 | 字符串 / 整数 / 小数 / 布尔 / cron |
| `is_confirmed` | TINYINT(1) | 否 | 0 | CK-79 | 0=建议值/未确认（不得作为验收依据），1=采购人已确认 |
| `source_note` | VARCHAR(300) | 是 | NULL | — | 如「spec 11.4 建议值 50/30/20」 |
| `updated_by` / `updated_at` | — | — | — | FK-61 | |

**`sys_param_history` 参数变更历史 —— 不建表（v0.15 裁撤，DB-CUT-15）** ｜ 原来源：OI-11「改动留痕」

参数变更记入 `sys_op_log`（`event_type=业务操作`、`biz_type=sys_param`、`biz_id=param_key`、`detail_json` 存前后值）。原表只服务「留痕」这一件事，而 `sys_op_log` 已具备同等能力且本就只增不改。

**`sys_dict` / `sys_dict_item` 字典 —— 不建表（v0.10 裁撤）** ｜ 原来源：tasks 1.3.2「种子字典」、附录 B.8

spec 附录 B.8 列出的枚举**全部封闭**（省份、赛道、岗位分类、学历、经验、标签类型、各状态位……），而 §6.0 已定「封闭枚举加 `CHECK`」。tasks 1.3.2 所说的"种子字典"实质是给这些值域提供前端下拉选项，由 `ti-common` 的枚举常量类生成即可，不需要两张运行时可改的表。§8.1 原「字典表维护」的 4 组取值随之改由 `CHECK` 承担。登记 §12.7 DB-CUT-01。

**`ai_call_log` 模型调用用量（v0.23 新增）** ｜ 来源：REQ-48、AC-70/71、D-43

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-48 | |
| `scene` | VARCHAR(16) | 否 | — | CK-82 | 模板号 `T-01`~`T-06`；不是「模块名」——同一模块可能调多个模板 |
| `model` | VARCHAR(64) | 否 | — | — | 调用时实际使用的模型名（来自当次配置，不是配置页当前值） |
| `prompt_tokens` | INT UNSIGNED | 是 | NULL | — | **NULL = 响应未带 usage**，不是 0 |
| `completion_tokens` | INT UNSIGNED | 是 | NULL | — | 同上 |
| `total_tokens` | INT UNSIGNED | 是 | NULL | — | 同上 |
| `latency_ms` | INT UNSIGNED | 否 | — | — | 从发请求到拿到响应（含重试累计）的耗时 |
| `result` | VARCHAR(8) | 否 | — | CK-83 | 成功 / 降级 |
| `reason` | VARCHAR(300) | 是 | NULL | — | 降级原因（含 traceId）；成功行为 NULL |
| `task_id` | VARCHAR(64) | 是 | NULL | IX-15 | 关联的 AI 任务号。**仅作线索，不作外键**：任务是进程内的（D-38），重启后该号不存在 |
| `occurred_at` | DATETIME(3) | 否 | — | IX-14、IX-15 | 调用发生时间；用量查询按它过滤 |

> **无 `updated_at` / 无 `is_deleted`**：本表只增不改不删（与 `sys_op_log` 同规矩），运行账号 `ti_analysis` 只有 `SELECT` / `INSERT`。保留 **180 天**（D-43），由巡检任务按 `occurred_at` 清理——清理走 `ti_migrator`，不给运行账号 DELETE。
>
> **为什么 `prompt_tokens` 允许 NULL 而不是 0。** 有些 OpenAI 兼容实现（含部分自建推理服务）不回 `usage`。写成 0 会让「近 7 日总 token」系统性偏低，而且**看不出偏低**；NULL 在聚合时被 `SUM()` 忽略，页面另给一句「N 次调用未返回 token 明细」，这才是可解释的结果（BI-12 的同一口径）。

### 6.3 索引设计

**原则：** 每个索引必须能指回一条查询需求（MET 指标、AC 用例或固定的定时任务）。指不回的索引不建——多余索引会让导入（NFR-07 的 1 万条/5 分钟）持续变慢，而收益为零。

| 索引名 | 表 | 字段 | 类型 | 创建依据 | 来源 |
| --- | --- | --- | --- | --- | --- |
| `uk_ent_name_norm` | `ent_enterprise` | (`name_norm`,`is_deleted`) | 唯一 | 企业名称归一后唯一（B.1） | B.1 |
| `uk_ent_credit` | `ent_enterprise` | (`credit_code`,`is_deleted`) | 唯一 | 信用代码非空则唯一（B.1） | B.1 |
| `ix_ent_prov_city` | `ent_enterprise` | (`province`,`city`) | 普通 | MET-08 区域对比、MET-04 覆盖城市数 | MET-04/08 |
| `uk_std_name_norm` | `std_position` | (`name_norm`,`is_deleted`) | 唯一 | 岗位名唯一（B.2） | B.2 |
| `ix_std_cat` | `std_position` | (`category`,`status`) | 普通 | MET-06 三类归集；停用岗剔除 | MET-06 |
| `ix_std_ai` | `std_position` | (`is_ai_related`) | 普通 | MET-03 分子 | MET-03 |
| `uk_jt_none` | `job_title` | — | — | 不设业务唯一键（同企业同名职位可多条，plan 4.2） | plan 4.2 |
| `ix_jt_std` | `job_title` | (`std_position_id`,`is_deleted`) | 普通 | 待归一队列（`IS NULL` 走 range）；岗位维度聚合 | plan 4.3（部分索引替代） |
| `ix_jt_ent` | `job_title` | (`enterprise_id`) | 普通 | 企业维度明细 | plan 4.3 |
| `uk_post_url` | `job_post` | (`source_channel`,`url_hash`) | 唯一 | 重复导入判重（REQ-03、BI-02）；长 URL 用哈希（§4.2） | BI-02、REQ-03 |
| `uk_post_ext` | `job_post` | (`source_channel`,`external_no`) | 唯一 | 接口接入判重（B.4「与原始链接至少填一个」） | B.4 |
| `ix_post_month` | `job_post` | (`stat_month`) | 普通 | MET-01/06 月度序列 | MET-01/06 |
| `ix_post_city` | `job_post` | (`work_city`,`stat_month`) | 普通 | MET-08 各城市岗位数 | MET-08 |
| `ix_post_extract` | `job_post` | (`skill_extract_state`,`extract_next_retry_at`) | 普通 | 补抽队列（plan 5.3 指数退避）；BI-09 未抽取统计 | plan 4.3/5.3 |
| `ix_post_title` | `job_post` | (`job_title_id`) | 普通 | 归一结果回溯到帖子（REL-03） | 归纳 |
| `ix_post_orig` | `job_post` | (`original_publish_time`) | 普通 | 有效期判定、按年归档 | BI-06 |
| `uk_mth_key` | `mth_demand` | (`enterprise_id`,`std_position_id`,`stat_month`) | 唯一 | **BI-03 / DC-03 唯一键** | BI-03 |
| `ix_mth_month` | `mth_demand` | (`stat_month`) | 普通 | 全部时间序列（MET-01/06） | plan 4.3 |
| `ix_mth_pos` | `mth_demand` | (`std_position_id`,`stat_month`) | 普通 | 岗位排行与趋势（MET-09） | plan 4.3 |
| `ix_mth_ent` | `mth_demand` | (`enterprise_id`,`stat_month`) | 普通 | 企业维度（MET-04） | plan 4.3 |
| `uk_tag_name_norm` | `skill_tag` | (`name_norm`,`is_deleted`) | 唯一 | BI-05 v2.1「同一技能不得两条」；**不因分类维度而分化** | BI-05、DC-05 |
| `ix_tag_type_map` | `skill_tag` | (`tag_type`,`mapped_to_id`) | 普通 | 未映射统计（REQ-17、MET-02） | plan 4.3、REQ-17 |
| `ix_tag_cat` | `skill_tag` | (`tag_type`,`category`) | 普通 | 按分类维度筛选与计数（AC-18「三类可区分」） | AC-18 |
| `ix_tag_suggest` | `skill_tag` | (`map_suggested_id`) | 普通 | 映射待办列表（R-08「展示映射待办数量」） | REQ-15 |
| `uk_pst` | `post_skill_tag` | (`post_id`,`skill_tag_id`) | 唯一 | 同一帖同一标签不重复（维度单值后无需再带 `dimension`） | 归纳 |
| `ix_pst_tag` | `post_skill_tag` | (`skill_tag_id`,`post_id`) | 普通 | **D-31 共现分析、MET-02 频次、MET-07 热度**（最热路径） | REQ-17、MET-07 |
| `uk_course_name` | `course` | (`name`,`is_deleted`) | 唯一 | 课程名唯一（UK-13） | B.7 |
| `uk_kp_code` | `knowledge_point` | (`course_id`,`code`,`is_deleted`) | 唯一 | plan 4.2 业务唯一键 | plan 4.2 |
| `uk_kp_tag` | `kp_skill_tag` | (`knowledge_point_id`,`skill_tag_id`) | 唯一 | 多对多去重（REQ-23）；**v0.29 起不含 `is_deleted`**——软删与恢复复用同一行，恢复时 UPDATE 置 0 | REQ-23 |
| `uk_case_kp` | `case_kp` | (`case_id`,`knowledge_point_id`) | 唯一 | 多对多去重（D-30） | D-30 |
| `ix_case_kp_kp` | `case_kp` | (`knowledge_point_id`,`case_id`) | 普通 | **按技能点反查案例**（AC-30 的检索方向） | REQ-24 |
| `uk_pc_path` | `project_case` | (`storage_path`) | 唯一 | 文件路径唯一（UK-17），防同一文件重复登记 | B.7、D-32 |
| `uk_imp_no` | `imp_task` | (`task_no`) | 唯一 | 对外 taskId 唯一 | REQ-02 |
| `ix_imp_status` | `imp_task` | (`status`,`created_at`) | 普通 | 任务列表与进度轮询 | REQ-02 |
| `uk_row` | `imp_row_result` | (`task_id`,`row_no`) | 唯一 | 逐行结果唯一 | AC-01 |
| `uk_fix_rule` | `dq_rule` | (`rule_name`) | 唯一 | 规则名唯一 | REQ-07 |
| `ix_issue_rule` | `dq_issue` | (`rule_id`,`detected_at`) | 普通 | **规则命中数** = `GROUP BY rule_id COUNT(*)`（原 `dq_rule_run` 的职责） | REQ-07 |
| `ix_issue_status` | `dq_issue` | (`status`,`issue_type`,`detected_at`) | 普通 | 台账默认视图（待处理优先） | REQ-09 |
| `ix_issue_rec` | `dq_issue` | (`target_table`,`record_id`) | 普通 | 从记录下钻到问题（REQ-08） | REQ-08 |
| `ix_cus_status` | `course_update_suggestion` | (`status`,`proposer_id`) | 普通 | 待审批列表（AC-31） | REQ-26 |
| `uk_report_year` | `annual_report` | (`report_year`) | 唯一 | **D-17 一年一份** | D-17 |
| `uk_user_name` | `sys_user` | (`username`,`is_deleted`) | 唯一 | 登录名唯一 | REQ-33 |
| `uk_role_code` | `sys_role` | (`code`) | 唯一 | 角色固定编码（v3.22 起 5 个） | spec 4.1 |
| `uk_user_role` | `sys_user_role` | (`user_id`,`role_id`) | 唯一 | 授权去重（UK-36） | REQ-33 |
| `ix_appr` | `sys_approval` | (`status`,`applied_at`) | 普通 | 待复核列表（安全管理员视角） | REQ-35 |
| `ix_oplog_time` | `sys_op_log` | (`occurred_at`) | 普通 | 审计按时间范围查询（AC-43） | REQ-36 |
| `ix_oplog_user` | `sys_op_log` | (`user_id`,`occurred_at`) | 普通 | 按人审计 | REQ-36 |
| `ix_oplog_biz` | `sys_op_log` | (`biz_type`,`biz_id`) | 普通 | 按业务对象追溯 | REQ-36 |
| `ix_oplog_event` | `sys_op_log` | (`event_type`,`occurred_at`) | 普通 | 登录审计（原 `sys_login_log` 的查询路径，v0.10 合表后由此索引承担） | REQ-36 |
| `uk_param_key` | `sys_param` | (`param_key`) | 唯一 | 参数键唯一 | AC-46 |

**索引设计的三处刻意取舍：**

1. **`job_post` 不建 `(stat_month, std_position_id)` 与 `(enterprise_id, stat_month)`**（plan 4.3 原定）。原因：附录 B.4 的发布帖没有这两个列——归属关系在 `job_title` 上。若为满足索引而在 `job_post` 冗余 `std_position_id` / `enterprise_id`，归一改判时就要双写，一旦漏写就出现「帖子指向 A 岗位、职位指向 B 岗位」，直接违反 BI-04 与 BI-11。故岗位/企业维度索引落在 `job_title`（`ix_jt_std`、`ix_jt_ent`），月度序列索引落在 `job_post(stat_month)`。登记 DB-DV-02。
2. **`post_skill_tag` 建双向索引**（`(post_id,…)` 唯一键 + `(skill_tag_id, post_id)`）。单看写入会多一次索引维护，但 MET-02 频次、MET-07 热度、D-31 共现三条查询全部从 `skill_tag_id` 方向进入，缺这条索引就是三次全表扫。
3. **不为「维度」单独建索引载体**（v0.15）：`skill_tag.category` 是一条单值列，`ix_tag_cat (tag_type, category)` 已覆盖「按维度筛选」这一个查询方向。原设计为了让一个标签同时挂两个维度，建了 `skill_tag_dimension` 表 + `post_skill_tag.dimension` 列 + `uk_pst(post_id, skill_tag_id, dimension)` 三处，等于同一个事实存三份——这是本轮收敛里最典型的「一个事实存三处」。

---

### 6.4 跨服务只读视图（授权边界）

视图在本项目里**不是"方便查询"的语法糖，而是权限边界的载体**：`ti_analysis` 对 `job_post` 连 SELECT 都没有（七个运行账号的划分见 plan 4.1，授权脚本见 1.3.9），跨服务读只走视图。因此视图的列集合与行过滤，等价于一次授权决策——**给既有视图加列，等于给所有已持有该视图授权的账号一并扩权**。

现存九个视图的分工（**前三个由 1.3.10 建在 `V2` 段**；`v_course_skill_coverage`（v0.18 新增）与 `v_skill_tag_type_for_resource`（tasks 5.1 落地时新增）**随 `V3` 段建**；`v_ai_config`（v0.23 新增）**随 `V9` 段建**；**`v_enterprise_for_analysis` / `v_post_region_for_analysis` / `v_import_row_for_analysis` 三个指标数据源视图随 `V16` 建**（v0.33 新增，理由见本节末））。**`v_enterprise_for_report` 已随报告侧裁撤由 `V8` drop**，不在下表计数内——它只授过 `ti_report`，账号删除后已无人可读：

| 视图 | 使用方 | 用途 | 行过滤 | 授权 |
| --- | --- | --- | --- | --- |
| `v_post_for_analysis` | analysis | 指标聚合（MET-01~MET-07） | 无需版本过滤（一帖一行，v0.15） | `ti_analysis` SELECT |
| `v_title_for_analysis` | analysis | 岗位维度聚合与标准岗位归属 | — | 同上 |
| `v_enterprise_for_report` | ~~report~~ | **已裁撤（`V8` drop）**：报告侧企业维度，随 spec v2.8 报告侧裁撤 | — | ~~`ti_report` SELECT~~（账号已 `DROP USER`） |
| **`v_post_pending_extract`**（v0.6 新增） | analysis | **抽取任务的待处理行来源** | `skill_extract_state = '未抽取'` | `ti_analysis` SELECT |
| **`v_course_skill_coverage`**（**v0.18 新增**） | analysis | **课程缺口分析的供给侧输入**（REQ-27、AC-33） | — | `ti_analysis` SELECT |
| **`v_skill_tag_type_for_resource`**（**tasks 5.1 新增，P-69**） | resource | **知识点挂标签时读取标签类型**（4.5.4） | — | `ti_resource` SELECT |
| **`v_ai_config`**（**v0.23 新增**） | analysis、collection（**v0.25 扩**）、governance（**v0.27 扩**） | **读取模型配置的五个 `ai.llm.*` 参数**（REQ-47、D-39 v3.0） | `param_key LIKE 'ai.llm.%'` | `ti_analysis` SELECT（`V9`）、`ti_collection` SELECT（**`V10`**）、`ti_governance` SELECT（**`V12`**） |
| **`v_enterprise_for_analysis`**（**v0.33 新增，`V16`**） | analysis | **MET-04 企业主体数与季度新增**（REQ-40、AC-57） | `is_deleted = 0` | `ti_analysis` SELECT |
| **`v_post_region_for_analysis`**（**v0.33 新增，`V16`**） | analysis | **MET-08 区域岗位需求对比**（REQ-44、AC-51） | 帖子与职位两侧 `is_deleted = 0` | `ti_analysis` SELECT |
| **`v_import_row_for_analysis`**（**v0.33 新增，`V16`**） | analysis | **MET-10 数据质量的分母与分子**（REQ-46、AC-53） | `result = '成功'` | `ti_analysis` SELECT |

**`v_post_pending_extract` 的列与理由：**

| 列 | 为什么必须在这一列上 |
| --- | --- |
| `id` | 抽取结果要写 `post_skill_tag.post_id`、回写要定位行；没有主键就没有可回写的目标 |
| `jd_text` | 抽取的唯一输入（附录 B.4「技能抽取唯一输入」）。**没有它，抽取任务无法实现** |
| `skill_extract_state` | 行过滤与状态判定；也是「首抽 vs 补抽」的划分依据 |
| `extract_retry_count` | 首抽取 `=0`、补抽取 `1~4`、`=5` 转人工（`CK-19`）；同时是回写时"加一"的基数 |
| `extract_next_retry_at` | 补抽的到期判定（`ix_post_extract` 的第二列） |

**为什么新建视图，而不是给 `v_post_for_analysis` 加四列：**

`v_post_for_analysis` 的定位是「聚合所需的列」。把 `jd_text` 挂上去，等于让每一个持有聚合视图 SELECT 的账号从此能读全量 JD 正文——而聚合根本不需要正文，这是纯粹的权限外溢。新视图另有两个收窄：**行集只有待抽取的行**（抽完即离场，稳态下很小），**列集只有抽取必需的五列**（不含薪资、企业、城市等任何业务字段）。

**不加版本过滤的理由**：BI-02 v2.0 起 `job_post` 一帖只留一行、重复采集覆盖更新（`job_post_history` 已裁撤，DB-CUT-08），因此不存在「多版本选最新」这一步——这也是合表带来的直接收益：聚合与抽取两条通道都不必再判 `snapshot_version`。

**`v_ai_config` 的列与理由（v0.23 新增）：**

REQ-47 要求配置落库后由调用方生效，而 `sys_param` 的写权限只在 `ti_system`、`ti_analysis` 对它**连 SELECT 都没有**。按 4.1「跨服务读只授视图，不授表」建一个两列视图：

| 列 | 为什么必须在这一列上 |
| --- | --- |
| `param_key` | analysis 侧按 `ai.llm.*` 白名单取值；键名是匹配依据，不能省 |
| `param_value` | 配置值本身。密钥列存的是**密文**——视图不做解密，解密在 analysis 的配置解析器里做（`ti_migrator` 不该持有业务加密密钥） |

**行过滤写死在视图里**（`param_key LIKE 'ai.llm.%'`），不是「先用视图把整张参数表暴露出去、再在 Java 里挑」：参数表里还有预测周期、有效期、热度权重等业务口径，让 analysis 读得到它们，等于给了一个绕过 `ti_system` 的参数读入口。反过来，若将来 analysis 确需别的参数，**应当新建视图或改本视图的行过滤**（一次显式的越权评审），而不是在代码里放宽条件。

**读者由 1 个扩到 2 个（v0.25，`V10`）**：T-05 导入字段映射建议由 `ti-collection` 发起，它要读的是**同一份**配置——不是让它另配一套地址与密钥。`V10__grant_v_ai_config_to_collection.sql` 补 `GRANT SELECT ON v_ai_config TO 'ti_collection'`，**只补这一条**：不授 `sys_param` 表权限（边界同上）、不授 `ai_call_log`（那部分的归属未裁，见 `tasks.md` P-91）。视图的 `DEFINER` 不动——它必须继续以 `ti_migrator` 身份读表，否则拿到 SELECT 的运行账号仍会因无表权限报错，而最常见的「修复」就是顺手授表权限。

**读者由 2 个扩到 3 个（v0.27，`V12`）**：T-02（外部技能标签 → 课程技能标签的映射建议）由 `ti-governance` 发起，读的同样是**同一份**配置。真机证据：`GET /api/v1/analysis/ai-config` 显示 `configured=true` / `usable=true` 且五个键的 `sources` 全是「数据库」，而 `POST /api/v1/governance/tags/suggest` 返回「模型不可用：未配置 `ti.llm.base-url`」——两边读的不是同一个源：analysis 开了 `ti.llm.config-source=db` 走本视图，governance 既没开开关也没被授过本视图。`V12__grant_v_ai_config_to_governance.sql` 补 `GRANT SELECT ON v_ai_config TO 'ti_governance'`，**只补这一条**；开关由部署层 `TI_LLM_CONFIG_SOURCE=db` 打开——`LlmAutoConfiguration` 的设计要求「开关与授权名单必须同步」，只有其一的表现是每次取配置吃一条 `SELECT command denied` 后悄悄退回环境变量：不报错、不失败，只是「配了新值不生效」。**不授** `sys_param` 表权限（边界同上）、**不授** `ai_call_log`（治理域的用量归属同理未裁）、**不改** 视图 `DEFINER`；密钥仍由 `TI_SECRET_KEY` 解，该变量需与 analysis / collection / system 三个容器取值一致。

**三个指标数据源视图（v0.33，`V16`）：MET-04 / MET-08 / MET-10 为什么各建一个视图，而不是给既有视图加列**

看板九项里 MET-04、MET-08、MET-10 长期不可计算，原因不是算法缺失（`MetricCalculator` 的三个方法早有用例），而是**取数通道不存在**：企业主体数在 `ent_enterprise`、工作城市在 `job_post.work_city`、导入行在 `imp_row_result`，而 `ti_analysis` 对这三张表连 SELECT 都没有。可选做法有三种（授表权限 / 给既有视图加列 / 一指标一视图），取第三种：

| 视图 | 列 | 为什么必须是这几列 |
| --- | --- | --- |
| `v_enterprise_for_analysis` | `enterprise_id`、`name`、`province`、`city`、`track`、`first_seen_at` | `first_seen_at` 是 MET-04 季度新增的基准（B.1「首次入库时间」）；`province` / `city` 供「覆盖城市数」与省级归属；`track` 留给 REQ-41 的赛道分布（**本版不读**，但同属「企业维度」，分两次建只会多一次越权评审） |
| `v_post_region_for_analysis` | `post_id`、`enterprise_id`、`std_position_id`、`stat_month`、`work_city`、`province` | `work_city` 是 B.4「所在市」、MET-08 的城市维度来源；`province` 经 `ent_enterprise` 带出，供两级下钻；三个 id 与 `stat_month` 让「企业 / 岗位 / 技能 / 时间」四维筛选与 `v_post_for_analysis` 完全同源（BI-11）——否则「区域对比各市之和」与「岗位需求总数」的分母会对不上 |
| `v_import_row_for_analysis` | `post_id`、`created_at` | `post_id` 把导入行接到岗位（分子：该帖是否已归入三类）；`created_at` 是 MET-10 的时间窗依据。**行过滤 `result = '成功'` 写死在视图里**：「导入数据」在 spec 里指成功入库的那批，失败行属于导入质量而非数据覆盖，留着它会让分母把被拒收的行也算成数据 |

**为什么不给 `v_post_for_analysis` 加 `work_city`：** 它是被读得最多的一个视图（MET-01/02/03/09 与缺口分析的支撑数都走它），加列等于给**所有**持有该视图的账号一并扩权，还会让每条既有聚合多背一个 `ent_enterprise` 的 join——而聚合侧根本不需要城市。按本节开头那句「给既有视图加列 = 一次越权评审」，三处新数据源一律新建视图、各自只授 `ti_analysis`。

**为什么不复用 `v_enterprise_for_report`：** 它已随报告侧裁撤由 `V8` drop（只授过 `ti_report`，账号已删）。重建一个仍叫「for_report」的视图、读者却是 analysis，只会把「报告侧」这个已经不存在的消费目的留在视图名里，读 schema 的人还得先查一遍历史才知道它归谁用。

**计数影响：** 表仍 **24 张**（`V16` 零 DDL）、跨服务只读视图 **6 → 9 个**、运行账号仍 6 个（`ti_report` 已于 `V8` 删除）。

**企业 / 职位的写权限由 1 个账号扩到 2 个（v0.26，`V11`）**：`ent_enterprise` 与 `job_title` 原先只授 `ti_governance`（`V2`），采集侧只有 SELECT，于是「导入一份全新客户表」必然因 `job_post.job_title_id`（NOT NULL）拿不到 id 而整批拒收——**而治理域并没有企业/职位控制器**，等于这两张表在运行期只能由手工 SQL 写入。`V11__grant_enterprise_write_to_collection.sql` 补 `ti_collection` 的 **INSERT**，**只补 INSERT**：

| 权限 | 授不授 | 理由 |
| --- | --- | --- |
| `SELECT` | 原有 | 查重（`name_norm`）与取 id |
| `INSERT` | **`V11` 新增** | 未建档企业/职位的 find-or-create |
| `UPDATE` | **不授** | 导入不改写存量主数据属性（一次导入不应改掉已有 19 家企业的省份/赛道） |
| `DELETE` | **不授** | D-41：业务表只做逻辑删除，物理 DELETE 仅 `sys_user_role` 例外（`V7`） |

「唯一写入口」这条设计约束因此**降级为「两个写入口、职责不同」**：治理域维护既有主数据，采集域只新建、不改写。`V2`/`V9` 的旧注释不回改（迁移只前进），口径以本条与 `V11` 头部为准。



**`v_course_skill_coverage` 的列与理由（v0.18 新增）：**

REQ-27 要在 analysis 侧判断「课程已经覆盖了哪些技能标签」，而 `course` / `knowledge_point` / `kp_skill_tag` 三张表属 `ti_resource`，`ti_analysis` 对它们连 SELECT 都没有。按 4.1「跨服务读只授视图，不授表」，建一个只读三表 join：

| 列 | 为什么必须在这一列上 |
| --- | --- |
| `course_id` / `course_code` / `course_name` | 缺口结论要能说出「哪些课程覆盖了一部分」，只有标签没有课程标识就答不了 REQ-27 的「覆盖对比」 |
| `knowledge_point_id` | 「这个标签有没有被某个知识点承接」靠它判断；B.7 的课程不直接挂标签，中间必须有知识点这一层 |
| `skill_tag_id` / `skill_tag_name` | 缺口判断的比对键——缺口 = 需求侧标签 ∉ 本视图的 `skill_tag_id` 集合 |

**为什么不加列到既有视图：** `v_post_for_analysis` 是岗位侧聚合视图，课程体系是另一个域、另一条消费目的。混进去会让 analysis 读一份与聚合无关的课程结构，同时把课程体系一并暴露给 report 等既有持有者——按 6.4 开头那句，给视图加列等于扩权，这里同样是权限外溢。

**为什么不落表：** 它是三张既有表的纯投影，没有任何独立事实（DC-08）。

**索引支撑**：两个连接条件都命中既有唯一键的**前缀列**——`course` → `knowledge_point` 走 `uk_kp_code (course_id, code, is_deleted)` 的前缀 `course_id`；`knowledge_point` → `kp_skill_tag` 走 `uk_kp_tag (knowledge_point_id, skill_tag_id)` 的前缀 `knowledge_point_id`。本视图**无行过滤、无时间条件**，是纯三表投影，因此不需要新增任何索引（视图本身也加不了索引，能做的只有给底层表补列，而这里已经够用）。

**创建与安全：本视图不能建在 `V2` 段。** `course` / `knowledge_point` / `kp_skill_tag` 三张表到 **`V3` 段（M3）** 才存在，而给不存在的表建视图会直接报错——这与「给不存在的表授权会在 `mysql.tables_priv` 留假记录」是同一类错误的两种表现。故它随 `V3__teaching_schema.sql` 在**建表同一脚本内创建**，`DEFINER` 为 `ti_migrator`、显式 `SQL SECURITY DEFINER`。写成 `INVOKER` 会让 analysis 因无底层表权限直接报错，而最常见的"修复"是反过来给它授表权限，边界当场失守（plan 4.1 规则 2）。

**v0.29 追补：本视图必须过滤 `ks.is_deleted = 0`。** 关联表补了软删列之后，解除掉的关系仍留在 `kp_skill_tag` 里；视图若照旧用三表 JOIN（`kp_skill_tag` 一侧不加过滤），撤销掉的覆盖会被继续算成「已覆盖」——REQ-27 的缺口判断于是会在「我们已经解除了」的地方说「已覆盖」，与 `CoverageCalculator` 侧的 `isTagged()`（只看当前有效标签）直接冲突。故 `V14` 用 `CREATE OR REPLACE ... SQL SECURITY DEFINER VIEW` 重写同一条视图、只加这一个条件：列不变、`DEFINER` 不变、授权不变（视图授权按名字保留），视图计数仍为 6 个。
**写入仍不经过视图**：视图只读。课程体系（课程、知识技能点、知识点—技能标签映射）的维护由 `ti_resource` 按 REQ-23/24 经自身接口写入；`ti_analysis` 对这三张表**既无写权限也无表级读权限**——这正是建这个视图的全部理由。

**第 6 个视图 `v_skill_tag_type_for_resource` 的由来（tasks 5.1 落地记录 P-69）：** 4.5.4 要求知识点挂技能标签时真查 `TagType`，而 `skill_tag` 属治理域、`ti_resource` 按 plan 4.1 只获课程侧六张表的授权。按规则 2「跨服务读只授视图、不授表」，新增只暴露 `(skill_tag_id, tag_type)` 两列的只读视图，授 `ti_resource` SELECT。它与 `v_course_skill_coverage` **同写在 `V3__teaching_schema.sql`**（教学侧的视图与授权一次核对完），依赖的 `skill_tag` 在 V1 已存在，故不存在「给不存在的表建视图」问题。视图计数由 **5 个改为 6 个**；视图不是表，§12.8 的 24 张表计数不变。

---

## 7. 数据完整性约束

### 7.1 主键约束

规则：所有表主键为 `BIGINT UNSIGNED AUTO_INCREMENT`，不可为空、不可复用（删除后不复用自增值）。逐表编号如下。**带「空号」的编号属 v0.10 / v0.15 两轮裁撤对象，不回收、不重排**（§12.7）。

| 约束 | 表 | 约束 | 表 |
| --- | --- | --- | --- |
| PK-01 | `ent_enterprise` | PK-25 | 空号（v0.15 裁撤 `forecast_batch`） |
| PK-02 | 空号（v0.10 裁撤 `ent_alias`） | PK-26 | 空号（v0.15 裁撤 `forecast_result`） |
| PK-03 | `std_position` | PK-27 | 空号（v0.15 裁撤 `model_version`） |
| PK-04 | `job_title` | PK-28 | 空号（v0.15 裁撤 `model_eval`） |
| PK-05 | `job_post` | PK-29 | 空号（v0.10 裁撤 `metric_catalog`） |
| PK-06 | 空号（v0.15 裁撤 `job_post_history`） | PK-30 | `course_update_suggestion` |
| PK-07 | `mth_demand` | PK-31 | 空号（v0.15 裁撤 `adj_package`） |
| PK-08 | `skill_tag` | PK-32 | 空号（v0.15 裁撤 `adj_suggestion`） |
| PK-09 | 空号（v0.15 裁撤 `skill_tag_dimension`） | PK-33 | 空号（v0.15 裁撤 `adj_case`） |
| PK-10 | `post_skill_tag` | PK-34 | `annual_report` |
| PK-11 | `course` | PK-35 | 空号（v0.10 裁撤 `report_file`） |
| PK-12 | `knowledge_point` | PK-36 | `sys_user` |
| PK-13 | `kp_skill_tag` | PK-37 | `sys_role` |
| PK-14 | `project_case` | PK-38 | 空号（v0.15 裁撤 `sys_perm`） |
| PK-15 | `case_kp` | PK-39 | `sys_user_role` |
| PK-16 | 空号（v0.15 裁撤 `resource_file`） | PK-40 | 空号（v0.15 裁撤 `sys_role_perm`） |
| PK-17 | 空号（v0.15 裁撤 `target_enterprise`） | PK-41 | `sys_approval` |
| PK-18 | `imp_task` | PK-42 | `sys_op_log`（含登录事件） |
| PK-19 | `imp_row_result` | PK-43 | 空号（v0.10 并入 `sys_op_log`） |
| PK-20 | 空号（v0.10 裁撤 `imp_field_map`） | PK-44 | `sys_param` |
| PK-21 | `dq_rule` | PK-45 | 空号（v0.15 裁撤 `sys_param_history`） |
| PK-22 | 空号（v0.15 裁撤 `dq_rule_run`） | PK-46 | 空号（v0.10 裁撤 `sys_dict`） |
| PK-23 | 空号（v0.15 裁撤 `dq_fix_log`） | PK-47 | 空号（v0.10 裁撤 `sys_dict_item`） |
| PK-24 | `dq_issue` | PK-48 | 空号（v0.10 裁撤 `std_position_alias`） |

**24 张表 / 48 个编号，空号 24 个。** 空号数量与表数相等纯属巧合——它反映的是"两轮里一共砍掉 21 张、合并 3 张"的历史，而不是某种设计比例。

### 7.2 业务规则约束（不变量 → 物理约束）

| 不变量 / 规则 | 物理实现 | 说明 |
| --- | --- | --- |
| **BI-01 无来源不入库** | `job_post.source_channel NOT NULL` + `CK-14/17` + `CK-80`（`source_url IS NOT NULL OR external_no IS NOT NULL`） | 三要素缺一即插入失败，不是"入库后再质检" |
| **BI-02 一帖一记录** | `UK-06/UK-07`（来源渠道 + URL 哈希 / 外部号）唯一；重复采集走**覆盖更新**，`updated_at` 与 `sys_op_log`（`biz_type=job_post`）留痕 | v2.0 起不再有多版本行，**统计不需任何版本过滤**（plan 4.2） |
| **BI-03 月度需求唯一** | `UK-09 (enterprise_id, std_position_id, stat_month)` | DC-03 的直接落地 |
| **BI-04 岗位必归一** | `job_title.std_position_id` 可空 + `mth_demand.std_position_id NOT NULL` | 未归一生成不出月度需求（DC-04） |
| **BI-05 一词一条、维度单值** | `UK-10 (name_norm)` + `skill_tag.category NOT NULL`（`CK-31`） | 词唯一由一条索引保证；维度是标签自身的单值属性，不建关联表（v0.15） |
| **BI-06 有效期约束** | `mth_demand.validity_state` + `job_post.original_publish_time` 索引 | 过滤条件显式，不靠"月份范围"隐式实现 |
| **BI-07 三员分立** | `sys_role.role_class` + 应用层校验 + 巡检 P-04 | 跨行约束，数据库无法用 CHECK 表达（§7.4） |
| **BI-09 未抽取可见** | `job_post.skill_extract_state` 三值 + 索引 `ix_post_extract` | 三态不可合并，不用 NULL 表示"无技能" |
| **BI-10 映射单向** | `skill_tag.mapped_to_id` 自引用 + `CK-27`（`mapped_to_id <> id`）+ 巡检 P-03 | 方向约束靠"目标必须是课程标签"校验，跨行 |
| **BI-11 口径唯一** | `stat_month` 生成列 + 派生值不落库 + 口径版本由 `MetricCatalog` 常量类单点承载（报告留痕进 `annual_report.snapshot_meta`） | 同一指标只有一处算法、一处版本号；**口径不落表**，避免与 `snapshot_meta` 形成第二份事实 |
| **BI-12 不可计算显式** | `headcount_state`、`validity_state`、`sys_param.param_value` 的 NULL 语义 | 无 0、无空串 |
| **DC-07 缺失不填 0** | `CK-15/16/22` + 状态列 | 见 §8.3 逐列清单（17 列逐条定死缺失表达） |
| **DC-09 案例至少 1 技能点** | 触发器 TR-01 | 跨行计数约束 |
| **REQ-35 双人复核** | `sys_approval` + `CK-76`（审批人 ≠ 申请人） | 同人自批在 DB 层报错 |
| **REQ-26 自批限制** | 领域层（v0.32 撤销 `CK-57`，`V15`） | 超管可自批、负责人不可；`CHECK` 看不见角色，这条约束只能退到业务层 |
| **REQ-30 一年一份报告** | `UK-31 (report_year)` | 重复生成走 UPSERT，不产生并列记录 |
| **DC-08 派生值不落库** | 不建同比/环比/PP/热度/质量分列 | 由 analysis 查询时计算 |

> **v0.15 删除的两行：** 「REQ-27 ≥4 条建议」（`adj_package.item_count` + `CK-59`）与「REQ-27 每条附配套清单」（触发器 TR-02）。REQ-27 已随 SCN-07 从 spec v2.0 删除，`adj_package` / `adj_suggestion` / `adj_case` 三表一并裁撤（DB-CUT-13），相应的量化验收线不再存在。
>
> **v0.18 补注：** spec v2.3 恢复了 SCN-07 的**分析能力**（REQ-27 改了口径，见 §6.2.4），但**「≥4 条」与「每条附配套清单」这两条业务规则没有随之恢复**（D-16 仍不适用），因此本节不补回任何一行——恢复后 REQ-27 的约束是「依据可回溯到技能标签」与「依据不足显式说明」，两条都由应用层保证，不落到数据库约束。

### 7.3 外键约束

**策略：** 单库内默认使用外键，`ON DELETE RESTRICT` / `ON UPDATE RESTRICT`。禁用 `CASCADE`——本系统禁止物理删除业务数据，`CASCADE` 只会让"删企业顺带删帖子"这类事故变得可能。

| 子表 | 外键 | 引用目标 |
| --- | --- | --- |
| `job_title` | FK-02 / FK-03 / FK-04 / FK-05 | `ent_enterprise.id` / `std_position.id`（可空）/ `sys_user.id` / `std_position.id`（建议） |
| `job_post` | FK-06 | `job_title.id` |
| `mth_demand` | FK-08 / FK-09 | `ent_enterprise.id` / `std_position.id` |
| `skill_tag` | FK-10 / FK-11 / FK-12 | `skill_tag.id`（映射目标）/ `skill_tag.id`（建议）/ `sys_user.id` |
| `post_skill_tag` | FK-14 / FK-15 / FK-16 | `job_post.id` / `skill_tag.id` / `sys_user.id` |
| `knowledge_point` / `kp_skill_tag` | FK-17 / FK-18 / FK-19 | `course.id` / `knowledge_point.id` / `skill_tag.id` |
| `project_case` / `case_kp` | FK-21 / FK-22 / FK-23 | `sys_user.id`（上传人）/ `project_case.id` / `knowledge_point.id`（FK-20 空号：原指向 `resource_file`，已裁撤） |
| `imp_task` / `imp_row_result` | FK-27 / FK-28 / FK-29 | `sys_user.id` / `imp_task.id` / `job_post.id`（FK-26 空号：原指向 `resource_file`，改存 `file_name` + `storage_path`） |
| `dq_issue` | FK-32 / FK-35 / FK-36 | `dq_rule.id`（可空 = 人工发现）/ `imp_task.id`（可空）/ `sys_user.id`（处理人）。FK-33/34/37 空号：原 `dq_rule_run` / `dq_fix_log` / `dq_fix_log.id` 的引用，v0.15 合表后消失 |
| `course_update_suggestion` | FK-43~FK-46 | `course.id` / `sys_user.id` / `skill_tag.id` / `sys_user.id` |
| `annual_report` | FK-52 | `sys_user.id`（生成人）。FK-53 空号：原指向 `resource_file.id`，三格式改存路径列后不再有外键 |
| `sys_user_role` | FK-55 / FK-56 | `sys_user.id` / `sys_role.id`（FK-57/58 空号：原 `sys_role_perm` 的两个外键） |
| `sys_approval` | FK-59 / FK-60 | `sys_user.id`（申请人）/ `sys_user.id`（审批人） |
| `sys_param` | FK-61 | `sys_user.id`（最后修改人）。FK-62 空号：原 `sys_param_history.updated_by` |

**两处刻意不使用外键（多态引用）：**

| 位置 | 原因 | 替代机制与风险 |
| --- | --- | --- |
| `sys_op_log.biz_id` / `dq_issue.record_id`（配合 `biz_type` / `target_table`） | 同一列要指向不同表的记录（企业、帖子、规则、参数…），多态引用无法用单一外键表达 | 由写入方保证类型拼写正确 + 巡检 P-06 抽查「`biz_type` 有值但 `biz_id` 在对应表查不到」的比例；风险：目标行被逻辑删除后仍可被引用（可接受，审计场景本就要求保留历史上指向） |
| `dq_rule.target_table` + `condition_expr` | 规则是**配置数据**，其作用对象由字符串指定且有白名单（`CK-44` 只允许四张表），加外键等于把"可配置"变成"编译期固定" | 白名单 CHECK + 执行时参数化解析（§6.2.3）；风险：白名单外的表名会被 CHECK 直接拒绝，不属于"静默出错" |

> **为什么这轮反而"没有非外键例外"了：** 上一版的两条例外（`sys_param_history.param_key`、`forecast_result.dimension_key`）随两张表一起消失。现在剩下的多态引用只有日志类与配置类各一处——它们本来就是"不该有外键"的典型，而不是"为了性能放弃外键"。

### 7.4 触发器与巡检

数据库能表达的用约束，跨行/跨表的用触发器，触发器不便调试的用巡检 + 应用校验。三层都要有，但每层只放它最擅长的。

| 编号 | 类型 | 内容 | 依据 |
| --- | --- | --- | --- |
| TR-01 | `BEFORE DELETE ON case_kp` | 若该案例删除后 `case_kp` 计数为 0，`SIGNAL SQLSTATE '45000'` 阻止删除 | DC-09 |
| P-01 | 巡检（每日） | `mth_demand` 与 `v_post_for_analysis` 重算比对，差异 >0 报警 | BI-03、plan 4.4 |
| P-02 | 巡检（每日） | `job_title.raw_name` 与来源 `job_post.title_name_raw` 不一致的记录数 | 附录 B.3「原样保留」 |
| P-03 | 巡检（每日） | `skill_tag.mapped_to_id` 指向非课程标签、`kp_skill_tag` 指向非课程标签 | BI-10、DC-06 |
| P-04 | 巡检（每日） | 同一 `sys_user` 同时持有 `role_class` 中两类及以上核心角色 | BI-07 |
| P-06 | 巡检（每日） | `sys_op_log.biz_id` / `dq_issue.record_id` 有值但在对应表中查不到的比例（>5% 报警） | §7.3 多态引用 |

> **为什么三员分立不用触发器死守：** 触发器只能看到本次插入的行，看不到"该用户已有的其他角色"，实现要写成子查询 + 多表判断，调试成本高于收益，且异常信息对业务人员不可读。放到应用层（授权保存时校验，返回明确的"违反三员分立"提示）+ 每日巡检兜底，既满足 REQ-34 的"拒绝冲突授权"，也保留了可解释的报错。

---

## 8. 数据字典

### 8.1 枚举定义

**原字典表承载的四组值域（v0.10 起并入 CHECK，`sys_dict`/`sys_dict_item` 已裁撤，见 §12.7 DB-CUT-01）**

| 值域 | 取值 | 用于 | 来源 |
| --- | --- | --- | --- |
| 来源渠道 | 招聘平台公开信息 / 行业资料 / 统计公开数据 / 采购人提供资料 / 模板导入 / 接口接入 / 手工补录 | `job_post.source_channel`、`imp_task.source_channel`、`ent_enterprise.source_channel` | 附录 B.8 |
| 学历 | 不限 / 大专 / 本科 / 硕士 / 博士 / 未标注（`NOT NULL DEFAULT '未标注'`） | `job_post.education` | 附录 B.8、DB-CF-07 |
| 经验 | 不限 / 1 年以下 / 1–3 年 / 3–5 年 / 5 年以上 / 未标注（`NOT NULL DEFAULT '未标注'`） | `job_post.experience` | 附录 B.8、DB-CF-07 |
| 资源类型 | 案例文档 / 数据集 / 代码工程 / 实验指导 | `project_case.resource_type` | 附录 B.8 |

> **「未标注」是学历/经验两列唯一的缺失表达（DB-CF-07，v0.12 裁决）。** 两列均为 `NOT NULL DEFAULT '未标注'`，原文没写、导入为空、解析不出，一律落「未标注」，**不落 `NULL`、不落空串**。
>
> **原先的写法是错的，改掉的理由值得记下来：** v0.11 前此处论证过"保留 `NULL` 可与「未标注」区分开，前者计入缺失率"，听起来更精细，但这个区分在本系统里**没有任何消费方**——§10 的统计口径、MET-01~10、BI-01~12 全部按「已标注集合」算分布，没有一处要求单独报"缺失率"；而代价是实打实的：`WHERE education IS NULL` 与 `WHERE education='未标注'` 会同时存在，写一漏一就让学历分布少一类，且这种漏在结果上表现为"某学历人数偏少"，无法被察觉（BI-11 口径唯一失效）。**为一个无人使用的区分，承担一个静默出错的风险，不划算。** 若将来真要统计缺失率，加一列 `education_raw_state` 比让主列兼职两种含义更干净。

**CHECK 约束维护（封闭枚举，值由 spec 硬定且影响算法分支）**

| 枚举 | 取值 | 用于 | 来源 |
| --- | --- | --- | --- |
| 省份 | 中国大陆 31 个省级行政区 | `ent_enterprise.province` | 附录 B.1、5.1（v0.21 放宽） |
| 赛道 | 软件 / 数据 / 智能 / 云计算 / 其他 | `ent_enterprise.track` | 附录 B.1 |
| 岗位分类 | 软件研发 / 数据与 AI / 测试运维 / 其他（兜底，v0.34） | `std_position.category` | 附录 B.2、MET-06、AS-06 |
| AI 协同判定 | 1 = 是 / 0 = 否 / NULL = 未判定（`CHECK is_ai_related IN (0,1)`，NULL 自动通过） | `std_position.is_ai_related` | 附录 B.2、B.8、D-35 |
| 岗位状态 | 启用 / 停用 | `std_position.status` | 附录 B.2 |
| 岗位来源 | 系统基线 / 人工新建 | `std_position.created_source` | 附录 B.2、D-11 |
| 归一方式 | 系统建议采纳 / 人工指定 | `job_title.normalize_mode` | 附录 B.3 |
| 技能抽取状态 | 已抽取 / 未抽取 / 无可抽取内容 | `job_post.skill_extract_state` | 附录 B.8、BI-09 |
| 标签类型 | 课程技能标签 / 外部技能标签 | `skill_tag.tag_type` | 附录 B.8、D-18 |
| 分类维度 | 技能 / 工具 / 工程能力（**单值，`NOT NULL`**） | `skill_tag.category`（`CK-31`；v0.15 起由多值降为单值，维度表与 `post_skill_tag.dimension` 均已裁撤） | 附录 B.8、BI-05 v2.1、DC-05 |
| 标签创建来源 | 课程维护 / 抽取产生 / 人工新建 | `skill_tag.create_source` | 附录 B.6 |
| 抽取来源 | 系统抽取 / 人工校正 | `post_skill_tag.extract_source` | REQ-16 |
| 人数状态 | 已计算 / 不可计算 | `mth_demand.headcount_state` | 附录 B.5、DC-07 |
| 有效期状态 | 有效期内 / 已过期 / 未判定 | `mth_demand.validity_state` | 附录 B.5、BI-06、OI-07 |
| 课程状态 | 在用 / 停开 / 拟新增 | `course.status` | 附录 B.7 |
| 导入类型 | 模板导入 / 接口接入 / 手工补录 | `imp_task.task_type` | REQ-01/04、D-19 |
| 导入状态 | 待校验 / 校验中 / 校验失败 / 待入库 / 入库中 / 成功 / 失败 | `imp_task.status` | REQ-02、plan 5.1 |
| 行结果 | 成功 / 失败 | `imp_row_result.result` | AC-01 |
| 质量问题类型 | 缺失 / 重复 / 异常 | `dq_issue.issue_type`、`dq_rule.rule_type` | REQ-06 |
| 问题状态 | 待处理 / 处理中 / 已处理 / 已忽略 | `dq_issue.status` | REQ-09 |
| 建议状态（课程） | 待审批 / 已通过 / 已驳回 | `course_update_suggestion.status` | AC-31/32 |
| 报告状态 | 生成中 / 已生成 / 数据不完整 / 失败 | `annual_report.status` | REQ-30、SCN-08 异常场景 |
| 报告格式 | docx / pdf / xlsx（**由三列列名承载，不再有 `format` 列**） | `annual_report.docx_path` / `pdf_path` / `xlsx_path` | REQ-31、§12.7 DB-CUT-05/10 |
| 角色编码 | `SYS_ADMIN` / `AUDITOR` / `MAJOR_LEADER` / `TEACHER` / `DATA_ANALYST`（**v3.22 起 5 值**；`SEC_ADMIN` 随角色撤销删除，`V19` 清行） | `sys_role.code` | spec 4.1、D-02 |
| 角色类别 | 系统管理 / 安全管理 / 审计 / 业务（**「安全管理」保留但 v3.22 起无角色使用**，`CK-71` 四值不变） | `sys_role.role_class` | BI-07 |
| 数据范围 | 全部 / 本校及区域 / 校内明细+校外聚合 / 授权范围 / 日志只读 | `sys_role.data_scope` | spec 4.1 数据范围列 |
| 复核类型 | 角色授权 / 批量删除 / 数据导出 / 报告导出 / 权限回收 | `sys_approval.biz_type` | REQ-35、spec 4.4 |
| 复核状态 | 待复核 / 已通过 / 已驳回 / 已过期 | `sys_approval.status` | REQ-35 |
| 参数类型 | 字符串 / 整数 / 小数 / 布尔 / cron | `sys_param.value_type` | REQ-22、AC-64 |
| 日志事件类型 | 登录 / 登出 / 业务操作 | `sys_op_log.event_type` | REQ-36、v0.10 合表（`CK-81`） |

### 8.2 格式规范

| 项 | 规范 | 示例 |
| --- | --- | --- |
| 统计月份 | `CHAR(7)`，`YYYY-MM`，`CK-21` 用正则 `^[0-9]{4}-(0[1-9]\|1[0-2])$` 校验 | `2026-11` |
| 导入任务号 | `task_no`：`IMP-` + `YYYYMMDD` + 4 位序号 | `IMP-20261124-0007` |
| 知识技能点编码 | `KP-` + 院系/课程缩写 + `NN` | `KP-GE-03` |
| URL 摘要 | `source_url` 的 SHA-256 原始 32 字节（不用 hex，省一半索引空间） | `BINARY(32)` |
| 统一社会信用代码 | 18 位，`CK-06` 校验长度 | `91320100MA1XXXXX2Y` |
| 金额 | 整数，单位「元/月」 | `18000` |
| IP | `VARCHAR(45)`，兼容 IPv6 | `2001:db8::1` |
| 敏感信息 | `jd_text` 入库前脱敏（手机号、邮箱、微信号），原文不留 | — |

### 8.3 「缺失」的逐列语义（**本项目最易出错处，单列一节**）

**为什么按列组织，而不是按语义组织。** v0.10 及以前按「四种语义」分类（未标注 / 不可计算 / 未判定 / 无可抽取内容），读起来清楚，但执行时要连答三问才能落成 DDL：这一列属于哪种语义？该语义在本列用 `NULL` 还是枚举值？还有没有第三态？三问中任何一问答错，同一事实就有两种存法，聚合时必漏一种。v0.11 改为**先钉三条总规则、再逐列给答案**，建表迁移照抄即可，不留判断空间。

三条总规则（与逐列清单冲突时，以清单为准）：

| 规则 | 内容 | 为什么必须这样 |
| --- | --- | --- |
| R1 | 数值列缺失 = `NULL`，**禁止 0 占位** | 0 是合法业务值（人数 0 有意义），与「不知道」混用后不可逆——事后无法区分"真的是 0"与"没填" |
| R2 | 枚举列缺失 = 该枚举的专有值「未标注」，列 `NOT NULL` | 同义两存（`NULL` 与「未标注」）时，`IS NULL` 与 `='未标注'` 给出不同结果，BI-11 当场失效 |
| R3 | 第三态用独立状态列或三态 `TINYINT NULL`，**禁止用 `NULL` 兼职两个含义** | 「未判定」与「不适用」是两件事，合并后无法在界面上给出不同原因 |

**逐列清单**（覆盖 23 张表中业务含义上「可能没有值」的列；`created_at` 一类技术列不在列）：

| # | 列 | 表 | 缺失表达 | 约束 | 禁止 | 聚合 / 查询必须怎么写 | 依据 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | `headcount` | `job_post` | `NULL` | `CK-15`：`headcount IS NULL OR headcount >= 1` | `0`、负数 | 人数汇总须 `WHERE headcount IS NOT NULL` | B.4、DC-07 |
| 2 | `salary_min` / `salary_max` | `job_post` | 两列**同时** `NULL` | `CK-16` + **v0.11 补**：`(salary_min IS NULL) = (salary_max IS NULL)` | 单边非空、用 0 占位 | 薪资分档只统计双列非空的行 | B.4、DC-07 |
| 3 | `education` | `job_post` | 「未标注」（`NOT NULL DEFAULT '未标注'`） | `DICT-02`：值域含「未标注」 | `NULL`、空串 | 分布统计直接 `GROUP BY education`，**不得再写 `IS NULL` 分支** | B.4、B.8、DB-CF-07 |
| 4 | `experience` | `job_post` | 同第 3 行 | `DICT-03`：值域含「未标注」 | `NULL`、空串 | 同上 | B.4、B.8、DB-CF-07 |
| 5 | `source_url` / `url_hash` | `job_post` | `NULL`（仅接口接入、无原始链接时） | `CK-80`（与 `external_no` 至少一个非空）、`UK-06` | 空串 | 去重只用 `url_hash`，不用 URL 字面 | BI-01、BI-02 |
| 6 | `external_no` | `job_post` | `NULL` | `UK-07`、`CK-80` | 空串 | — | BI-01 |
| 7 | `extract_at` | `job_post` | `NULL`（尚未抽完） | — | 用 `collect_time` 顶替 | 「抽过没有」看 `skill_extract_state`，不看本列 | BI-09 |
| 8 | `extract_next_retry_at` | `job_post` | `NULL`（无需补抽） | `IX-05` | 用"很久以前"表示无需补抽 | 补抽谓词为 `IS NOT NULL AND <= now` | plan 5.3 |
| 9 | `skill_extract_state` | `job_post` | 三态**非 NULL**：未抽取 / 已抽取 / 无可抽取内容 | `CK-18` | 把「无可抽取内容」并入「已抽取」 | 未抽取数用 `='未抽取'` | BI-09 |
| 10 | `headcount` + `headcount_state` | `mth_demand` | 人数 `NULL` 且状态 `'不可计算'` | `CK-23` 取值 + **v0.11 补联动**：`(headcount IS NULL) = (headcount_state = '不可计算')` | `headcount = 0` | 展示「不可计算」并说明"全部帖子均未标注" | 附录 B.5、BI-12 |
| 11 | `validity_state` | `mth_demand` | 三态：有效期内 / 已过期 / 未判定 | `CK-25` | 用 `NULL` 表示未判定 | 有效期过滤用 `='有效期内'` | BI-06、OI-07 |
| 12 | `is_ai_related` | `std_position` | `NULL` = 未判定（1 / 0 / NULL） | `CK-08` | `NOT NULL DEFAULT 0` | MET-03 分子 `= 1`、分母 `IS NOT NULL` | D-35、DB-CF-06 |
| 13 | `is_internal` | `ent_enterprise` | `NULL` = 未判定（1 / 0 / NULL） | `CK-04` | `NOT NULL DEFAULT 0` | 教师数据边界判定：`= 1` 视为校内企业、`IS NULL` 按「未判定」处理并提示补齐（BI-08）。原同行的 `is_target` 已随 MET-05 裁撤（v0.15，`CK-03` 空号） | BI-08、DB-TBD-03 |
| 14 | `std_position_id` | `job_title` | `NULL` = 待归一 | `FK-03` 可空 | `0`、占位岗位 | 排行与月度需求须 `IS NOT NULL` | BI-04、DC-04 |
| 15 | `mapped_to_id` | `skill_tag` | `NULL` = 未映射 | `FK-10`、`CK-27` | 自引用 | 覆盖率分子只算 `IS NOT NULL` | BI-10、DC-06 |
| 16 | `param_value` | `sys_param` | `NULL` + `is_confirmed = 0` | — | 填建议值冒充已确认 | 读取前先判 `is_confirmed` | BI-12、OI-11 |
| 17 | `track` | `ent_enterprise` | `NULL` = 未判定（五值 / NULL，v0.17 补） | `CK-02` | `NOT NULL DEFAULT '其他'`（把未知判成「其他」） | 目标企业占比：分子 `track IN ('软件','数据','智能','云计算')`、分母 `track IS NOT NULL`，未判定家数单列 | REQ-41、AC-48、BI-12 |

> 各类缺失**不能互相替代**：把「不可计算」写成 0 会让平均数偏低；把「未判定」写成 0（不在有效期）会让趋势漏数据；把「未抽取」写成"无技能"会让技能热度系统性偏低且无人察觉。这一节的存在就是为了一次性把每列的缺失语义钉死，避免开发阶段各处"随手用 NULL 或 0 顶一下"。

**本节的裁决状态：17 列全部已定，无待裁决项**（DB-TBD-05 已于 v0.12 裁决，见 §12.2 DB-CF-07；第 17 行 `track` 于 v0.17 补入，不涉新裁决——它沿用第 12/13 行「NULL = 未判定」的既有写法）。第 3/4 行的结论是「枚举『未标注』+ `NOT NULL DEFAULT '未标注'`」，即 R2 在枚举列上的直接应用——**它不是特例，而是规则本身**。

| 备选走法（已否决） | 当时看到的好处 | 否决理由 |
| --- | --- | --- |
| 保留可空 `NULL`，让「未标注」与「缺失」并存 | 能区分"这一列没采到"与"采到但原文就写未标注" | 这个区分在本系统**没有任何消费方**（§10、MET-01~10、BI-01~12 全部按已标注集合算分布，无一处单列缺失率），代价却是 `IS NULL` 与 `='未标注'` 两种写法长期并存、写漏一处即让分布少一类且静默不可察 |

> **本节是建表迁移的唯一输入。** 1.3.1 与 V3~V4 各段照抄本节；**DDL 中不得出现本节之外的默认值**，也不得对已定的 17 列自行改判。1.3.0 的职责因此从"裁决"退化为"核对与签署"：确认 §6.2 的「空 / 默认」两列与本节逐行一致，若不一致以本节为准并回改 §6.2。

**核对与签署记录（tasks 1.3.0，2026-11-27 执行）**

逐列比对 §8.3 的 **17 行**与 §6.2 各表「空 / 默认」两列，结论如下（v0.15 去掉 `is_target`、v0.17 补入 `track`，现为 17 行）：

| 核对项 | 结果 |
| --- | --- |
| 17 列在 §6.2 是否都能查到对应字段 | **全部命中**（`job_post` 9 列、`mth_demand` 2 列、`ent_enterprise` 2 列〔`is_internal`/`track`〕、`std_position` 1 列、`job_title` 1 列、`skill_tag` 1 列、`sys_param` 1 列） |
| 「空 / 默认」两列是否与本节一致 | **v0.19 复核发现 1 处不一致，已回改 §6.2**：`ent_enterprise.track` 原写「否 / —」（不可空），与本节第 17 行「`NULL` = 未判定」直接冲突——同一行的说明本就写着「NULL = 未判定」，且同表 `is_internal` 用的是「是 / NULL」。已改为「是 / NULL」。第 3/4 行 `education` / `experience` 为 `否` / `'未标注'`，与 DB-CF-07 相符。**教训**：首轮核对按残留的「15 行」执行，正好漏掉最后补入的 `track`（第 17 行）与其前一行，导致矛盾未被发现却签了「一致」；行数计量错误会让核对动作本身失效，故 v0.19 一并订正全部计数 |
| 约束列是否覆盖本节要求 | **发现 2 处缺口，已回改 §6.2**：① 第 2 行 `salary_min/max` 的双列同时为空联动，原 §6.2 只写 `CK-16`；② 第 10 行 `mth_demand.headcount` 与 `headcount_state` 的联动，原 §6.2 只写 `CK-22`。两处均按本节回改为显式联动表达式 |
| §8.3 是否还有「待裁决」 | **无**。DB-TBD-05 已于 v0.12 裁决（§12.1、§12.2 DB-CF-07） |

**签署结论：本节可作为 `V1`/`V3`/`V4` 全部建表迁移的唯一输入，1.3.1 门禁解除。** 后续若发现某列语义需改，必须先改本节并升版本，不得在 DDL 里就地偏离。

### 8.4 字段级说明的归属

§6.2 已逐表给出字段的类型、可空性、默认值、约束编号与业务说明；本节的职责是**补充那些不属于某一列、而属于一组列或一个取值的语义**（枚举、格式、缺失语义、口径）。二者不重复：字段的"是什么"看 §6.2，"取什么值、怎么算、缺了怎么表达"看 §8。

---

## 9. 非功能需求（数据库侧）

> 目标值来自 spec 第 9 章（NFR-07~10 为**建议目标值，未经采购人书面确认**，确认前不作验收唯一依据）。

| 编号 | 类别 | 目标 | 数据库侧落地 |
| --- | --- | --- | --- |
| NFR-DB-01 | 容量 | 发布帖 ≥100 万（年增 20 万，跨度 5 年）；企业 ≥5 万；标准岗位 ≥500；技能标签 ≥2000 | 按 5 年 200 万帖估算，`job_post` 主表 + 索引约 1.5–2 GB；`post_skill_tag` 按"每帖 8 个标签"估算约 1600 万行（**本设计最大的表**，也是 MET-02/07/D-31 的热路径） |
| NFR-DB-02 | 性能 | 常规页面 P95 ≤3s；统计看板 P95 ≤5s；1 万条导入 ≤5 分钟 | 看板走 `mth_demand` 聚合（不扫帖子）；导入按 JDBC batch 500 行/批 + 单事务（plan 5.1）；`post_skill_tag` 双向索引支撑共现查询 |
| NFR-DB-03 | 并发 | ≥100 在线，其中 ≥20 并发统计查询 | 统计查询限时间窗（前端强制选范围，plan 8.1）；结果缓存由 Redis 承担（TTL 10 分钟），数据库不做会话态 |
| NFR-DB-04 | 安全 | 三员分立、双人复核、传输加密、日志 ≥6 个月 | `sys_role.role_class` + `sys_approval` + `sys_op_log`；应用账号无 `DELETE`、`sys_op_log` 仅 `INSERT/SELECT`（V2 授权）；密码 BCrypt（60 位） |
| NFR-DB-05 | 恢复 | 每日全备、RPO ≤24h、RTO ≤4h | 备份责任在运维，本节只声明数据库侧前置条件：**必须能单库全量导出并独立恢复**，故不使用跨库特性、不依赖外部表 |
| NFR-DB-06 | 兼容 | MySQL 8.0（本机镜像 `mysql:8.0`） | 不使用 8.0.30+ 才支持的语法以外的特性；`CHECK` 需 8.0.16+（已满足）；不使用已弃用的 `utf8` 别名 |

---

## 10. 数据生命周期管理

| 对象 | 保留策略 | 归档 / 清理 | 依据 |
| --- | --- | --- | --- |
| `job_post` | 长期保留（≥5 年，覆盖 NFR-08 的历史跨度） | 超过 5 年且已过期：先由 `ti_migrator` 导出归档文件（`SELECT … INTO OUTFILE` / 逻辑备份），再分批物理删除；**按年、按批（每批 ≤1 万行）执行**，不用单条大事务。历史快照表已裁撤（DB-CUT-08），归档件是唯一的长期历史载体 | BI-06「过期可查」、NFR-08 |
| `post_skill_tag` | 随 `job_post` 级联归档 | 归档主表前先归档关联 | REQ-17 可回溯 |
| `mth_demand` | 全部保留（派生聚合，可随时重算） | 不清理；重算即刷新 | plan 4.4 |
| `annual_report`（含三格式文件引用） | 永久保留（年度归档） | 不清理；文件存储侧同步 | REQ-32 |
| `dq_issue`（含前后对照） | 保留 ≥3 年 | 超期归档到离线表；与 `sys_op_log` 的关联在归档件里一并导出 | REQ-07/09 |
| `sys_op_log`（含登录事件） | 保留 ≥6 个月（法定最低） | 建议保留 12 个月后归档；清理由 `ti_migrator` 按月分批 | NFR-10 |
| `imp_row_result` | 随任务保留 1 年 | 超期归档；任务主记录保留 | REQ-02 |

**逻辑删除与唯一键（DBD-04）：** 需要删除能力且带业务唯一键的表，唯一索引形如 `(业务键, is_deleted)`。代价是**同一业务键最多只允许一条已删记录**——第二次删除同键记录前，须由 `ti_migrator` 先把旧删除行物理清走。这个限制是有意的：它让"反复删了重建"留下痕迹，而不是悄悄堆积一堆同名残行。

**备份与恢复的需求边界（不展开方案）：** spec NFR-05 要求每日全量备份、本地保留 ≥30 天、每学期至少 1 次恢复演练。数据库侧只负责"可被完整导出与独立恢复"，具体备份脚本、保留轮转、演练流程属运维实施范围（本文件不涉及，见 prompt 阶段边界）。

---

## 11. 外部依赖与集成

| 依赖 | 交互的数据 | 一致性要求 | 失败处理（数据库侧） |
| --- | --- | --- | --- |
| 文件存储（导入原始件、报告、案例资源） | `imp_task.storage_path`、`project_case.storage_path`、`annual_report.docx_path/pdf_path/xlsx_path` | **只存路径，不存二进制**；文件与行不可分离：先落文件再插行，行插入失败则文件成为孤儿（按 `storage_path` 反查清理）。`resource_file` 已裁撤（DB-CUT-10），路径下沉到各业务表，**代价是同一文件被多处引用时会重复登记**——本期文件都挂在单一业务对象下，不存在共享 | 文件服务不可用 → 导入任务失败并保留原因，不产生半截行 |
| 大模型抽取服务 | `post_skill_tag` 写入、`job_post.skill_extract_state` 回写 | 抽取失败时 `skill_extract_state='未抽取'` 且**不写任何标签行**（不写空标签，BI-09）；回写走 collection 内部接口（plan 6.2 E-02），analysis 不直写 `job_post`；待抽取的帖子由 analysis 定时任务经 `v_post_pending_extract` 读（§6.4），**不授 `job_post` 表权限** | 失败计数与 `extract_next_retry_at` 由回写接口置值（非自增）；5 次后停摆等人工 |
| 外部数据源（模板/接口） | `imp_task` + `job_post` | 受理方式按 spec AC-01/AC-02：**行级受理、逐行结果**（非整批原子）；仅结构/格式错误整批拒绝（§12.2 DB-CF-04） | 接口中断 → `imp_task.status='失败'` + `error_summary`，不产生半截数据 |
| 课程技能标签基线（OI-13） | `skill_tag`（`tag_type='课程技能标签'`） | 基线未提供时，紧缺显示「不可计算」，不输出空列表冒充「无缺口」 | 见 spec SCN-04 异常场景 |
| Elasticsearch（检索副本） | `job_post` / `ent_enterprise` / `std_position` 的检索字段 | **MySQL 是唯一权威源**，ES 只读副本，不参与统计（DV-02）；两者不一致时以 MySQL 为准 | ES 不可用 → 列表查询退化为 MySQL 全文/LIKE，功能可用但排序能力下降 |
| Redis（缓存） | 看板指标缓存 | 可全量重建，不作任何权威存储；缓存键含口径版本，`MetricCatalog` 的口径版本常量变更即失效 | 缓存丢失 → 直接查库，无数据损失 |

---

## 12. 风险、假设与待确认项

### 12.1 待确认项

| 编号 | 事项 | 影响 | 当前处理 |
| --- | --- | --- | --- |
| DB-TBD-01 | 发布帖与企业职位是否严格 1:1（REL-03） | 若同帖可含多职位，`job_post.job_title_id` 需改为关联表 | 按 1:N 设计（一帖一职位），改造成本可控；登记 DBCR-01 |
| DB-TBD-02 | 紧缺与关联分析是否需要结果快照表 | 若要求"历史时点的紧缺数可复核"，需增 `shortage_snapshot` / `cooccur_snapshot` | 本期不建（DBD-05）：二者都能由 `post_skill_tag` + `skill_tag` 实时重算，落库只会制造第二个口径 |
| DB-TBD-03 | 「校内企业」的判定依据 | BI-08 教师数据边界的落地方式 | 暂用 `ent_enterprise.is_internal`（归纳自 plan 7.3），登记 DBCR-03 |
| DB-TBD-04 | 区域维度口径：区域统计按「帖子工作城市」还是「企业所在市」 | MET-08 各城市岗位数、MET-04 覆盖城市数可能出现两套数 | 区域岗位数按 `job_post.work_city`（帖子级，更贴近真实工作地）；企业覆盖城市数按 `ent_enterprise.city`（企业级）。两者口径不同，须在界面注明；待评审确认 |
| DB-TBD-05 | `job_post.education` / `experience` 的缺失表达：用枚举「未标注」+ `NOT NULL`，还是保留可空 `NULL` | 全库唯一「`NULL` 与枚举值都能表达同一件事」之处。两种并存会让 `IS NULL` 与 `='未标注'` 各写一半，学历/经验分布统计必漏一类 | **已裁决（v0.12，2026-11-27）：走 A——枚举「未标注」+ `NOT NULL DEFAULT '未标注'`**。理由与代价见 §8.3，冲突登记见 §12.2 DB-CF-07。**1.3.1 已解除门禁** |

### 12.2 冲突登记

| 编号 | 冲突 | 双方说法 | 裁决 / 处理 |
| --- | --- | --- | --- |
| DB-CF-01 | `job_post` 分区 vs 唯一约束/外键 | plan 4.3（v0.9 前的表述）/ tasks 1.3.1（v1.2 前）要求年度 RANGE 分区；MySQL 8.0 要求分区表唯一键含分区列且不支持外键 | **已裁决（DBD-01）：不分区**。唯一约束与去重正确性优先于归档便利 |
| DB-CF-02 | 「标识」的类型 | 附录 B.0：文本、系统内唯一；plan 4.2：`id BIGINT` | **已裁决（DBD-02）：BIGINT**。B.0 已声明不定义物理实现 |
| DB-CF-03 | 「是否在有效期内」能否用布尔 | 附录 B.5 同一行既写「布尔」又写「有效期未定义时全为未判定」 | 采用三态列 `validity_state`（布尔无法承载第三态）；**需回补 spec 措辞**（DBCR-04） |
| DB-CF-04 | 导入失败是否整批拒绝 | spec AC-01/AC-02：逐行给出结果，缺出处的 3 行拒收、其余 17 行入库；plan 5.1：任一行不合规则整批拒绝 | **以 spec 为准**（优先级链）：行级受理 + 逐行结果；仅**结构/格式**错误整批拒绝（与 SCN-01 异常场景「模板格式不符」一致）。**已回改**（plan v0.10 5.1、tasks v1.3 的 3.1.7/3.1.8），`imp_row_result` 的建表依据随之成立 |
| DB-CF-05 | 紧缺/关联分析是否落库 | plan 4.4：分析结果（预测、紧缺、关联）落库；DC-08：派生指标不落库 | **已裁决（DBD-05）**：紧缺与关联**实时计算**（可由 `post_skill_tag` + `skill_tag` 完全重算，落库即第二个口径）。原裁决里的「预测结果落库」部分已随 SCN-05 裁撤而失效（v0.15，DB-CUT-12），不再有落库对象 |
| DB-CF-06 | 「是否 AI 协同类」能否用 NOT NULL 布尔 | 本文档原写 `is_ai_related TINYINT(1) NOT NULL DEFAULT 0`；附录 B.2 原写「布尔 / 必填」 | **已裁决：三态**（`TINYINT(1) NULL`，1=是 / 0=否 / NULL=未判定）。原写法的实际效果是「未判定一律落 0」，把未知伪装成「否」，违反 DC-07，也压低 MET-03 占比。**已回补 spec v1.8**（B.2 改枚举、B.8 补行、D-35），跨文档闭环，无 DBCR 待办 |
| DB-CF-07 | `job_post.education` / `experience` 用「未标注」枚举还是可空 `NULL` | 本文档 v0.11 前写作**可空**（`是` / 默认 `NULL`）。**spec 原文自身矛盾**：B.0「缺失一律用『未标注』表达，不得用 0、空串、默认值代替」与 DC-07「禁止用 0 或空值填充」要求非空，而 B.4 的**「必填」列**（第三列，非「空」列）把这两列标为「否」= 可空 | **已裁决（v0.12，2026-11-27）：`NOT NULL DEFAULT '未标注'`；spec 已于 v1.9 同步回改**（B.4 两列必填由「否」改「是」、B.0 与 DC-07 按类型分治）。`DICT-02`/`DICT-03` 的 CHECK 值域必须含「未标注」。**注：v0.12 本条原写「以 spec 为准、spec 无需回改」，是建立在误读 B.4 表头（把「必填」读成「空」）之上的错误结论，v0.13 已更正** |
| DB-CF-08 | 附录 B.4 把 `headcount` / `salary_*` 的「必填」列标为「否」，同时要求「缺失记『未标注』」——数值列装不下字符串枚举 | 若按「缺失记未标注」要求非空，导入缺人数的帖子只能填 0，直接违反 DC-07「不得填 0」。**这是 spec 内部张力，本文档 v0.12 曾误判为"B.4 标了否=不可空"** | **处理：数值列落 `NULL`**（§8.3 第 1/2 行），「未标注」语义由 `NULL` 承担；枚举列才用枚举值「未标注」（DB-CF-07）。**spec v1.9 已把 B.4 这两行的说明改为「缺失记空值」并在 B.0 写明"数值列不得改记『未标注』"**，DBCR-06 闭环 |

### 12.3 对上游文档的偏差（需评审确认并回改）

| 编号 | 偏差 | 涉及文档 | 建议处理 |
| --- | --- | --- | --- |
| DB-DV-01 | `job_post` **不做**年度 RANGE 分区 | plan 4.3（v0.9 前）、tasks 1.3.1（v1.2 前；现拆为 1.3.1/1.3.6~1.3.8） | 回改两处描述；归档改「逻辑删除 + 分批物理清理」。若日后确需分区，须先放弃唯一约束或改为"归档表分区"，属结构性变更 |
| DB-DV-02 | 岗位/企业维度索引落在 `job_title`，`job_post` 不冗余 `std_position_id` / `enterprise_id` | plan 4.3 | 回改 plan 4.3 索引表；理由见 §6.3 取舍说明 |
| DB-DV-03 | plan 4.3 的「部分索引」改为普通索引 | plan 4.3 | MySQL 无部分索引；`IS NULL` 走 range，效果等价 |
| DB-DV-04 | 支撑表数量 **15 张**（v0.10 由 39 → 31，v0.15 由 31 → 15，见 §12.7） | tasks 1.3.1（v1.2 前；现为 1.3.1 + 1.3.6 + 1.3.7 + 1.3.11/1.3.12） | **已两次回改（tasks v2.9、v4.0）**。15 张中 6 张是 spec 明确要求的多对多/逐行追溯能力（`post_skill_tag`、`kp_skill_tag`、`case_kp`、`imp_task`/`imp_row_result`、`dq_issue`），其余源自 plan 4.1/5.x、7.2 已承诺的权限、参数机制 |
| DB-DV-05 | **补抽队列没有独立表**：重试状态落在 `job_post.extract_retry_count` / `extract_next_retry_at` 两列上（`ix_post_extract` 即为此建），不存在 `extract_retry_queue` / `skill_extract_retry` 表 | plan 5.3（v0.18 前）、tasks 3.4.4（v2.5 前） | **已回改（plan v0.18、tasks v2.5）**。不另建表的理由：那张表的**行主体是 collection 的帖子、写入方却是 analysis**，独立成表必然两个服务写同一张支撑表，违反 DP-04「一张表只归一个服务写」；放在 `job_post` 上则天然满足「拥有方写、需求方读视图」 |
| DB-DV-07 | **`skill_tag` 增 `category` 单值列**，`skill_tag_dimension` 表与 `post_skill_tag.dimension` 列一并取消；`imp_task` / `project_case` / `annual_report` 的文件引用改为路径列，`resource_file` 取消 | `plan.md` 4.2（表清单）、`tasks.md` 1.3.1/1.3.11/1.3.12（建表任务） | **已回改（plan v0.24、tasks v4.0）**。依据是 spec **v2.1**：BI-05 改为「归属且仅归属一个分类维度」、B.6「分类维度」由多选改单选、DC-05 改单值——一个 1:1 的属性用关联表承载，等于让同一个词存在多行，与「一词一条」直接冲突 |
| DB-DV-06 | **建表改为分 4 段**（`V1`→`V2`→`V3`→`V4`），`V1` 只建 **17 张**，附录 B 的 9 个实体拆成 **6 + 3** | plan 4.5「`V1` 一次建全附录 B 的 9 个实体表与支撑表」（v0.21 前）、tasks 1.3.1（v2.9 前要求一次建完） | **已两次回改**：v0.11 先改 5 段 / `V1` 24 张，v0.15 因表数收敛到 24 张再压回 4 段 / `V1` **17 张**（`mth_demand` 前移进 `V1`，教学侧 5 张 + 课程更新建议归 `V3`，`annual_report` 归 `V4`）。理由见 §12.8：按里程碑切，避免 M0 锁死 M3/M4 尚未验证的结构；跨段外键全部指向 `V1` 的表，后续段无需回头 `ALTER` |

> **回改状态（2026-11-24，已完成）：** DB-DV-01~04 已全部落到下游文档——`plan.md` **v0.9** 重写 4.3（取消分区、调整索引、部分索引改普通索引、补 `url_hash` 载体）并同步 8.1 的 NFR-08 对应行；`tasks.md` **v1.2** 改写 1.3.1（39 张支撑表、不分区、三处结构要点）、1.3.2（`metric_catalog`/`sys_param`）、1.3.3（`ti_analysis` 的 DML 清单与视图列）。业务口径侧的 DB-CF-04 亦已闭环：`plan.md` **v0.10** 将 5.1 改为「行级受理 + 仅格式级整批拒绝」，`tasks.md` **v1.3** 同步 3.1.7（分批事务、冲突行降级重试）与 3.1.8（逐行落 `imp_row_result`）。**本文档与两份下游文档之间已无未处理的偏差。** 其后 `tasks.md` **v2.0** 把 1.3.1 拆为 1.3.1/1.3.6/1.3.7/1.3.8（九实体 → 组 A → 组 B → 索引外键）、1.3.3 拆为 1.3.9（账号授权）/1.3.10（只读视图），编号保留、仅拆粒度，本文引用已随之对齐；`plan.md` **v0.14** 新增 2.6 工程目录结构，把迁移脚本的落点定为 `ti-collection/src/main/resources/db/migration/`（结构约束 S-04），本文 §4.1 已引用。**DB-DV-05 已于 2026-11-26 闭环**：`plan.md` v0.18 重写 5.3 的「队列」行（明确不另建队列表），`tasks.md` v2.5 改写 3.4.4（重试状态经回写接口落 `job_post` 两列，不直写表）。

> **2026-11-27 追加（v0.10）：** 按人类评审意见「不要过度脑补需求」，本文自查出 8 处无 REQ/AC 依据或可归一化消除的结构，已裁撤（§12.7），表数 48 → 40，随之产生 **DB-DV-04 的第二次回改**（39 → 31）与 `tasks.md` **v2.9**、`plan.md` **v0.21** 的联动修改。

### 12.4 需回补 `spec.md` 的 CR 清单

> 按 spec 14.3，**改一处必须同步改另一处**。以下六项均需 spec 走 CR 后转为正式依据：其中五项是"附录 B 未定义、但实现必需"的结构；**DBCR-06 已于 spec v1.9 闭环**（B.4 两列必填改为「是」、两列说明改为「缺失记空值」，B.0 与 DC-07 按类型分治），不再是待办。**未完成 CR 的前五项只作为实现细节，不构成对外承诺。**

| 编号 | 需补的内容 | 对应本篇 | 若不补的后果 |
| --- | --- | --- | --- |
| DBCR-01 | 附录 B.3/B.4 增设「发布帖 → 企业职位」关联字段 | REL-03、`job_post.job_title_id` | 归一结果无法回溯到帖子，AC-06「确认后才参与排行」不可验 |
| DBCR-02 | 附录 B 增设「发布帖-技能关联」实体（标签、维度、出现次数、原文片段） | ENTITY-11、`post_skill_tag` | MET-02 频次、MET-07 热度、D-31 共现、AC-26 下钻全部无数据来源 |
| DBCR-03 | 附录 B.1 增设「是否校内企业」字段 | `ent_enterprise.is_internal` | BI-08 教师数据边界无法落地（plan 7.3 已在用该字段） |
| DBCR-04 | 修改附录 B.5「是否在有效期内」的措辞：布尔 → 三态（有效期内 / 已过期 / 未判定） | `mth_demand.validity_state` | 布尔列装不下「未判定」，OI-07 未定期间只能填假值，违反 DC-07 |
| ~~DBCR-05~~ | ~~附录 B 增设「目标企业清单」实体~~ | ~~ENTITY-18、`target_enterprise`~~ | **已作废（v0.15）**：MET-05 与 REQ-41 已从 spec v2.0 删除（DB-CUT-11），分母不存在则该项不再需要回补 |
| ~~DBCR-06~~ | ~~附录 B.4 的「必填 / 缺失」需按类型区分~~ | §8.3 第 1~4 行、`job_post.headcount` / `salary_*` | **已闭环（spec v1.9，2026-11-27）**：B.4 学历/经验必填改「是」，人数/薪资说明改「缺失记空值」；B.0 与 DC-07 同步按类型分治 |

### 12.5 假设

| 编号 | 假设 | 若不成立的影响 |
| --- | --- | --- |
| DB-AS-01 | 单表规模不超过 NFR-08 的量级（5 年 200 万帖） | 超出后需重新评估索引与归档策略（DB-DV-01 的分区缺口会真正暴露） |
| DB-AS-02 | 名称归一化（NFKC + 大小写折叠 + 去空白）由应用层统一实现，写入 `*_norm` | 若各服务各写一套，`*_norm` 会不一致，唯一索引形同虚设，BI-05 失效 |
| DB-AS-03 | 业务写入均为单库单事务，不跨服务事务 | 若出现跨服务事务需求，需引入补偿，本设计的"约束即保证"前提被削弱 |
| DB-AS-04 | 折算人数、薪资溢价等派生值全部在 analysis 计算 | 若其他服务自行聚合，将违反 BI-11（plan 3.2 边界规则已禁止） |

### 12.6 风险

| 编号 | 风险 | 影响 | 缓解 |
| --- | --- | --- | --- |
| DB-R-01 | `post_skill_tag` 成为最大表（约 1600 万行），共现查询可能超 5s | MET-02/07、D-31 不可用 | 双向索引 + 查询限定时间窗与 Top N；必要时对共现结果做 10 分钟缓存 |
| DB-R-02 | 逻辑删除 + 唯一键导致"同键最多一条删除行" | 反复删除重建会撞唯一键 | 删除时**腾出业务键**（课程把 `name` 改成「原名（已删除#id）」，v0.31 已实现）——这样不需要人归档；`enterprise` / `job_title` / `skill_tag` 仍是老状态，第二次同名删除会撞键，须先按 `ti_migrator` 归档旧行并写进运维手册；错误信息直指唯一键名，可自查 |
| DB-R-03 | 三员分立靠应用层 + 巡检 | 若授权接口有漏洞，可能产生越权账号 | 巡检 P-04 每日比对；`sys_approval` 强制双人；审计日志不可改 |
| DB-R-04 | `condition_expr` 若被实现成 SQL 拼接 | 清洗规则变成注入入口 | §8.1/§6.2.3 明确只允许受控 DSL；评审必查该项 |
| DB-R-05 | 名称归一依赖应用层 | 归一算法变更后历史 `*_norm` 与新值不一致 | 归一算法版本化，变更时批量重算 `*_norm` 并登记 |
| DB-R-06 | `job_title.raw_name`「入库后不可改写」只有应用层与评审把关，DB 无列级防更新能力 | 若被误更新，归一错误的追溯依据丢失 | 巡检 P-02 每日比对原文；更新走专用接口而非通用保存接口 |

### 12.7 表数收敛登记（两轮：v0.10 与 v0.15）

**判据两次相同。** 不是表数量的绝对值，而是宪法第 4 条「极简原则」与本文 DP-06「不为假想需求建表」的可操作化问法：

1. **反证法**——删掉这张表，有没有一条 AC / MET 会变成**不可验证**？会 → 保留（属结构必需，即使来源标着"归纳"）。
2. **来源法**——它的来源是不是落在了 `spec.md` 明确排除的范围（附录 C.3「非业务要求」）或本文自己的建模约定（§6.0「封闭枚举加 CHECK」）？是 → 裁撤。
3. **归一化法**——它是不是把一个**基数恒定或 1:1 的对象**拆成了表（≤3 行、格式封闭、属性唯一）？是 → 降为列或常量。

#### 12.7.1 第一轮（v0.10，48 → 40）：8 处

按上述判据裁撤 7 张、合并 1 张。**这 8 条都不满足判据 1**：删掉后原 REQ/AC 仍可验证，只是实现方式从"查表"改为"常量/列/CHECK"。

| 编号 | 原对象 | 表数 | 原来源（问题所在） | 替代方案 | 裁撤后谁仍可验证 |
| --- | --- | --- | --- | --- | --- |
| DB-CUT-01 | `sys_dict` + `sys_dict_item` | −2 | tasks 1.3.2「种子字典」。**spec 全文的「数据字典」只指附录 B 文档**，无字典管理需求；且附录 B.8 枚举全部封闭，与 §6.0「封闭枚举加 CHECK」自相矛盾 | 值域改 `CHECK`；前端下拉选项由 `ti-common` 枚举常量类生成 | REQ-01 来源渠道、B.8 全部枚举仍受约束 |
| DB-CUT-02 | `imp_field_map` | −1 | plan 4.2/6.2。**spec 附录 C.3 原文：字段映射「属 SCN-01 的实现方式，非业务要求」**，本文却为它建了表 | 模板列集合固定，映射写在解析器常量里 | AC-01/AC-02（逐行成败）、AC-09（缺字段）均不受影响 |
| DB-CUT-03 | `ent_alias` + `std_position_alias` | −2 | plan 5.2「归一建议可解释」。**spec 全文「别名」零命中**；原始职位名本就存在 `job_title.raw_name`（B.3，且不可改写） | 建议依据写成 `job_title.suggestion_reason` 文本（含相似度与命中项） | AC-06 仍可验：建议 → 人工确认 → 才参与排行 |
| DB-CUT-04 | `metric_catalog` | −1 | BI-11 + plan 5.4。**BI-11 是不变量（口径唯一），不是数据需求**；且 `annual_report.snapshot_meta`（`CK-66`）已存口径版本，同一事实两处存 | 口径与版本号落 `MetricCatalog` 常量类；报告留痕走 `snapshot_meta` | REQ-32「报告可追溯当时口径」、AC-56「两处数值一致」仍可验 |
| DB-CUT-05 | `report_file` | −1 | REQ-31 三格式。格式是封闭枚举、一份报告 ≤3 行、无增长可能，属把恒定基数对象拆表 | `annual_report` 增三个文件列（v0.15 起为 `docx_path` / `pdf_path` / `xlsx_path`） | AC-37/38/39（三格式内容一致）更强：列单值天然保证"一份" |
| DB-CUT-06 | `sys_login_log` | −1（合并） | REQ-36 原文只说「登录与操作日志」，未要求分表；原分表理由（查询路径、保留策略不同）在两者入口都是"按人/按时间"、保留期同为 NFR-10 时不成立 | 并入 `sys_op_log`，加 `event_type`（`CK-81`）；登录行 `biz_type IS NULL` 不进 `ix_oplog_biz` | AC-43（日志可查可导出）不变 |

**第一轮净变化：48 − 7（裁撤）− 1（合并）= 40 张**（9 业务实体 + 31 支撑/关联）。

#### 12.7.2 第二轮（v0.15，40 → 24）：9 处

**触发。** 人类评审第二条意见：「这是个课程项目，40 张表有点过于多了，先简化任务，再重新设计表，控制在 20~30 左右，不要脑补过多没有的业务，只做最简单的。」据此先由 **spec v2.0** 删掉两个整场景（SCN-05 预测与紧缺、SCN-07 年度调整建议）与 REQ-41，再从 **plan v0.24 / tasks v4.0** 收窄，本节只记录表结构侧的连带结果。

**方法上的一处区别：** 第一轮是"逐表找无依据者"，第二轮是"**先砍需求，再砍表**"——9 条 REQ 与 14 条 AC 从 spec 正文删除后，依赖它们的表失去存在前提，属于连带消失而非独立裁决。这也是为什么本轮没有一张表是"来源标着归纳但删了也没事"：它们都是被上游删掉的。

| 编号 | 原对象 | 表数 | 消失原因 | 替代方案 | 裁撤后谁仍可验证 |
| --- | --- | --- | --- | --- | --- |
| DB-CUT-08 | `job_post_history` | −1 | **BI-02 改为「一帖一记录、重复采集覆盖」**（spec v2.0）。主表只留一行，快照表失去存在理由 | 覆盖动作靠 `job_post.snapshot_version` 自增 + `sys_op_log`（`biz_type=job_post`）留痕。**代价：丢失字段级历史追溯**——课程项目接受 | AC-08「同一帖采集 5 次 → 1 条记录、统计只计一次」仍可验，且比原设计更强 |
| DB-CUT-09 | `skill_tag_dimension` | −1 | **BI-05 改为「维度单值」**（spec v2.1）。标签与维度是 1:1，属判据 3 的「恒定基数对象拆表」 | `skill_tag.category` 单列（`CK-31`）；值域 技能 / 工具 / 工程能力 | AC-18「三类可区分」由 `category` 直接满足；AC-20 期望值随之改为「只能取其一」（spec v2.1） |
| DB-CUT-10 | `resource_file` | −1 | spec 附录 B.7 只写「资源文件」一个词，未定义独立实体；本期没有"一处文件被多对象引用"的场景 | 元信息下沉为列：`project_case.file_name/storage_path/content_type/size_bytes`、`annual_report.*_path`、`imp_task.file_name/storage_path` | AC-30「可下载」仍可验（`storage_path` 非空 + `size_bytes>0`）；REQ-31 三格式改判路径非空 |
| DB-CUT-11 | `target_enterprise` | −1 | **MET-05 覆盖率与 REQ-41 已删**（spec v2.0）。该表唯一职责是提供覆盖率分母 | 无（指标不存在则分母无意义）；`ent_enterprise.is_target` 一并删除（`CK-03` 空号） | 无待验项；原 OI-12 关闭、DBCR-05 作废 |
| DB-CUT-12 | `forecast_batch` / `forecast_result` / `model_version` / `model_eval` | −4 | **整场景 SCN-05 裁撤**，REQ-18~22 与 AC-23~28/62~64 一并删除 | 分析侧本期只做**统计**（`mth_demand` 聚合 + 指标计算），不落任何预测结果。**不保留"简化版预测"**：没有多期评估与版本管理的预测只是把历史增长率外推一格，信息量不多于趋势图，却多维护一套口径 | MET-01~04、06~10 共 9 项指标全部保留（它们都属统计而非预测） |
| DB-CUT-13 | `adj_package` / `adj_suggestion` / `adj_case` | −3 | **v0.15：SCN-07 的「建议流」裁撤**，REQ-27~29 与 AC-33~36 当时一并删除（v2.3 恢复了 REQ-27 与 AC-33~35 的**分析**口径，但仍不建表，见末栏） | 课程层面的调整能力由 `course_update_suggestion` 承载（REQ-25/26，同为「提出—审批」结构但对象是课程而非专业）。**v0.18 复核：spec v2.3 恢复 SCN-07 的分析能力（REQ-27）后，本裁撤仍维持**——恢复的是不落库的缺口结论，不是建议包；详见 §6.2.5 | REQ-25/26、AC-29~32 仍可验；REQ-27 由 §6.2.4 的「不建表 + 实时计算」方案满足 AC-33/34/35 |
| DB-CUT-14 | `sys_perm` + `sys_role_perm` | −2 | 6 个角色的功能权限是**封闭集合**，与「封闭枚举加 CHECK」同理；spec 4.4 的 24 行矩阵本期由注解表达即可 | `RoleCode` 枚举 + `@PreAuthorize`；权限边界可在编译期被 ArchUnit 检查。**代价：改权限要改代码发版**——课程项目无运营期改权限需求 | AC-40/41「越权被拒」仍可验（用测试用例断言注解生效）；BI-07 三员分立靠 `sys_role.role_class`，不受影响 |
| DB-CUT-15 | `sys_param_history` | −1 | 原表只服务「改动留痕」一件事，而 `sys_op_log` 本就只增不改、已具备同等能力 | 参数变更记入 `sys_op_log`（`biz_type=sys_param`、`biz_id=param_key`、`detail_json` 存前后值） | OI-11「权重可配且改动留痕」仍可验 |
| DB-CUT-16 | `dq_rule_run` + `dq_fix_log` **并入** `dq_issue` | −2（合并） | 两张表分别承载「一次执行 + 命中数」与「一个字段的改前改后」，而台账本身也要记这两件事；原设计要求 `dq_issue.fix_log_id` 指向 `dq_fix_log`，**两者可能对不上** | `dq_issue` 增 `rule_id` / `before_value` / `after_value` / `detected_at`：命中数 = `GROUP BY rule_id COUNT(*)`，前后对照 = 每行自带。**代价：失去执行元信息**（执行人、范围、整体成败），改由 `sys_op_log`（`biz_type=dq_rule`）按时间窗关联 | AC-10「规则命中数可查、前后差异可对照」仍可验，且消除了一处不一致可能 |

**第二轮净变化：40 − 14（裁撤）− 2（合并）= 24 张**（9 业务实体 + 15 支撑/关联）。

#### 12.7.3 v0.15 之后"保留"的结构必需表（反向确认）

反向确认同样重要——以下各表来源虽标"归纳"，但删掉即有一条 AC/MET 不可验，故保留并写明理由，避免下一轮评审重复讨论：

| 表 | 为什么不能砍 |
| --- | --- |
| `post_skill_tag` | MET-02 频次、MET-07 热度、D-31 共现、REQ-14/17 的唯一数据源；M:N 无法用列表达 |
| `imp_task` / `imp_row_result` | AC-01/AC-02 要求逐行给出成败与原因，无表则结果无处可查 |
| `dq_rule` / `dq_issue` | REQ-07 原文要求「配置与执行 + 保留处理前后对照」，REQ-09 要求台账四要素，均是逐字依据 |
| `kp_skill_tag` / `case_kp` | REQ-23「多值对应」、D-30「多对多」的直接结构表达；`kp_skill_tag` 还是 D-32 覆盖率 100% 的判定依据 |
| `course_update_suggestion` | REQ-25/26 的唯一载体；AC-31/32 的审批流无处落地 |
| `sys_user_role` | REQ-33「一人可多角色」；BI-07 三员分立要判断"同一账号是否持有两类核心角色"，必须有这张关联表 |
| `sys_approval` | REQ-35 双人复核；`CK-76`（审批人 ≠ 申请人）需要申请人/审批人两列同表可比 |
| `sys_param` | OI-07 / OI-11 / AC-46 要求有效期、权重、口径周期可配；`param_value IS NULL` 是"未确认"的显式载体（BI-12） |

> **被本轮推翻的 v0.10 结论，如实记下来：** 第一轮曾把 `job_post_history`、`target_enterprise`、`forecast_*` / `model_*`、`adj_*`、`sys_param_history` 列为「删了 AC 不可验」而保留。**第二轮全部推翻了**——原因不是判据变了，而是**判据 1 的前提变了**：那些 AC 本身已被 spec v2.0 删除，"删了它有没有 AC 失效"自然答"没有"。这提示一条可复用的经验：**判据 1 必须与上游文档版本绑定，上游删了需求就要重跑一遍**。

#### 12.7.4 这次没做的事（避免另一种过度）

未借机合并 `sys_op_log` 与审计相关表、未把 `sys_user_role` 合成 JSON 列、未把 `mth_demand` 降级为视图、未动 9 个业务实体。理由同上：它们各自都能指回一条 REQ 或一条不变量，合并只会让"哪条规则由谁保证"变模糊。

#### 12.7.5 v0.18 复核：恢复了需求，但没恢复表

spec v2.3 恢复 SCN-07（课程体系缺口分析），按「恢复功能就该恢复表」的直觉，`adj_*` 三表似乎该回来。**复核结论是不建，一张都不建。**

| 对象 | 决定 | 依据 |
| --- | --- | --- |
| `curriculum_gap`（本可新建） | **不建** | 结论是派生值（DC-08），无生命周期（REQ-28/29 空号），且硬塞 `course_update_suggestion` 不成立（其 `course_id` 为 `NOT NULL`，而缺口恰恰指「本校没有这门课」）。详见 §6.2.4 |
| `adj_package` / `adj_suggestion` / `adj_case` | **仍不建**（维持 DB-CUT-13） | v2.3 只恢复分析能力，未恢复「建议包 / 优先级 / 配套项目清单」三者，三张表各自失去对象。详见 §6.2.5 |

> **这一轮的判据与前两轮不是同一条，必须单独写清。** 前两轮问的是「删了它有没有 AC 失效」；本轮问的是**「这条需求需不需要表」**。REQ-27 是真实需求，但它要的是**一次计算的输出**，不是一份要跨请求保留的状态。判据落在「有没有人工作出的、需要留存的状态」上：派生值随时可重算，落库只会多出一份可能过期的副本，还要额外维护失效逻辑。
>
> 这与 T-04 是同一条原则的两面：T-04 有需求**且有落点**（`ent_enterprise.track` 必须写值——模型判定一次很贵，且人工校正要留痕），所以写库；REQ-27 有需求**但无落点**（结论可随时重算，没有人工修改动作），所以不写库。**「有没有需求」不决定建不建表，「有没有要留存的状态」才决定。**

### 12.8 分阶段建表（v0.11 立规则，v0.15 压回 4 段，v0.24 补 S5 段）

**决策。** 24 张表不在 Phase 1.3 一次建完，改为 **分段迁移**（S1~S4 + 事后补入的 S5），按里程碑（M0~M4）分批落地。判据只有一条：**这张表第一次被真实数据写入发生在哪个里程碑**——不是"它属于哪个域"，也不是"它在 tasks 第几 Phase"。

**为什么不按 tasks 的 Phase 数字切。** tasks 的 7 个 Phase 是**技术分层切片**（领域 → 应用 → 接口 → 基础设施 → 前端 → 部署），所有 SCN 的应用服务在 Phase 3 就写完了；而 M0~M4 是**端到端能力切片**。按 Phase 切会两头不落地：Phase 3 写完课程维护代码，`course` 若在 Phase 4 才建，代码写完却无表可测；若在 Phase 3 就建，又等于把 M3 才验证的结构提前锁死。按里程碑切正好落在「该表开始承载真实数据」的时刻。

| 段 | 迁移文件 | 里程碑 | 表数 | 表清单 |
| --- | --- | --- | --- | --- |
| S1 | `V1__init_schema.sql` | M0 地基 + M1 数据入口 | **17** | 主题库 **7**：`ent_enterprise`、`std_position`、`job_title`、`job_post`、`skill_tag`、`post_skill_tag`、`mth_demand`；采集 **2**：`imp_task`、`imp_row_result`；治理 **2**：`dq_rule`、`dq_issue`；系统 **6**：`sys_user`、`sys_role`、`sys_user_role`、`sys_approval`、`sys_op_log`、`sys_param` |
| S2 | `V2__grants_and_views.sql` | M0 | 0（账号 + 授权 + 4 视图） | 只对 S1 的 17 张表授权；`ti_analysis` 对 `post_skill_tag`、`mth_demand` 的 DML 在此段授予，其余 DML 随 S3/S4。**`v_course_skill_coverage` 不在此段**——它依赖 `course`/`knowledge_point`/`kp_skill_tag`，三表到 S3 才建 |
| S3 | `V3__teaching_schema.sql` | M3 教学侧 | **6** | `course`、`knowledge_point`、`kp_skill_tag`、`project_case`、`case_kp`、`course_update_suggestion`（含触发器 `TR-01`）；**并建 `v_course_skill_coverage` 视图并授 `ti_analysis` SELECT**、**`v_skill_tag_type_for_resource` 视图并授 `ti_resource` SELECT**（P-69）——前者依赖本段三张表，只能在此段创建（给不存在的表建视图会直接报错，与「给不存在的表授权会留假记录」是同一类错误的两种表现）；后者同段建是便于一次性核对教学侧权限边界 |
| S4 | `V4__report_schema.sql` | M4 权限与报告 | **0（已由 `V8` drop）** | 原 `annual_report`（v0.22 随 spec v2.8 裁撤报告侧后由 `V8__drop_report_schema.sql` 删除；脚本保留，登记为历史迁移） |
| S5 | `V9__ai_config_and_usage.sql` | **M4 后·AI 配置与用量** | **1** | `ai_call_log`（模型调用用量，只增不改不删）；**并建只读视图 `v_ai_config`** 并授 `ti_analysis` SELECT、授 `ai_call_log` 的 SELECT/INSERT。视图行过滤写死 `param_key LIKE 'ai.llm.%'`——不给 `ti_analysis` 授 `sys_param` 表权限 |

**合计 17 + 6 + 0 + 1 = 24 张**（S4 那 1 张已被 `V8` drop，V9 段补入 `ai_call_log`）。

**不在分段表里的迁移**：`V5`~`V8`、`V10`~`V19` 均是零建表脚本（纯授权 / 纯视图 / 单列、单约束或单行数据变更），不计入 24 张。其中 **`V16__analysis_metric_sources.sql`（v0.33 / tasks 1.3.16）** 建三个指标数据源视图 `v_enterprise_for_analysis` / `v_post_region_for_analysis` / `v_import_row_for_analysis` 并各授 `ti_analysis` SELECT（列与理由见 §6.4）——**它让 MET-04 / MET-08 / MET-10 从「显式不可计算」变成可算，表结构一字未动**；**`V17__std_position_other_category.sql`（v0.34 / tasks 2.1.4）** 只重建 `std_position` 的 `ck_std_07`（值域加「其他」），表与索引同样未动；**`V18__std_position_other_placeholder.sql`（v0.35 / tasks 1.3.18）** 只改一行数据的 `name` / `name_norm`（`V17` 补的占位岗 → 兜底项「其他」），**约束、表、索引、授权全部未动**。


**`mth_demand` 为什么前移到 `V1`（相对 v0.11 的 5 段方案）。** v0.11 把它放在 M2 段，理由是"写入者是 M2 的月度重算 Job"。但表数收敛到 24 张后，若仍为它单独保留一段，就会出现"为一张表开一个迁移文件"的荒谬结构；而它的两个外键目标（`ent_enterprise`、`std_position`）都在 `V1`，前移不会引入任何跨段 `ALTER`。**代价**：M0 建了一张 M2 才写数据的表——空表不影响 M0 的任何测试，只是 `information_schema` 里多一行。

**为什么这个切分是安全的（三条已验证的结构事实）：**

1. **跨段外键全部指向 `V1` 的表**：S3 的 `course`/`knowledge_point`/`project_case` 只引用 `sys_user`（V1）；`course_update_suggestion`→`course`（同段）+ `skill_tag`（V1）+ `sys_user`（V1）；S4 的 `annual_report`→`sys_user`（V1）。后续段只需建自己的表，**不必回头 `ALTER` 已有表**。
2. **M0 的权限测试仍可执行**：`DbPrivilegeTest` 要断言「`ti_collection` 不能写 `ent_enterprise`」「`ti_analysis` 不能读 `job_post`」「`sys_op_log` 无 `UPDATE/DELETE`」——这些表都在 S1，测试不依赖后续段。
3. **9 个业务实体拆成 6 + 3**：`course`/`knowledge_point`/`project_case` 归 S3（M3 才开始录课程与案例）。**这是对 plan 4.5 原「V1 一次建全 9 个实体表」的刻意违背**，登记为 DB-DV-06（§12.3）。

**门禁（每段的准入条件）：**

| 段 | 准入条件 |
| --- | --- |
| S1 | 1.3.0 完成——§8.3 逐列语义签署（17 列）。门禁在 v0.12 裁决后只剩核对与签署 |
| S2 | S1 迁移通过 |
| S3 | **M2 验收通过**——导入/归一/抽取已用真实数据跑通，标签词表与分类维度取值稳定，此时 `course`/`knowledge_point` 的结构才不会边建边改 |
| S4 | **M3 验收通过**——课程、案例、建议流程已入库，报告的章节结构与三格式文件清单才确定 |
| S5 | **无里程碑门禁**（`V9` 是 AI 配置与用量需求的增量段）：`V1`~`V8` 均已执行、`sys_param` 与 `v_post_pending_extract` 存在即可。表本身不引用任何后续段的表，故不阻塞任何里程碑 |

**段内额外约束：**

- **每段迁移自带本段的 `GRANT`**，不集中到 `V2`。理由：`V2` 执行时 S3/S4 的表还不存在，MySQL 允许给不存在的表授权，但那会在 `mysql.tables_priv` 里留一批指向空表的记录，`SHOW GRANTS` 显示"已授权"而实际无对象，审计时误导。
- **S1 一旦发布即冻结**：后续结构调整只能在 `V3+` 追加，不得编辑 `V1`（plan 4.5「只前进不修改」）。分段后这条**更强**——原来是"仅有一次建表机会"，现在是"每段各一次，已发的段永久冻结"。
- **`R__seed.sql` 不随分段**：6 个角色、`sys_param` 在 M0 就要；后续段若有新种子（如 M3 的示例课程）另开 `R__` 脚本，以领域后缀区分文件名。**`sys_perm` 的 24 行种子已随 DB-CUT-14 取消**——权限走代码注解后没有种子可播。

**一处刻意的例外：系统域 6 张整体留在 S1。** 严格按「第一次被真实数据写入」判据，`sys_approval`（REQ-35 双人复核）要到 M4 才有数据，可以后移。但它与 `sys_user`/`sys_role` 共同构成**同一个权限模型**：`CK-76`（审批人 ≠ 申请人）引用 `sys_user`，三员分立（`sys_role.role_class`）要配合"申请—审批"闭环才测得完整。拆成两段等于让 M0 的 `DbPrivilegeTest` 只验一半，省 1 张表的收益远小于权限边界拖到 M4 才闭合的代价。**这是本方案唯一一处按"域完整性"而非"首次写入"划分的地方**，写在此处以免被当成判据不一致。

**本次没做的事：** 没有按"域"切成 6 段——域边界与里程碑边界不一致，按域切会让教学域 6 张表分散到两段；也没有为每段单独建 Flyway 目录，仍是 `ti-collection` 一个迁移目录，靠文件版本号排序。

---

## 13. 追溯关系矩阵

### 13.1 表 → 需求

| 表 | 主要 REQ / 附录 | 关键不变量 · 指标 |
| --- | --- | --- |
| `ent_enterprise` | B.1、REQ-12 | BI-01、MET-04/08 |
| `std_position` | B.2、REQ-05 | BI-04、MET-03/06 |
| `job_title` | B.3、REQ-05 | BI-04、DC-04 |
| `job_post` | B.4、REQ-01/03/04 | BI-01/02/09、DC-01/02 |
| `mth_demand` | B.5、REQ-10/12/13 | BI-03/06、DC-03/04 |
| `skill_tag` | B.6、REQ-15 | BI-05/10、DC-05/06 |
| `post_skill_tag` | REQ-14/16/17 | BI-09、MET-02/07、D-31 |
| `course` | B.7、REQ-23 | — |
| `knowledge_point` | B.7、REQ-23 | D-32 |
| `kp_skill_tag` | REQ-23 | BI-10、D-32 |
| `project_case` | B.7、REQ-24 | D-30、D-32、DC-09 |
| `case_kp` | REQ-24、AC-30 | D-30 |
| `imp_task` / `imp_row_result` | REQ-01/02/03/04 | BI-01、DC-01（AC-01/02） |
| `dq_rule` | REQ-06/07 | — |
| `dq_issue` | REQ-06/07/08/09 | BI-01 溯源（AC-10） |
| `course_update_suggestion` | REQ-25/26 | （AC-31/32） |
| `annual_report`（含三格式路径列） | REQ-30/31/32 | D-17（AC-37/38/39） |
| `sys_user` / `sys_role` / `sys_user_role` | REQ-33 | BI-07/08、spec 4.4（AC-40/41） |
| `sys_approval` | REQ-35 | BI-07（AC-42） |
| `sys_op_log`（含登录事件） | REQ-36 | NFR-10（AC-43） |
| `sys_param` | OI-07/11 | AC-46 |
| `ai_call_log`（v0.23 新增） | REQ-47、REQ-48、REQ-49 | AC-67~AC-71、NFR-12、D-43 |

> **v0.15 裁撤后不再有对应表的落点（不是"漏了"，是刻意下沉）：** 字典（原 `sys_dict`/`sys_dict_item`）→ `CHECK` 值域，见 §8.1；口径目录（原 `metric_catalog`）→ `MetricCatalog` 常量 + `annual_report.snapshot_meta` 留痕；权限点（原 `sys_perm`/`sys_role_perm`）→ `RoleCode` 枚举 + `@PreAuthorize`；分类维度（原 `skill_tag_dimension`）→ `skill_tag.category` 单列；文件元信息（原 `resource_file`）→ 各业务表的路径列；参数历史（原 `sys_param_history`）→ `sys_op_log`；发布帖快照（原 `job_post_history`）→ 覆盖更新 + `sys_op_log`。**BI-11 / AC-56 的"口径唯一"仍可验证**——同一指标只有一处算法实现。

### 13.2 约束 / 索引 → 来源

| 类别 | 来源 | 说明 |
| --- | --- | --- |
| 主键 PK-01~PK-48（**24 个空号**） | 归纳（DBD-02） | 附录 B.0 只要求"系统内唯一"，BIGINT 属物理实现；空号见 §7.1、§12.7 |
| 唯一约束 UK-01~UK-40（空号 UK-03/05/08/11/21/32） | `B.1~B.7`、BI-03/05/10、DC-03/05、D-17/30 | 见 §6.3「创建依据」列，逐条可查。UK-08 随 `job_post_history` 空号、UK-11 随 `skill_tag_dimension` 空号、UK-32 原属 `adj_case` |
| 检查约束 CK-01~CK-81（空号 CK-03/32 及各预测/调整建议相关号段） | `B.8` 枚举、DC-07、REQ-26/35 | 业务语义型在 §7.2，非空/范围型在 §6.2 表内。`CK-31` 改为 `skill_tag.category`；`CK-80` 为 DC-01「链接或外部号至少其一」 |
| 外键 FK-01~FK-62（空号 FK-01/13/20/24/25/26/30/31/33/34/37/38~42/47~51/53/54/57/58/62） | 归纳（单库引用完整性） | plan 4.1 未禁用外键；两处多态引用例外见 §7.3 |
| 触发器 TR-01 | DC-09 | 跨行计数约束（`case_kp` 至少 1 行）。TR-02 随 `adj_suggestion` 裁撤 |
| 巡检 P-01~P-04、P-06 | BI-03、B.3、BI-10、BI-07、§7.3 | 无法用 DB 约束表达的跨行规则。P-05 随 `forecast_result` 裁撤 |
| 索引 IX/uk_* | MET-01~04、06~10、AC-18/30/31/43、plan 4.3 | 见 §6.3，每条均指回查询需求 |

### 13.3 表 / 关系 → 风险与待确认

| 对象 | 关联 |
| --- | --- |
| `job_post`（**不分区**、**一帖一行**） | DB-CF-01、DB-DV-01、DB-R-01/02、DB-CUT-08 |
| `std_position.is_ai_related` | D-35、DB-CF-06 |
| `job_post.job_title_id` | DB-TBD-01、DBCR-01 |
| `post_skill_tag` | DBCR-02、DB-R-01 |
| `skill_tag.category` | BI-05 v2.1、DC-05、DB-CUT-09、DB-DV-07 |
| `ent_enterprise.is_internal` | DB-TBD-03、DBCR-03 |
| `mth_demand.validity_state` | DB-CF-03、DBCR-04、OI-07 |
| `job_post.work_city` / `ent_enterprise.city` | DB-TBD-04 |
| 紧缺 / 关联分析（无表） | DB-TBD-02、DBD-05、DB-CF-05 |
| 预测与年度调整建议（无表） | DB-CUT-12/13，spec v2.0 场景裁撤 |
| 权限点（无表） | DB-CUT-14、DB-DV-07 |
| 文件元信息（无表，下沉为路径列） | DB-CUT-10、DB-DV-07 |
| `dq_rule.condition_expr` | DB-R-04 |
| `*_norm` 系列列 | DB-AS-02、DB-R-05 |
| `sys_role.role_class` / `sys_approval` | DB-R-03、BI-07 |

---

## 附：提交给实施的任务影响（供 `tasks.md` 回改参考，不在本文档决策范围）

> 编号对齐 `tasks.md` **v4.76**：建表任务为 1.3.1 / 1.3.6 / 1.3.7（`V1`）、1.3.11（`V3`）、1.3.12（`V4`，**已随 v0.22 裁撤报告侧由 `V8` drop**）、**1.3.14（`V9`，AI 配置与用量）**；**1.3.13 已废止、执行时跳过**（原 `V5` 报告段的废止占位号，不得复用——v4.76 正是把 `V9` 从 1.3.13 挪到 1.3.14 的那次订正）。

| 任务 | 需同步的变更 |
| --- | --- |
| **1.3.0** | 无代码产物：**核对与签署** §8.3（**17 列**逐列语义）。逐条比对 §8.3 与 §6.2 的「空 / 默认」两列是否一致，不一致以 §8.3 为准回改 §6.2，然后签署。§8.3 是**建表迁移的唯一输入**；未签署不得执行 1.3.1 |
| `V1__init_schema.sql`（**1.3.1 / 1.3.6 / 1.3.7**） | **17 张表**（主题库 7 + 采集 2 + 治理 2 + 系统 6，清单见 §12.8）。要点：① `job_post` **不分区**，增 `url_hash` / `job_title_id` / 生成列 `stat_month`，`education`/`experience` 为 **`NOT NULL DEFAULT '未标注'`**（DB-CF-07，`CHECK` 值域含「未标注」），`headcount`/`salary_*` 可空；② `std_position.is_ai_related` 可空三态（`CK-08`，1/0/NULL）；③ **`skill_tag` 增 `category VARCHAR(8) NOT NULL`**（`CK-31`：技能/工具/工程能力），**`post_skill_tag` 不含 `dimension` 列**，`uk_pst` 为 (`post_id`,`skill_tag_id`)；④ `dq_issue` 含 `rule_id`/`before_value`/`after_value`/`detected_at` 四列（原三表合一）；⑤ `imp_task` 用 `file_name` + `storage_path`，**无 `file_id`**；⑥ `sys_op_log` 增 `event_type` / `user_agent`；⑦ **不建** `job_post_history`、`skill_tag_dimension`、`resource_file`、`target_enterprise`、`sys_perm`、`sys_role_perm`、`sys_param_history`、`dq_rule_run`、`dq_fix_log`，也**不建** `course` / `knowledge_point` / `kp_skill_tag` / `project_case` / `case_kp` / `course_update_suggestion`（归 `V3`）与 `annual_report`（归 `V4`） |
| `V3__teaching_schema.sql`（**1.3.11**） | **6 张**：`course`、`knowledge_point`、`kp_skill_tag`、`project_case`（含 `file_name`/`storage_path`/`content_type`/`size_bytes` 四列，**无 `file_id`**）、`case_kp`、`course_update_suggestion`；含触发器 **`TR-01`**（案例至少 1 技能点）；**自带** `ti_resource` 对本段表的 DML 授权。**M2 验收通过后才执行** |
| `V4__report_schema.sql`（**1.3.12**） | **1 张**：`annual_report`，含 `docx_path` / `pdf_path` / `xlsx_path` 三列（**无 `*_file_id`**，`resource_file` 已裁撤，DB-CUT-10）；**自带** `ti_report` 授权。**M3 验收通过后才执行** |
| 1.3.2 `R__seed.sql` | 只增 `sys_param`（含未确认参数置 NULL + `is_confirmed=0`）与 `sys_role`（**v3.22 起 5 行**；`SEC_ADMIN` 行与其账号映射已从种子移除，存量由 `V19` 清理——种子是 `INSERT IGNORE`，删行不会自动消失）；**不再播 `sys_perm` 的 24 行种子**（DB-CUT-14，权限改为 `RoleCode` 枚举 + `@PreAuthorize`），也**不再有** `metric_catalog` 种子与 4 类字典种子（口径走常量类、值域走 `CHECK`） |
| 1.3.9 / 1.3.10 `V2__grants_and_views.sql` | **只对 `V1` 的 17 张表授权**；**四个**跨服务只读视图（`v_post_for_analysis` 不再需要版本过滤——一帖一行；`v_post_pending_extract` 列与谓词见 §6.4）。**第五个视图 `v_course_skill_coverage`（v0.18 新增）不在此段**——它依赖 `course`/`knowledge_point`/`kp_skill_tag`，随 `V3` 建于 M3。`ti_analysis` 在本段拿到 `post_skill_tag` 与 `mth_demand` 的 DML，`course`/`annual_report` 的 DML 随 `V3`/`V4` 授予——**那两张表此时还不存在，不能提前授**（给空表授权会在 `mysql.tables_priv` 留假记录，`SHOW GRANTS` 显示已授而实际无对象）。**第六个视图 `v_skill_tag_type_for_resource` 随 `V3` 建**（P-69），与本段四个视图合计 6 个 |
| `V9__ai_config_and_usage.sql`（**1.3.14**） | **1 张表 + 1 视图**：`ai_call_log`（`scene`/`model`/三个 token 列/`latency_ms`/`result`/`reason`/`task_id`/`occurred_at`，**只增不改不删、无 `is_deleted`**，token 列**允许 NULL 且 NULL≠0**，保留 180 天由 `ti_migrator` 清理）；`v_ai_config`（两列，`SQL SECURITY DEFINER`，行过滤写死 `param_key LIKE 'ai.llm.%'`，**不授 `ti_analysis` 对 `sys_param` 的表权限**）；**自带** `ti_analysis` 对 `ai_call_log` 的 `SELECT/INSERT` 与对 `v_ai_config` 的 `SELECT`。**不给运行账号 DELETE**（D-41 白名单不扩）。**无里程碑门禁**，但一经发布即冻结 |
| `V10__grant_v_ai_config_to_collection.sql`（**v0.25 / tasks 5.5.9**） | **零 DDL、一条授权**：`GRANT SELECT ON v_ai_config TO 'ti_collection'`。T-05（导入字段映射建议）由采集域发起，读的是**同一份**模型配置。**不授** `sys_param` 表权限、**不授** `ai_call_log`（归属未裁，`tasks.md` P-91）、**不改** 视图 `DEFINER`、**不给** 运行账号 `DELETE`。`V9` 正文不回改（迁移只前进），差异在 `V10` 头部说明 |
| `V11__grant_enterprise_write_to_collection.sql`（**v0.26 / tasks 3.1.14**） | **零 DDL、两条授权**：`GRANT INSERT ON ent_enterprise / job_title TO 'ti_collection'`。导入时对未建档企业/职位按「省份 + 城市」find-or-create（`tasks.md` P-42 裁决）。**只授 INSERT**：不授 `UPDATE`（导入不改写存量主数据）、不授 `DELETE`（D-41 白名单不扩）、不动既有 SELECT。`V2` 的「只由 governance 写」旧口径在 `V11` 头部与 §6.4 订正 |
| `V12__grant_v_ai_config_to_governance.sql`（**v0.27 / tasks 5.5.10**） | **零 DDL、一条授权**：`GRANT SELECT ON v_ai_config TO 'ti_governance'`。T-02（标签映射建议）由治理域发起，读的是**同一份**模型配置。**不授** `sys_param` 表权限（边界同 §6.4）、**不授** `ai_call_log`（治理域的用量归属同 `tasks.md` P-91，尚未裁）、**不改** 视图 `DEFINER`、**不给** 运行账号 `DELETE`。`V9`/`V10` 正文不回改（迁移只前进），差异在 `V12` 头部说明。**触发**：真机上 `POST /governance/tags/suggest` 返回「模型不可用：未配置 `ti.llm.base-url`」，而 `GET /analysis/ai-config` 显示配置齐备且 `usable=true`（sources 全为「数据库」）——缺的不是配置，是治理域读它的通道 |
| `V13__tagging_on_import.sql`（**v0.28 / tasks 5.3.14**） | **两列、两条授权、一组种子**：`ALTER TABLE imp_row_result ADD tag_names VARCHAR(500) NULL / tag_error VARCHAR(200) NULL`（打标结果摘要与失败原因，**两列分开**：`tag_names` 为空且 `tag_error` 为空＝未命中，`tag_error` 非空＝未打标，BI-09）；`GRANT SELECT ON skill_tag` / `GRANT INSERT ON post_skill_tag TO 'ti_collection'`（**只加 INSERT**，不授 `UPDATE`/`DELETE`，D-41 不扩）；`INSERT INTO skill_tag`（`tag_type='外部技能标签'`、`create_source='抽取产生'`）播种初始候选集，只覆盖软件 / 数据 / 人工智能 / 云计算四个方向，`mapped_to_id` 全为 NULL（等待人工映射，BI-10）。**为什么候选集要播种而不是让模型自由抽**：闭集才可能「未命中」——开放抽取永远能抽出词来，也就永远没有「不符合就不打」这个状态；闭集还顺带消掉了导入期动态建标的权限问题（BI-13） |
| `V14__kp_skill_tag_soft_delete.sql`（**v0.29 / tasks 5.1.7**） | **一列、一条视图重写、零授权**：`ALTER TABLE kp_skill_tag ADD COLUMN is_deleted TINYINT(1) NOT NULL DEFAULT 0`；`CREATE OR REPLACE SQL SECURITY DEFINER VIEW v_course_skill_coverage`（`+ AND ks.is_deleted = 0`）。**为什么不加 `DELETE` 授权**：D-41 只给 `sys_user_role` 物理删除，业务表的「删除」一律是置位；给 `ti_resource` 开 `kp_skill_tag` 的 `DELETE` 会把这条边界从「一处例外」变成「按需可开」，下一次就没人记得原来为什么不开。**为什么不把 `is_deleted` 加进 `uk_kp_tag`**：加了之后「解除→再挂回」会在唯一键下变成两行（一行删一行活），同一对关系出现两条历史，`JOIN` 侧要额外去重才能不重复计数；复用一行只需一次 UPDATE。 |
| `V15__allow_super_admin_self_approval.sql`（**v0.32 / tasks 1.3.14**） | **一条约束撤销**：`ALTER TABLE course_update_suggestion DROP CHECK ck_cus_57`。**为什么必须动库层**：`CHECK` 只看得见 `approver_id` 与 `proposer_id` 两个 id，看不见「谁是超管」，约束还在就必然拦住超管自批（业务层放不放行都没用）。**为什么不把超管 id 写成约束的一支**：把账号数据焊进 schema，换库或重建账号即失效，而且下一次要放宽只会在这个 `CHECK` 上继续加 `OR`。**为什么不直接改 `V3`**：已执行脚本受 Flyway checksum 保护，改一个空格存量库就启动失败；新库先按 `V3` 建、再按本条撤销，最终状态与存量库一致。**代价**：非超管自批不再有库层兜底，只剩领域层一道（`CK-54/55/56/58` 仍在库里）。 |
| `V16__analysis_metric_sources.sql`（**v0.33 / tasks 1.3.16**） | **零 DDL、三个视图、三条授权**：`v_enterprise_for_analysis`（六列，`first_seen_at` 为 MET-04 季度新增基准）、`v_post_region_for_analysis`（六列，`work_city` 为 MET-08 城市维度）、`v_import_row_for_analysis`（两列，行过滤写死 `result = '成功'`，为 MET-10 提供分母）；三个均 `SQL SECURITY DEFINER`、均只授 `ti_analysis` SELECT。**为什么不授表权限**：`ent_enterprise` / `job_post` / `imp_row_result` 的表权限一旦给出，analysis 就能读全量 JD 正文与导入原文，而三个指标只需要聚合列——这与会话开头的「跨服务读只授视图」是同一条边界。**难处不在 SQL 而在口径**：`v_import_row_for_analysis` 的行过滤等价于「导入数据 = 成功入库的那批」，失败行不进分母（它属于导入质量，不属于数据覆盖）；这一句已回写 `spec.md` v3.14 的 MET-10 行。 |
| 1.3.5 `DbPrivilegeTest` | 增断言：`sys_op_log` 无 `UPDATE/DELETE` 权限；全库无 `DELETE` 授权；`ti_analysis` 对 `v_post_pending_extract` SELECT 成功、对 `job_post` SELECT 被拒（§6.4 的边界必须由测试守住，不靠评审记忆）。**断言只使用 `V1` 的 17 张表**，不依赖 `V3`/`V4`，否则 M0 跑不起来 |
| `V17__std_position_other_category.sql`（**v0.34 / tasks 2.1.4**） | **一条约束重建、零建表、零授权**：`ALTER TABLE std_position DROP CHECK ck_std_07` + `ADD CONSTRAINT ck_std_07 CHECK (category IN ('软件研发','数据与 AI','测试运维','其他'))`。**为什么必须 DROP 再 ADD**：MySQL 不支持直接改 `CHECK` 的值域，只能重建；`V1` 正文不回改——已被 Flyway checksum 锁住，改一个字符存量库就启动失败（与 `V15` 撤销 `ck_cus_57` 同一手法）。**为什么不能让 `category` 变自由文本**：`ck_std_07` 是「值域走 CHECK、不建字典表」这条口径的落点（DB-CUT-14），放开成任意字符串等于把拼写错误、同义写法一起放进趋势口径。**为什么单开一个值而不是新表**：`其他` 只是多一个枚举值，建表会把「1:1 单值分类」的既有结构拆成两张表，而趋势图本来就只画前三类。 |
| `V18__std_position_other_placeholder.sql`（**v0.35 / tasks 1.3.18**） | **一行数据、零 DDL、零授权**：把 `V17` 插入的占位岗改名为兜底项本身（`UPDATE std_position SET name='其他', name_norm='其他' WHERE name_norm='电力市场营销' AND category='其他' AND is_deleted=0`，子查询套一层 derived table 绕过 MySQL 1093），再以 `NOT EXISTS` 兜底补一条，保证任何库跑完「其他」类下有且仅有一个兜底项。**为什么必须留一行**：归一页下拉是 `<optgroup label=category>` + `<option value=std_position.id>`，可选项的值必须是岗位 id，且空分组不渲染——兜底项必须有一条行来承载 id，不是「前端少写一个 `<option>`」。**为什么改名而不是删了重插**：`id=193` 已被归一接口引用，改名保持 id 不变；物理删违背 D-41（只 `sys_user_role` 可物理 DELETE），软删后再新建会留下一条 `(name_norm, is_deleted=1)` 占位行，并撞 `uk_std_name_norm` 的「同名只容一条已删」语义（`V17` 已踩过这类唯一键）。**为什么 `is_ai_related=0`**：落到「其他」的岗按定义不是前三类岗，判 0 是结论；置 `NULL` 会被 `findPendingAiJudge` 当作待判定，让模型去判一个非岗位。**为什么不能改 `V17` 文件**：它已执行并被 Flyway checksum 锁定。 |
| `V19__drop_sec_admin_role.sql`（**v0.36 / tasks 1.3.19**） | **零 DDL、删 3 类行**：① `DELETE FROM sys_user_role WHERE role_id = (SELECT id FROM sys_role WHERE code='SEC_ADMIN')`——**必须先删映射**，`fk_ur_56` 是 `ON DELETE RESTRICT`，顺序反了会报 `1451`；② `DELETE FROM sys_role WHERE code='SEC_ADMIN'`；③ `UPDATE sys_user SET is_deleted=1, status='停用' WHERE username='sec'`（账号随角色一并软删，spec v3.22 用户裁决）。**为什么这条是 D-41 的例外**：D-41 白名单只允许物理 `DELETE` `sys_user_role`；`sys_role` 是 `ti_system` 仅拿到 `SELECT/INSERT/UPDATE` 的字典表（`V2` 授权），任何运行期接口都删不掉它——删行必须走 `ti_migrator` 的迁移通道。这不是扩权，而是把「角色字典的一次性收缩」放在唯一有权限且可审计的地方。**角色行物理删、不加 `is_deleted`**：`sys_role` 没有该列，也不该加——角色是封闭枚举，软删会让 `RoleCode.of('SEC_ADMIN')` 读出一个枚举里不存在的值；账号才是软删对象（`sys_user.is_deleted`）。**不改 `R__seed.sql` 不够**：它是 repeatable 迁移，下一次启动会重新执行，种子里的 `SEC_ADMIN` 行必须同步删除，否则本迁移删完又被插回。判据：执行后 `sys_role` = 5 行、`sys_user_role` 无悬挂 `role_id`、`sec` 登录返回 `40001`；`ck_role_71` 四值一字未改 |

---

## 附：文档版本记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| v0.1 | 2026-11-24 | 首版：48 张表（9 业务实体 + 39 支撑/关联）、索引与分区决策、三员分立授权、12 章冲突与 DBCR 清单 |
| v0.2 | 2026-11-26 | `std_position.is_ai_related` 由 `NOT NULL DEFAULT 0` 改为**可空三态**（1=是 / 0=否 / NULL=未判定），CHECK 约束表补行，新增 DB-CF-06 并回补 `spec.md` v1.8（B.2 / B.8 / D-35）；同步 1.3.1 任务影响；1.3.3 的 `v_post_for_analysis` 补 `is_ai_related` 列供 MET-03。理由：默认 0 会把「未判定」伪装成「否」，违反 DC-07 并压低 MET-03 占比 |
| v0.3 | 2026-11-26 | **同步上游版本指针与任务编号（表结构零变更）**：① 上游依据改为 `plan.md` v0.14、`tasks.md` v2.1（原写 v0.13 / v1.4 已过期）；② **任务号对齐 tasks v2.0 的拆分**——`1.3.3` 已不存在，改为 `1.3.9`（账号与授权）/`1.3.10`（三个只读视图），共 4 处引用（§3 术语表、§4.2、§6 权限相关、附录任务影响表）；建库任务统一写作 `1.3.1 / 1.3.6 / 1.3.7 / 1.3.8`；③ 勘误：§5.2 原写「与 `tasks.md` 1.3.1『9 + 20 张支撑表』不一致」，但 tasks 自 v1.2 起已是 39 张，该差异**早已闭合**，改为如实说明（原表述会让评审误以为仍有未处理偏差）；④ §4.1「迁移」补目录落点 `ti-collection/src/main/resources/db/migration/`，依据 `plan.md` v0.14 的 2.6 与结构约束 S-04（E-01 的唯一执行者）；⑤ §12.3 的 DB-DV-01/DB-DV-04 与 DB-CF-01 加注「v0.9/v1.2 前」的时点限定，避免把已回改的旧表述读成现行要求；⑥ 随后 `plan.md` **v0.15** 把 6.3 改为「19 视图 ↔ 19 路由」（纯前端），不涉表结构，本文指针同步为 v0.15 |
| v0.4 | 2026-11-26 | **上游指针同步（表结构、权限、索引零变更）**：`plan.md` v0.15 → **v0.16**（新增 2.5「实现层库」表、统一 DTO 位置措辞）、`tasks.md` v2.2 → **v2.3**（R-02、R-04 回写）。本文引用的 plan 4.2（读写分离与视图）、4.3（索引与分区）、4.5（迁移）、5.x 与 tasks 1.3.x 建库任务均未变，故 §4~§9 的物理设计无需复核 |
| v0.5 | 2026-11-26 | **上游指针同步（表结构零变更），并登记一处待裁决的连带影响**：`plan.md` v0.16 → **v0.17**（新增 S-06 出站调用约束、2.5 补登 OpenFeign）、`tasks.md` v2.3 → **v2.4**（3.4.13~3.4.15 回写客户端、5.8.7 契约 IT）。**注意**：`tasks.md` 的 OI-A 若选「analysis 定时扫视图」（建议项），则 `v_post_for_analysis`（§4.1）须补 `id` 与 `skill_extract_state` 两列，届时本文按 DBCR 流程升版——**未裁决前不改视图**，避免为一种实现预设结构 |
| v0.6 | 2026-11-26 | **新增第四个跨服务视图 `v_post_pending_extract`（§6.4），表结构零变更**：上游 `tasks.md` 经人类裁决选 A1（「导入后由 analysis 定时扫视图触发首抽」），据此需要一条 analysis 可读的「待抽取行」通道。① **新建视图而非给 `v_post_for_analysis` 加列**——否则等于把全量 `jd_text` 的读权限发给所有持有聚合视图的账号，而聚合不需要正文；新视图行过滤为 `skill_extract_state='未抽取'`、列限五列（`id`/`jd_text`/`skill_extract_state`/`extract_retry_count`/`extract_next_retry_at`），由 `ix_post_extract` 支撑、**不新增索引**；② §11 抽取服务行补「待抽取行经视图读，不授表权限」与「重试计数置值非自增」；③ **登记 DB-DV-05**：plan 5.3 的 `extract_retry_queue` 与 tasks 3.4.4 的 `skill_extract_retry` 在物理设计中无对应表，重试状态由 `job_post` 两列承担（不另建表的理由：行主体属 collection、写入方是 analysis，独立成表会让两个服务写同一张表，违反 DP-04），**已于同批回改 plan v0.18 / tasks v2.5**；④ 附：任务影响表更新 1.3.10（四个视图）与 1.3.5（补 `v_post_pending_extract` 的权限断言）。**9 个实体、39 张支撑表、索引与外键均未变**：视图不是表，48 张表的计数不受影响 |
| v0.7 | 2026-11-26 | **上游指针同步（表结构、权限、视图零变更）**：`plan.md` v0.18 → **v0.19**（11.2 文案订正）、`tasks.md` v2.5 → **v2.6**（仅指针）。本文 §1 的「关联任务清单版本」行本就写作「1.3.1/1.3.2/1.3.4~1.3.10」，与订正后的 plan 11.2 口径一致，物理设计无需复核 |
| v0.8 | 2026-11-26 | **上游指针同步（表结构、权限、视图零变更）**：`tasks.md` v2.6 → **v2.7**（新增 P-10~P-12 三项 POM 层裁决与 1.1.x/1.2.11/1.6.3 的措辞，均不涉表结构、账号授权与视图）。48 张表、四个跨服务视图、权限清单无需复核 |
| v0.9 | 2026-11-26 | **上游指针同步（表结构、权限、视图零变更）**：`plan.md` v0.19 → **v0.20**（仅任务数引用 360 → 361）、`tasks.md` v2.7 → **v2.8**（新增 1.2.12 自动装配 + P-13）。1.2.12 只注册 `ti-common` 的公共件，不触达任何表、视图或授权，§6.4 视图设计与 §5 权限模型无需复核 |
| **v0.10** | **2026-11-27** | **按人类评审「不要过度脑补需求」收敛表数：48 → 40（9 业务实体 + 31 支撑/关联）**。新增 §12.7，用三条判据（反证法／来源法／归一化法）逐表复核，裁撤 7 张、合并 1 张：`sys_dict` + `sys_dict_item`（DB-CUT-01，值域回 `CHECK`）、`imp_field_map`（DB-CUT-02，spec C.3 明示"非业务要求"）、`ent_alias` + `std_position_alias`（DB-CUT-03，spec 无「别名」）、`metric_catalog`（DB-CUT-04，BI-11 是不变量非数据需求，口径快照已在 `snapshot_meta`）、`report_file`（DB-CUT-05，降为 `annual_report` 三列）、`sys_login_log`（DB-CUT-06，并入 `sys_op_log` + `event_type`）。同步改动：§5.2 实体清单（编号留空号不重排）、§5.3 关系清单（REL-15/26/31/32 删、REL-25 改三列）、§6.1 分域计数、§6.2 表定义与替代说明、§6.3 索引（删 4 增 1）、§7.1 主键（8 个空号）、§7.2 BI-11 落地方式、§7.3 外键、§8.1 字典改 CHECK、§10/§11、§13.1/13.2、附录任务影响（1.3.1 表数与 1.3.2 脚本改名）。**并新增 §12.7 的"明确保留"清单**，把 `post_skill_tag`、`job_post_history`、`target_enterprise` 等 8 类"归纳但删了 AC 不可验"的表逐条写明理由，避免下一轮重复讨论。联动：`tasks.md` **v2.9**、`plan.md` **v0.21** |
| **v0.11** | **2026-11-27** | **建表改为分 5 段 + 缺失语义按列定死（表结构零变更，40 张不变）**。① **新增 §12.8「分阶段建表」**：`V1` 只建 24 张（主题库 9 + 采集 2 + 治理 4 + 系统 9），`V3`（M2）6 张、`V4`（M3）9 张、`V5`（M4）1 张，`V2` 仍是账号+授权+4 视图但**只授 `V1` 的表**。切分锚点是**里程碑**（该表第一次被真实数据写入），不是 tasks 的 Phase 数字——tasks 的 Phase 是技术分层切片，所有 SCN 在 Phase 3 就写完，按 Phase 切会出现"代码写完无表可测"或"表建完业务未验"两头不落地。已核对三条安全事实：跨段外键全部指向 `V1` 的表（后续段无需回头 `ALTER`）、M0 的 `DbPrivilegeTest` 只用 `V1` 的表、附录 B 的 9 实体拆成 5 + 1 + 3。登记 **DB-DV-06**。② **重写 §8.3**：由"按四种语义分类"改为"三条总规则 + 16 列逐列清单"。原版每格都写了两种可选表达（`NULL` + 字典项可选「未标注」），字典表在 v0.10 已裁撤，等于没定；且按语义分类时执行者仍需逐列判断"用哪种"，判断一次就可能漏一种。新增 **DB-TBD-05**（`education`/`experience` 为全库唯一「`NULL` 与枚举值都能表达同一件事」之处，建议走 `NOT NULL DEFAULT '未标注'`），并规定**未裁决不得执行 1.3.1**。同时把 7.2 的 DC-07 行引用从悬空表述改为指向 §8.3。③ 附录任务影响按段重写（1.3.0 门禁 + S1/S3/S4/S5 四行 + `V2` 授权范围收窄）。联动：`tasks.md` **v3.0**、`plan.md` **v0.22** |
| **v0.12** | **2026-11-27** | **关闭 §8.3 唯一待裁决项：`job_post.education` / `experience` 定为 `NOT NULL DEFAULT '未标注'`（表结构变更 2 列，张数仍 40）**。① 人类裁决选 A（枚举「未标注」+ `NOT NULL DEFAULT`）；② **定性为「spec 原文自相矛盾，按 A 消解」**——B.0 通用约定写「缺失一律用『未标注』表达，不得用 0、空串、默认值代替」，DC-07 写「禁止用 0 或空值填充」，二者都要求非空；而 B.4 的「必填」列把学历/经验标为「否」= 可空。两说不可同时成立。此前 v0.11 把它登记为"两种走法各有代价、建议 A、未裁决不得执行 1.3.1"**属于判断失误**：当时已倾向 A，却没有确认 spec 原文究竟是"已定"还是"矛盾"，导致定性反复。登记 **DB-CF-07**；**（v0.13 更正：本条 ② 原称"spec 三处一致指向 A、B.4「空」列写『否』"，系误读 B.4 表头——第三列是「必填」而非「空」，「否」= 可空。见 v0.13 记录）**；③ 同步 §6.2 `job_post` 字段表（空：是→否，默认：NULL→'未标注'）、§8.1 值域表两行、§8.1 原注解（原写"「未标注」有值、缺失为 NULL，二者统计口径不同"，与裁决直接冲突，已整段重写并说明为何那个区分无人使用）、§8.3 第 3/4 行、§8.3 结论段（16 列全部已定，无待裁决项；否决方案保留为备选记录）、§12.1 DB-TBD-05（标记已裁决、解除门禁）、§12.8 S1 门禁（改为"只剩核对与签署"）、附录任务影响 1.3.0。④ **顺带登记 DB-CF-08 + DBCR-06**：附录 B.4 对 `headcount`/`salary_*` 标「必填=否」却同时要求"缺失记未标注"，而数值列装不下字符串枚举——须按类型分治（数值列落 `NULL`、枚举列落「未标注」），否则建 `NOT NULL` 后只能填 0、当场违反 DC-07。**该项已于 spec v1.9 闭环**（B.4 说明改「缺失记空值」、B.0 补"数值列不得改记未标注"）。联动：`tasks.md` **v3.1**（1.3.0 由"裁决"降为"核对签署"、1.3.1 增两列断言）；`plan.md` **v0.22 不变**（其 4.2/4.3 未涉及这两列的可空性） |
| **v0.13** | **2026-11-27** | **承 spec v1.9 回改，并更正 v0.12 的两处事实错误（表结构、DDL、40 张表零变更）**。① **spec v1.8 → v1.9**：B.4「学历要求 / 经验要求」的**必填列由「否」改「是」**（缺失落「未标注」），「招聘人数 / 薪资」说明改为「缺失记空值」；B.0「缺失」改为**按类型分治**（枚举「未标注」/ 数值空值）；DC-07 措辞由「禁止用 0 或空值填充」改为「禁止用 0 或空串填充」并区分三类落法。本文档的 §6.2、§8.1、§8.3、§12.2 结论**无需改动**（v0.12 已按 A 落地，与 v1.9 一致）。② **更正 v0.12 的两处事实错误**：一是把 B.4 表头第三列误读为「空」（实为**「必填」**），因此把「否」理解成"不可空"，实际上「必填=否」意为**可空**；二是把 B.0 通用约定误记为「B.8」（B.8 是数据字典章节标题）。**后果**：v0.12 曾断言"spec 三处一致指向 A、spec 无需回改、是 db-design 偏离 spec"——三点全错。**真实情况是 spec 自相矛盾**（B.0 与 DC-07 要求非空、B.4 标可空），必须由人类选定一侧，spec 也需要回改。③ 据此更正 **DB-CF-07**（定性改为"spec 原文自身矛盾，v1.9 已同步回改"）、**DB-CF-08**（不再是"B.4 标了否=不可空"）、**DBCR-06 标记闭环**，并给 v0.12 记录加了更正注记。④ 表结构结论不变：`job_post.education` / `experience` 仍为 `NOT NULL DEFAULT '未标注'`，`headcount` / `salary_*` 仍为可空 `NULL`——**v0.12 的三个 DDL 结论碰巧都对，但推理链是错的**。联动：`tasks.md` **v3.2**（删去 1.3.1 中"spec B.4 本就标否"的错误论断）；`plan.md` **v0.22 不变** |
| v0.14 | 2026-11-27 | **上游指针同步（40 张表、DDL、权限、视图零变更）**：`plan.md` v0.22 → **v0.24**（仅任务数引用 361 → 365）、`tasks.md` v3.2 → **v3.3**（统计口径订正，建表分段与任务内容不变）。§12.8 的 V1~V5 切分、§6.4 视图、§5 权限模型均无需复核 |
| **v0.15** | **2026-11-27** | **范围收窄（major）：40 张 → 24 张（9 业务实体 + 15 支撑/关联）**。① **触发**：人类评审第二条意见「这是课程项目，40 张表太多，先简化任务，再重新设计表，控制在 20~30，不要脑补没有的业务」。**做法上先砍需求再砍表**——`spec.md` **v2.0** 删 SCN-05（预测与紧缺）与 SCN-07（年度调整建议）两个整场景、REQ-18~22/27~29/41 共 9 条、AC 14 条、MET-05，`plan.md` **v0.24** 与 `tasks.md` **v4.0/v4.1** 随之收窄（365 → 350 任务），本节只记表结构侧的连带结果。② **裁撤 14 张 + 合并 2 张**（§12.7.2 逐条登记）：`job_post_history`（DB-CUT-08，BI-02 改一帖一记录）、`skill_tag_dimension`（DB-CUT-09，BI-05 改维度单值）、`resource_file`（DB-CUT-10，路径下沉为列）、`target_enterprise`（DB-CUT-11，MET-05 删）、分析侧 4 张（DB-CUT-12）、教学侧 3 张（DB-CUT-13）、`sys_perm` + `sys_role_perm`（DB-CUT-14，权限走注解）、`sys_param_history`（DB-CUT-15，并入 `sys_op_log`）、`dq_rule_run` + `dq_fix_log` 并入 `dq_issue`（DB-CUT-16）。③ **结构变更 6 处**：`skill_tag` 增 `category` 单值列（同时删 `post_skill_tag.dimension`，`uk_pst` 由三列降两列）；`ent_enterprise` 删 `is_target`（`CK-03` 空号）；`imp_task` 的 `file_id` 改 `file_name` + `storage_path`；`project_case` 的 `file_id` 改四列元信息；`annual_report` 三个 `*_file_id` 改三个 `*_path`；`post_skill_tag` 唯一键收窄。④ **建表段由 5 段压回 4 段**（§12.8）：`V1` **17 张**（`mth_demand` 前移，避免"为一张表开一个迁移文件"）、`V2` 授权与 4 视图、`V3`（M3）6 张、`V4`（M4）1 张；**`V5` 取消**。⑤ **同步改动**：§5.1 ERD、§5.2 实体清单（24 行，空号 24 个）、§5.3 关系清单（删 12 条、增 REL-31）、§6.1 分域总览（取消"分析"域——它已无独立表）、§6.2 全部表定义与小节编号（新增 6.2.6 报告侧）、§6.3 索引（删 14 条、增 6 条）、§6.4 视图去掉版本过滤、§7.1 主键（24 个空号）、§7.2 业务规则（删 REQ-27 两行）、§7.3 外键（两处多态例外全部替换）、§7.4 触发器（删 TR-02、P-05 改 P-06）、§8.1 枚举（删 6 行）、§8.2 格式（删预测批次号）、§8.3 缺失语义（16 列 → **15 列**）、§10 生命周期（删 4 行）、§11 外部依赖（删目标企业清单行）、§12.2 DB-CF-05、§12.3 新增 **DB-DV-07**、§12.4 DBCR-05 作废、**§12.7 重写为两轮登记**、**§12.8 重写为 4 段**、§13.1~13.3、附录任务影响。⑥ **记一条经验**（§12.7.3）：v0.10 曾判定 `job_post_history` / `target_enterprise` / `forecast_*` / `adj_*` / `sys_param_history`「删了 AC 不可验」而保留，本轮全部推翻——**判据 1 的前提是上游文档版本，上游删了需求就必须重跑一遍判据**（依据：人类评审 2026-11-27，选「24 张」+「直接从 spec 删除」；spec v2.0/v2.1） |
| **v0.16** | **2026-11-27** | **两处死引用清理（表结构、DDL、索引零变更）**：① `post_skill_tag.evidence_text` 的说明里引用了 **`AC-26`「下钻追溯到原文」**，该 AC 已随 spec v2.0 删除——改为「供人工回查抽取是否合理，属可用性设计不是可验条款」，并说明保留该列的理由（没有原文片段的标签无法被人核对）；② 本节（版本记录）之外的 `AC-26` 仅此一处，已确认无其他残留。**为什么这种改动也要升版本**：`db-design` 的字段说明是建表迁移的输入（§8.3 是「唯一输入」），说明里挂一个不存在的 AC 会让执行者以为漏了一条验收，进而回头翻 spec 找不到、再来问一轮（依据 `spec.md` v2.1，AC-23~28/33~36/48/62~64 已删） |
| **v0.17** | **2026-11-27** | **承 spec v2.2：登记 `ent_enterprise.track` 的空值语义（表结构、DDL、索引零变更）**。① **§6.2 的 `track` 列**说明补「NULL = 未判定（REQ-41），与『其他』（判过但不属四类）严格区分」——该列本就可空（`VARCHAR(8) NULL` + `CK-02` 五值），**无 DDL 变更、无新表、无新列**；② **§8.3 缺失语义清单补第 17 行**，登记「五值 / NULL」并写明查询侧写法（分子 `IN ('软件','数据','智能','云计算')`、分母 `IS NOT NULL`、未判定单列），同节「15 列全部已定」改「16 列」；③ 上游指针升 spec **v2.2**、`tasks.md` **v4.3**，关联版本行注明 REQ 37→38 / AC 50→51 但表仍 **24 张**，`target_enterprise`、`is_target`、`MET-05` 均不恢复。**为什么只有两行也要升版本**：§8.3 是建表与查询实现的唯一输入，`track` 可空却不登记「空值什么意思」，实现者会顺手按默认值思路填「其他」，把未知混进分子（依据 `spec.md` v2.2、REQ-41、AC-48） |
| **v0.18** | **2026-11-27** | **承 spec v2.3：SCN-07 恢复后仍不建表（表数仍 24，DDL 与索引零变更，视图 +1）**。① **§6.2.4 新增「`curriculum_gap` 课程缺口结论 —— 不建表」一节**，给三条独立判据：结论是派生值（DC-08）；无生命周期（REQ-28 审批 / REQ-29 归档在 v2.3 仍为空号）；硬塞 `course_update_suggestion` 不成立（其 `course_id` 为 `NOT NULL`，而缺口恰指「本校没有这门课」）。落点写实为 `ti-analysis` 计算 + 缓存（键含筛选条件与数据版本），并留下「将来要留历史再补 `curriculum_gap`」的字段草案；② **§6.2.5 改写 `adj_*` 三表的裁撤说明**——v0.15 的裁撤理由是「整场景删除」，v2.3 恢复分析能力后该理由不再成立，故改逐表说明各自失去的对象（`adj_package`↔「≥4 条」、`adj_suggestion`↔建议包形态、`adj_case`↔配套项目清单），结论仍是不建；③ **§12.7 新增 12.7.5「恢复了需求，但没恢复表」**，并明确本轮判据与前两轮不同——前两轮问「删了它有没有 AC 失效」，本轮问「这条需求需不需要表」，判据落在**「有没有人工作出的、需要留存的状态」**上，与 T-04「有需求且有落点故写库」形成同一条原则的两面；④ **DB-CUT-13 行补 v0.18 复核结论**，避免下一轮评审看到「SCN-07 恢复了但表还没回来」时重复讨论；⑤ **新增第 5 个跨服务只读视图 `v_course_skill_coverage`**（`course` → `knowledge_point` → `skill_tag` 三表投影，授 `ti_analysis` SELECT）——analysis 对课程三表无任何权限，REQ-27 的「覆盖对比」必须有这条读通道；**它必须建在 `V3` 段而非 `V2`**：三张底层表到 M3 才存在，给不存在的表建视图会直接报错，与「给不存在的表授权会留假记录」是同一类错误的两种表现（§12.8 的 S3 行与 §6.4 均已写明）。**记一条经验**：需求存在 ≠ 表必须存在——派生值随时可重算，落库只会多一份可能过期的副本（依据 `spec.md` v2.3、REQ-27、AC-33/34/35） |
| **v0.19** | **2026-11-27** | **订正 §6.2.1 `track` 的可空性与 §8.3 的 7 处陈旧计数（DDL 零变更——已发布的 `V1` 本就是 `VARCHAR(8) NULL`）**。① **实质订正**：§6.2.1 `ent_enterprise.track` 的「空 / 默认」写「否 / —」（不可空），与该行说明「NULL = 未判定」及 §8.3 第 17 行冲突；同表 `is_internal` 用的是「是 / NULL」，句式一致，可判定为填错而非设计分歧。已改「是 / NULL」。不改的后果是**指标静默算错**：MET-04 的目标企业占比以 `track IS NOT NULL` 为分母、未判定单列，若照「不可空」落成 `NOT NULL DEFAULT '其他'`，未判定企业会被并进「其他」，分母凑满而分子不变，占比永远偏高，且报表上少一档「未判定」，看起来数据更完整，无法自查；同时 T-04 判定失败的记录只能写「其他」，把「不知道」伪装成「判过但不属四类」。② **记账订正**：§8.3 表格实为 **17 行**（v0.15 去掉 `is_target`、v0.17 补入 `track`），但 7 处仍写 15/16 列——§7.2 的 DC-07 行、§8.3 的裁决状态段与「唯一输入」段、签署记录的比对基数和明细（明细合计原为 16，漏 `track`）、§12.8 的 S1 门禁、附录任务影响 1.3.0。全部改为 17。**这处不只是数字难看**：1.3.0 的判据就是「逐列比对」，按「15 行」执行会正好漏掉最后补入的两行，而首轮核对正是这样漏掉 `track` 却签了「一致」——已在签署记录里改为显式记录该发现与教训。③ **定性为订正而非裁决**：`track` 的可空性在 v0.17 已由 §8.3 第 17 行定死（`NULL` = 未判定），§6.2 只是漏改，故不新增 DB-CF/DB-TBD 编号，也不涉及任何表数、列数、REQ/AC 计数变化。**教训**：一处计数的滞后会让核对动作本身失效——而核对是"文档驱动建表"链条上唯一的拦截点（依据 `spec.md` v2.2 REQ-41/AC-48、BI-12；本文件 §8.3、§6.2.1、§12.8） |
| **v0.20** | **2026-11-30** | **`condition_expr` 的受控语法收敛为「单字段三形态」，原 `AND` 举例作废（表结构、DDL、索引、视图零变更）**。① **触发**：tasks P-44（`condition_expr` 无正式语法，两个举例互相矛盾）经人类裁决取方案 ①——只支持 `字段 IS NULL` / `字段 = '值'` / `字段 != '值'`，其余 40001。② **改动**：§6.2.3 的安全边界段落重写，删去 `headcount IS NULL AND education='未标注'` 与 `CITY_NOT_IN_LIST` 两个举例（前者需 `AND`、后者是具名谓词，均在拒收范围内），改为单字段形态并说明四条求值语义（`IS NULL` 不认空串、`!=` 遇 `NULL` 不命中、语法外一律 40001 不静默放行、解析成参数化条件而非拼接 SQL）。③ **为什么必须改而不是留个「举例而已」**：举例是配置人的抄写模板，`AND` 示例会让第一条真实规则就被 40001 拒收，实施时最可能的反应是「把校验放宽」而不是「改规则」。④ **连带**：`R__seed.sql` §3 播出 5 条基线规则（缺失 4 + 重复 1），其中 `缺失检测·招聘人数`（`headcount IS NULL`）与 `缺失检测·学历要求`（`education = '未标注'`）正是原 `AND` 举例拆开后的两条——口径不变，只是不能写在一行（依据：tasks P-44/P-48 裁决 2026-11-30；`spec.md` v2.3 REQ-07、AC-10；本文件 §6.2.3、§6.2.5） |
| **v0.21** | **2026-12-02** | **承 spec v2.4 / plan v0.32：`ent_enterprise.province` 值域由长三角四值放宽到全国 31 个省级行政区（DDL 变更 1 处，表数仍 24）**。① **实质变更**：`ck_ent_01` 由 `province IN ('江苏','浙江','上海','安徽')` 改为 31 个省级行政区的枚举，约束强度不降（仍是白名单，不是「任意字符串」）；已发布迁移 `V1` 不回改，新增 **`V6__widen_enterprise_province.sql`** 以 `DROP CHECK` + `ADD CONSTRAINT` 方式落地（`V1` 的 checksum 不破坏，历史库可平滑升级）。② §6.2.1 `province` 行与 §9 枚举汇总「省份」行同步改写；§1 定位去掉「长三角（苏浙沪皖）」。③ 索引 `ix_ent_prov_city` 不变——放宽值域不改查询形态，MET-08 仍按 (province, city) 过滤。**表结构其余部分、索引、视图、授权全部零变更**；本次不放宽任何其它枚举。 |
| **v0.22** | **2026-12-04** | **承 spec v2.8 / plan v0.38：裁撤报告侧，表 24 → 23 张、视图 6 → 5 个（无其他表结构变更、无新列、无索引变更）**。① **实体表**：§5 ENTITY-34 行标裁撤，§6.1 分域总览「报告 1 → 0」，§6.2.6 整节标存档（保留原文供历史迁移 `V4` 对照）；② **计数**：覆盖范围与 §5 的「15 张支撑/关联表 = 24 张」改为「14 张 = 23 张」；§7.3 的 `uk_report_year`、§8.3 的相关逐列语义、§9 的报告业务码表**随表作废**，行保留并标裁撤；③ **迁移**：**不回改 `V1`~`V7`**（迁移只前进），新增 `V8__drop_report_schema.sql`——`DROP USER 'ti_report'`、`DROP VIEW v_enterprise_for_report`（该视图只授过 `ti_report`，账号没了即无人可读，留着等于给未来挖坑）、`DROP TABLE annual_report`；④ **视图数 6 → 5**：`v_enterprise_for_report` 是报告侧专用，随之删除；⑤ **未改动**：其余 23 张表的列、索引、外键、权限模型、分段建表策略（`V1` 仍 17 张）、D-41（`sys_user_role` 允许 DELETE）——那与报告侧无关。 |
| **v0.23** | **2026-12-05** | **承 spec v3.0 / plan v0.40 / D-43：新增调用用量表 `ai_call_log`，表 23 → 24、视图 5 → 6（一张新表 + 一个只读视图 + 一组授权，既有 23 张表零改动）**。① **新增 `ai_call_log`**（§6.2.7）：`scene`/`model`/三个 token 列/`latency_ms`/`result`/`reason`/`task_id`/`occurred_at`，**只增不改不删**，无 `is_deleted`；token 列**允许 NULL 且 NULL≠0**（响应未带 `usage` 与「真的用了 0 token」是两件事）；保留 180 天，清理走 `ti_migrator` 而非运行账号。② **新增视图 `v_ai_config`**（§6.4）：两列 `param_key`/`param_value`，行过滤硬写 `param_key LIKE 'ai.llm.%'`——**不给 `ti_analysis` 授 `sys_param` 表权限**，否则等于放开整张参数表的读口子。③ **授权**（`V9__ai_config_and_usage.sql`）：`ti_analysis` 得 `ai_call_log` 的 SELECT/INSERT、`v_ai_config` 的 SELECT；`ti_system` 的既有 `sys_param` 权限不变。**不给任何运行账号 DELETE**。④ **顺带订正一处自相矛盾**：§6.1 原「系统 6 行 / 合计 24」分项相加实为 23（v2.8 删报告时合计未减），v0.23 新增一表后二者一致，统一钉为 **24**。⑤ **未改动**：其余 23 张表的列/索引/外键/约束，D-41 的 DELETE 白名单，分段建表策略。 |
| **v0.24** | **2026-12-05** | **订正 v0.23 遗留的三处计数与分段表述（DDL 零改动，`V9__ai_config_and_usage.sql` 内容不变）**。① **§6.1 合计行自相矛盾**：v0.23 写「S1 17 · S3 6 · S4 1 · V9 1」，相加为 **25**，与本行「合计 24」冲突。根因是 S4 的 `annual_report` 早在 v0.22 已随报告侧裁撤、由 `V8` drop，分段列却一直留着 `S4 1`——v0.23 只加了 `V9 1` 而没有把 S4 归零。改为「S1 17 · S3 6 · V9 1」= 24，并在 §12.8 的 S4 行标 0 张、补 S5（`V9`）行与门禁行。② **§12.8 合计等式**：「17 + 6 + 1 = 24」同样把已 drop 的 S4 算作 1 张，改为「17 + 6 + 0 + 1 = 24」。③ **§6.4 视图计数**：`v_enterprise_for_report` 已由 `V8` drop，却仍以正常行留在「六个视图」表内——表格实际 7 行、正文说 6 个。改为划删并注明「账号已 `DROP USER`，无人可读」，把「前四个随 V2」订正为「前三个随 V2」（V2 原建 4 个，删 1 剩 3），并补 `v_ai_config` 随 `V9` 建。**未改动**：24 张表的列/索引/外键/约束、`ai_call_log` 与 `v_ai_config` 的 DDL、D-41 的 DELETE 白名单、`V1`~`V8` 历史脚本。（依据：`plan.md` v0.41、`tasks.md` v4.76 的 1.3.14） |
| **v0.25** | **2026-12-06** | **承 spec v3.1 / plan v0.45：`v_ai_config` 的读名单由 1 个扩到 2 个（零 DDL、零表数变化，+1 条迁移的一行授权）**。① **新增 `V10__grant_v_ai_config_to_collection.sql`**：`GRANT SELECT ON v_ai_config TO 'ti_collection'`。T-05 导入字段映射建议由采集域发起，它读的是**同一份**配置与同一段密文，不是另配一套。② **§6.4 视图表**：`v_ai_config` 行的「消费者」由 `analysis` 改为 `analysis、collection`，授权列拆成 `ti_analysis`（`V9`）与 `ti_collection`（`V10`）两条，并补一段「读者扩到 2 个」的说明。③ **只补这一条**：不授 `sys_param` 表权限（边界同 v0.23）、不授 `ai_call_log`（归属未裁，`tasks.md` P-91）、不改视图 `DEFINER`、不给运行账号 `DELETE`。④ **`V9` 正文不回改**——迁移只前进，`V9` 注释里「不授 `ti_collection`」那句话描述的是 `V9` 执行时的名单，差异在 `V10` 头部一次性说明，否则后来者会据此删掉 `V10` 的授权。**未改动**：24 张表的列/索引/外键/约束、`V1`~`V9` 历史脚本、D-41 白名单。（依据：`spec.md` v3.1、`plan.md` v0.45、`tasks.md` v4.84 的 5.5.9） |
| **v0.26** | **2026-12-06** | **承人类裁决「数据导入的语义就是导入库里没有的数据」：`V11` 给采集域补企业/职位的 INSERT，无表结构变更（仍 24 张表、24 张表的结构一字未动）**。① **起因**：`V2` 只给 `ti_collection` 授了 `ent_enterprise` / `job_title` 的 SELECT，而治理域**没有企业/职位控制器**——那 19 家企业是早期手工 SQL 灌的，用户没有任何渠道为新企业建档，于是导入对全新客户表完全不可用。② **为什么取「补 INSERT」而不是「扁平化」**：把企业名直接存进 `job_post` 要改表（`job_title_id` NOT NULL 也要放开），且 `MET-04` = `COUNT(DISTINCT enterprise_id)` 当场失效，分析域所有按企业分组的 SQL 都要跟着改——比补一条授权贵得多。③ **边界**：只授 INSERT，**不授 UPDATE / DELETE**；「唯一写入口」降级为「两个写入口、职责不同」（治理维护既有、采集只新建）。④ **查重口径**：`uk_ent_name_norm(name_norm, is_deleted)` 是既有的唯一键，所以 find-or-create 的查询键必须也是 `name_norm`（只做去首尾空白），否则会撞上「按 `name` 查不到 → 插入撞唯一键 → 重查还是查不到」的死循环。`job_title` 无业务唯一键（db-design 明确「同一企业同名职位可多条」），故只能是「先查再插」，极端并发可能建出两条——已登记为已知限制。⑤ **未改动**：表结构、索引、约束、`V1`~`V10` 历史脚本、`ai_call_log` 与 `v_ai_config` 的 DDL、D-41 白名单。（依据：`spec.md` v3.2、`plan.md` v0.46、`tasks.md` v4.85 的 3.1.14、`V11__grant_enterprise_write_to_collection.sql`） |
| **v0.27** | **2026-12-07** | **承人类裁决「授权 + 开关」：`V12` 给治理域补 `v_ai_config` 的 SELECT，零 DDL、零表数变化（仍 24 张表）**。① **起因是真机证据，不是推演**：`POST /api/v1/governance/tags/suggest` 返回「模型不可用：未配置 `ti.llm.base-url`」，而同一时刻 `GET /api/v1/analysis/ai-config` 显示 `configured=true` / `usable=true`、五个键的 `sources` 全为「数据库」——**配置是好的，缺的是治理域读它的通道**。`TagMappingService` 已把 `prompts/T-02.md` 正文接进请求，所以降级原因也从「没提示词」变成了「没地址」：这两件事必须分开归因，否则会误以为提示词还没接。② **`V12__grant_v_ai_config_to_governance.sql`**：`GRANT SELECT ON v_ai_config TO 'ti_governance'`，只补这一条。③ **开关与授权必须成对**：部署层给 `ti-governance` 注入 `TI_LLM_CONFIG_SOURCE=db`（对应 `ti.llm.config-source`）与 `TI_SECRET_KEY`（解 `ai.llm.api_key_enc`，须与 analysis / collection / system 三个容器同值）。只给其一时**不会报错**——前者缺＝`LlmAutoConfiguration` 走 `StaticLlmConfigSource`，读不到库里的新值；后者缺＝读到密文解不开，按「密钥不可用」降级。④ **§6.4 补「读者由 2 个扩到 3 个」一段**，写明不授 `sys_param` 表权限、不授 `ai_call_log`（治理域用量归属同 P-91，未裁）、不改视图 `DEFINER`。⑤ **未改动**：24 张表的列/索引/外键/约束、`V1`~`V11` 历史脚本、D-41 白名单、`v_ai_config` 的行过滤与 `DEFINER`。（依据：`spec.md` v3.3、`plan.md` v0.51、`tasks.md` v4.90 的 5.5.10、`deploy/dev/docker-compose.yml`） |
| **v0.28** | **2026-12-07** | **承用户裁决「导入时就打标、详情里看得见」：`V13` 给 `imp_row_result` 补 2 列、给采集域补 2 条授权、播种外部标签候选集（表数仍 24，只有列与授权变化）**。① **为什么结果落 `imp_row_result` 而不新建明细表**：打标结果要回答的是「这一行打了什么」，行号是天然主键；另建 `imp_row_tag` 只会多一次 join，且它在打标失败时还得再造一套错误载体。标签与帖的**多对多关系**已经由 `post_skill_tag` 承载，两处不重复。② **`tag_names` 与 `tag_error` 必须分列**：`tag_names` 空且 `tag_error` 空＝「判定为不相关」，`tag_error` 非空＝「没判成」，前者是结论、后者是故障；合成一列就只能用空串同时表达两种含义（BI-09、BI-12 要防的正是这个）。③ **两条授权都只加不扩**：`SELECT skill_tag`（读候选集）、`INSERT post_skill_tag`（写命中关系），**都不含 UPDATE / DELETE**；`skill_tag` 的写权限仍只在治理域，采集域连 INSERT 都没有——这也正是「候选集必须预置成闭集」的另一个理由（BI-13）：开放抽取要建新标签，就得给采集域开 `skill_tag` 写入，等于让导入线程可以扩统计口径。④ **种子只覆盖四个方向**：软件、数据、人工智能、云计算，`create_source='抽取产生'`、`mapped_to_id` 全 NULL。种子的作用是**把「不符合就不打」变成可验证的状态**：没有闭集时，模型的每次输出都「符合」，这个分支永远测不到。⑤ **未改动**：`skill_tag` / `post_skill_tag` 的列与约束、24 张表的其余结构、`V1`~`V12` 历史脚本、D-41 白名单、`imp_row_result` 既有 7 列。（依据：`spec.md` v3.4 的 REQ-50 / BI-13、`plan.md` v0.52 的 5.1、`tasks.md` v4.91 的 5.3.11~5.3.14） |
| **v0.29** | **2026-12-08** | **承用户裁决「技能点勾了不能确定……库中没有的技能可以新建，有的应该可以直接选择」：`kp_skill_tag` 补 `is_deleted`（`V14`），覆盖率视图同步过滤（表数仍 24，视图仍 6，只加一列）**。① **原设计的「纯关联表」不成立**：注释写「只增删、不改，删除即物理删除」，但 `ti_resource` 对这张表只有 `SELECT/INSERT/UPDATE`（V3 §F），`D-41` 的物理删除白名单只有 `sys_user_role`——两边对不上，实现只能「只补不撤」，界面上取消勾选保存后什么也不会发生。② **为什么是软删而不是补 DELETE 授权**：补授权等于把「业务表不做物理删」这条从一处例外改成按需可开，且 `kp_skill_tag` 的行承载的是「这门课覆盖了这个标签」的事实，删掉就再也答不出「以前覆盖过没有」。③ **UK-15 保持不含 `is_deleted`**：`(knowledge_point_id, skill_tag_id)` 仍然唯一，恢复关联时 UPDATE 置 0 而不是插新行；把它加进唯一键会让同一对关系出现「一行已删 + 一行有效」的历史，视图还得额外去重。④ **视图口径必须跟着改**：`v_course_skill_coverage` 是 `ti_analysis` 读课程覆盖的唯一入口，不过滤软删会让 REQ-27 把已解除的覆盖算成覆盖；`V14` 用 `CREATE OR REPLACE` 重写、只加 `ks.is_deleted = 0`，列 / DEFINER / 授权都不动。⑤ **未改动**：`knowledge_point` 的编码规则与 `uk_kp_code`、`skill_tag`、覆盖率分子分母定义、其余 23 张表、`V1`~`V13` 历史脚本 |
| **v0.30** | **2026-12-08** | **承用户裁决「这个课程应该可以删除」：`course` 章节补删除语义（软删 + 级联 `knowledge_point`），**零 DDL、零授权、零脚本**（表数仍 24，`V1`~`V14` 一字不改）**。① **不需要新列**：`course` / `knowledge_point` 早有通用列 `is_deleted`（§6.0），`uk_course_name` 也早就写成 `(name, is_deleted)`；缺的只是「谁来置位」，不是「往哪儿置位」。② **不需要新授权**：`ti_resource` 对两张表已有 `SELECT/INSERT/UPDATE`（`V3` §F），逻辑删除走的是 UPDATE——`D-41` 的物理删除白名单因此一个字都不用动。③ **级联是必须的**：`knowledge_point.course_id` 非空，只删课程行会留下一批「界面看不见、分母里还在」的技能点（`CoverageService` 取全表），而 `v_course_skill_coverage` 按 `c.is_deleted=0` 过滤，于是本地与 AI 侧报出两个分母。④ **`kp_skill_tag` 不动**：视图与 `tagsOf` 都经 `kp.is_deleted=0` 过滤，孤儿关联行既不参与统计也查不出来。⑤ **同名课名的边界经真机订正**：`(name, is_deleted)` 只容一条已删记录，但活行与已删行是两行——**删掉「X」能重建「X」**（初稿写反了），撞 1062 的是**再删那门重建的同名课程**；应用层须翻成「该课名已存在一条已删除记录，需先归档」（`409/40901`），清理旧行仍归 `ti_migrator`。⑥ **未改动**：§6.2 其余表结构、§6.3 索引（含 `uk_course_name` / `uk_kp_code`）、§6.4 视图、§7 外键与 TR-01、D-41 白名单、24 张表 / 6 个视图计数。（依据：`spec.md` v3.8 的 SCN-06 1c 与 AC-74/AC-75、`plan.md` v0.57 的 6.2 `DELETE` 行） |
| **v0.31** | **2026-12-08** | **承实机反馈（删「1」被拒，提示「需由管理员归档那条旧记录后再删」）：把 v0.30 的「同一课名只能删一次」改为「软删时腾名」，删除不再可能因唯一键失败（表数仍 24、视图仍 6、`V1`~`V14` 一字不改、零授权变更）**。① **v0.30 记的是实情，但结论是死路**：`uk_course_name (name, is_deleted)` 只容一条已删记录，「删 X → 建 X → 再删 X」第二次必撞 1062，而 `ti_resource` 对 `course` 没有 `DELETE`、界面上也没有归档入口——第一门被卡住的课就永远删不掉，等于要使用者去替唯一键收拾。② **改的是写入值，不是结构**：软删时同一事务内先把 `name` 改成「原名（已删除#id）」（`VARCHAR(120)` 装不下则按码点截断原名、保留后缀），再置 `is_deleted=1`。`(原名（已删除#id）,1)` 与后续活行 `(X,0)` 互不阻塞，同一课名可以反复删；每条已删行的名字都带自己的 id，彼此也不会撞键。③ **为什么不改 DBD-04 的索引**：`(name, is_deleted)` 是 MySQL 下「只约束活行」的标准写法（没有部分索引），换 `is_deleted` 语义要改全库通用列口径；腾名只动一条 UPDATE，`D-41`、授权、索引全部原样。④ **`409/40901` 收窄**：不再表示「同一课名不能重复删除」，只剩「腾名后的课名与另一门**活**课程重名」这一极端边界。⑤ **同步改写两处口径**：§10 的 DBD-04 与 DB-R-02 原文写的是「二次删除需先归档（`ti_migrator`）」，现改为「删除时把业务键腾出」，并注明 `enterprise` / `job_title` / `skill_tag` 仍是老状态、归档仍是那三张表的出路。⑥ **未改动**：`uk_course_name` / `uk_kp_code` 定义、级联范围（`knowledge_point` 同事务置位）、`kp_skill_tag` 不置位、§6.4 视图、§7 外键与 TR-01、D-41 白名单、24 张表 / 6 个视图计数。（依据：`spec.md` v3.9 的 SCN-06 1c 与 AC-75、`plan.md` v0.58 的 6.2 `DELETE` 行） |
| **v0.32** | **2026-12-08** | **承用户裁决「admin 是超级管理员，拥有最高权限，可以审批所有人的包括自己」：撤销 `course_update_suggestion` 的 `CK-57`（`V15`），自批判断退回领域层（表数仍 24、视图仍 6、零授权变更、零列变更）**。① **这条约束挡在超管前面**：`CK-57` 是 `CHECK (approver_id IS NULL OR approver_id <> proposer_id)`，只看得见两个 id；只要它在，超管审批自己提交的建议就撞库层报错，业务层放不放行都无意义——真机上表现成 500，而不是「不允许」。② **为什么不是「给约束开个口子」**：把 `admin` 的 id 写进 `CHECK` 等于把账号数据当 schema，换库即失效；`V15` 因此整条撤掉，判断回到 `CourseUpdateSuggestion.decide`，由接口层传 `isSuperAdmin()` 决定放不放——这也是领域层第一次引入「是否允许自批」这个入参，领域仍不解析角色。③ **代价要写清**：本表从此只剩 `CK-54/55/56/58` 四条库层约束，自批不再有数据库兜底；一旦有人绕过 Service 直接 `UPDATE` 表，可以写出 `approver_id = proposer_id` 的行。可接受的原因是本表写入路径只有一条（`CourseUpdateSuggestionRepositoryImpl`），且 `sys_op_log` 留痕仍在。④ **不改 `V3`**：已执行脚本受 Flyway checksum 保护；新库按 `V3` 建约束、再按 `V15` 撤，最终状态一致。⑤ **真机验收**：`V15` 执行后 `information_schema.check_constraints` 里 `ck_cus_57` 消失（只剩 `ck_cus_54/55/56`），超管 `POST /course-suggestions/9/review`（自提自批）返回 **200**。⑥ **未改动**：`approver_id` / `approved_at` 两列、`FK-46`、`CK-54/55/56/58`、`sys_approval` 的 `CK-76`（三员分立的双人复核，与本节无关也不得混用）、§6.2 其余表、§7 外键与 TR-01、D-41 白名单、24 张表 / 6 个视图计数。（依据：`spec.md` v3.12 的 4.4 第 4 条与 REQ-26、`plan.md` v0.61 的 7.1、`tasks.md` v5.02 的 1.3.14 与 2.3.9） |
| **v0.33** | **2026-12-08** | **承用户裁决「先做 MET-09/MET-04/MET-08/MET-10 这四项」：新增 `V16`，三个指标数据源视图 + 三条 `ti_analysis` SELECT，零 DDL（表仍 24、视图 6 → 9、运行账号仍 6）**。① **根因不是算法缺，是通道缺**：`MetricCalculator.calcEnterpriseCount` / `calcRegionRange` / `calcDataQuality` 三个方法连同用例早就存在，缺的是 `ent_enterprise` / `job_post.work_city` / `imp_row_result` 的读通道——`ti_analysis` 对这三张表连 SELECT 都没有，于是三个指标在真机上长期返回 `value=null`。② **三项可选做法里取「一指标一视图」**：授表权限会让 analysis 读到全量 JD 正文（`job_post` 表权限一次给出全部列），给 `v_post_for_analysis` 加列则等于给所有持有它的账号一并扩权、还给四条既有聚合各加一个 `ent_enterprise` 的 join；新视图各自只授 `ti_analysis`，越权面最小。③ **`v_enterprise_for_analysis` 不复活 `v_enterprise_for_report`**：后者已由 `V8` 随报告侧裁撤 drop，读者已不存在；沿用旧名会让「报告侧」这个失效的消费目的留在 schema 里。列里带 `track` 是为 REQ-41 的赛道分布预留（本版不读），同属企业维度，不另开第二次越权评审。④ **MET-10 的口径在本轮才被钉死**：spec 原文只说「软件相关岗位占导入全部数据的占比」，没定义「软件相关」。人类裁决取「已归入三类之一」，已回写 `spec.md` v3.14——**这条不是实现细节，是业务口径**，所以进 spec 而不是只写在代码注释里。随之 `v_import_row_for_analysis` 的行过滤写死 `result = '成功'`：失败行属于导入质量，不属于数据覆盖，放进分母会把被拒收的行算成数据。⑤ **未改动**：`V1`~`V15` 一字不改（迁移只前进）、任何表的列与索引、`D-41` 零 DELETE 白名单、`sys_param` 与 `v_ai_config` 的授权链、§6.4 既有六个视图的列集合。（依据：`spec.md` v3.14 的 MET-10 行、`plan.md` v0.63 的 6.3、`tasks.md` v5.04 的 1.3.16 与 5.1.8） |
| **v0.34** | **2026-12-10** | **承用户裁决（归一弹窗「再加一个其他大类」+ 选「全链路做」）：新增 `V17` 放开 `std_position.category` 值域，CK-07 三值 → 四值（表仍 24 张、视图仍 9 个、授权零变化）**。① **改的是 CHECK 不是列**：`category` 仍是 `VARCHAR(16) NOT NULL`，索引 `ix_std_cat (category, status)` 不动——多一个枚举值不影响索引结构，MET-06 的 `WHERE category IN (前三类)` 由查询侧收窄，不靠库。② **`V1` 不回改**：`ck_std_07` 在 `V1__init_schema.sql` 第 76 行，Flyway checksum 锁死；`V17` 先 DROP 再 ADD，使存量库与新库最终态一致（同 `V15` 撤销 `ck_cus_57` 的手法）。③ **为什么不开字典表**：「值域走 CHECK、口径走常量类」是 `DB-CUT-14` 的既有口径，为一个值建表会把 1:1 单值分类拆成两张表，还会引出一套维护界面——超出本轮范围（宪法 §4 极简）。④ **授权与视图零变化**：`std_position` 的写权限仍在 governance，`v_post_for_analysis` 等视图不读 `category`，`V17` 不含任何 `GRANT`。⑤ **未改动**：`V1`~`V16` 一字不改、24 张表与 9 个视图计数、`D-41` 零 DELETE 白名单、`ck_std_08/09/10`。（依据：`spec.md` v3.19 的 AS-06 / MET-06 / MET-10、`plan.md` v0.70 的 `PositionCategory`、`tasks.md` v5.11 的 2.1.4） |
| **v0.35** | **2026-12-10** | **承用户二次裁决（「加上一个可以直接选的类，就叫其他，不需要你在其他类下面加具体的」）：新增 `V18` 把 `V17` 的占位岗改名为兜底项本身（表仍 24 张、视图仍 9 个、约束与授权零变化，只改一行数据的 `name` / `name_norm`）**。① **`V17` 的问题不是放开了值域，而是它顺手插了一条带具体职位名的基线岗位**——为了让界面上的第四分组能被点开，结果「其他」看起来像一个装着具体岗位的第四类产业，与 spec v3.20「兜底项」的语义相反。② **为什么不能只删那行**：下拉的 `<option value=std_position.id>` 需要一条真实行承载 id，且空分组不渲染；「其他」要能选，就必须有一行 `name='其他'`。③ **为什么改名而不是软删重插**：`id=193` 已被归一接口引用；软删后新建会撞 `uk_std_name_norm (name_norm, is_deleted)` 的「同名只容一条已删」语义，还留下垃圾行。④ **`is_ai_related=0`**：落到「其他」的岗不是前三类岗，判 0 是结论；置 `NULL` 会进 `findPendingAiJudge`，让模型去判一个非岗位。⑤ **未改动**：`ck_std_07` 四值、`ix_std_cat`、`ck_std_08/09/10`、`V1`~`V17`、24 张表与 9 个视图、`D-41` 零 DELETE 白名单、任何 `GRANT`。（依据：`spec.md` v3.20 的 AS-06、`plan.md` v0.71、`tasks.md` v5.12 的 1.3.18） |
| **v0.36** | **2026-12-10** | **承用户裁决「把这个角色删除吧，不需要了」：新增 `V19` 删 `SEC_ADMIN` 角色行与映射、软删 `sec` 账号（表仍 24 张、视图仍 9 个、`ck_role_71` 四值不变、零建表）**。① **删行为什么要迁移而不能走接口**：`V2` 只给 `ti_system` 授了 `sys_role` 的 `SELECT/INSERT/UPDATE`，`V7` 的 `DELETE` 白名单只有 `sys_user_role`（D-41）——没有任何运行期接口能删掉角色字典行，也不该有：角色是封闭枚举，收缩属 DDL 级变更。故 `V19` 以 `ti_migrator` 执行，是 D-41 的一处**有据例外**（一次性字典收缩 + 可审计）。② **顺序不能反**：`fk_ur_56` 是 `ON DELETE RESTRICT`，先删 `sys_user_role` 再删 `sys_role`，否则 `1451`。③ **角色行物理删、账号软删**：`sys_role` 无 `is_deleted` 且不该新增——软删会让 `RoleCode.of('SEC_ADMIN')` 读出枚举里不存在的值；账号走 `sys_user.is_deleted=1`，历史操作日志保留。④ **种子必须同步删**：`R__seed.sql` 是 repeatable 迁移，下次启动会重跑，种子里的 `SEC_ADMIN` 行不删就会被 `INSERT IGNORE` 插回。⑤ **保留「安全管理」类别与 `SECURITY_POLICY_CONFIGURE` 权限点**：三员分立条款未撤（spec v3.22 用户裁决），矩阵中该行改为全列 `—`，将来恢复角色只补一列。⑥ **未改动**：24 张表、9 个视图、`ck_role_71` 四值、其余 `GRANT`、`V1`~`V18`。（依据：`spec.md` v3.22 的 4.1 / 4.2 / 4.4 / OI-04、`plan.md` v0.72、`tasks.md` v5.13 的 1.3.19） |
