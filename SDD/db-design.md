# db-design.md — 南京工业职业技术大学产业数据库与人才需求预测系统（数据库设计）

> **状态：** 草案 v0.8（待评审）
> **上游依据：** `spec.md` v1.8（业务事实唯一来源）、`plan.md` v0.19（技术方案）、`tasks.md` v2.7（数据库基线任务）
> **优先级链：** `constitution.md` > `AGENTS.md` > `spec.md` > `plan.md` > `tasks.md` > 本文件 > 既有代码
> **本文件不做的事：** 不新增、不修改业务需求；不选择 ORM、不写代码、不做性能优化实现与运维实施方案。凡与 `spec.md` 冲突，一律以 `spec.md` 为准，冲突登记于 §12.2。

---

## 1. 文档元信息

| 项 | 内容 |
| --- | --- |
| 项目代号 | TalentInsight |
| 文档版本 | v0.8 |
| 状态 | 草案，待评审（评审签署规则沿用 `spec.md` 14.2） |
| 作者 | 数据库架构师（AI 协作产出，**需人类评审签署**；签署人待定） |
| 日期 | 2026-11-26 |
| 关联需求文档版本 | `spec.md` v1.8 |
| 关联技术方案版本 | `plan.md` v0.19（2.6 工程目录结构 + S-06 出站调用、6.3 前端视图对齐、2.5 实现层库、4.1/5.3 抽取触发与视图划分；v0.19 仅订正 11.2 的一处任务号引用） |
| 关联任务清单版本 | `tasks.md` v2.7（数据库基线 = 1.3.1/1.3.2/1.3.4~1.3.10；原 1.3.3 已拆为 1.3.9/1.3.10） |
| 数据库 | MySQL 8.0 / InnoDB，单实例单库 |
| 覆盖范围 | spec 附录 B 全部 9 个业务实体（ENTITY-01~09）＋ 39 张支撑/关联表；REQ-01~REQ-46、BI-01~BI-12、DC-01~DC-10、MET-01~MET-10 全部落点 |

**本轮已裁决的三项结构取舍（人类裁决，2026-11-24）：**

| 编号 | 议题 | 裁决 | 后果 |
| --- | --- | --- | --- |
| DBD-01 | `job_post` 年度 RANGE 分区 ↔ 唯一约束冲突 | **不分区，保留唯一约束** | 与 plan 4.3 / tasks 1.3.1 形成偏差 DB-DV-01；**已回改**（plan v0.9 4.3、tasks v1.2 1.3.1）；归档改用「逻辑删除 + 授权账号定期物理清理」（§10） |
| DBD-02 | 「标识」文本 vs BIGINT 主键 | **BIGINT 自增代理主键 + 业务唯一键** | 附录 B.0 的「文本标识」按业务概念理解，物理主键统一 BIGINT（§4.3） |
| DBD-03 | 附录 B 未覆盖但实现必需的结构 | **在本文档补齐，逐项标注「归纳/待确认」，并输出回补 spec 的 CR 清单** | 见 §12.4 DBCR-01~DBCR-05 |
| DBD-04 | 逻辑删除（无物理 `DELETE` 授权）与唯一键冲突 | **`is_deleted` 并入唯一键**：`(业务键, is_deleted)` | 同一业务键最多允许一条已删记录；二次删除需先归档（§10、DB-R-02） |
| DBD-05 | 紧缺/关联分析结果是否落库 | **不落库，实时计算**；仅预测结果落库 | 对 plan 4.4 的偏差（DB-CF-05）；理由见 §12.1 DB-TBD-02 |

---

## 2. 设计背景与目标

### 2.1 业务背景（摘自 spec 2.1，不重复论证）

系统聚焦长三角（苏浙沪皖）软件和信息技术服务业，贯通「采集—岗位与技能分析—需求预测—课程与资源建设—报告输出」闭环，为软件工程专业动态调整提供数据支撑。数据的可信度取决于三件事：**来源可追溯**（BI-01）、**口径唯一**（BI-11）、**未就绪可辨识**（BI-09、BI-12）。数据库设计因此不是"把字段存下来"，而是把这三条不变量变成结构性保证。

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
    job_post       ||--o{ job_post_history : "快照留痕"
    job_post       ||--o{ post_skill_tag : "抽取出的标签"
    skill_tag      ||--o{ post_skill_tag : "被要求"
    skill_tag      ||--o{ skill_tag : "映射(外部→课程)"
    skill_tag      ||--o{ skill_tag_dimension : "归属维度"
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
2. `job_post` 与 `skill_tag` 之间**必须是关联表**：一条帖子可要求多个标签（MET-02 频次）、一个标签出现在多条帖子（D-31 共现、REQ-21 下钻）。这层关联在附录 B 中未列字段，属归纳（ENTITY-11，DBCR-02）。
3. 课程技能标签与外部技能标签**同一张表、`tag_type` 区分**：BI-05 要求"同一技能不得存在两条"，若拆两张表就无法用一条唯一索引保证。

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
| ENTITY-10 | 发布帖快照历史 | `job_post_history` | collection | plan 4.2（BI-02 留痕） | 归纳 |
| ENTITY-11 | 发布帖-技能关联 | `post_skill_tag` | analysis | REQ-14/17/21、plan 3.2 | 归纳（DBCR-02） |
| ENTITY-12 | 标签分类维度 | `skill_tag_dimension` | governance | BI-05、AC-20 | 归纳 |
| ENTITY-13 | 知识技能点-标签关联 | `kp_skill_tag` | resource | 附录 B.7 多值、REQ-23 | 归纳 |
| ENTITY-14 | 项目案例-技能点关联 | `case_kp` | resource | D-30、plan 4.2 | 已确认（plan 列名） |
| ENTITY-15 | 资源文件 | `resource_file` | resource | 附录 B.7「资源文件」 | 归纳 |
| ENTITY-16 | 企业别名 | `ent_alias` | governance | plan 5.2（归一建议可解释） | 归纳 |
| ENTITY-17 | 标准岗位别名 | `std_position_alias` | governance | plan 5.2 | 归纳 |
| ENTITY-18 | 目标企业清单 | `target_enterprise` | governance | MET-05、OI-12 | 待确认（清单未提供） |
| ENTITY-19 | 导入任务 | `imp_task` | collection | REQ-02、plan 4.2 | 归纳 |
| ENTITY-20 | 导入逐行结果 | `imp_row_result` | collection | REQ-02、AC-01/AC-02 | 归纳 |
| ENTITY-21 | 导入字段映射 | `imp_field_map` | collection | plan 4.2/6.2（C.3 置信度不纳入） | 归纳 |
| ENTITY-22 | 清洗规则 | `dq_rule` | governance | REQ-07 | 归纳 |
| ENTITY-23 | 清洗规则执行 | `dq_rule_run` | governance | REQ-07 | 归纳 |
| ENTITY-24 | 清洗前后对照 | `dq_fix_log` | governance | REQ-07「保留处理前后对照」 | 归纳 |
| ENTITY-25 | 质量问题台账 | `dq_issue` | governance | REQ-06/08/09、plan 4.2 | 归纳 |
| ENTITY-26 | 预测批次 | `forecast_batch` | analysis | REQ-18、AC-64 | 归纳 |
| ENTITY-27 | 预测结果 | `forecast_result` | analysis | REQ-19/20 | 归纳 |
| ENTITY-28 | 模型版本 | `model_version` | analysis | D-34、AC-63 | 归纳 |
| ENTITY-29 | 模型评估记录 | `model_eval` | analysis | REQ-22、AC-27/AC-62 | 归纳 |
| ENTITY-30 | 课程更新建议 | `course_update_suggestion` | resource | REQ-25/26 | 归纳 |
| ENTITY-31 | 年度建议包 | `adj_package` | resource | REQ-27「≥4 条」 | 归纳 |
| ENTITY-32 | 专业调整建议 | `adj_suggestion` | resource | REQ-27~29、plan 4.2 | 归纳 |
| ENTITY-33 | 建议-项目案例关联 | `adj_case` | resource | REQ-27「配套项目清单」 | 归纳 |
| ENTITY-34 | 年度报告 | `annual_report` | report | REQ-30~32、plan 4.2 | 归纳 |
| ENTITY-35 | 报告文件 | `report_file` | report | REQ-31 三格式 | 归纳 |
| ENTITY-36 | 账号 | `sys_user` | system | REQ-33、plan 4.2 | 归纳 |
| ENTITY-37 | 角色 | `sys_role` | system | spec 4.1 六角色 | 归纳 |
| ENTITY-38 | 权限点 | `sys_perm` | system | spec 4.4 矩阵 24 行 | 归纳 |
| ENTITY-39 | 账号-角色 | `sys_user_role` | system | REQ-33 | 归纳 |
| ENTITY-40 | 角色-权限 | `sys_role_perm` | system | REQ-33 | 归纳 |
| ENTITY-41 | 复核/授权申请 | `sys_approval` | system | REQ-35、spec 4.4 授权审批 | 归纳 |
| ENTITY-42 | 操作日志 | `sys_op_log` | system | REQ-36、plan 4.2 | 归纳 |
| ENTITY-43 | 登录日志 | `sys_login_log` | system | REQ-36「登录与操作日志」 | 归纳 |
| ENTITY-44 | 系统参数 | `sys_param` | system | REQ-22 周期可配、OI-07/OI-11 | 归纳 |
| ENTITY-45 | 参数变更历史 | `sys_param_history` | system | OI-11「改动留痕」 | 归纳 |
| ENTITY-46 | 字典 | `sys_dict` | system | tasks 1.3.2 种子字典 | 归纳 |
| ENTITY-47 | 字典项 | `sys_dict_item` | system | tasks 1.3.2 | 归纳 |
| ENTITY-48 | 指标口径目录 | `metric_catalog` | analysis | BI-11、plan 6.2 `/metric-catalog` | 归纳 |

> 计数：9 个业务实体 + 39 张支撑/关联表 = 48 张表。`tasks.md` 自 v1.2 起已按 DB-DV-04 改为 39 张；v2.0 又把建库任务拆细为 1.3.1（九实体）、1.3.6（组 A 支撑表）、1.3.7（组 B 支撑表）、1.3.8（索引/唯一键/外键）。**两文档计数已一致**，不再存在差异。

### 5.3 关系清单

| REL | 关系 | 基数 | 实现 | 来源 |
| --- | --- | --- | --- | --- |
| REL-01 | 企业—企业职位 | 1:N | `job_title.enterprise_id` FK NOT NULL | 附录 B.3 |
| REL-02 | 标准岗位—企业职位 | 1:N（可空） | `job_title.std_position_id` FK NULL | 附录 B.3、BI-04 |
| REL-03 | 企业职位—发布帖 | 1:N | `job_post.job_title_id` FK NOT NULL | **归纳**（附录 B 未定义；无此关联则归一结果无法回溯到帖子，AC-06 不可验，DBCR-01） |
| REL-04 | 发布帖—快照历史 | 1:N | `job_post_history.post_id` | plan 4.2、BI-02 |
| REL-05 | 发布帖—技能标签 | M:N | `post_skill_tag` | REQ-14/17、MET-02/07、D-31 |
| REL-06 | 企业—月度需求 | 1:N | `mth_demand.enterprise_id` | 附录 B.5、BI-03 |
| REL-07 | 标准岗位—月度需求 | 1:N | `mth_demand.std_position_id` | 附录 B.5、BI-03 |
| REL-08 | 技能标签—技能标签 | 自引用 1:N | `skill_tag.mapped_to_id` | 附录 B.6、BI-10 |
| REL-09 | 技能标签—分类维度 | M:N | `skill_tag_dimension` | BI-05、AC-20 |
| REL-10 | 课程—知识技能点 | 1:N | `knowledge_point.course_id` | 附录 B.7 |
| REL-11 | 知识技能点—课程技能标签 | M:N | `kp_skill_tag` | 附录 B.7「多值」、REQ-23 |
| REL-12 | 项目案例—知识技能点 | M:N | `case_kp` | D-30、AC-60 |
| REL-13 | 项目案例—资源文件 | N:1 | `project_case.file_id` | 附录 B.7、D-32「可下载」 |
| REL-14 | 导入任务—逐行结果 | 1:N | `imp_row_result.task_id` | REQ-02、AC-01/02 |
| REL-15 | 导入任务—字段映射 | 1:N | `imp_field_map.task_id` | plan 4.2/6.2 |
| REL-16 | 清洗规则—执行记录 | 1:N | `dq_rule_run.rule_id` | REQ-07 |
| REL-17 | 执行记录—前后对照 | 1:N | `dq_fix_log.run_id` | REQ-07 |
| REL-18 | 导入任务—质量问题 | 1:N | `dq_issue.task_id` | REQ-06/09 |
| REL-19 | 模型版本—预测批次 | 1:N | `forecast_batch.model_version_id` | REQ-18、D-34 |
| REL-20 | 预测批次—预测结果 | 1:N | `forecast_result.batch_id` | REQ-19/20 |
| REL-21 | 模型版本—评估记录 | 1:N | `model_eval.model_version_id` | REQ-22、AC-62 |
| REL-22 | 课程—课程更新建议 | 1:N | `course_update_suggestion.course_id` | REQ-25 |
| REL-23 | 年度建议包—调整建议 | 1:N | `adj_suggestion.package_id` | REQ-27 |
| REL-24 | 调整建议—项目案例 | M:N | `adj_case` | REQ-27 配套项目清单 |
| REL-25 | 年度报告—报告文件 | 1:N（≤3） | `report_file.report_id` | REQ-31 |
| REL-26 | 报告文件—资源文件 | N:1 | `report_file.file_id` | REQ-31 |
| REL-27 | 账号—角色 | M:N | `sys_user_role` | REQ-33 |
| REL-28 | 角色—权限点 | M:N | `sys_role_perm` | REQ-33、spec 4.4 |
| REL-29 | 账号—复核申请 | 1:N | `sys_approval.applicant_id / approver_id` | REQ-35 |
| REL-30 | 目标企业清单—企业 | N:1（可空） | `target_enterprise.enterprise_id` | MET-05、OI-12 |
| REL-31 | 企业—企业别名 | 1:N | `ent_alias.enterprise_id` | plan 5.2 |
| REL-32 | 标准岗位—岗位别名 | 1:N | `std_position_alias.std_position_id` | plan 5.2 |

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
| 枚举列 | 统一 `VARCHAR`，不用 `ENUM` 类型：① `ENUM` 有隐式序号，插入非法值在非严格模式下会静默存空串，与"失败显式"相悖；② 值域写在 `CHECK` 里可被 grep、可被评审 diff。封闭枚举加 `CHECK`，可扩展枚举走字典表（§8.1） |
| 时间 | `DATETIME(3)`，会话 `time_zone = '+08:00'`；统计月份 `CHAR(7)` 形如 `2026-11` |
| 缺失 | 一律 `NULL` + 显式状态列或书面约定，**禁止 0 / 空串**（DC-07） |
| 外键 | 单库内**默认使用外键**（`ON DELETE RESTRICT` / `ON UPDATE RESTRICT`）。理由：单库单实例、无分库分表前提，引用完整性用数据库保证成本最低。不使用外键的例外只有两处，均已在 §7.3 说明 |
| 删除 | 业务表只做逻辑删除；物理删除仅由 `ti_migrator` 在归档场景执行（tasks 1.3.9、§10） |
| 派生列 | 仅 `job_post.stat_month` 使用 STORED 生成列（由 `original_publish_time` 推导），保证统计月份与发布时间不会各写一份 |

### 6.1 分域总览（48 张表）

| 域 | 表数 | 表 | 归属服务（写权限） |
| --- | --- | --- | --- |
| 主题库 | 18 | 企业、企业别名、标准岗位、岗位别名、企业职位、发布帖、发布帖历史、月度需求、技能标签、标签维度、发布帖-技能关联、课程、知识技能点、KP-标签关联、项目案例、案例-KP 关联、资源文件、目标企业清单 | governance / collection / analysis / resource（按表） |
| 采集 | 3 | 导入任务、逐行结果、字段映射 | collection |
| 治理 | 4 | 清洗规则、规则执行、前后对照、问题台账 | governance |
| 分析 | 5 | 预测批次、预测结果、模型版本、模型评估、指标口径目录 | analysis |
| 教学 | 4 | 课程更新建议、年度建议包、调整建议、建议-案例关联 | resource |
| 报告 | 2 | 年度报告、报告文件 | report |
| 系统 | 12 | 账号、角色、权限点、账号-角色、角色-权限、复核申请、操作日志、登录日志、参数、参数历史、字典、字典项 | system |

### 6.2.1 主题库（ENTITY-01 ~ ENTITY-18）

**`ent_enterprise` 企业** ｜ 来源：附录 B.1、REQ-12、MET-04/05/08；`is_internal` 为归纳（DB-TBD-03）

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-01 | 代理主键，对应 B.1「企业标识」 |
| `name` | VARCHAR(200) | 否 | — | CK-05 非空串 | 规范名称（归一后） |
| `name_norm` | VARCHAR(200) | 否 | — | UK-01 | 归一化名称，应用层写入 |
| `credit_code` | CHAR(18) | 是 | NULL | UK-02、CK-06 长度=18 | 统一社会信用代码，归一强依据 |
| `province` | VARCHAR(8) | 否 | — | CK-01 | 江苏 / 浙江 / 上海 / 安徽 |
| `city` | VARCHAR(64) | 否 | — | IX-01 | 企业所在市 |
| `track` | VARCHAR(8) | 否 | — | CK-02 | 软件 / 数据 / 智能 / 云计算 / 其他 |
| `is_target` | TINYINT(1) | 是 | NULL | CK-03 | 1=在目标清单内；0=不在；**NULL=未判定**（OI-12） |
| `is_internal` | TINYINT(1) | 是 | NULL | CK-04 | 1=校内企业；0=校外；NULL=未判定（BI-08 落地依据） |
| `first_seen_at` | DATETIME(3) | 否 | — | — | 首次入库时间，MET-04 季度新增基准 |
| `source_channel` | VARCHAR(32) | 否 | — | DICT-01 | 数据来源（BI-01） |
| 通用列 | — | — | — | — | 见 §6.0 |

**`ent_alias` 企业别名** ｜ 来源：plan 5.2「归一建议须可解释」

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-02 | |
| `enterprise_id` | BIGINT UNSIGNED | 否 | — | FK-01 | → `ent_enterprise.id` |
| `alias` | VARCHAR(200) | 否 | — | — | 原始写法 |
| `alias_norm` | VARCHAR(200) | 否 | — | UK-03 | 归一化写法 |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

**`std_position` 标准岗位** ｜ 来源：附录 B.2、MET-03/06

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-03 | |
| `name` | VARCHAR(120) | 否 | — | — | 跨企业归一后的岗位名 |
| `name_norm` | VARCHAR(120) | 否 | — | UK-04 | |
| `category` | VARCHAR(16) | 否 | — | CK-07 | 软件研发 / 数据与 AI / 测试运维（AS-06） |
| `is_ai_related` | TINYINT(1) | 是 | NULL | CK-08 | **1=是 / 0=否 / NULL=未判定**。判定粒度为标准岗位（附录 B.2、D-35），输入为该岗位下代表 JD 的聚合结果；NULL **不得**被当作 0：MET-03 分子不含 NULL，占比不可计算时按 BI-12 显式返回 |
| `status` | VARCHAR(8) | 否 | '启用' | CK-09 | 启用 / 停用；停用不参与排行 |
| `created_source` | VARCHAR(16) | 否 | — | CK-10 | 系统基线 / 人工新建 |
| 通用列 | — | — | — | — | 见 §6.0 |

**`std_position_alias` 标准岗位别名** ｜ 来源：plan 5.2（同 `ent_alias` 结构，字段 `std_position_id`、`alias`、`alias_norm`，UK-05）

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
| `suggestion_reason` | VARCHAR(200) | 是 | NULL | — | 建议依据文本（"匹配到别名『Java 开发』"），plan 5.2 可解释要求 |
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
| `salary_min` / `salary_max` | INT | 是 | NULL | CK-16 | 元/月；下限 ≤ 上限；NULL=未标注 |
| `education` | VARCHAR(16) | 是 | NULL | DICT-02 | 含「未标注」枚举值（B.8） |
| `experience` | VARCHAR(16) | 是 | NULL | DICT-03 | 含「未标注」枚举值 |
| `jd_text` | MEDIUMTEXT | 否 | — | CK-17 非空 | 技能抽取唯一输入 |
| `skill_extract_state` | VARCHAR(16) | 否 | '未抽取' | CK-18 | 已抽取 / 未抽取 / 无可抽取内容（BI-09，三态不可合并） |
| `extract_at` | DATETIME(3) | 是 | NULL | — | 最近一次抽取完成时间 |
| `extract_retry_count` | TINYINT UNSIGNED | 否 | 0 | CK-19 ≤5 | 补抽次数（plan 5.3 指数退避，超 5 次转人工） |
| `extract_next_retry_at` | DATETIME(3) | 是 | NULL | IX-05 | 下次补抽时间，补抽任务扫描依据 |
| `snapshot_version` | INT UNSIGNED | 否 | 1 | CK-20 ≥1 | 每采集一次 +1；仅最新版本参与统计（BI-02） |
| 通用列 | — | — | — | — | 见 §6.0 |

> **为什么用生成列而不是让应用填 `stat_month`：** 该列是 MET-01/06 的时间轴与 BI-03 唯一键的一部分。若由应用写入，一旦与 `original_publish_time` 不一致，趋势图与月度需求会各说一套（BI-11 当场失效）。生成列让不一致在物理上不可能存在。

**`job_post_history` 发布帖快照历史** ｜ 来源：plan 4.2、BI-02

结构与 `job_post` 的内容列一致，另加：

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-06 | |
| `post_id` | BIGINT UNSIGNED | 否 | — | FK-07、UK-08 | → `job_post.id` |
| `snapshot_version` | INT UNSIGNED | 否 | — | UK-08 | 与 `post_id` 联合唯一 |
| `archived_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | 归档时间 |
| 内容列 | — | — | — | — | `title_name_raw`、`work_city`、`headcount`、`salary_min`、`salary_max`、`education`、`experience`、`jd_text`、`original_publish_time`、`collect_time` |

**`mth_demand` 月度需求** ｜ 来源：附录 B.5、BI-03/04/06、D-09

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-07 | |
| `enterprise_id` | BIGINT UNSIGNED | 否 | — | FK-08、UK-09 | |
| `std_position_id` | BIGINT UNSIGNED | 否 | — | FK-09、UK-09 | 必须已归一（BI-04） |
| `stat_month` | CHAR(7) | 否 | — | UK-09、CK-21 | `YYYY-MM` |
| `headcount` | INT | 是 | NULL | CK-22 | ≥1，或与 `headcount_state` 联动的 NULL |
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
| `tag_type` | VARCHAR(16) | 否 | — | CK-26 | 课程技能标签 / 外部技能标签 |
| `mapped_to_id` | BIGINT UNSIGNED | 是 | NULL | FK-10、CK-27 | 映射目标；**NULL=未映射**，计入紧缺（BI-10） |
| `map_suggested_id` | BIGINT UNSIGNED | 是 | NULL | FK-11 | 系统映射建议（未确认不生效） |
| `map_suggested_score` | DECIMAL(5,4) | 是 | NULL | CK-28 ∈[0,1] | 建议的相似度，仅供人工参考，不参与统计（DV-03） |
| `map_confirmed_by` | BIGINT UNSIGNED | 是 | NULL | FK-12 | 映射确认人 |
| `map_confirmed_at` | DATETIME(3) | 是 | NULL | CK-29 | 人工确认时必填 |
| `create_source` | VARCHAR(16) | 否 | — | CK-30 | 课程维护 / 抽取产生 / 人工新建 |
| 通用列 | — | — | — | — | 见 §6.0 |

**`skill_tag_dimension` 标签分类维度** ｜ 来源：BI-05、AC-20「该词只存在一份，可挂两个分类维度」

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-09 | |
| `skill_tag_id` | BIGINT UNSIGNED | 否 | — | FK-13、UK-11 | |
| `dimension` | VARCHAR(8) | 否 | — | UK-11、CK-31 | 技能 / 工具 / 工程能力 |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

> 附录 B.6 把「分类维度」写成「枚举（多值）」。关系型下多值枚举无法建约束，拆成关联表是唯一能同时满足"一标签多维度"与"维度不可为空、不可自由填值"的形态。这是归纳，不改变业务规则。

**`post_skill_tag` 发布帖-技能关联** ｜ 来源：REQ-14/17/21、MET-02/07、D-31、plan 3.2；**归纳（DBCR-02）**

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-10 | |
| `post_id` | BIGINT UNSIGNED | 否 | — | FK-14、UK-12 | → `job_post.id` |
| `skill_tag_id` | BIGINT UNSIGNED | 否 | — | FK-15、UK-12 | → `skill_tag.id` |
| `dimension` | VARCHAR(8) | 否 | — | UK-12、CK-32 | 该次抽取判定的维度（AC-18 三类可区分） |
| `mention_count` | SMALLINT UNSIGNED | 否 | 1 | CK-33 ≥1 | 出现次数，MET-07 频次输入 |
| `evidence_text` | VARCHAR(500) | 是 | NULL | — | 命中原文片段，支撑 AC-26「下钻追溯到原文」 |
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

**`knowledge_point` 知识技能点** ｜ 来源：附录 B.7、REQ-23、plan 4.2

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-12 | |
| `course_id` | BIGINT UNSIGNED | 否 | — | FK-17 | 一个技能点归属一门课程 |
| `code` | VARCHAR(32) | 否 | — | UK-14 | 形如 `KP-GE-01` |
| `name` | VARCHAR(200) | 否 | — | CK-38 非空 | |
| 通用列 | — | — | — | — | 见 §6.0 |

**`kp_skill_tag` 知识技能点-课程标签** ｜ 来源：附录 B.7「多值」、REQ-23、D-32
`id`(PK-13)、`knowledge_point_id`(FK-18)、`skill_tag_id`(FK-19)、`created_at`；UK-15(`knowledge_point_id`,`skill_tag_id`)。
> 引用目标必须是课程技能标签（`tag_type='课程技能标签'`）——该约束跨行，由应用层 + 巡检 P-03 保证（DC-06 同理）。

**`project_case` 项目案例** ｜ 来源：附录 B.7、D-30、D-32、REQ-24

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-14 | |
| `name` | VARCHAR(200) | 否 | — | CK-39 非空 | 案例名称 |
| `resource_type` | VARCHAR(16) | 否 | — | DICT-04 | 案例文档 / 数据集 / 代码工程 / 实验指导 |
| `file_id` | BIGINT UNSIGNED | 否 | — | FK-20 | → `resource_file.id`；"可下载"是覆盖率计数前置条件（D-32） |
| `industry_scene` | VARCHAR(500) | 是 | NULL | — | 适用产业场景 |
| `uploaded_by` | BIGINT UNSIGNED | 否 | — | FK-21 | 上传人 |
| `uploaded_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | 上传时间 |
| 通用列 | — | — | — | — | 见 §6.0 |

**`case_kp` 项目案例-知识技能点** ｜ 来源：D-30、plan 4.2、AC-60
`id`(PK-15)、`case_id`(FK-22)、`knowledge_point_id`(FK-23)、`created_at`；UK-16(`case_id`,`knowledge_point_id`)。
> DC-09「案例必须关联至少 1 个技能点」是跨行约束，由触发器 TR-01 保证（§7.4）。

**`resource_file` 资源文件** ｜ 来源：附录 B.7「资源文件」、REQ-31

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-16 | |
| `file_name` | VARCHAR(255) | 否 | — | — | 原始文件名 |
| `storage_path` | VARCHAR(500) | 否 | — | UK-17 | 文件存储相对路径，唯一 |
| `content_type` | VARCHAR(120) | 否 | — | — | MIME |
| `size_bytes` | BIGINT UNSIGNED | 否 | — | — | 字节数 |
| `sha256` | CHAR(64) | 是 | NULL | IX-07 | 内容摘要，用于重复上传识别 |
| `uploaded_by` | BIGINT UNSIGNED | 是 | NULL | FK-24 | 系统生成文件（如报告）可为空 |
| `uploaded_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |
| `is_deleted` | TINYINT(1) | 否 | 0 | — | |

**`target_enterprise` 目标企业清单** ｜ 来源：MET-05 分母、OI-12；**待确认（清单未提供）**

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-17 | |
| `list_year` | SMALLINT UNSIGNED | 否 | — | UK-18 | 清单年度，分母按年度取 |
| `enterprise_name` | VARCHAR(200) | 否 | — | UK-18 | 清单内企业名 |
| `credit_code` | CHAR(18) | 是 | NULL | — | 若清单提供则用于精确匹配 |
| `enterprise_id` | BIGINT UNSIGNED | 是 | NULL | FK-25、IX-08 | 匹配到系统企业后回填；NULL=未覆盖 |
| `created_at` / `is_deleted` | — | — | — | — | |

> **为什么不能只用 `ent_enterprise.is_target`：** MET-05 的分母是「清单总数」，而清单里必然包含系统尚未采集到的企业（否则覆盖率恒为 100%，指标失去意义）。分母必须来自独立清单表，布尔标记只能承担分子。清单未提供时该指标显示「不可计算」，不以系统内企业总数代替（spec 11.4 OI-12 逾期处置）。

### 6.2.2 采集侧（ENTITY-19 ~ ENTITY-21）

**`imp_task` 导入任务** ｜ 来源：REQ-02、SCN-01、plan 5.1

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-18 | |
| `task_no` | VARCHAR(32) | 否 | — | UK-19 | 业务单号，对外返回 `taskId` |
| `task_type` | VARCHAR(16) | 否 | — | CK-40 | 模板导入 / 接口接入 / 手工补录 |
| `source_channel` | VARCHAR(32) | 否 | — | DICT-01 | 来源渠道 |
| `file_id` | BIGINT UNSIGNED | 是 | NULL | FK-26 | 原始文件（手工补录为空） |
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

**`imp_field_map` 导入字段映射** ｜ 来源：plan 4.2/6.2；原型置信度/识别率**不纳入**（spec 附录 C.3）

`id`(PK-20)、`task_id`(FK-30)、`source_column VARCHAR(128)`、`target_field VARCHAR(64)`、`confirmed_by`(FK-31)、`confirmed_at DATETIME(3)`；UK-21(`task_id`,`source_column`)。

### 6.2.3 治理侧（ENTITY-22 ~ ENTITY-25）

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

> **`condition_expr` 的安全边界：** 不存储可执行 SQL，只存受控 DSL（如 `headcount IS NULL AND education='未标注'` 这类单字段布尔条件，或 `CITY_NOT_IN_LIST` 之类的具名谓词）。执行时由 governance 侧解析成参数化条件，**禁止字符串拼接进 SQL**。这一条写进数据字典（§8.3），因为"清洗规则可配置"与"SQL 注入"之间只隔一个字符串拼接。

**`dq_rule_run` 规则执行记录** ｜ 来源：REQ-07「规则命中数可查」

`id`(PK-22)、`rule_id`(FK-32)、`executed_by`(FK-33)、`executed_at DATETIME(3)`、`scope_desc VARCHAR(500)`（如"2026-10 全量"）、`hit_count INT UNSIGNED`、`status VARCHAR(8)`（成功/失败）、`fail_reason VARCHAR(500)`。

**`dq_fix_log` 清洗前后对照** ｜ 来源：REQ-07「保留处理前后对照」、SCN-02「清洗不得覆盖原始值」

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-23 | |
| `run_id` | BIGINT UNSIGNED | 否 | — | FK-34 | → `dq_rule_run.id` |
| `table_name` | VARCHAR(64) | 否 | — | IX-09 | 被改表名 |
| `record_id` | BIGINT UNSIGNED | 否 | — | IX-09 | 被改行主键 |
| `field_name` | VARCHAR(64) | 否 | — | — | 被改字段 |
| `before_value` | VARCHAR(1000) | 是 | NULL | — | 处理前（NULL 表示原为空） |
| `after_value` | VARCHAR(1000) | 是 | NULL | — | 处理后 |
| `fixed_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

**`dq_issue` 质量问题台账** ｜ 来源：REQ-06/08/09、plan 4.2

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-24 | |
| `task_id` | BIGINT UNSIGNED | 是 | NULL | FK-35 | 来源批次 |
| `issue_type` | VARCHAR(8) | 否 | — | CK-47 | 缺失 / 重复 / 异常 |
| `target_table` | VARCHAR(64) | 否 | — | — | 问题对象表 |
| `record_id` | BIGINT UNSIGNED | 是 | NULL | IX-10 | 问题记录（重复问题指向保留帖时为 NULL） |
| `field_name` | VARCHAR(64) | 是 | NULL | — | 缺失字段名 |
| `description` | VARCHAR(500) | 否 | — | — | 问题描述 |
| `status` | VARCHAR(16) | 否 | '待处理' | CK-48 | 待处理 / 处理中 / 已处理 / 已忽略 |
| `handler_id` / `handled_at` | BIGINT UNSIGNED / DATETIME(3) | 是 | NULL | FK-36 | 处理人与时间（REQ-09） |
| `handle_result` | VARCHAR(500) | 是 | NULL | — | 处理结果 |
| `fix_log_id` | BIGINT UNSIGNED | 是 | NULL | FK-37 | 指向前后对照，回答"把什么改成了什么" |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

### 6.2.4 分析侧（ENTITY-26 ~ ENTITY-29、48）

**`forecast_batch` 预测批次** ｜ 来源：REQ-18、AC-23/28/64、D-34

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-25 | |
| `batch_no` | VARCHAR(32) | 否 | — | UK-23 | |
| `trigger_type` | VARCHAR(8) | 否 | — | CK-49 | 定时 / 手动 |
| `model_version_id` | BIGINT UNSIGNED | 是 | NULL | FK-38 | 数据不足时允许为空（不产生结果） |
| `data_start_month` / `data_end_month` | CHAR(7) | 是 | NULL | CK-21 | 本次输入的数据范围，REQ-19 要求可追溯 |
| `status` | VARCHAR(16) | 否 | '运行中' | CK-50 | 运行中 / 成功 / 数据不足 / 失败 |
| `fail_reason` | VARCHAR(500) | 是 | NULL | — | 数据不足的具体缺口（AC-28 必须说明原因） |
| `generated_at` / `created_at` | DATETIME(3) | 否 | — | — | |

**`forecast_result` 预测结果** ｜ 来源：REQ-19/20、AC-24/25

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-26 | |
| `batch_id` | BIGINT UNSIGNED | 否 | — | FK-39、IX-11 | |
| `dimension_type` | VARCHAR(8) | 否 | — | CK-51、UK-24 | 岗位 / 技能 / 区域 / 时间 |
| `dimension_key` | VARCHAR(64) | 否 | — | UK-24 | 维度取值（岗位 id、标签 id 或城市名） |
| `result_type` | VARCHAR(8) | 否 | — | CK-52、UK-24 | 趋势 / 排行 |
| `period` | CHAR(7) | 是 | NULL | UK-24 | 趋势序列的月份；排行时为 NULL |
| `value` | DECIMAL(18,4) | 是 | NULL | — | 预测值；不可计算时为 NULL |
| `rank_no` | INT UNSIGNED | 是 | NULL | — | 排行名次 |
| `unit` | VARCHAR(16) | 否 | '人' | CK-53 | 计数单位（plan 5.4 要求写进字段） |

**`model_version` 模型版本** ｜ 来源：D-34、AC-63、REQ-22

`id`(PK-27)、`model_code VARCHAR(64)`、`version_no VARCHAR(32)`、`algorithm VARCHAR(64)`、`params_json JSON`、`trained_at DATETIME(3)`、`registered_by`(FK-40)、`change_reason VARCHAR(500) NOT NULL`、`is_active TINYINT(1)`；UK-25(`model_code`,`version_no`)。
> **`change_reason` 非空**是 D-34「人工优化须登记调整理由」的结构落地；`is_active` 保证任一时刻只有一个生效版本，旧版本与其评估记录保留（AC-63）。

**`model_eval` 模型评估记录** ｜ 来源：REQ-22、AC-27/AC-62

`id`(PK-28)、`model_version_id`(FK-41)、`batch_id`(FK-42)、`eval_period CHAR(7)`、`metric_name VARCHAR(64)`、`metric_value DECIMAL(18,6)`、`actual_value DECIMAL(18,6)`(可空)、`evaluated_at DATETIME(3)`；UK-26(`batch_id`,`metric_name`)。
> 精度阈值未定（OI-02）：本表**只存数值，不存"是否达标"判定**——判定一旦落库，阈值调整后历史记录就会自相矛盾。两期可对比由 UK-26 + `eval_period` 支撑（AC-62）。

**`metric_catalog` 指标口径目录** ｜ 来源：BI-11、plan 5.4/6.2

`id`(PK-29)、`metric_code VARCHAR(8)`（MET-01~MET-10）、`metric_name VARCHAR(64)`、`calculator_version VARCHAR(16) NOT NULL`、`formula_desc VARCHAR(1000)`、`params_json JSON`（如热度权重 50/30/20，标注「建议值非验收基准」）、`status VARCHAR(8)`；UK-27(`metric_code`,`calculator_version`)。

> **为什么口径版本要落库：** plan 5.4 要求每个指标返回 `calculatorVersion`。若版本只写在代码常量里，历史报告无法证明"当时用的是哪版口径"，REQ-32「历史报告可追溯当时数据口径」就没有依据。此表不存指标值，只存口径元数据，不违反 DC-08。

### 6.2.5 教学侧（ENTITY-30 ~ ENTITY-33）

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
| `approver_id` / `approved_at` | — | 是 | NULL | FK-46、CK-57 | 审批人与时间（REQ-26） |
| `reject_reason` | VARCHAR(500) | 是 | NULL | CK-58 | 驳回理由（SCN-06 要求保留） |
| 通用列 | — | — | — | — | 见 §6.0 |

> `CK-57`：`approver_id IS NULL OR approver_id <> proposer_id`——**教师不可自批**在数据库层就能拒绝，不必等业务流程兜底。

**`adj_package` 年度建议包** ｜ 来源：REQ-27「每年不少于 4 条」、AC-33/AC-34

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-31 | |
| `year` | SMALLINT UNSIGNED | 否 | — | UK-28 | 自然年（AS-03） |
| `item_count` | INT UNSIGNED | 否 | 0 | CK-59 ≥4（提交时） | 提交时的建议条数 |
| `status` | VARCHAR(8) | 否 | '草稿' | CK-60 | 草稿 / 已提交 |
| `submitted_by` / `submitted_at` | — | 是 | NULL | FK-47 | 提交人与时间 |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

> **把「≥4 条」做成数据约束而非提示：** AC-34 要求"未附配套清单则拒绝提交"。数量与清单两项都能在提交事务里校验；`CK-59` 只在 `status='已提交'` 时生效，草稿期允许不足 4 条（编制过程本来就可以不完整）。这是本设计中唯一直接编码了 spec 量化验收线的地方，理由是它是原文唯一的硬数字（D-16）。

**`adj_suggestion` 专业调整建议** ｜ 来源：REQ-27~29、plan 4.2

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-32 | |
| `package_id` | BIGINT UNSIGNED | 否 | — | FK-48、UK-29 | → `adj_package.id` |
| `seq_no` | INT UNSIGNED | 否 | — | UK-29 | 包内序号 |
| `title` | VARCHAR(200) | 否 | — | — | 建议标题 |
| `content` | TEXT | 否 | — | CK-61 非空 | 建议正文 |
| `basis_snapshot` | JSON | 否 | — | CK-62 非空 | **依据数据快照**（REQ-29「保留原依据，不被静默改写」） |
| `status` | VARCHAR(16) | 否 | '草稿' | CK-63 | 草稿 / 待确认 / 已确认 |
| `confirmer_id` / `confirmed_at` | — | 是 | NULL | FK-49、CK-64 | 确认人与时间（REQ-28） |
| 通用列 | — | — | — | — | 见 §6.0 |

> `basis_snapshot` 存 JSON 而不是外键指向当时的指标值：指标值不落库（DC-08），没有可指向的行；而 REQ-29 要求"建议保留原依据快照"，只能快照化。这是 DC-08 与 REQ-29 之间的必要折中，登记于 §12.1。

**`adj_case` 建议-配套项目案例** ｜ 来源：REQ-27「配套项目清单」
`id`(PK-33)、`suggestion_id`(FK-50)、`case_id`(FK-51)、`created_at`；UK-30(`suggestion_id`,`case_id`)。
> 每条建议至少 1 个配套案例 —— 提交时校验（应用层），DB 层用触发器 TR-02 兜底。

### 6.2.6 报告侧（ENTITY-34 ~ ENTITY-35）

**`annual_report` 年度报告** ｜ 来源：REQ-30~32、D-17、plan 5.5

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-34 | |
| `report_year` | SMALLINT UNSIGNED | 否 | — | UK-31 | **一年一份**（D-17）；重复生成走 UPSERT |
| `title` | VARCHAR(200) | 否 | — | — | |
| `report_version` | INT UNSIGNED | 否 | 1 | CK-65 ≥1 | 每次重新生成 +1 |
| `data_start_month` / `data_end_month` | CHAR(7) | 否 | — | CK-21 | 数据范围快照 |
| `snapshot_meta` | JSON | 否 | — | CK-66 非空 | 口径版本、参数取值、生成时的数据口径（REQ-32） |
| `status` | VARCHAR(16) | 否 | '生成中' | CK-67 | 生成中 / 已生成 / 数据不完整 / 失败 |
| `generated_by` / `generated_at` | — | 是 | NULL | FK-52 | |
| `archived_at` | DATETIME(3) | 是 | NULL | — | 归档时间 |

**`report_file` 报告文件** ｜ 来源：REQ-31 三格式一致
`id`(PK-35)、`report_id`(FK-53)、`format`(CK-68: docx/pdf/xlsx)、`file_id`(FK-54)、`generated_at`；UK-32(`report_id`,`format`)。
> 三格式各存一条、同源生成（plan 5.5）——同一份报告不可能出现两份 pdf，`UK-32` 即"三格式内容一致"的结构前提。

### 6.2.7 系统侧（ENTITY-36 ~ ENTITY-47）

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

**`sys_role` 角色** ｜ 来源：spec 4.1 六角色、D-02、REQ-34

| 字段 | 类型 | 空 | 默认 | 约束 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `id` | BIGINT UNSIGNED | 否 | 自增 | PK-37 | |
| `code` | VARCHAR(32) | 否 | — | UK-34 | 6 个固定值，见 §8.1 |
| `name` | VARCHAR(64) | 否 | — | — | 系统管理员 / 安全管理员 / 审计员 / 专业负责人 / 教师 / 数据分析员 |
| `role_class` | VARCHAR(8) | 否 | — | CK-71 | 系统管理 / 安全管理 / 审计 / 业务（三员分立判定） |
| `data_scope` | VARCHAR(16) | 否 | — | CK-72 | 全部 / 本校及区域 / 校内明细+校外聚合 / 授权范围 / 日志只读 |
| `created_at` | DATETIME(3) | 否 | CURRENT_TIMESTAMP(3) | — | |

**`sys_perm` 权限点** ｜ 来源：spec 4.4 矩阵（24 行）、tasks 1.3.2
`id`(PK-38)、`code VARCHAR(64)`(UK-35)、`name VARCHAR(64)`、`module VARCHAR(32)`、`perm_type VARCHAR(8)`(CK-73: 功能/数据/字段)。

**`sys_user_role` / `sys_role_perm`** ｜ 来源：REQ-33
`id`、`user_id`(FK-55)/`role_id`(FK-56)、`created_at`；UK-36(`user_id`,`role_id`)。
`id`、`role_id`(FK-57)/`perm_id`(FK-58)、`created_at`；UK-37(`role_id`,`perm_id`)。

**`sys_approval` 复核/授权申请** ｜ 来源：REQ-35、spec 4.4「系统管理员申请 / 安全管理员审批」、plan 7.2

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

**`sys_op_log` 操作日志** ｜ 来源：REQ-36、NFR-10、plan 7.4
`id`(PK-42)、`user_id`(可空，未登录事件)、`username VARCHAR(64)`、`action VARCHAR(64)`、`module VARCHAR(32)`、`biz_type VARCHAR(32)`、`biz_id VARCHAR(64)`、`detail_json JSON`、`ip VARCHAR(45)`、`trace_id VARCHAR(64)`、`result VARCHAR(8)`（成功/失败）、`occurred_at DATETIME(3)`。
> 无 `updated_at`、无 `is_deleted`：本表只增不改（plan 7.4「只增不改不删」），应用账号仅 `INSERT`/`SELECT`（V2 授权）。保留 ≥6 个月（NFR-10）。

**`sys_login_log` 登录日志** ｜ 来源：REQ-36「登录与操作日志」
`id`(PK-43)、`user_id`(可空，登录失败时未知)、`username VARCHAR(64)`、`event VARCHAR(8)`（登录/登出）、`result VARCHAR(8)`、`ip VARCHAR(45)`、`user_agent VARCHAR(300)`、`occurred_at DATETIME(3)`。

> 登录日志与操作日志分表而非合表：二者的查询路径（审计员按人按时间 / 按业务对象）与保留策略不同，合表后 `biz_type` 全为空的登录行会拖慢业务对象检索。这是归纳，不改变 REQ-36 的"可查可导出"。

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

**`sys_param_history` 参数变更历史** ｜ 来源：OI-11「改动留痕」
`id`(PK-45)、`param_key VARCHAR(64)`（不设 FK，参数删除后历史仍需可读）、`old_value`、`new_value`、`changed_by`(FK-62)、`changed_at`、`reason VARCHAR(500) NOT NULL`。

**`sys_dict` / `sys_dict_item` 字典** ｜ 来源：tasks 1.3.2 种子字典、附录 B.8
`id`(PK-46)、`dict_code VARCHAR(32)`(UK-39)、`name`、`description`；`id`(PK-47)、`dict_code`、`item_code VARCHAR(32)`、`item_name VARCHAR(64)`、`sort_no`、`is_enabled`；UK-40(`dict_code`,`item_code`)。

### 6.3 索引设计

**原则：** 每个索引必须能指回一条查询需求（MET 指标、AC 用例或固定的定时任务）。指不回的索引不建——多余索引会让导入（NFR-07 的 1 万条/5 分钟）持续变慢，而收益为零。

| 索引名 | 表 | 字段 | 类型 | 创建依据 | 来源 |
| --- | --- | --- | --- | --- | --- |
| `uk_ent_name_norm` | `ent_enterprise` | (`name_norm`,`is_deleted`) | 唯一 | 企业名称归一后唯一（B.1） | B.1 |
| `uk_ent_credit` | `ent_enterprise` | (`credit_code`,`is_deleted`) | 唯一 | 信用代码非空则唯一（B.1） | B.1 |
| `ix_ent_prov_city` | `ent_enterprise` | (`province`,`city`) | 普通 | MET-08 区域对比、MET-04 覆盖城市数 | MET-04/08 |
| `ix_ent_target` | `ent_enterprise` | (`is_target`) | 普通 | MET-05 分子计数 | MET-05 |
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
| `uk_tag_name_norm` | `skill_tag` | (`name_norm`,`is_deleted`) | 唯一 | BI-05「同一技能不得两条」 | BI-05、DC-05 |
| `ix_tag_type_map` | `skill_tag` | (`tag_type`,`mapped_to_id`) | 普通 | 未映射统计（REQ-21 紧缺、MET-02） | plan 4.3、REQ-21 |
| `ix_tag_suggest` | `skill_tag` | (`map_suggested_id`) | 普通 | 映射待办列表（R-08「展示映射待办数量」） | REQ-15 |
| `uk_pst` | `post_skill_tag` | (`post_id`,`skill_tag_id`,`dimension`) | 唯一 | 同一帖同一标签同一维度不重复 | 归纳 |
| `ix_pst_tag` | `post_skill_tag` | (`skill_tag_id`,`post_id`) | 普通 | **D-31 共现分析、MET-02 频次、MET-07 热度**（最热路径） | REQ-17、MET-07 |
| `uk_kp_code` | `knowledge_point` | (`course_id`,`code`,`is_deleted`) | 唯一 | plan 4.2 业务唯一键 | plan 4.2 |
| `uk_kp_tag` | `kp_skill_tag` | (`knowledge_point_id`,`skill_tag_id`) | 唯一 | 多对多去重（REQ-23） | REQ-23 |
| `uk_case_kp` | `case_kp` | (`case_id`,`knowledge_point_id`) | 唯一 | 多对多去重（D-30） | D-30 |
| `ix_case_kp_kp` | `case_kp` | (`knowledge_point_id`,`case_id`) | 普通 | **按技能点反查案例**（AC-30/AC-60 的检索方向） | REQ-24 |
| `uk_target_list` | `target_enterprise` | (`list_year`,`enterprise_name`,`is_deleted`) | 唯一 | 清单去重；分母按年度 | MET-05 |
| `ix_target_ent` | `target_enterprise` | (`enterprise_id`) | 普通 | 覆盖率分子 join | MET-05 |
| `uk_imp_no` | `imp_task` | (`task_no`) | 唯一 | 对外 taskId 唯一 | REQ-02 |
| `ix_imp_status` | `imp_task` | (`status`,`created_at`) | 普通 | 任务列表与进度轮询 | REQ-02 |
| `uk_row` | `imp_row_result` | (`task_id`,`row_no`) | 唯一 | 逐行结果唯一 | AC-01 |
| `uk_fix_rule` | `dq_rule` | (`rule_name`) | 唯一 | 规则名唯一 | REQ-07 |
| `ix_fix_target` | `dq_fix_log` | (`table_name`,`record_id`) | 普通 | 单条记录的前后对照回看（SCN-02「可回退」） | REQ-07 |
| `ix_issue_status` | `dq_issue` | (`status`,`issue_type`,`created_at`) | 普通 | 台账默认视图（待处理优先） | REQ-09 |
| `ix_issue_rec` | `dq_issue` | (`target_table`,`record_id`) | 普通 | 从记录下钻到问题（REQ-08） | REQ-08 |
| `uk_fb_no` | `forecast_batch` | (`batch_no`) | 唯一 | 批次号唯一 | REQ-18 |
| `ix_fb_time` | `forecast_batch` | (`status`,`created_at`) | 普通 | 最近一次成功批次 | AC-23 |
| `uk_fr` | `forecast_result` | (`batch_id`,`dimension_type`,`dimension_key`,`result_type`,`period`) | 唯一 | 同一批次内结果不重复 | 归纳 |
| `ix_fr_dim` | `forecast_result` | (`dimension_type`,`result_type`,`rank_no`) | 普通 | 排行取值（AC-25） | REQ-20 |
| `uk_mv` | `model_version` | (`model_code`,`version_no`) | 唯一 | 版本号唯一（AC-63） | D-34 |
| `uk_eval` | `model_eval` | (`batch_id`,`metric_name`) | 唯一 | 两期可比（AC-62） | AC-62 |
| `ix_cus_status` | `course_update_suggestion` | (`status`,`proposer_id`) | 普通 | 待审批列表（AC-31） | REQ-26 |
| `uk_adjp_year` | `adj_package` | (`year`) | 唯一 | 一年一包（AS-03） | REQ-27 |
| `uk_adj_seq` | `adj_suggestion` | (`package_id`,`seq_no`) | 唯一 | 包内序号唯一 | 归纳 |
| `uk_adj_case` | `adj_case` | (`suggestion_id`,`case_id`) | 唯一 | 配套清单去重 | REQ-27 |
| `uk_report_year` | `annual_report` | (`report_year`) | 唯一 | **D-17 一年一份** | D-17 |
| `uk_report_fmt` | `report_file` | (`report_id`,`format`) | 唯一 | 三格式各一份 | REQ-31 |
| `uk_user_name` | `sys_user` | (`username`,`is_deleted`) | 唯一 | 登录名唯一 | REQ-33 |
| `uk_role_code` | `sys_role` | (`code`) | 唯一 | 六角色固定编码 | spec 4.1 |
| `uk_perm_code` | `sys_perm` | (`code`) | 唯一 | 权限点唯一 | spec 4.4 |
| `ix_oplog_time` | `sys_op_log` | (`occurred_at`) | 普通 | 审计按时间范围查询（AC-43） | REQ-36 |
| `ix_oplog_user` | `sys_op_log` | (`user_id`,`occurred_at`) | 普通 | 按人审计 | REQ-36 |
| `ix_oplog_biz` | `sys_op_log` | (`biz_type`,`biz_id`) | 普通 | 按业务对象追溯 | REQ-36 |
| `ix_login_time` | `sys_login_log` | (`occurred_at`) | 普通 | 登录审计 | REQ-36 |
| `uk_param_key` | `sys_param` | (`param_key`) | 唯一 | 参数键唯一 | AC-64 |
| `uk_dict_item` | `sys_dict_item` | (`dict_code`,`item_code`) | 唯一 | 字典项唯一 | tasks 1.3.2 |
| `uk_metric` | `metric_catalog` | (`metric_code`,`calculator_version`) | 唯一 | 口径版本唯一（BI-11） | BI-11 |

**索引设计的两处刻意取舍：**

1. **`job_post` 不建 `(stat_month, std_position_id)` 与 `(enterprise_id, stat_month)`**（plan 4.3 原定）。原因：附录 B.4 的发布帖没有这两个列——归属关系在 `job_title` 上。若为满足索引而在 `job_post` 冗余 `std_position_id` / `enterprise_id`，归一改判时就要双写，一旦漏写就出现"帖子指向 A 岗位、职位指向 B 岗位"，直接违反 BI-04 与 BI-11。故岗位/企业维度索引落在 `job_title`（`ix_jt_std`、`ix_jt_ent`），月度序列索引落在 `job_post(stat_month)`。登记 DB-DV-02。
2. **`post_skill_tag` 建双向索引**（`(post_id,…)` 唯一键 + `(skill_tag_id, post_id)`）。单看写入会多一次索引维护，但 MET-02 频次、MET-07 热度、D-31 共现三条查询全部从 `skill_tag_id` 方向进入，缺这条索引就是三次全表扫。

---

### 6.4 跨服务只读视图（授权边界）

视图在本项目里**不是"方便查询"的语法糖，而是权限边界的载体**：`ti_analysis` 对 `job_post` 连 SELECT 都没有（七个运行账号的划分见 plan 4.1，授权脚本见 1.3.9），跨服务读只走视图。因此视图的列集合与行过滤，等价于一次授权决策——**给既有视图加列，等于给所有已持有该视图授权的账号一并扩权**。

四个视图的分工（前三个由 1.3.10 定义，本次不变）：

| 视图 | 使用方 | 用途 | 行过滤 | 授权 |
| --- | --- | --- | --- | --- |
| `v_post_for_analysis` | analysis | 指标聚合（MET-01~MET-07） | 仅最新快照版本 | `ti_analysis` SELECT |
| `v_title_for_analysis` | analysis | 岗位维度聚合与标准岗位归属 | — | 同上 |
| `v_enterprise_for_report` | report | 报告侧企业维度 | — | `ti_report` SELECT |
| **`v_post_pending_extract`**（**本次新增**） | analysis | **抽取任务的待处理行来源** | `skill_extract_state = '未抽取'` | `ti_analysis` SELECT |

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

**不加快照过滤的理由**：`job_post` 本身只保留最新快照（历史在 `job_post_history`，BI-02），故无需像聚合视图那样再判版本。

**索引支撑**：行过滤命中 `ix_post_extract` 的前缀列 `skill_extract_state`；补抽的到期条件命中第二列 `extract_next_retry_at`。**不需要为这个视图新增索引**。

**创建与安全**：与其余视图一致——由 `ti_migrator` 在 `V2__grants_and_views.sql` 中创建，显式 `SQL SECURITY DEFINER`。写成 `INVOKER` 会让 analysis 因无底层表权限直接报错，而最常见的"修复"是给它授表权限，边界当场失守（plan 4.1 规则 2）。

**写入仍不经过视图**：视图只读。抽取状态、重试次数与下次重试时间一律经 collection 的内部接口回写（plan 6.1 的 E-02），`ti_analysis` 对 `job_post` 始终没有任何写权限。

---

## 7. 数据完整性约束

### 7.1 主键约束

规则：所有表主键为 `BIGINT UNSIGNED AUTO_INCREMENT`，不可为空、不可复用（删除后不复用自增值）。逐表编号如下。

| 约束 | 表 | 约束 | 表 |
| --- | --- | --- | --- |
| PK-01 | `ent_enterprise` | PK-25 | `forecast_batch` |
| PK-02 | `ent_alias` | PK-26 | `forecast_result` |
| PK-03 | `std_position` | PK-27 | `model_version` |
| PK-04 | `job_title` | PK-28 | `model_eval` |
| PK-05 | `job_post` | PK-29 | `metric_catalog` |
| PK-06 | `job_post_history` | PK-30 | `course_update_suggestion` |
| PK-07 | `mth_demand` | PK-31 | `adj_package` |
| PK-08 | `skill_tag` | PK-32 | `adj_suggestion` |
| PK-09 | `skill_tag_dimension` | PK-33 | `adj_case` |
| PK-10 | `post_skill_tag` | PK-34 | `annual_report` |
| PK-11 | `course` | PK-35 | `report_file` |
| PK-12 | `knowledge_point` | PK-36 | `sys_user` |
| PK-13 | `kp_skill_tag` | PK-37 | `sys_role` |
| PK-14 | `project_case` | PK-38 | `sys_perm` |
| PK-15 | `case_kp` | PK-39 | `sys_user_role` |
| PK-16 | `resource_file` | PK-40 | `sys_role_perm` |
| PK-17 | `target_enterprise` | PK-41 | `sys_approval` |
| PK-18 | `imp_task` | PK-42 | `sys_op_log` |
| PK-19 | `imp_row_result` | PK-43 | `sys_login_log` |
| PK-20 | `imp_field_map` | PK-44 | `sys_param` |
| PK-21 | `dq_rule` | PK-45 | `sys_param_history` |
| PK-22 | `dq_rule_run` | PK-46 | `sys_dict` |
| PK-23 | `dq_fix_log` | PK-47 | `sys_dict_item` |
| PK-24 | `dq_issue` | PK-48 | `std_position_alias`（与 `ent_alias` 同构，编号续排） |

### 7.2 业务规则约束（不变量 → 物理约束）

| 不变量 / 规则 | 物理实现 | 说明 |
| --- | --- | --- |
| **BI-01 无来源不入库** | `job_post.source_channel NOT NULL` + `CK-14/17` + `CK-80`（`source_url IS NOT NULL OR external_no IS NOT NULL`） | 三要素缺一即插入失败，不是"入库后再质检" |
| **BI-02 一帖一快照** | `UK-06/UK-07` + 同帖多次采集**更新同版本行**、`snapshot_version+1`；历史入 `job_post_history`（UK-08） | 主表天然只有最新快照，统计无需版本过滤（plan 4.2） |
| **BI-03 月度需求唯一** | `UK-09 (enterprise_id, std_position_id, stat_month)` | DC-03 的直接落地 |
| **BI-04 岗位必归一** | `job_title.std_position_id` 可空 + `mth_demand.std_position_id NOT NULL` | 未归一生成不出月度需求（DC-04） |
| **BI-05 标签一词一条** | `UK-10 (name_norm)` + `skill_tag_dimension` UK-11 | 一条标签可挂多维度，但词本身只有一条 |
| **BI-06 有效期约束** | `mth_demand.validity_state` + `job_post.original_publish_time` 索引 | 过滤条件显式，不靠"月份范围"隐式实现 |
| **BI-07 三员分立** | `sys_role.role_class` + 应用层校验 + 巡检 P-04 | 跨行约束，数据库无法用 CHECK 表达（§7.4） |
| **BI-09 未抽取可见** | `job_post.skill_extract_state` 三值 + 索引 `ix_post_extract` | 三态不可合并，不用 NULL 表示"无技能" |
| **BI-10 映射单向** | `skill_tag.mapped_to_id` 自引用 + `CK-27`（`mapped_to_id <> id`）+ 巡检 P-03 | 方向约束靠"目标必须是课程标签"校验，跨行 |
| **BI-11 口径唯一** | `stat_month` 生成列 + 派生值不落库 + `metric_catalog` 口径版本 | 同一指标只有一处算法、一处版本号 |
| **BI-12 不可计算显式** | `headcount_state`、`validity_state`、`sys_param.param_value` 的 NULL 语义 | 无 0、无空串 |
| **DC-07 缺失不填 0** | `CK-15/16/22` + 状态列 | 见 §8.3 三词语义表 |
| **DC-09 案例至少 1 技能点** | 触发器 TR-01 | 跨行计数约束 |
| **REQ-27 ≥4 条建议** | `adj_package.item_count` + `CK-59`（提交时 ≥4） | 唯一直接编码的量化验收线 |
| **REQ-27 每条附配套清单** | 触发器 TR-02 + 提交事务校验 | 跨表计数约束 |
| **REQ-35 双人复核** | `sys_approval` + `CK-76`（审批人 ≠ 申请人） | 同人自批在 DB 层报错 |
| **REQ-26 教师不可自批** | `CK-57`（审批人 ≠ 提交人） | 同上 |
| **REQ-30 一年一份报告** | `UK-31 (report_year)` | 重复生成走 UPSERT，不产生并列记录 |
| **DC-08 派生值不落库** | 不建同比/环比/PP/热度/质量分列 | 由 analysis 查询时计算 |

### 7.3 外键约束

**策略：** 单库内默认使用外键，`ON DELETE RESTRICT` / `ON UPDATE RESTRICT`。禁用 `CASCADE`——本系统禁止物理删除业务数据，`CASCADE` 只会让"删企业顺带删帖子"这类事故变得可能。

| 子表 | 外键 | 引用目标 |
| --- | --- | --- |
| `ent_alias` | FK-01 | `ent_enterprise.id` |
| `job_title` | FK-02 / FK-03 / FK-04 / FK-05 | `ent_enterprise.id` / `std_position.id`（可空）/ `sys_user.id` / `std_position.id`（建议） |
| `job_post` | FK-06 | `job_title.id` |
| `job_post_history` | FK-07 | `job_post.id` |
| `mth_demand` | FK-08 / FK-09 | `ent_enterprise.id` / `std_position.id` |
| `skill_tag` | FK-10 / FK-11 / FK-12 | `skill_tag.id`（映射目标）/ `skill_tag.id`（建议）/ `sys_user.id` |
| `skill_tag_dimension` | FK-13 | `skill_tag.id` |
| `post_skill_tag` | FK-14 / FK-15 / FK-16 | `job_post.id` / `skill_tag.id` / `sys_user.id` |
| `knowledge_point` / `kp_skill_tag` | FK-17 / FK-18 / FK-19 | `course.id` / `knowledge_point.id` / `skill_tag.id` |
| `project_case` / `case_kp` | FK-20 / FK-21 / FK-22 / FK-23 | `resource_file.id` / `sys_user.id` / `project_case.id` / `knowledge_point.id` |
| `resource_file` | FK-24 | `sys_user.id`（可空） |
| `target_enterprise` | FK-25 | `ent_enterprise.id`（可空，未覆盖） |
| `imp_task` / `imp_row_result` / `imp_field_map` | FK-26~FK-31 | `resource_file.id` / `sys_user.id` / `imp_task.id` / `job_post.id` / `sys_user.id` |
| `dq_rule_run` / `dq_fix_log` / `dq_issue` | FK-32~FK-37 | `dq_rule.id` / `sys_user.id` / `dq_rule_run.id` / `imp_task.id` / `sys_user.id` / `dq_fix_log.id` |
| `forecast_batch` / `forecast_result` | FK-38 / FK-39 | `model_version.id`（可空）/ `forecast_batch.id` |
| `model_version` / `model_eval` | FK-40 / FK-41 / FK-42 | `sys_user.id` / `model_version.id` / `forecast_batch.id` |
| `course_update_suggestion` | FK-43~FK-46 | `course.id` / `sys_user.id` / `skill_tag.id` / `sys_user.id` |
| `adj_package` / `adj_suggestion` / `adj_case` | FK-47~FK-51 | `sys_user.id` / `adj_package.id` / `sys_user.id` / `adj_suggestion.id` / `project_case.id` |
| `annual_report` / `report_file` | FK-52 / FK-53 / FK-54 | `sys_user.id` / `annual_report.id` / `resource_file.id` |
| `sys_user_role` / `sys_role_perm` | FK-55~FK-58 | `sys_user.id` / `sys_role.id` / `sys_role.id` / `sys_perm.id` |
| `sys_approval` | FK-59 / FK-60 | `sys_user.id`（申请人）/ `sys_user.id`（审批人） |
| `sys_param` / `sys_param_history` | FK-61 / FK-62 | `sys_user.id` / `sys_user.id` |

**两处刻意不使用外键：**

| 位置 | 原因 | 替代机制与风险 |
| --- | --- | --- |
| `sys_param_history.param_key` | 参数删除后历史仍需可读；若加 FK 且参数被删，历史会级联受限或被清空，审计链断裂 | 应用层只写不删参数；历史表按 `param_key` 建普通索引；风险：键拼写错误不会报错（低，参数键由代码常量写入） |
| `metric_catalog` 与 `forecast_result` 之间 | 结果按 `dimension_type/dimension_key` 引用不同类型的对象（岗位、标签、城市），多态引用无法用单一外键表达 | 由 analysis 侧校验 + 巡检 P-05；风险：维度键可能指向已删除对象，表现为结果页显示"未知岗位"（可接受，需在界面显式标注） |

### 7.4 触发器与巡检

数据库能表达的用约束，跨行/跨表的用触发器，触发器不便调试的用巡检 + 应用校验。三层都要有，但每层只放它最擅长的。

| 编号 | 类型 | 内容 | 依据 |
| --- | --- | --- | --- |
| TR-01 | `BEFORE DELETE ON case_kp` | 若该案例删除后 `case_kp` 计数为 0，`SIGNAL SQLSTATE '45000'` 阻止删除 | DC-09 |
| TR-02 | `BEFORE UPDATE ON adj_suggestion`（`status` 改为待确认时） | 若 `adj_case` 无记录，拒绝 | REQ-27「缺项不予提交」 |
| P-01 | 巡检（每日） | `mth_demand` 与 `v_post_for_analysis` 重算比对，差异 >0 报警 | BI-03、plan 4.4 |
| P-02 | 巡检（每日） | `job_title.raw_name` 与来源 `job_post.title_name_raw` 不一致的记录数 | 附录 B.3「原样保留」 |
| P-03 | 巡检（每日） | `skill_tag.mapped_to_id` 指向非课程标签、`kp_skill_tag` 指向非课程标签 | BI-10、DC-06 |
| P-04 | 巡检（每日） | 同一 `sys_user` 同时持有 `role_class` 中两类及以上核心角色 | BI-07 |
| P-05 | 巡检（每日） | `forecast_result.dimension_key` 在对应维度表中不存在 | §7.3 多态引用 |

> **为什么三员分立不用触发器死守：** 触发器只能看到本次插入的行，看不到"该用户已有的其他角色"，实现要写成子查询 + 多表判断，调试成本高于收益，且异常信息对业务人员不可读。放到应用层（授权保存时校验，返回明确的"违反三员分立"提示）+ 每日巡检兜底，既满足 REQ-34 的"拒绝冲突授权"，也保留了可解释的报错。

---

## 8. 数据字典

### 8.1 枚举定义

**字典表维护（可扩展，值域由 `sys_dict_item` 承载，`VARCHAR` 列不加 CHECK）**

| 字典编码 | 取值 | 用于 | 来源 |
| --- | --- | --- | --- |
| `dict_source_channel` | 招聘平台公开信息 / 行业资料 / 统计公开数据 / 采购人提供资料 / 模板导入 / 接口接入 / 手工补录 | `job_post.source_channel`、`imp_task.source_channel`、`ent_enterprise.source_channel` | 附录 B.8 |
| `dict_education` | 不限 / 大专 / 本科 / 硕士 / 博士 / 未标注 | `job_post.education` | 附录 B.8 |
| `dict_experience` | 不限 / 1 年以下 / 1–3 年 / 3–5 年 / 5 年以上 / 未标注 | `job_post.experience` | 附录 B.8 |
| `dict_resource_type` | 案例文档 / 数据集 / 代码工程 / 实验指导 | `project_case.resource_type` | 附录 B.8 |

> 「未标注」作为字典项存在，是因为附录 B.8 把它列为枚举值之一。这样"用户明确选择了未标注"与"数据缺失"仍是两种情形：前者有值，后者为 `NULL`。二者在界面上都显示「未标注」，但统计口径不同（前者计入已标注，后者计入缺失率）。

**CHECK 约束维护（封闭枚举，值由 spec 硬定且影响算法分支）**

| 枚举 | 取值 | 用于 | 来源 |
| --- | --- | --- | --- |
| 省份 | 江苏 / 浙江 / 上海 / 安徽 | `ent_enterprise.province` | 附录 B.1、5.1 |
| 赛道 | 软件 / 数据 / 智能 / 云计算 / 其他 | `ent_enterprise.track` | 附录 B.1、MET-05 |
| 岗位分类 | 软件研发 / 数据与 AI / 测试运维 | `std_position.category` | 附录 B.2、MET-06、AS-06 |
| AI 协同判定 | 1 = 是 / 0 = 否 / NULL = 未判定（`CHECK is_ai_related IN (0,1)`，NULL 自动通过） | `std_position.is_ai_related` | 附录 B.2、B.8、D-35 |
| 岗位状态 | 启用 / 停用 | `std_position.status` | 附录 B.2 |
| 岗位来源 | 系统基线 / 人工新建 | `std_position.created_source` | 附录 B.2、D-11 |
| 归一方式 | 系统建议采纳 / 人工指定 | `job_title.normalize_mode` | 附录 B.3 |
| 技能抽取状态 | 已抽取 / 未抽取 / 无可抽取内容 | `job_post.skill_extract_state` | 附录 B.8、BI-09 |
| 标签类型 | 课程技能标签 / 外部技能标签 | `skill_tag.tag_type` | 附录 B.8、D-18 |
| 分类维度 | 技能 / 工具 / 工程能力 | `skill_tag_dimension.dimension`、`post_skill_tag.dimension` | 附录 B.8、BI-05 |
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
| 触发方式 | 定时 / 手动 | `forecast_batch.trigger_type` | REQ-18、AC-64 |
| 预测维度 | 岗位 / 技能 / 区域 / 时间 | `forecast_result.dimension_type` | REQ-19 |
| 预测输出 | 趋势 / 排行 | `forecast_result.result_type` | REQ-20 |
| 建议状态（课程） | 待审批 / 已通过 / 已驳回 | `course_update_suggestion.status` | AC-31/32 |
| 建议包状态 | 草稿 / 已提交 | `adj_package.status` | REQ-27 |
| 建议状态（调整） | 草稿 / 待确认 / 已确认 | `adj_suggestion.status` | AC-33/35 |
| 报告状态 | 生成中 / 已生成 / 数据不完整 / 失败 | `annual_report.status` | REQ-30、SCN-08 异常场景 |
| 报告格式 | docx / pdf / xlsx | `report_file.format` | REQ-31 |
| 角色编码 | `SYS_ADMIN` / `SEC_ADMIN` / `AUDITOR` / `MAJOR_LEADER` / `TEACHER` / `DATA_ANALYST` | `sys_role.code` | spec 4.1、D-02 |
| 角色类别 | 系统管理 / 安全管理 / 审计 / 业务 | `sys_role.role_class` | BI-07 |
| 数据范围 | 全部 / 本校及区域 / 校内明细+校外聚合 / 授权范围 / 日志只读 | `sys_role.data_scope` | spec 4.1 数据范围列 |
| 复核类型 | 角色授权 / 批量删除 / 数据导出 / 报告导出 / 权限回收 | `sys_approval.biz_type` | REQ-35、spec 4.4 |
| 复核状态 | 待复核 / 已通过 / 已驳回 / 已过期 | `sys_approval.status` | REQ-35 |
| 参数类型 | 字符串 / 整数 / 小数 / 布尔 / cron | `sys_param.value_type` | REQ-22、AC-64 |

### 8.2 格式规范

| 项 | 规范 | 示例 |
| --- | --- | --- |
| 统计月份 | `CHAR(7)`，`YYYY-MM`，`CK-21` 用正则 `^[0-9]{4}-(0[1-9]\|1[0-2])$` 校验 | `2026-11` |
| 导入任务号 | `task_no`：`IMP-` + `YYYYMMDD` + 4 位序号 | `IMP-20261124-0007` |
| 预测批次号 | `FC-` + `YYYYMM` + 3 位序号 | `FC-202611-002` |
| 知识技能点编码 | `KP-` + 院系/课程缩写 + `NN` | `KP-GE-03` |
| URL 摘要 | `source_url` 的 SHA-256 原始 32 字节（不用 hex，省一半索引空间） | `BINARY(32)` |
| 统一社会信用代码 | 18 位，`CK-06` 校验长度 | `91320100MA1XXXXX2Y` |
| 金额 | 整数，单位「元/月」 | `18000` |
| IP | `VARCHAR(45)`，兼容 IPv6 | `2001:db8::1` |
| 敏感信息 | `jd_text` 入库前脱敏（手机号、邮箱、微信号），原文不留 | — |

### 8.3 「缺失」的四种语义（**本项目最易出错处，单列一节**）

| 语义 | 数据库表达 | 出现位置 | 对外呈现 | 依据 |
| --- | --- | --- | --- | --- |
| **未标注** | `NULL` + 字典项可选「未标注」 | `job_post.headcount / salary / education / experience` | 显示「未标注」 | DC-07 |
| **不可计算** | `headcount IS NULL` + `headcount_state='不可计算'` | `mth_demand.headcount` | 显示「不可计算」并说明全部帖子均未标注 | 附录 B.5、BI-12 |
| **未判定** | 三态列取「未判定」，或可空标记列为 `NULL` | `mth_demand.validity_state`、`ent_enterprise.is_target / is_internal` | 显示「未判定」+ 原因（参数或清单未提供） | 附录 B.5、OI-07、OI-12 |
| **无可抽取内容** | `skill_extract_state='无可抽取内容'` | `job_post` | 计入"已处理"，不计入"未抽取" | 附录 B.8、BI-09 |

> 四者**不能互相替代**：把「不可计算」写成 0 会让平均数偏低；把「未判定」写成 0（不在有效期）会让趋势漏数据；把「未抽取」写成"无技能"会让技能热度系统性偏低且无人察觉。这一节的存在就是为了一次性把四个词钉死，避免开发阶段各处"随手用 NULL 或 0 顶一下"。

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
| `job_post` | 长期保留（≥5 年，覆盖 NFR-08 的历史跨度） | 超过 5 年且已过期：先写 `job_post_history` 与归档文件，再由 `ti_migrator` 分批物理删除；**按年、按批（每批 ≤1 万行）执行**，不用单条大事务 | BI-06「过期可查」、NFR-08 |
| `job_post_history` | 随主表保留 | 不单独清理 | BI-02 留痕 |
| `post_skill_tag` | 随 `job_post` 级联归档 | 归档主表前先归档关联 | REQ-17 可回溯 |
| `mth_demand` | 全部保留（派生聚合，可随时重算） | 不清理；重算即刷新 | plan 4.4 |
| `forecast_result` / `model_eval` | 长期保留 | 不清理；AC-62 要求两期可比，历史不可删 | REQ-22 |
| `annual_report` / `report_file` | 永久保留（年度归档） | 不清理；文件存储侧同步 | REQ-32 |
| `adj_package` / `adj_suggestion` | 永久保留 | 不清理；REQ-29 要求查历史年度当时依据 | REQ-29 |
| `dq_fix_log` / `dq_issue` | 保留 ≥3 年 | 超期归档到离线表 | REQ-07/09 |
| `sys_op_log` / `sys_login_log` | 保留 ≥6 个月（法定最低） | 建议保留 12 个月后归档；清理由 `ti_migrator` 按月分批 | NFR-10 |
| `imp_row_result` | 随任务保留 1 年 | 超期归档；任务主记录保留 | REQ-02 |
| `target_enterprise` | 按年度保留 | 旧年度清单只读保留，用于回溯当时覆盖率分母 | MET-05 |

**逻辑删除与唯一键（DBD-04）：** 需要删除能力且带业务唯一键的表，唯一索引形如 `(业务键, is_deleted)`。代价是**同一业务键最多只允许一条已删记录**——第二次删除同键记录前，须由 `ti_migrator` 先把旧删除行物理清走。这个限制是有意的：它让"反复删了重建"留下痕迹，而不是悄悄堆积一堆同名残行。

**备份与恢复的需求边界（不展开方案）：** spec NFR-05 要求每日全量备份、本地保留 ≥30 天、每学期至少 1 次恢复演练。数据库侧只负责"可被完整导出与独立恢复"，具体备份脚本、保留轮转、演练流程属运维实施范围（本文件不涉及，见 prompt 阶段边界）。

---

## 11. 外部依赖与集成

| 依赖 | 交互的数据 | 一致性要求 | 失败处理（数据库侧） |
| --- | --- | --- | --- |
| 文件存储（原始件、报告、案例资源） | `resource_file.storage_path`、`sha256` | **只存路径与摘要，不存二进制**；文件与行不可分离：先落文件再插行，行插入失败则文件成为孤儿（由巡检按 `storage_path` 反查清理） | 文件服务不可用 → 导入任务失败并保留原因，不产生半截行 |
| 大模型抽取服务 | `post_skill_tag` 写入、`job_post.skill_extract_state` 回写 | 抽取失败时 `skill_extract_state='未抽取'` 且**不写任何标签行**（不写空标签，BI-09）；回写走 collection 内部接口（plan 6.2 E-02），analysis 不直写 `job_post`；待抽取的帖子由 analysis 定时任务经 `v_post_pending_extract` 读（§6.4），**不授 `job_post` 表权限** | 失败计数与 `extract_next_retry_at` 由回写接口置值（非自增）；5 次后停摆等人工 |
| 外部数据源（模板/接口） | `imp_task` + `job_post` | 受理方式按 spec AC-01/AC-02：**行级受理、逐行结果**（非整批原子）；仅结构/格式错误整批拒绝（§12.2 DB-CF-04） | 接口中断 → `imp_task.status='失败'` + `error_summary`，不产生半截数据 |
| 目标企业清单（OI-12） | `target_enterprise` | 清单是分母的唯一来源；未提供时指标显示「不可计算」，**不用系统内企业总数代替** | 表存在但无数据 → MET-05 返回不可计算 + 原因码 |
| 课程技能标签基线（OI-13） | `skill_tag`（`tag_type='课程技能标签'`） | 基线未提供时，紧缺与覆盖率显示「不可计算」，不输出空列表冒充"无缺口" | 见 spec SCN-05 异常场景 |
| Elasticsearch（检索副本） | `job_post` / `ent_enterprise` / `std_position` 的检索字段 | **MySQL 是唯一权威源**，ES 只读副本，不参与统计（DV-02）；两者不一致时以 MySQL 为准 | ES 不可用 → 列表查询退化为 MySQL 全文/LIKE，功能可用但排序能力下降 |
| Redis（缓存） | 看板指标缓存 | 可全量重建，不作任何权威存储；缓存键含口径版本，`metric_catalog.calculator_version` 变更即失效 | 缓存丢失 → 直接查库，无数据损失 |

---

## 12. 风险、假设与待确认项

### 12.1 待确认项

| 编号 | 事项 | 影响 | 当前处理 |
| --- | --- | --- | --- |
| DB-TBD-01 | 发布帖与企业职位是否严格 1:1（REL-03） | 若同帖可含多职位，`job_post.job_title_id` 需改为关联表 | 按 1:N 设计（一帖一职位），改造成本可控；登记 DBCR-01 |
| DB-TBD-02 | 紧缺与关联分析是否需要结果快照表 | 若要求"历史时点的紧缺数可复核"，需增 `shortage_snapshot` / `cooccur_snapshot` | 本期不建（DBD-05）：二者都能由 `post_skill_tag` + `skill_tag` 实时重算，落库只会制造第二个口径 |
| DB-TBD-03 | 「校内企业」的判定依据 | BI-08 教师数据边界的落地方式 | 暂用 `ent_enterprise.is_internal`（归纳自 plan 7.3），登记 DBCR-03 |
| DB-TBD-04 | 区域维度口径：区域统计按「帖子工作城市」还是「企业所在市」 | MET-08 各城市岗位数、MET-04 覆盖城市数可能出现两套数 | 区域岗位数按 `job_post.work_city`（帖子级，更贴近真实工作地）；企业覆盖城市数按 `ent_enterprise.city`（企业级）。两者口径不同，须在界面注明；待评审确认 |

### 12.2 冲突登记

| 编号 | 冲突 | 双方说法 | 裁决 / 处理 |
| --- | --- | --- | --- |
| DB-CF-01 | `job_post` 分区 vs 唯一约束/外键 | plan 4.3（v0.9 前的表述）/ tasks 1.3.1（v1.2 前）要求年度 RANGE 分区；MySQL 8.0 要求分区表唯一键含分区列且不支持外键 | **已裁决（DBD-01）：不分区**。唯一约束与去重正确性优先于归档便利 |
| DB-CF-02 | 「标识」的类型 | 附录 B.0：文本、系统内唯一；plan 4.2：`id BIGINT` | **已裁决（DBD-02）：BIGINT**。B.0 已声明不定义物理实现 |
| DB-CF-03 | 「是否在有效期内」能否用布尔 | 附录 B.5 同一行既写「布尔」又写「有效期未定义时全为未判定」 | 采用三态列 `validity_state`（布尔无法承载第三态）；**需回补 spec 措辞**（DBCR-04） |
| DB-CF-04 | 导入失败是否整批拒绝 | spec AC-01/AC-02：逐行给出结果，缺出处的 3 行拒收、其余 17 行入库；plan 5.1：任一行不合规则整批拒绝 | **以 spec 为准**（优先级链）：行级受理 + 逐行结果；仅**结构/格式**错误整批拒绝（与 SCN-01 异常场景「模板格式不符」一致）。**已回改**（plan v0.10 5.1、tasks v1.3 的 3.1.7/3.1.8），`imp_row_result` 的建表依据随之成立 |
| DB-CF-05 | 紧缺/关联分析是否落库 | plan 4.4：分析结果（预测、紧缺、关联）落库；DC-08：派生指标不落库 | **已裁决（DBD-05）**：预测结果落库（历史不可重算），紧缺与关联实时计算（可完全重算，落库即第二个口径） |
| DB-CF-06 | 「是否 AI 协同类」能否用 NOT NULL 布尔 | 本文档原写 `is_ai_related TINYINT(1) NOT NULL DEFAULT 0`；附录 B.2 原写「布尔 / 必填」 | **已裁决：三态**（`TINYINT(1) NULL`，1=是 / 0=否 / NULL=未判定）。原写法的实际效果是「未判定一律落 0」，把未知伪装成「否」，违反 DC-07，也压低 MET-03 占比。**已回补 spec v1.8**（B.2 改枚举、B.8 补行、D-35），跨文档闭环，无 DBCR 待办 |

### 12.3 对上游文档的偏差（需评审确认并回改）

| 编号 | 偏差 | 涉及文档 | 建议处理 |
| --- | --- | --- | --- |
| DB-DV-01 | `job_post` **不做**年度 RANGE 分区 | plan 4.3（v0.9 前）、tasks 1.3.1（v1.2 前；现拆为 1.3.1/1.3.6~1.3.8） | 回改两处描述；归档改「逻辑删除 + 分批物理清理」。若日后确需分区，须先放弃唯一约束或改为"归档表分区"，属结构性变更 |
| DB-DV-02 | 岗位/企业维度索引落在 `job_title`，`job_post` 不冗余 `std_position_id` / `enterprise_id` | plan 4.3 | 回改 plan 4.3 索引表；理由见 §6.3 取舍说明 |
| DB-DV-03 | plan 4.3 的「部分索引」改为普通索引 | plan 4.3 | MySQL 无部分索引；`IS NULL` 走 range，效果等价 |
| DB-DV-04 | 支撑表数量 39 张（非 20 张） | tasks 1.3.1（v1.2 前；现为 1.3.1 + 1.3.6 + 1.3.7） | 回改任务描述；增加的 19 张中，11 张源自 spec 明确要求的分析/追溯能力（关联表、评估记录、对照日志），8 张源自 plan 4.1/4.5、7.2 已承诺的权限与参数机制 |
| DB-DV-05 | **补抽队列没有独立表**：重试状态落在 `job_post.extract_retry_count` / `extract_next_retry_at` 两列上（`ix_post_extract` 即为此建），不存在 `extract_retry_queue` / `skill_extract_retry` 表 | plan 5.3（v0.18 前）、tasks 3.4.4（v2.5 前） | **已回改（plan v0.18、tasks v2.5）**。不另建表的理由：那张表的**行主体是 collection 的帖子、写入方却是 analysis**，独立成表必然两个服务写同一张支撑表，违反 DP-04「一张表只归一个服务写」；放在 `job_post` 上则天然满足「拥有方写、需求方读视图」 |

> **回改状态（2026-11-24，已完成）：** DB-DV-01~04 已全部落到下游文档——`plan.md` **v0.9** 重写 4.3（取消分区、调整索引、部分索引改普通索引、补 `url_hash` 载体）并同步 8.1 的 NFR-08 对应行；`tasks.md` **v1.2** 改写 1.3.1（39 张支撑表、不分区、三处结构要点）、1.3.2（`metric_catalog`/`sys_param`）、1.3.3（`ti_analysis` 的 DML 清单与视图列）。业务口径侧的 DB-CF-04 亦已闭环：`plan.md` **v0.10** 将 5.1 改为「行级受理 + 仅格式级整批拒绝」，`tasks.md` **v1.3** 同步 3.1.7（分批事务、冲突行降级重试）与 3.1.8（逐行落 `imp_row_result`）。**本文档与两份下游文档之间已无未处理的偏差。** 其后 `tasks.md` **v2.0** 把 1.3.1 拆为 1.3.1/1.3.6/1.3.7/1.3.8（九实体 → 组 A → 组 B → 索引外键）、1.3.3 拆为 1.3.9（账号授权）/1.3.10（只读视图），编号保留、仅拆粒度，本文引用已随之对齐；`plan.md` **v0.14** 新增 2.6 工程目录结构，把迁移脚本的落点定为 `ti-collection/src/main/resources/db/migration/`（结构约束 S-04），本文 §4.1 已引用。**DB-DV-05 已于 2026-11-26 闭环**：`plan.md` v0.18 重写 5.3 的「队列」行（明确不另建队列表），`tasks.md` v2.5 改写 3.4.4（重试状态经回写接口落 `job_post` 两列，不直写表）。

### 12.4 需回补 `spec.md` 的 CR 清单

> 按 spec 14.3，**改一处必须同步改另一处**。以下五项属于"spec 附录 B 未定义、但实现必需"的结构，本文档先建、先标注，待 spec 走 CR 后转为正式依据。**未完成 CR 前，这些结构只作为实现细节，不构成对外承诺。**

| 编号 | 需补的内容 | 对应本篇 | 若不补的后果 |
| --- | --- | --- | --- |
| DBCR-01 | 附录 B.3/B.4 增设「发布帖 → 企业职位」关联字段 | REL-03、`job_post.job_title_id` | 归一结果无法回溯到帖子，AC-06「确认后才参与排行」不可验 |
| DBCR-02 | 附录 B 增设「发布帖-技能关联」实体（标签、维度、出现次数、原文片段） | ENTITY-11、`post_skill_tag` | MET-02 频次、MET-07 热度、D-31 共现、AC-26 下钻全部无数据来源 |
| DBCR-03 | 附录 B.1 增设「是否校内企业」字段 | `ent_enterprise.is_internal` | BI-08 教师数据边界无法落地（plan 7.3 已在用该字段） |
| DBCR-04 | 修改附录 B.5「是否在有效期内」的措辞：布尔 → 三态（有效期内 / 已过期 / 未判定） | `mth_demand.validity_state` | 布尔列装不下「未判定」，OI-07 未定期间只能填假值，违反 DC-07 |
| DBCR-05 | 附录 B 增设「目标企业清单」实体 | ENTITY-18、`target_enterprise` | MET-05 分母无来源，覆盖率恒为 100% 或恒为不可计算 |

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
| DB-R-02 | 逻辑删除 + 唯一键导致"同键最多一条删除行" | 反复删除重建会撞唯一键 | 删除前归档（`ti_migrator`），并在运维手册写明；错误信息直指唯一键名，可自查 |
| DB-R-03 | 三员分立靠应用层 + 巡检 | 若授权接口有漏洞，可能产生越权账号 | 巡检 P-04 每日比对；`sys_approval` 强制双人；审计日志不可改 |
| DB-R-04 | `condition_expr` 若被实现成 SQL 拼接 | 清洗规则变成注入入口 | §8.1/§6.2.3 明确只允许受控 DSL；评审必查该项 |
| DB-R-05 | 名称归一依赖应用层 | 归一算法变更后历史 `*_norm` 与新值不一致 | 归一算法版本化，变更时批量重算 `*_norm` 并登记 |
| DB-R-06 | `job_title.raw_name`「入库后不可改写」只有应用层与评审把关，DB 无列级防更新能力 | 若被误更新，归一错误的追溯依据丢失 | 巡检 P-02 每日比对原文；更新走专用接口而非通用保存接口 |

---

## 13. 追溯关系矩阵

### 13.1 表 → 需求

| 表 | 主要 REQ / 附录 | 关键不变量 · 指标 |
| --- | --- | --- |
| `ent_enterprise` | B.1、REQ-12 | BI-01、MET-04/05/08 |
| `ent_alias` | 归纳（plan 5.2） | BI-04（归一质量） |
| `std_position` | B.2、REQ-05 | BI-04、MET-03/06 |
| `std_position_alias` | 归纳（plan 5.2） | BI-04 |
| `job_title` | B.3、REQ-05 | BI-04、DC-04 |
| `job_post` | B.4、REQ-01/03/04 | BI-01/02/09、DC-01 |
| `job_post_history` | plan 4.2 | BI-02 |
| `mth_demand` | B.5、REQ-10/12/13 | BI-03/06、DC-03/04 |
| `skill_tag` | B.6、REQ-15 | BI-05/10、DC-05/06 |
| `skill_tag_dimension` | REQ-15、AC-20 | BI-05 |
| `post_skill_tag` | REQ-14/16/17 | BI-09、MET-02/07 |
| `course` | B.7、REQ-23 | — |
| `knowledge_point` | B.7、REQ-23 | D-32 |
| `kp_skill_tag` | REQ-23 | BI-10、D-32 |
| `project_case` | B.7、REQ-24 | D-30、D-32、DC-09 |
| `case_kp` | REQ-24、AC-60 | D-30 |
| `resource_file` | B.7、REQ-31 | D-32「可下载」 |
| `target_enterprise` | MET-05、REQ-41 | OI-12（待确认） |
| `imp_task` / `imp_row_result` | REQ-01/02/03/04 | BI-01、DC-01（AC-01/02） |
| `imp_field_map` | plan 4.2/6.2 | — |
| `dq_rule` / `dq_rule_run` / `dq_fix_log` | REQ-06/07 | DC-07 |
| `dq_issue` | REQ-06/08/09 | BI-01 溯源 |
| `forecast_batch` / `forecast_result` | REQ-18/19/20 | BI-06（AC-23/24/25/28/64） |
| `model_version` / `model_eval` | REQ-22 | D-34（AC-27/62/63） |
| `course_update_suggestion` | REQ-25/26 | （AC-31/32） |
| `adj_package` / `adj_suggestion` / `adj_case` | REQ-27/28/29 | D-16（AC-33/34/35/36） |
| `annual_report` / `report_file` | REQ-30/31/32 | D-17（AC-37/38/39） |
| `sys_user` / `sys_role` / `sys_perm` / 关联表 | REQ-33 | BI-07/08、spec 4.4（AC-40/41） |
| `sys_approval` | REQ-35 | BI-07（AC-42） |
| `sys_op_log` / `sys_login_log` | REQ-36 | NFR-10（AC-43） |
| `sys_param` / `sys_param_history` | REQ-22、OI-07/11 | AC-64 |
| `sys_dict` / `sys_dict_item` | tasks 1.3.2 | B.8 |
| `metric_catalog` | REQ-13、REQ-37~46 | BI-11（AC-56） |

### 13.2 约束 / 索引 → 来源

| 类别 | 来源 | 说明 |
| --- | --- | --- |
| 主键 PK-01~PK-48 | 归纳（DBD-02） | 附录 B.0 只要求"系统内唯一"，BIGINT 属物理实现 |
| 唯一约束 UK-01~UK-40 | `B.1~B.7`、BI-03/05/10、DC-03/05、D-17/30、AC-60/63/62 | 见 §6.3「创建依据」列，逐条可查 |
| 检查约束 CK-01~CK-80 | `B.8` 枚举、DC-07、REQ-26/27/35 | 业务语义型在 §7.2，非空/范围型在 §6.2 表内。`CK-80` 为 DC-01「链接或外部号至少其一」 |
| 外键 FK-01~FK-62 | 归纳（单库引用完整性） | plan 4.1 未禁用外键；两处例外见 §7.3 |
| 触发器 TR-01/TR-02 | DC-09、REQ-27 | 跨行计数约束 |
| 巡检 P-01~P-05 | BI-03、B.3、BI-10、BI-07、§7.3 | 无法用 DB 约束表达的跨行规则 |
| 索引 IX/uk_* | MET-01~MET-10、AC-23/25/26/30/31/43、plan 4.3 | 见 §6.3，每条均指回查询需求 |

### 13.3 表 / 关系 → 风险与待确认

| 对象 | 关联 |
| --- | --- |
| `job_post`（**不分区**） | DB-CF-01、DB-DV-01、DB-R-01/02 |
| `std_position.is_ai_related` | D-35、DB-CF-06 |
| `job_post.job_title_id` | DB-TBD-01、DBCR-01 |
| `post_skill_tag` | DBCR-02、DB-R-01 |
| `ent_enterprise.is_internal` | DB-TBD-03、DBCR-03 |
| `mth_demand.validity_state` | DB-CF-03、DBCR-04、OI-07 |
| `target_enterprise` | DBCR-05、OI-12 |
| `job_post.work_city` / `ent_enterprise.city` | DB-TBD-04 |
| 紧缺 / 关联分析（无表） | DB-TBD-02、DBD-05、DB-CF-05 |
| `dq_rule.condition_expr` | DB-R-04 |
| `*_norm` 系列列 | DB-AS-02、DB-R-05 |
| `sys_role.role_class` / `sys_approval` | DB-R-03、BI-07 |

---

## 附：提交给实施的任务影响（供 `tasks.md` 回改参考，不在本文档决策范围）

| 任务 | 需同步的变更 |
| --- | --- |
| 1.3.1 / 1.3.6 / 1.3.7 / 1.3.8 `V1__init_schema.sql` | 表数 9 + 39；`job_post` **不分区**；`job_post` 增 `url_hash`、`job_title_id`、生成列 `stat_month`；`mth_demand` 增 `headcount_state` / `validity_state`；`std_position.is_ai_related` 为**可空三态**（1/0/NULL，见 DB-CF-06） |
| 1.3.2 `R__seed_dict.sql` | 增 `metric_catalog`（10 行）、`sys_param`（含未确认参数置 NULL + `is_confirmed=0`）、`sys_role`（6 行）、`sys_perm`（24 行）、4 类字典 |
| 1.3.9 / 1.3.10 `V2__grants_and_views.sql` | **四个**跨服务只读视图（原三个 + 本次新增 `v_post_pending_extract`，列与谓词见 §6.4）。视图 `v_post_for_analysis` 需暴露 `stat_month`、`job_title_id`、企业/岗位归属（经 `job_title` join），并带出 `std_position.is_ai_related`（经 `job_title.std_position_id`）供 MET-03；`ti_analysis` 需对 `post_skill_tag`、`mth_demand`、`forecast_*`、`model_*`、`metric_catalog` 有 DML |
| 1.3.5 `DbPrivilegeTest` | 增断言：`sys_op_log` 无 `UPDATE/DELETE` 权限；全库无 `DELETE` 授权；`ti_analysis` 对 `v_post_pending_extract` SELECT 成功、对 `job_post` SELECT 被拒（§6.4 的边界必须由测试守住，不靠评审记忆） |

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
