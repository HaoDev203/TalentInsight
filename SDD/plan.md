# plan.md — 南京工业职业技术大学产业数据库与人才需求预测系统（技术方案）

> **状态：** 草案 v0.19（待评审）
> **上游依据：** `spec.md` v1.8（唯一需求事实来源）、`constitution.md`、`AGENTS.md`
> **优先级链：** `constitution.md` > `AGENTS.md` > `spec.md` > **本文件** > `tasks.md` > 既有代码
> **本文件不做的事：** 不新增、不修改业务需求。凡本文件与 `spec.md` 冲突，一律以 `spec.md` 为准，并将冲突登记在 12.3。本文件只回答四个问题：**用什么技术、怎么分层、数据怎么落、约束怎么达成**。

---

## 1. 文档元信息

| 项 | 内容 |
| --- | --- |
| 项目代号 | TalentInsight |
| 文档版本 | v0.19 |
| 上游版本 | `spec.md` v1.8 |
| 日期 | 2026-11-26 |
| 技术栈来源 | 《AI实战项目需求》2.1.2.2 技术架构、2.1.2.6 技术选型与配置建议（表3）、1.3 系统组件（表1）、技术架构图；**本文档只做最小必要修改，逐项登记于第 2 章** |
| 覆盖范围 | spec 中 P0、P1 需求全部；P2 需求只保留接入点，不展开实现 |
| 下游文档 | `tasks.md` |

**与 spec 的覆盖关系：** spec 的 9 个 SCN、46 条 REQ 在本文件中都有归属模块（见 3.2）。其中 SCN-04、SCN-06 在 spec v1.6 中已由「条款待确认」升为「已确认（目标级）」，本文件因此可给出实现方案；仍未定的细则（抽取字段全集、标签基线词表、热度三项权重）按 OI-01、OI-11、OI-13 挂起，本文件不替它定值——依据不足时不设计，这是 `constitution.md` 的硬约束。

**本文件与 plan-prompt v3.1 六项要求的对照，见文末「附录 A」。** 附录 A 逐条给出「要求 → 本文位置」，用于评审时按 checklist 走查；本章先补齐该 prompt 要求、而早期版本缺失的三块内容（1.1~1.4）。

### 1.1 系统定位与上下文

| 项 | 内容 |
| --- | --- |
| 系统定位 | 面向长三角（苏浙沪皖）软件和信息技术服务业的**产业数据库 + 人才需求预测**，服务于专业建设与课程调整决策 |
| 使用方 | 六角色（spec 4.4）：系统管理员、安全管理员、审计员、专业负责人、教师、数据分析员；采购人是需求方而非系统角色，只提供数据与验收 |
| 文档链路 | `spec.md`（需求唯一事实源）→ **本文（技术方案）** → `tasks.md`（360 条任务）→ 代码 → 验证；`db-design.md` 是本文 4.2 的下钻，不是并列文档 |
| 技术栈一句话 | Vue 3 + TS + Vite + Pinia + Element Plus；Spring Boot 3.x（Java 17）+ Spring Cloud Alibaba + Gateway；MySQL 8.0 为唯一权威源，Redis 缓存，ES 仅检索，RocketMQ + XXL-Job 异步；Docker + Nginx 部署 |
| 本文**不**覆盖 | UI 视觉细节、完整 OpenAPI 文件、DDL 全文（→ `db-design.md`）、原子任务拆分（→ `tasks.md`）、测试用例全文（→ `tasks.md` 与代码） |

### 1.2 Spec 审查结论

| 类别 | 结论 | 处置 |
| --- | --- | --- |
| 已明确 | 9 个 SCN、46 条 REQ、64 条 AC、12 条 BI、MET-01~10、4.4 权限矩阵、NFR-01~10 | 全部有归属章节（3.2 服务映射、附录 A 对照）；无一条需求「无处安放」 |
| 缺失但影响架构 | 需求原文只到「指标2」，指标3 及之后正文缺失；**新兴技能预警、岗位明细紧缺指数本期不做**（D-22/D-23） | 前者按已确认决策排除，**不留空接口**（留接口等于承诺）；后者全案不出现 |
| 关键假设 | A-01 目标企业清单由采购人提供；A-02 大模型 API 可达；A-03 本地 Redis 无 RediSearch（已实测）；A-04 仅 1 台服务器 | 不成立的后果：MET-05 恒不可计算 / 抽取全量降级（5.3）/ 向量退化为应用层余弦（DV-03）/ NFR-09 不达标（9.5） |
| 阻塞项 | **无** | 不存在「直接影响核心领域、事务边界、权限模型」的缺口，可继续设计 |
| 关键开放问题 | OI-01/07/11/12/13/19 | 12.2 逐条给「占位方式 + 裁决后改动点」，均不阻塞开工 |
| 核心不变量 | 12 条 BI | 3.5 逐条给出守护位置与违反表现 |

> 审查发现的 **spec 内部矛盾两处**（B.5 布尔装不下「未判定」、AC-01/02 逐行受理）已在 `db-design.md` §12.2 登记，并通过 DBCR-04 与 5.1 的修正消化；本文件与 spec 目前**无未登记冲突**（12.3）。

### 1.3 合宪性承接

| 宪法要求 | 本方案的落地 | 可验证处 |
| --- | --- | --- |
| 文档是真理、先改文档再改实现 | 原文选型偏差逐项登记（2.3，DV-01~07）；与 spec 的冲突登记在 12.3；结构变更必须同时出迁移脚本（4.5） | DV 表 + `flyway_schema_history` |
| 极简、不为未来预建 | 不引 CQRS / Outbox / BFF / 微前端 / 独立向量库；ES 只做检索；派生值不落库 | 4.1、4.4、DV-03/DV-05 |
| 失败显式 | 不可计算返回 `value=null + reason`（BI-12）；业务冲突与系统故障分层（8.3） | AC-17 类用例、8.1 的 NFR 兜底列 |
| 外科手术式修改 | 单库 + 七账号做边界，不为「将来拆库」预埋分库中间件 | `SHOW GRANTS FOR 'ti_analysis'@'%'` 一条命令 |
| 统一语言 | 表名、字段名严格映射 spec 附录 B，不自造同义词（3.4、4.2） | 3.4 术语表 |
| 不猜不选 | 未确认参数写 NULL + `is_confirmed=0`，**不填建议值冒充已确认** | `sys_param` 种子数据（tasks 1.3.2） |

### 1.4 核心架构决策（5 条）

只列真正影响结构、且存在实质替代方案的决策。每条都给出「为什么不选另一条」——否则评审无法判断这是决策还是惯性。

| 编号 | 决策 | 主要备选与代价 | 为什么选它 | 来源 |
| --- | --- | --- | --- | --- |
| AD-01 | **6 微服务 + 网关**（不在设计上合并为单体） | 单体：省运维，但违背原文★实质性响应项 | 用「开发期合并启动、生产再拆」承担微服务代价，代码不变只改部署形态（9.1 决定 0、TR-01） | spec 表3/架构图；constitution 极简（张力已登记 TR-01） |
| AD-02 | **MySQL 唯一权威源，ES 只检索** | ES 参与统计：少写 SQL，但同步延迟使同一指标出现两个值 | BI-11 要求口径唯一，统计只能有一个源；ES 只回答「找得到」 | spec BI-11、DC-08；DV-02 |
| AD-03 | **单库 + 7 个账号做物理边界** | 分库：隔离彻底但 8 GiB 跑不起 7 个实例；接口拉数：守 R1 但要把 40 万行序列化进内存 | 账号权限是唯一「一条命令可验证、改宽了 CI 会红」的边界 | plan 4.1、3.3 R1、NFR-10 |
| AD-04 | **派生值不落库，月度需求落库** | 全物化：查询快但两个口径；全实时：简单但看板 3 秒撑不住 | 判据只有一句「是否被别的计算引用」；月度需求被趋势/预测/紧缺共同引用 | spec DC-08、BI-11；4.4 |
| AD-05 | **长任务一律异步 + 状态机** | 同步：实现简单，但网关 60s 超时必然返回 504，任务其实还在跑 | NFR-07 允许 1 万条耗时 5 分钟，同步模型在物理上不成立 | spec NFR-07；5.1、5.5 |

**没有进入这五条的**：归一半自动（D-11）、标签两层结构（D-18）、AI 降级三态（BI-09）。它们同样是硬约束，但属「需求已规定、无替代方案」的范畴，实现见 3.4 与 5.2/5.3，不占架构决策位。

---

## 2. 技术选型基线与偏差登记

### 2.1 原文选型（逐字引自需求文档）

需求文档在三个位置给出了选型，三者互相印证，以**表3「技术选型与配置建议」**为主，架构图与表1 为细化。

| 层次 | 原文建议选型 | 出处 |
| --- | --- | --- |
| 前端展现 | Vue 3 ＋ TypeScript ＋ ECharts/AntV G2 | 表3 |
| 后端服务 | Java 8 ＋ Spring Boot / Spring Cloud Alibaba | 表3 |
| 数据存储 | MySQL 8.0 ＋ Redis（含检索引擎、向量库） | 表3 |
| AI 能力 | 大模型服务 API 网关 | 表3 |
| 任务调度 | 消息队列 ＋ 分布式任务调度（如 ROCKETMQ ＋ XXL-Job） | 表3 |
| 部署运行 | Docker 容器化 ＋ Nginx | 表3 |
| 注册配置中心 | Nacos（本机容器） | 表1、架构图 |
| 网关 | Spring Cloud Gateway（路由转发、限流、JWT 鉴权、负载均衡） | 架构图 |
| 微服务框架 | Spring Boot ＋ Spring Cloud | 架构图 |
| 前端细化 | Vite · Pinia · Element Plus | 架构图 |
| AI 接口层 | Spring AI · RestTemplate / WebClient | 架构图 |
| 检索 | Elasticsearch（全文检索） | 架构图 |
| 异步 | RabbitMQ / RocketMQ；XXL-Job / Quartz | 架构图 |
| 安全与运维 | Spring Security + JWT、ELK 日志、Prometheus + Grafana、GitLab CI/CD | 架构图 |

原文同时写明：**「项目实施时以采购人现有环境、信息化标准与兼容性测评结果为准，不限定品牌；若学校已有同类中间件或数据库，优先复用，降低运维成本」**。这句话是本方案做任何修改的授权依据——原文本身就允许按环境调整。

### 2.2 采纳结论（不变更的部分）

| 项 | 采纳 | 理由 |
| --- | --- | --- |
| 前端框架 | Vue 3 + TypeScript + Vite + Pinia + Element Plus | 原文表3 与架构图一致，无需改 |
| 后端框架 | Spring Boot + Spring Cloud Alibaba + Nacos | 原文明确，且表1 已把 Nacos 列为本机容器 |
| 网关 | Spring Cloud Gateway | 原文架构图明确 |
| 数据库 | MySQL 8.0 | 原文表1、表3 一致 |
| 缓存 | Redis | 同上 |
| 消息队列 | **RocketMQ** | 架构图给「RabbitMQ / RocketMQ」二选一，表1、表3 均为 rocketmq，按多数取 RocketMQ |
| 任务调度 | **XXL-Job** | 表3 明确写 ROCKETMQ ＋ XXL-Job |
| 部署 | Docker ＋ Nginx | 原文明确 |
| 鉴权 | Spring Security + JWT | 原文架构图明确 |

### 2.3 偏差登记（共 7 项，均需评审确认）

| # | 原文 | 本方案 | 类型 | 理由 |
| --- | --- | --- | --- | --- |
| DV-01 | Java 8 | **Java 17** | 版本上修 | Spring Boot 3.x 与 Spring Cloud Alibaba 2023.x 均要求 JDK 17+。若坚持 Java 8，只能停在 Spring Boot 2.7——该版本已于 2023-11 结束开源维护，此后**框架层不再有安全补丁**（JDK 本身仍有厂商维护，风险在框架而非 JDK）。这是唯一强制性的版本调整 |
| DV-02 | 检索引擎（架构图：Elasticsearch） | **保留 ES 8.x，但限定用途** | 用途约束 | ES 只承载「多条件筛选 + 全文检索」的列表查询，**不作为任何统计口径的数据来源**。统计一律走 MySQL（配合 DC-08 派生值不落库、BI-11 口径唯一）。若让 ES 也参与统计，同一指标会出现两个数 |
| DV-03 | 向量库（未点名） | **Redis Stack 向量索引**，一期可退化为应用层余弦相似度 | 组件替代 | 技能标签量级为千级（spec MET-02 示例 326，NFR-08 上限 2000），全量相似度重算的开销可接受。用 Redis Stack 复用已有 Redis，**不新增 Milvus 一类独立向量库**。本环境的 Redis 是 `redis:7-alpine`、不含 RediSearch 模块，**已确认走「应用层余弦相似度」这条退路**（2.5） |
| DV-04 | ECharts / AntV G2（二选一未定） | **ECharts 5** | 收敛 | 二选一必须收敛，否则两套图表库并存。取 ECharts：生态更成熟，地图组件（MET-08 区域对比可能需要）开箱可用 |
| DV-05 | ELK 日志 | **一期结构化日志落文件，二期接 ELK** | 分期 | ELK 需独立 JVM 与磁盘，对校内单机部署是不小的负担。一期用 JSON 行日志＋按天滚动＋traceId 串联，已能满足排障；ELK 作为二期在数据量或排障需求上升后引入 |
| DV-06 | GitLab CI/CD | **按可用平台（GitHub Actions 或本地脚本）** | 环境约束 | 学校是否提供 GitLab 实例未知。CI 的目标（构建、测试、镜像）不变，只替换载体 |
| DV-07 | ES 与 RocketMQ 均为必选组件 | **开发环境按需启用**：ES 可启（C1 组合），RocketMQ 不常驻、验证时临时启 | 环境裁剪 | 8 GiB 下日常预算 4.3 GiB，再叠 ES 1.5 GiB 到 5.8 GiB 尚可；但 ES 与 RocketMQ（1.3 GiB）同开 ≈7.1 GiB，超过可用 ≈6.4 GiB。故二者不能同时常驻。**若验收要求两套同时常驻，须 ≥12 GiB 或双机**；代码层面一律藏在接口后，启用与否只改配置 |

### 2.4 待环境确认项

| 项 | 影响 | 若不可用时的退路 |
| --- | --- | --- |
| JDK 17 是否可安装 | DV-01 是否成立 | 若限定 JDK 8 → 退回 Spring Boot 2.7.x，**接受 EOL 风险**并登记为技术债，不隐瞒 |
| 服务器是否可运行 Docker | 部署方式 | 退化为裸机部署 + systemd，Nginx 直接托管前端产物 |
| 服务器数量（1 台 / 2 台） | 能否做主备（NFR-09 99% 可用性） | **已确认：当前仅有 1 台本地虚机（8 vCPU / 8 GiB，available 6.4 GiB / 可用 18 GB），主备不可行**。单机只能做到「可恢复」，达不到 99%，登记为未达成项（9.5） |
| Redis 是否支持模块 | DV-03 | 退化为应用层余弦相似度计算 |
| 是否可访问外网（大模型 API、依赖仓库） | AI 抽取、构建 | 需学校代理/白名单（NFR-03、spec 10 章已有该约束） |

### 2.5 版本基线与锁定规则

微服务项目最常见的返工不是架构错，是**版本对不上**：Spring Cloud 与 Boot 不匹配、Nacos 客户端与服务端差一个大版本。本节把「已由环境决定的」和「待工程初始化时锁定的」分开，两头都不猜。

**已由现有环境决定（有本地镜像为证，直接对齐）**

| 组件 | 版本 | 为什么是这个 |
| --- | --- | --- |
| JDK | 17 | DV-01；本机已有 `eclipse-temurin:17-jre`、`eclipse-temurin:17-jdk` |
| MySQL | 8.0 | 原文表1／表3；本机已有 `mysql:8.0` |
| Nacos | **2.2.3** | 本机已有 `nacos-server:v2.2.3`。**客户端 `nacos-client` 必须同为 2.2.x**——服务端 2.2.3 配 2.3+/1.x 客户端会出现反序列化失败与心跳异常，且报错信息指向业务代码，很难查 |
| Redis | 7（alpine） | 本机已有 `redis:7-alpine`。**注意：alpine 基础镜像不含 RediSearch 模块**，因此 DV-03 的「Redis Stack 向量索引」在本环境不成立，一期直接走它的退路——应用层余弦相似度。这不是取舍，是环境决定 |
| Nginx | 1.25 | 本机已有 `nginx:1.25` |

**待工程初始化时锁定（本次不定死，只定规则）**

| 组件 | 锁定规则 | 登记去处 |
| --- | --- | --- |
| Spring Boot | 取 3.x 当前最新补丁版；**不得退回 2.7.x**（已 EOL，见 DV-01） | tasks.md 首个任务 |
| Spring Cloud Alibaba | 以 SCA 官方「版本对应表」反推 Boot 与 Spring Cloud，**三者成套锁定** | tasks.md |
| Spring Cloud | 由 SCA 对应表决定，不单独选 | tasks.md |
| OpenFeign（`spring-cloud-starter-openfeign`） | 版本随 Spring Cloud 成套锁定，不单独写版本号；**服务间同步调用只用它**（3.3 R1/R2、6.1 的回写接口）。外部大模型接口不走它——那条链路由 `LlmClient` 自己控超时与降级（3.6） | tasks.md |
| Vue / Vite / Element Plus | Vue 3.4+、Vite 5+、Element Plus 2.6+，按官网兼容矩阵成套锁定 | tasks.md |
| Elasticsearch | 8.x，且**服务端与 Java Client 同主版本**（8.x 客户端不接受 7.x 服务端） | 启用 ES 时（DV-07） |
| RocketMQ | 5.x，客户端与服务端同主版本 | 启用时（DV-07） |

**实现层库（`tasks.md` 早已在用、本节此前未登记——v0.16 补登，避免评审误判为任务侧自造）**

| 库 | 用在哪 | 锁定规则 | 声明位置 |
| --- | --- | --- | --- |
| EasyExcel | 导入模板解析（5.1）与报告 xlsx 导出（5.5） | 取 4.x 补丁版；**`poi`/`poi-ooxml` 由它传递引入，不单独声明版本**——手写 POI 版本会与它内部调用的 POI API 不匹配，报错却出现在业务代码 | `ti-collection/pom.xml` |
| Testcontainers | 集成测试拉起真实 MySQL（10.1） | 版本**由 Spring Boot BOM 管理**（`spring-boot-testcontainers`），不写版本号；只在 `test` scope | 各模块 `pom.xml` 的 test scope |
| ArchUnit | 分层与模块引用门禁（2.6 的 S-01~S-03） | `archunit-junit5` 1.x 补丁版；**只在 `ti-arch-test` 声明**，业务模块一律不引入（否则被守的模块自带守卫，规则可被就地绕过） | `ti-arch-test/pom.xml` |
| Jackson 定制 | 时区/ISO-8601/`Long`→String/`null` 保留（6.1） | 版本**随 Boot**，不单独声明；定制点集中在 `ti-common/config`，各模块不各写一份 `ObjectMapper` | `ti-common` |

**一条硬规则：版本写进 `pom.xml` / `package.json` 的显式值，不用 `LATEST`、不用范围号。**不是洁癖——范围号会让两台机器构建出不同产物，而 9.7 的回归清单要求「同一份代码跑出同样结果」，版本漂移会让回归结论直接失效，且失效得毫无提示。

### 2.6 工程目录结构

本节把「项目根 = 仓库根」从任务层的约定升为**技术事实**：`tasks.md` 中所有相对路径以本节为唯一依据。本节只描述**结构与落点**，不改技术选型（选型仍以 2.1~2.5 为准），也不引入新模块。

**仓库一级结构**

```text
TalentInsight/                     # 项目根 = 仓库根（tasks.md 全部相对路径的基准）
├── pom.xml                        # 聚合 POM：9 个模块 = 8 个运行模块 + ti-arch-test（随 reactor 构建，不进部署产物）
├── ti-common/                     # 共享内核：只被业务模块依赖，自身不依赖任何业务模块
├── ti-gateway/                    # 网关（WebFlux）；路由表在 resources/gateway-routes.yml
├── ti-collection/                 # 采集：发布帖、导入任务、字段映射；并持有唯一的迁移脚本目录
├── ti-governance/                 # 治理：企业/标准岗位/职位归一、技能标签、质量台账
├── ti-analysis/                   # 分析：指标计算、技能抽取、月度需求物化、预测
├── ti-resource/                   # 教学侧：课程、知识技能点、项目案例、覆盖率、调整建议
├── ti-report/                     # 报告：年度报告生成与三格式导出
├── ti-system/                     # 系统：认证、账号角色、权限审批、审计、参数
├── ti-arch-test/                  # ArchUnit 分层门禁 + 数据库权限断言；`packaging=jar` 但不进部署产物
├── frontend/                      # Vue 3 SPA（内部结构见 6.3）
├── deploy/
│   ├── dev/                       # docker-compose.yml（C2）、.env、build.sh、check-budget.sh
│   └── prod/                      # docker-compose.prod.yml、nginx.conf、backup.sh、restore-drill.sh、
│                                  # DEPLOY.md、DELIVERY.md、METRICS.md、OPEN-ITEMS.md、deploy-log.md
└── SDD/                           # spec.md / plan.md / tasks.md / db-design.md / ai-prompts.md
```

**业务模块内部**（`ti-collection`~`ti-system` 六者同构，包名固定 `com.njuit.ti.<模块名>`）

```text
ti-<service>/
├── pom.xml
└── src/
    ├── main/java/com/njuit/ti/<service>/
    │   ├── <Service>Application.java
    │   ├── interfaces/            # Controller、dto/（*Req / *Resp）、Assembler
    │   ├── application/           # *Service（事务边界与编排，3.7）、Command / Query
    │   ├── domain/                # 实体、值对象、领域服务、repository/（仓储端口）、port/（跨服务出站端口，3.6）
    │   └── infra/                 # 端口实现与外部适配：mapper/、client/、excel/、export/、job/、search/
    ├── main/resources/
    │   ├── bootstrap.yml          # Nacos 注册与配置（8.4）
    │   ├── application.yml        # 本服务配置；profile：es / mq / fake-llm（DV-07）
    │   └── db/migration/          # 仅 ti-collection 存在：V1__init_schema.sql、V2__grants_and_views.sql、R__seed*.sql
    └── test/java/com/njuit/ti/<service>/   # 与主源集镜像；InMemory*Repository 替身放 repository/ 下
```

**`ti-common` 的共享设施**（不承载业务实体，只放「多个服务必须一致」的东西）：`web/`（`ApiResponse`、`ErrorCode`、`PageQuery`、`GlobalExceptionHandler`）、`exception/`、`enums/`（语义枚举与状态机）、`security/`（`JwtUtils`、`AuthContext`、字段脱敏）、`trace/`、`config/`（Jackson、MyBatis-Plus）、`search/`（`SearchGateway` 端口 + ES／MySQL 两种实现）、`mq/`（`MessagePublisher` + RocketMQ／进程内）、`storage/`（`StorageClient` + 本地卷）、`infra/llm/`（`LlmClient` + HTTP／Fake 两种实现）。3.6 的抽象除 `SkillExtractStateWriter` 外均在这里逐项有落点（后者只有一个消费者，放 `ti-analysis/domain/port/`，进 `ti-common` 反而变成无人使用的公共设施），不存在「只抽象不实现」。

**六条结构约束（可被 ArchUnit 断言，不只写在文档里）**

| 编号 | 约束 | 守护方式 |
| --- | --- | --- |
| S-01 | 依赖方向固定为 `interfaces → application → domain`、`infra → domain`；`domain` 不依赖任何外层 | `ti-arch-test` 的 ArchUnit 规则（`tasks.md` 1.1.12） |
| S-02 | 业务模块之间不直接依赖；跨服务协作只走内部接口或消息（3.3 R1/R3）。`ti-common` 是唯一允许被全体依赖的模块 | 同上 |
| S-03 | `domain` 不出现 `@TableName`、`@Mapper`、`IService` 等持久化痕迹（3.4 末段） | 同上 + 评审 |
| S-04 | 迁移脚本只有 `ti-collection/src/main/resources/db/migration/` 一处（E-01），其他模块不建该目录 | `DbPrivilegeTest`（`tasks.md` 1.3.5）与目录约定 |
| S-05 | 包名 `com.njuit.ti.<模块>`，目录名与服务名一一对应（3.2）；`target/`、`frontend/dist`、`node_modules` 不入库 | 评审 + `.gitignore` |
| S-06 | 服务间**出站**调用只出现在 `infra/client/`：`@FeignClient` 接口与其报文模型（`client/dto/`）都在**调用方模块内**定义，不复用对方 `interfaces/dto`；`application` 只依赖 `domain/port/` 的端口，**不直接依赖 Feign** | `ti-arch-test` 的 ArchUnit 规则（`tasks.md` 1.1.12 的 ⑤） |

**本节刻意不定的两件事：**① 是否拆为多仓库／Git 子模块——一期单仓单流水线，拆分会给 9.7 的回归引入版本组合问题；② 是否额外增加 `api`／`app` 聚合层——`interfaces` 已覆盖 HTTP 边界，再加一层只会让 DTO 转换多跳一次，与 6.5 的映射表冲突。

---

## 3. 总体架构

### 3.1 与原文五层架构的对应

原文 2.1.2.1 定义自下而上五层，本方案的实现落点如下。**层级不变，只是把每层的技术载体写实。**

| 原文层 | 本方案载体 | 说明 |
| --- | --- | --- |
| 用户展现层 | Vue 3 SPA（Vite 构建），Nginx 托管静态资源 | 浏览器直接访问，免客户端（NFR-01） |
| 业务应用层 | 6 个 Spring Boot 微服务 | 见 3.2 |
| AI 能力层 | 大模型服务 API 网关（Spring AI 封装）＋ XXL-Job 调度 | 抽取、预测、报告生成三类能力 |
| 数据资源层 | MySQL（权威数据源）＋ Redis（缓存）＋ ES（检索）＋ 文件存储（原始文件、导出件） | 见第 4 章 |
| 基础设施层 | Docker ＋ Nginx ＋ 校内服务器 | 见第 9 章 |

两侧支撑体系（原文的「标准规范体系」「安全运维体系」）在本方案中对应：统一响应体与错误码（6.1）、统一鉴权与三员分立（第 7 章）、统一日志与监控（8.2）。

### 3.2 服务划分

原文架构图给了 6 个微服务，本方案沿用，**不增不减**。服务与 spec 场景的映射如下——每个 SCN 必须有唯一归属，否则会出现「两个服务都做了」或「没人做」。

| 服务 | 职责 | 承载场景 | 承载需求 |
| --- | --- | --- | --- |
| **gateway** | 路由转发、限流、JWT 校验、负载均衡 | — | NFR-03、NFR-04 |
| **collection**（数据采集） | 文件导入、接口接入、字段映射、来源校验 | SCN-01 | REQ-01~04 |
| **governance**（数据治理） | 质量检测、去重、企业归一、岗位归一、标签映射、校正留痕 | SCN-01（归一）、SCN-02、SCN-04（映射） | REQ-05~09、REQ-15~16 |
| **analysis**（AI 分析，核心） | 指标计算、趋势、排行、技能热度、预测、紧缺统计 | SCN-03、SCN-04（抽取）、SCN-05 | REQ-10~14、REQ-17~22、REQ-37~46 |
| **resource**（资源管理） | 课程体系、知识技能点、项目资源、调整建议 | SCN-06、SCN-07 | REQ-23~29 |
| **report**（报告系统） | 报告生成、多格式导出、归档 | SCN-08 | REQ-30~32 |
| **system**（系统管理） | 账号、角色、权限、审计、参数、字典 | SCN-09 | REQ-33~36 |

**边界判定规则（用于后续新增需求的归属）：**

1. 一个需求若同时涉及两个服务，**归到「数据产生方」**，消费方只读。
2. **统计口径只在 analysis 内实现一次**（BI-11）。其他服务需要指标值时，调 analysis 的接口，不得自行聚合。
3. 治理动作（归一、映射、校正）只发生在 governance，其他服务不直接改这些字段。

**实体归属（按「数据产生方」划定，逐条对应 spec 附录 B）：**

| 实体 | 归属 | 判定理由 |
| --- | --- | --- |
| 企业（B.1） | governance | 企业归一的结果；采集侧只提供原文名 |
| 标准岗位（B.2） | governance | 系统基线 + 人工校正产出（D-15） |
| 企业职位（B.3） | governance | 归一对象本身，未归一者不得生成月度需求（BI-04） |
| 发布帖（B.4） | collection | 采集的最小单元与去重对象（BI-02） |
| 月度需求（B.5） | analysis | 派生聚合实体，被趋势、预测、紧缺共同引用（4.4） |
| 技能标签词表（B.6） | governance | 两层标签结构与外部标签映射（D-18、REQ-15~16） |
| 发布帖-技能关联 | analysis | 抽取产出，与 `job_post.skill_extract_state` 分属两处，靠回写接口对齐（6.2） |
| 课程 / 知识技能点 / 项目案例（B.7） | resource | 教学侧资源，案例与技能点多对多（D-30） |
| 调整建议 / 报告 | resource / report | 各自场景的产出 |

**两处容易划错的，单独说明：**

- **技能标签词表与抽取产出的关联表不是一回事。** 词表由 governance 维护（谁有权新建标签、怎么映射），关联表由 analysis 在抽取时写入。若合并给一个服务，要么 governance 依赖 LLM，要么 analysis 能随手造标签，两者都不能接受。
- **governance 依赖 LLM 客户端是设计选择，不是边界失守。** 标签映射建议（T-02）与 AI 协同岗位判定（T-03）都需要模型，而这两件事的写对象（`skill_tag.map_suggested_id`、`std_position.is_ai_related`）都归 governance。因此 `LlmClient` 定位为 `ti-common` 的共享基础设施，不放在 analysis 私有。边界仍成立的关键不是「谁不许调模型」，而是「谁有权改哪张表」——词表增删改只由 governance 决定，抽取关联只由 analysis 写。
- **月度需求归 analysis 而不是 collection**，尽管它的原料全在发布帖里。因为它是派生聚合实体（4.4），由「谁算」决定归属，不由「数据从哪来」决定。

### 3.3 服务间依赖规则

| 规则 | 内容 | 违反后果 |
| --- | --- | --- |
| R1 | **禁止跨服务写库**。跨服务**读**只允许通过显式授权的只读视图（4.1）。数据交换（写）只走 HTTP 接口或 RocketMQ 消息 | 表结构一改就全线崩，微服务退化为分布式单体 |
| R2 | 只允许 gateway → 服务、服务 → 服务 两级调用，禁止服务反向调 gateway | 鉴权绕行、循环依赖 |
| R3 | 同步调用只用于「读」与「必须立即返回」的写；导入、抽取、报告、预测一律异步 | 长任务拖死线程池 |
| R4 | 服务间调用带 traceId 透传，日志按 traceId 可串 | 排障只能靠猜 |

**R1 为什么要把读写分开。** 一期的现实是：`analysis` 要从 `job_post` 聚合出月度需求，`report` 要读多方数据出报告。若连读都禁止，只剩两条不好的路——把二十万条帖子用 HTTP 拉到内存里算（NFR-07 的 3 秒看板撑不住），或者为了"守规矩"写一层纯转发的接口（零收益，还多一次序列化）。

**真正让微服务退化成分布式单体的是写**：A 服务改了 B 的表结构，B 完全不知道。读不会。

所以 R1 不靠口头纪律落地，靠**数据库账号权限**（4.1）：`ti_analysis` 账号对 `job_post` 表**连 SELECT 都没有**，只能读 `v_post_for_analysis` 这个视图，更没有 INSERT/UPDATE——E-02 之所以必须走回写接口而不是直接改表，原因在这里，不只是约定。

### 3.4 领域建模（轻量 DDD）

本项目业务复杂度集中在「口径与归一」，不在「领域行为编排」，因此采用**轻量 DDD**：把实体、值对象、聚合边界划清，用来约束事务与一致性；**不引**聚合事件、事件溯源、Specification 模式——它们解决的是本系统不存在的问题。

**核心领域概念**

| 概念 | 类型 | 说明 | 归属服务 |
| --- | --- | --- | --- |
| 企业 `ent_enterprise` | 实体 / 聚合根 | 企业归一的结果；`name_norm` 唯一 | governance |
| 标准岗位 `std_position` | 实体 / 聚合根 | 跨企业归一后的岗位，排行与趋势的维度基准 | governance |
| 企业职位 `job_title` | 实体 | 归一状态的载体；`std_position_id` 为空即未归一（BI-04） | governance |
| 发布帖 `job_post` | 实体 / 聚合根 | 采集最小单元，含 `snapshot_version`；BI-02 的作用对象 | collection |
| 月度需求 `mth_demand` | 实体 | 派生聚合实体，键为（企业 × 标准岗位 × 自然月）（BI-03） | analysis |
| 技能标签 `skill_tag` | 实体 | 两层结构，`mapped_to_id` 自引用且**单向**（BI-10） | governance |
| 课程 `course` | 聚合根 | 聚合内含知识技能点（`knowledge_point`） | resource |
| 项目案例 `project_case` | 聚合根 | 与知识技能点**多对多**（D-30），案例可被多条调整建议引用 | resource |
| 调整建议 `adj_suggestion` | 实体 | 挂在年度包 `adj_package` 聚合下，与配套案例同事务 | resource |
| 年度报告 `annual_report` | 聚合根 | 一年一份（D-17），含三格式文件 | report |

**值对象**（无独立标识、不可变、按值比较）

| 值对象 | 组成 | 为什么必须是值对象 |
| --- | --- | --- |
| 名称归一值 `NameNorm` | 归一后字符串 + 归一规则版本 | 归一算法会变；把版本带在值里，才能识别「历史数据用的是旧规则」（DB-R-05） |
| 来源三要素 `SourceRef` | 渠道 + 采集时间 + 原始出处 | BI-01 的判断单元；散成三个字段后，校验逻辑会在多处重复实现 |
| 统计月份 `StatMonth` | `YYYY-MM`（东八区自然月） | 全部指标的粒度基准；用字符串裸传必然出现 `2026-1` 与 `2026-01` 两种写法 |
| 技能提及 `SkillMention` | 标签 + 维度 + 出现次数 + 原文片段 | 一条帖子对一个标签的多次出现只算一条关联，计数在值里而不是行里 |
| 数据范围 `DataScope` | 角色 + 院系 + 是否仅校内 | BI-08 的运行时载体；必须随请求传递，不能靠前端传参 |
| 指标结果 `MetricValue` | 值 + 变化量 + 变化类型 + 不可计算原因 + 口径版本 | BI-12 要求「不可计算」可表达；用 `Double` 表达不了「为什么没有值」 |

**领域服务**（跨实体的规则，放不进单个实体）

| 领域服务 | 职责 | 关键约束 |
| --- | --- | --- |
| `NormalizationAdvisor` | 给出归一建议（精确名 / 别名 / 关键词 / 向量） | 建议必须**可解释**：返回命中依据，不能只给一个 ID（D-11） |
| `MetricCalculator` | 指标计算，**一个 MET 一个方法** | BI-11 的执行保障：口径只写一次 |
| `SkillExtractor` | 技能抽取与三态维护 | 失败不得写空标签（BI-09） |
| `QualityScorer` | 完整度 / 重复度 / 异常度评分 | 评分不落库（DC-08），每次按当前规则算 |
| `ReportComposer` | 报告三段式组装 + 数据范围快照 | 快照锁定后，后续数据修正不改已生成报告（5.5） |

**仓储**：`Repository` 接口定义在 `domain`，实现在 `infra`（MyBatis-Plus）。**domain 层不出现 `@TableName`、`@Mapper`、`IService` 等持久化痕迹**——这是 ArchUnit 在构建期检查的硬规则（3.3 R1 的编译期部分）。

### 3.5 状态机与业务不变量

**图 1：企业职位归一（BI-04）**

```mermaid
stateDiagram-v2
    [*] --> 待归一: 发布帖入库、职位新建
    待归一 --> 待归一: 系统给出建议（不改变状态）
    待归一 --> 已归一: 数据分析员确认（写 std_position_id + 操作人 + 时间）
    已归一 --> 待归一: 改判 / 撤销（保留原确认留痕）
    note right of 待归一
        不参与排行、趋势、预测
        不生成月度需求
    end note
    note right of 已归一
        参与 MET-01/06/09
    end note
```

**图 2：课程更新建议审批（AC-31 / AC-32）**

```mermaid
stateDiagram-v2
    [*] --> 待审批: 教师提交建议
    待审批 --> 已通过: 专业负责人审批通过
    待审批 --> 已驳回: 专业负责人驳回（须填理由）
    已通过 --> [*]
    已驳回 --> [*]
    note right of 待审批
        进入待审批列表
        记录提交人与时间
    end note
    note right of 已通过
        记录审批人与时间
        不得原地改判，只能新提一条
    end note
```

**技能抽取三态（BI-09）不画状态图，因为它是并列三态而非流转**：`已抽取` / `未抽取` / `无可抽取内容`。三态**不可合并**——JD 过短确实没有技术词，与「服务挂了」是两件事（5.3）；从 `未抽取` 只能流向另外两态，且每次流转必须幂等（同值覆盖合法）。

**12 条业务不变量的守护位置**

| 不变量 | 内容 | 守护在哪一层 | 被违反时的表现 |
| --- | --- | --- | --- |
| BI-01 | 无来源不入库 | 表约束：来源三列 `NOT NULL` + 检查约束（`db-design` CK-14/17/71） | 缺来源的行**插不进去**，不是「入库后再质检」 |
| BI-02 | 一帖一快照 | 唯一键 `(source_channel, url_hash)` + `snapshot_version` | 重复导入命中更新，不新增行 |
| BI-03 | 月度需求唯一 | 唯一键 `(enterprise_id, std_position_id, stat_month)` | 物化时双写直接冲突 |
| BI-04 | 岗位必归一 | 物化 SQL 只取 `std_position_id IS NOT NULL`；`NormalizeGuard` | 未归一数据进不了排行（AC-06） |
| BI-05 | 标签一词一条 | 唯一键 `(name_norm, is_deleted)`；覆盖统计限定标签类型 | 同一技能被拆成多条，热度被稀释 |
| BI-06 | 有效期约束 | `validity_state` 三态 + 查询过滤开关 | 过期数据抬高当下热度 |
| BI-07 | 三员分立 | 角色-权限点**互斥校验** + 授权两步审批（7.2） | 管理员能给自己授权 |
| BI-08 | 教师可见边界 | MyBatis 数据范围拦截器 + 聚合结果字段级过滤（7.3） | 校外企业明细泄露 |
| BI-09 | 未抽取可见 | 三态列 + 技能类指标随值返回未抽取占比 | 指标系统性偏低且不可察觉 |
| BI-10 | 映射单向 | `mapped_to_id` 只指向课程标签；未确认映射等同未映射 | 覆盖与紧缺结论不可信 |
| BI-11 | 口径唯一 | `MetricCalculator` 单点实现 + 返回值带 `calculatorVersion` | 同一指标两个数 |
| BI-12 | 不可计算显式 | `MetricValue.reason`；禁止以 0 代填 | 用 0 伪装成「没变化」 |

> 这张表的用法：**评审时按行问「谁在守」**。若某行的答案是「大家注意一下」，它就等于没有人守——那是设计缺陷，不是执行问题。

### 3.6 关键抽象

只列「不抽出来会更糟」的抽象。为每个都写明一期实现，避免抽象出没有落地的接口。

| 抽象 | 形态 | 不抽会更糟在哪 | 一期实现 |
| --- | --- | --- | --- |
| `SearchGateway` | 接口 | ES 可启/不启两态（DV-07），不抽则业务代码绑死 ES | ES 实现 + MySQL `LIKE`/全文降级 |
| `MessagePublisher` | 接口 | RocketMQ 不常驻（9.1 决定 2），不抽则开发期跑不起来 | RocketMQ 实现 + 进程内同步降级 |
| `LlmClient` | 接口 | 大模型不可达必须能降级到「未抽取」（BI-09）；**属共享基础设施（`ti-common`）**，analysis 与 governance 共用（T-01 抽取、T-02 映射建议、T-03 岗位判定） | HTTP + 超时 + 三态返回 |
| `AuthContext`（当前用户+数据范围） | 请求作用域 | 数据范围若靠参数传，前端一改就绕过（BI-08） | 由 JWT Claims 解析，服务内只读 |
| `Clock` | 接口 | 有效期、快照时间、统计月份都依赖「现在」，硬编码则测试无法固定时间 | 系统时钟；测试注入固定时钟 |
| `Repository` | domain 接口 | domain 直接依赖 Mapper 后，业务规则无法脱离数据库测试 | MyBatis-Plus 实现 |
| `MetricCalculator` | 一指标一方法 | 口径分散在多处 SQL 中，必然出现两个数（BI-11） | 10 个方法，方法名对 MET 编号 |
| `StorageClient` | 接口 | 原始件与报告文件将来可能上对象存储 | 本地卷 + 路径约定 |
| `IdempotencyStore` | 接口 | 写接口重试会产生重复副作用（6.1 幂等要求） | Redis `SETNX` + TTL |
| `SkillExtractStateWriter` | domain 接口（`ti-analysis/domain/port/`） | 抽取状态必须写回 collection（E-02，写权限只归拥有方）。若不抽端口，`application` 就得直接依赖 Feign：切批、幂等重放、失败只重试单批这些分支**无法脱网测试**，只能等联调期才发现 | Feign 实现（`infra/client/`）+ 测试用 Fake（6.1 末段） |
| `PendingExtractReader` | domain 接口（`ti-analysis/domain/port/`） | 待抽取行只能从 `v_post_pending_extract` 读（4.1 规则 2），直接把 Mapper 注进 Job 会让「取 100 条 → 抽取 → 回写 → 计数」这条编排绑死在 MyBatis 上，单测就得连库 | MyBatis 实现（`infra/mapper/`）+ 测试用 Fake（5.7.3） |

### 3.7 事务边界与并发控制

prompt 要求的「显式事务边界」在此逐操作给出。原则：**事务边界对齐业务一致性单元，不对齐 HTTP 请求**。

| 业务操作 | 事务边界 | 并发 / 幂等策略 | 失败处理 |
| --- | --- | --- | --- |
| 导入单行入库 | **每 500 行一个事务**（5.1） | 唯一键兜底重复；某批提交失败降级为逐行重试 | 冲突行拒收，已提交批次不回滚 |
| 归一确认 | 单条 `job_title` 一个事务 | 条件更新（`WHERE std_position_id IS NULL`），改判走显式撤销 | 已归一 → 返回 `40901` 状态冲突 |
| 标签映射确认 | 单条 + 唯一键 | 条件更新（仅未映射可映射） | 同上 `40901` |
| 月度需求物化 | **每个统计月份一个事务**（TR-07） | 幂等 UPSERT；同月先删后插在同一事务内 | 单月失败不影响其他月份 |
| 预测批次 | 批次头 + 结果同一事务 | `batch_no` 唯一，重复触发复用同一批次 | 失败置 `status=失败` 并保留原因 |
| 报告生成 | 状态行一个事务 + 文件落盘补偿 | `report_year` 唯一，同版本覆盖而非并列 | 失败保留半成品与原因，可重跑 |
| 抽取状态回写 | 每 500 条一个事务（6.2 内部接口） | 幂等置值，非增量 | 重试无副作用 |
| 权限变更 | **申请与生效分离**：审批通过才写生效表 | 双人复核（BI-07） | 申请态不生效，可撤回 |

**并发控制的三条约定：**

1. **优先靠唯一键，而不是锁。** BI-02/BI-03 都是「同一业务键只能有一条」，唯一键是最便宜的并发控制；乐观锁只用于「同一行被两人同时改」的归一与映射确认。
2. **不做跨服务分布式事务。** 跨服务协作一律「本地事务 + 失败补偿」：抽取状态由 analysis 调 collection 的内部接口回写，失败进重试队列，不回滚已入库的帖子——回滚会让「数据先入库、后补抽」这条 spec 要求（BI-09）无法成立。
3. **时间统一走 `Clock`。** 统计「当月」按东八区自然月判定，不在 SQL 里直接拿 `NOW()` 与业务时间比较（`NOW()` 依赖数据库时区，容器与宿主不一致时会差 8 小时）。

### 3.8 代码生成工具的边界

| 工具 | 允许用在哪 | 明确禁止 | 取舍 |
| --- | --- | --- | --- |
| Lombok | DTO / VO / 实体的 `@Getter`/`@Setter`/`@Builder`/`@RequiredArgsConstructor` | 领域实体用 `@Data`（可变 + `equals` 隐患）；实体上 `@EqualsAndHashCode` | 少写样板；代价是 IDE 需装插件，评审看源码时不直观 |
| MapStruct | `interfaces/dto` 的 `*Req`/`*Resp` ↔ Command/Query ↔ Domain 的映射，编译期生成 | `BeanUtils.copyProperties` 这类反射拷贝 | 字段漏映射在**编译期**报错，而不是线上静默丢字段 |
| MyBatis-Plus | 单表 CRUD、分页、逻辑删除 | 用它拼复杂统计 SQL | 统计 SQL 手写 XML：口径要能被评审逐行读、能 diff |

---

## 4. 数据架构

### 4.1 存储分工与单一事实源原则

这是本方案最重要的一条约束：**MySQL 是唯一权威数据源（Single Source of Truth）**。

| 存储 | 角色 | 允许存 | 禁止存 |
| --- | --- | --- | --- |
| MySQL 8.0 | 权威数据源 | 附录 B 全部 **9 个实体**（B.1~B.7，其中 B.7 含课程、知识技能点、项目案例）、业务流水、字典、权限、审计 | — |
| Redis | 缓存 / 会话 / 字典热数据 | 看板结果缓存（TTL 10 分钟）、JWT 黑名单、字典 | **不得作为唯一数据存储**，丢失后可全量重建 |
| Elasticsearch | 检索索引 | 发布帖、企业、岗位的检索字段副本 | **不得作为统计来源**（DV-02） |
| 文件存储 | 原始件与导出件 | 上传的原始文件、生成的报告文件 | 不得存业务结构化数据 |

**为什么统计不能走 ES：** spec 的 BI-11 要求「同一指标在看板与汇总表口径一致」，DC-08 要求「派生值不落库、统一查询计算」。若统计允许走 ES，ES 与 MySQL 的数据同步延迟会让同一指标在两个入口出现两个值，这条不变量当场失效。所以 ES 只做「找得到」，MySQL 负责「算得准」。

**库与 schema 划分：一期单实例、单库，但用账号权限做出物理边界。**

七个服务连同一个 MySQL，表按 3.2 的归属分给各服务。单库意味着一句 `join job_post` 数据库不会拦——所以 R1 必须落到**账号**上，不能靠口头纪律。七个运行账号，各管各的表：

| 账号 | 权限 | 使用者 |
| --- | --- | --- |
| `ti_migrator` | 全库 DDL + DML | **仅 Flyway**（部署期使用），运行期任何服务都不配置 |
| `ti_collection` | `job_post`、`import_task`、`post_snapshot` 的 DML | collection |
| `ti_governance` | `enterprise`、`standard_position`、`job_title`、`skill_tag` 的 DML | governance |
| `ti_analysis` | 自有表 DML + 对 `v_post_for_analysis`、`v_title_for_analysis` 等视图的 **SELECT** | analysis |
| `ti_resource` | 课程、知识技能点、项目案例、建议的 DML | resource |
| `ti_report` | 报告与归档的 DML + 对报告输入源视图的 SELECT | report |
| `ti_system` | 账号、角色、权限、审计、字典的 DML | system |

三条规则：

1. **写权限只给拥有方。** 谁的实体谁写。`ti_analysis` 没有 `job_post` 的 INSERT/UPDATE 权限——E-02 走回写接口而非直接改表，物理原因在这里。
2. **跨服务读只授视图，不授表。** 建 `v_post_for_analysis` 只暴露聚合所需的列（企业、岗位、月份、人数、帖标识），并带出所属标准岗位的 `is_ai_related`（三态，经 `job_title.std_position_id`）供 MET-03 分子判定——否则 analysis 有指标定义却读不到判定结果。日后 `job_post` 改列名，改视图即可，analysis 的 SQL 不动。**视图按「消费目的」划，不按「表」划**：抽取任务要读 JD 正文与待抽取状态，另建 `v_post_pending_extract`（只返 `skill_extract_state = '未抽取'` 的行，列只有 `id`/`jd_text`/`skill_extract_state`/`extract_retry_count`/`extract_next_retry_at`），**不为省一个视图就把正文与重试列挂到聚合视图上**——那等于给所有持有聚合视图 SELECT 的账号一并扩权到全量 JD 正文，而聚合根本不需要正文。**视图必须由 `ti_migrator` 创建并显式声明 `SQL SECURITY DEFINER`**——MySQL 的默认值虽是 DEFINER，但一旦被写成 `INVOKER`，`ti_analysis` 会因为没有底层表权限而直接报错，而那时最常见的"修复"就是给它授表权限，边界当场失守。
3. **ArchUnit 守编译期**（4.1 下文）：账号权限管运行时，模块引用管编译期，两层都要有——否则迟早出现"权限本该拒绝、但代码已经写成那样了"的局面。

**验证方式**：`SHOW GRANTS FOR 'ti_analysis'@'%'` 一条命令就能证明边界存在；谁放宽了权限，评审时一眼可见。

不分库的理由：8 GiB 单机跑 7 个 MySQL 实例不现实，首年 20 万帖也未到需要物理隔离的规模。将来要拆，按 3.2 的归属表把表分到不同 schema 即可，**表结构与实体归属都不变**——这正是先把归属划清的价值。

编译期的守护是 **ArchUnit 规则**：业务模块之间**零类引用**——`ti-X` 不得 import `ti-Y` 的任何类（不只是 Mapper 与 Entity），因此**也不存在跨模块共享的 DTO**（这是 2.6 不设 `api` 模块的直接后果），跨服务协作只走 HTTP 内部接口或 MQ 消息。违反即构建失败。口头约定在项目中期必然失守，构建失败不会。

### 4.2 核心表设计

表名与字段均映射 `spec.md` 附录 B 的业务字段，**不新造同义词**（`constitution.md` 统一语言原则）。仅列出物理实现要点（长度、类型、索引），业务约束见附录 B。

**术语 → 表名映射**

| spec 术语 | 表名 | 说明 |
| --- | --- | --- |
| 企业 | `ent_enterprise` | |
| 标准岗位 | `std_position` | |
| 企业职位 | `job_title` | 含待归一区 |
| 发布帖 | `job_post` | 最小采集单元，含快照版本 |
| 月度需求 | `mth_demand` | 统计与预测的基本单元 |
| 技能标签 | `skill_tag` | 自引用实现映射（BI-10 单向） |
| 课程 / 知识技能点 / 项目案例 | `course` / `knowledge_point` / `project_case` | 案例与技能点为多对多（D-30），关联表 `case_kp` |
| 导入任务 / 字段映射 | `imp_task` / `imp_field_map` | 支撑表，对应 SCN-01 |
| 质量问题台账 | `dq_issue` | 支撑表，SCN-02 |
| 调整建议 | `adj_suggestion` | 支撑表，SCN-07 |
| 年度报告 | `annual_report` | 支撑表，SCN-08 |
| 账号 / 角色 / 权限 | `sys_user` / `sys_role` / `sys_perm`（含两张关联表） | SCN-09 |
| 操作日志 | `sys_op_log` | SCN-09、NFR-10 |

**关键表要点**

| 表 | 主键 | 业务唯一键 | 关键约束 |
| --- | --- | --- | --- |
| `ent_enterprise` | `id` (BIGINT) | `name_norm`（归一化名称，不区分大小写与全半角） | `credit_code` 若非空则唯一；`city` + `province` 建联合索引供 MET-08 |
| `std_position` | `id` | `name_norm` | `category` 枚举三值（MET-06）；`is_ai_related` **三态 1/0/NULL**（MET-03、D-35） |
| `job_title` | `id` | —（不设业务唯一键，同一企业同名职位可多条） | `std_position_id` 为空即未归一（BI-04）；`raw_name` 原样存储不可改写 |
| `job_post` | `id` | `(source_channel, source_url)` 或 `(source_channel, external_no)` | `snapshot_version` 递增；`original_publish_time` ≤ `collect_time`；`headcount` 允许 NULL 表示未标注 |
| `mth_demand` | `id` | `(enterprise_id, std_position_id, stat_month)` | 唯一键即 BI-03；`headcount` 允许 NULL 表示不可计算；`valid_post_count ≥ 1` |
| `skill_tag` | `id` | `name_norm` | `tag_type` 二值（课程锚点 / 外部）；`mapped_to_id` 指课程标签，为空即未映射（BI-10） |
| `knowledge_point` | `id` | `(course_id, code)` | `code` 形如 `KP-GE-01` |

**发布帖与快照的实现方式：** 同一帖多次采集**不新增行**，而是更新同一行的内容字段并将 `snapshot_version + 1`。若需保留历史快照（审计追溯），另建 `job_post_history` 追加表，**统计只读主表**。这样 BI-02「一帖一快照、仅最新生效」在主表层面天然成立，不需要查询时再加版本过滤——少一个过滤条件就少一处出错可能。

### 4.3 索引与分区决策

| 表 | 索引 | 用途 |
| --- | --- | --- |
| `job_post` | `(stat_month)`、`(work_city, stat_month)`、`(skill_extract_state, extract_next_retry_at)`、`(job_title_id)`、`(original_publish_time)` | 趋势聚合、区域对比、待补抽队列、归一结果回溯、有效期判定 |
| `mth_demand` | `(stat_month)`、`(std_position_id, stat_month)`、`(enterprise_id, stat_month)` | 看板全部时间序列查询 |
| `job_title` | `(std_position_id)` 普通索引 | 待归一队列（`IS NULL` 走 range），以及岗位维度聚合 |
| `skill_tag` | `(tag_type)`、`(mapped_to_id)` | 未映射统计（REQ-21 紧缺） |

**为什么 `job_post` 上没有 `(stat_month, std_position_id)` 与 `(enterprise_id, stat_month)`：** 附录 B.4 的发布帖**没有**「标准岗位」「企业」两列，归属关系挂在 `job_title` 上。若为凑这两条索引而在 `job_post` 冗余 `std_position_id` / `enterprise_id`，归一改判时就要双写两处，漏一次就出现「帖子指向 A 岗位、职位指向 B 岗位」的对立状态，直接违反 BI-04 与 BI-11。因此岗位/企业维度索引落在 `job_title`，月度序列索引落在 `job_post(stat_month)`，两者在 SQL 里 join 一次即可。这是有意取舍，不是遗漏（db-design DB-DV-02）。

**分区：不分区。** 原文与 NFR-08 的口径是 100 万帖、年增 20 万、保留 5 年，5 年约 200 万行——单表在 InnoDB 下完全撑得住，分区的收益只是把「过期归档」从一条 DELETE 变成一次分区操作。而代价是硬的：MySQL 8.0 要求**分区表的每条唯一键都包含分区列，且分区表不支持外键**。`job_post` 的 `(source_channel, source_url)` 唯一键正是 REQ-03「重复导入不产生重复数据」与 BI-02 的物理保障（P0），一旦为分区让步，去重只能退到应用层「先查后插」，并发导入就存在重复帖窗口，且事后只能靠巡检补救。**归档便利 vs 去重正确性，取后者。**

归档改用「逻辑删除 + 分批物理清理」：过期帖先置删除标记并从统计中排除，再由 `ti_migrator` 账号按年、按批（每批 ≤1 万行）物理删除，不用单条大事务（db-design §10）。

> 该结论与本文档早期版本（及 `tasks.md` 1.3.1 原文）的「年度 RANGE 分区」不同，属对 MySQL 事实的修正，登记为偏差 DB-DV-01。**其余表一律不分区**，量级不足以支撑分区带来的复杂度。若日后确实需要分区，须先放弃该唯一约束或改为「归档表分区」，属结构性变更，走 spec 第 14 章流程。

**唯一键的物理载体：** 长 URL 会超过 InnoDB 索引 3072 字节上限，`job_post` 的唯一键物理上建在 `(source_channel, url_hash)` 与 `(source_channel, external_no)` 上，`url_hash` 为 `BINARY(32)`（SHA-256），由应用层在写入前计算。业务口径仍是 4.2 的 `(source_channel, source_url)`，哈希只是它的索引载体。

### 4.4 派生值的计算路径

DC-08 规定同比、环比、PP、热度分、质量分**不落库**。落地方式：

1. 所有派生指标由 `analysis` 服务在查询时计算，SQL 只负责取「本期／同期／上期」三个基础聚合值。
2. 计算函数集中在 `analysis` 的 `MetricCalculator`，**一个指标一个方法**，方法名与 MET 编号对应（如 `calcHeadcountYoy`）。这是 BI-11 的执行保障：口径只写一次。
3. 结果按「指标 + 筛选条件指纹」缓存进 Redis，TTL 10 分钟；导入任务完成后按指纹前缀主动失效。
4. 分母为 0 或数据不足时，**返回「不可计算」并附原因码**，不返回 0、不返回 null（BI-12、失败显式原则）。

**「不落库」的界线：指标值不落，中间聚合实体必须落。** DC-08 约束的是**指标值**（同比、环比、PP、热度分、质量分五类），不含 spec B.5 的「月度需求」。后者有唯一键 `（企业, 标准岗位, 统计月份）`、受 BI-03/BI-04 约束、要按有效期过滤，是**可被其他计算引用的事实**，不是指标值。

| 类别 | 例子 | 落库 | 归属服务 |
| --- | --- | --- | --- |
| 原始事实 | 发布帖、导入任务 | 是 | collection |
| 归一结果 | 企业、标准岗位、职位、标签映射 | 是 | governance |
| **中间聚合实体** | **月度需求（B.5）** | **是** | **analysis** |
| 指标值 | 同比、环比、PP、热度分、质量分 | **否**（Redis 缓存 ≤10 分钟） | analysis |
| 分析结果 | 预测、紧缺统计、关联分析 | 是（含模型版本与数据范围） | analysis |

判据只有一句：**会被别的计算或别的实体引用的，必须落库；只给人看的，不落库。**

**月度需求的物化时机——按「最小可运行」定的临时选型。** 一期采用**每日 02:00 全量重算 + 手动触发端点**。选它的理由是实现量最小：一条 XXL-Job 加一个端点，不引入「受影响月份」队列这类额外机制，也不需要维护脏标记。代价是看板最多滞后一个调度周期，故**手动触发端点是必需项而非可选**——否则联调时"数据已导入但看板为空"会反复被误判为缺陷。

**重算的输入是视图，不是 HTTP。** `analysis` 通过 `v_post_for_analysis` 直接在本库聚合（4.1 的 R1 落地方式），一条 `INSERT … SELECT … GROUP BY` 完成一个月份的物化，不把帖子拉到应用内存。这也是选账号权限方案而非接口拉取方案的直接收益：同样是"守 R1"，一个是一次 SQL，一个是四十万行序列化。

**这是临时选型，不是终态。** 若后续出现「导入完成即须在看板反映」的硬要求，改为增量重算（只重算本次导入涉及的企业×岗位×月份），**B.5 表结构不变、查询接口不变**，只替换 Job 内部实现与触发方式。风险登记见 TR-07。

### 4.5 数据库版本化（原文未涉及，本方案补齐）

原文给了表结构与字段口径，但没说**表怎么建、结构怎么演进**。这条不补，必然出现「开发机手工 ALTER、测试机没有、生产对不上」，而 spec 第 14 章的变更控制要求「先改文档再改实现」——没有版本化脚本，这句话无法执行。

| 项 | 决策 | 理由 |
| --- | --- | --- |
| 迁移工具 | **Flyway** | Spring Boot 原生集成；迁移脚本是纯 SQL，评审可直读、可 diff。Liquibase 的 XML/YAML 变更集对「结构评审」不友好。迁移与启动绑定——漏跑会启动失败，而不是静默少一列 |
| 脚本位置 | `db/migration/V{版本}__{描述}.sql` | 与 spec 第 14 章版本号对齐：改结构的 CR 必须同时产出迁移脚本 |
| 基线 | `V1__init_schema.sql` 一次建全附录 B 的 **9 个实体表**与支撑表（B.1~B.7，B.7 含课程、知识技能点、项目案例） | 全新库从 V1 起，不做历史兼容 |
| 账号与视图 | `V2__grants_and_views.sql`：建 `ti_migrator` 与 7 个运行账号，授各表 DML、建跨服务只读视图（4.1）。**授权集中在此，不散落在部署脚本里** | R1 落到数据库层才能 `SHOW GRANTS` 验证；权限变更也走迁移，有据可查 |
| 禁止项 | 应用启动时 `ddl-auto=update` | Hibernate 自动改表在生产是事故源：只加不删、类型变更不可控、且不留迁移记录 |

四条硬约束：

1. `spring.jpa.hibernate.ddl-auto` 一律 `validate`——Hibernate 只校验、不改表。
2. 迁移脚本**只前进不修改**：已发布的 `V*.sql` 不得编辑，改错只能追加新版本。
3. 种子数据（角色、字典、MET 参数默认值）用 `R__` 可重复脚本，幂等执行。
4. **迁移执行者唯一：只有 `ti-collection` 执行迁移**，其余六个服务 `spring.flyway.enabled=false`。7 个服务同时启动会争 `flyway_schema_history` 的行锁，表现是启动随机超时、偶发 `FlywayException`，且难以复现。指定单点后其余服务只做 `validate`——**这不会削弱保护**：「漏跑迁移」仍会在启动时被 Hibernate 的列校验拦住，只是报错从 Flyway 变成 `SchemaManagementException`。启动顺序由 compose 的 `depends_on: condition: service_healthy` 保证，collection 排在最前。

---

## 5. 关键流程设计

### 5.1 数据导入（SCN-01）

导入是本系统唯一的入口，也是最容易出错的地方。原文与原型都把它做成「分步任务」，本方案用**状态机 + 异步任务**实现。

```
上传文件
  → [格式解析]  结构/格式不符 → 整批拒绝，逐行给出错误说明，不产生半截数据
  → [字段映射]  人工确认（可改映射）
  → [逐行校验]  某行不合规则 → 该行拒收并记原因，其余行继续（不整批退）
  → [逐行入库]  批量事务提交，逐行结果落 imp_row_result
  → [归一]      异步，进入待归一区
  → [抽取]      异步，未抽取队列
  → 完成
```

**关键设计点：**

| 点 | 做法 | 对应约束 |
| --- | --- | --- |
| **行级受理（不是整批原子性）** | **逐行校验、逐行受理**：某行不合规则（缺原始出处、必填缺失、日期越界）→ **该行拒收**并在逐行结果中写明行号/字段/原因，**其余行正常入库**。AC-02 的「3 行拒收、17 行入库」就是这个语义 | AC-01、AC-02、REQ-02 |
| 格式级整批拒绝 | **只有结构/格式错误才整批拒绝**：模板列缺失、列名不符、文件损坏、解析不出表头——此时没有可信的行边界，逐行受理无从谈起。整批拒绝须给出逐行错误说明，且不产生半截数据 | SCN-01 异常场景「模板格式不符」 |
| 逐行结果留痕 | 每批次逐行落 `imp_row_result`（行号、状态、错误字段、错误原因），前端可导出失败清单供重传。**失败原因写库而非只回显**，否则页面一关就查不到 | AC-01、AC-09、REQ-02 |
| 来源必填 | 入库前校验来源渠道、采集时间、原始链接/外部记录号三者齐全，缺一即拒收 | BI-01、DC-01 |
| 重复导入 | 以 `(source_channel, source_url)` 判重；命中则更新已有行并递增快照版本 | BI-02、REQ-03 |
| 异步 | 上传即返回 `taskId`，前端轮询任务进度。**不设「小批量同步完成」分支**——NFR-07 允许 1 万条耗时 5 分钟，而同步 HTTP 挂在网关上必然超时（默认 60s），届时前端只看到一个 504，任务其实还在跑，反而比异步更难排查 | NFR-07「1 万条导入 ≤5 分钟」 |
| 批量写 | JDBC batch，每批 500 行一个事务。**事务级失败不升级为整批失败**：某批提交失败（如并发导入撞唯一键）时，该批降级为逐行重试，仍只拒收冲突行——「行级受理」在持久层也要成立，否则前面按行判完，最后一步却整体回滚 | 性能、AC-02 |

> **为什么不能整批原子。** 整批原子看起来更「安全」，但 AC-02 要求缺出处的 3 行被拒、其余 17 行入库——两者不可能同时成立。真正要防的风险不是「部分入库」，而是「部分**静默**入库」：所以拒收行必须逐行可见、可导出、可追溯（`imp_row_result`），而不是靠回滚来保证「要么全有要么全无」。这条与 `db-design.md` §12.2 的 DB-CF-04 一致，属对本文档早期措辞的修正（原写「任一行不合规则整批拒绝」）。

### 5.2 归一（SCN-01 / SCN-02）

```
新职位入库 → 规则匹配（精确名 / 别名 / 关键词）→ 命中则给出建议
                                              → 未命中进「待归一区」
待归一区 → 数据分析员确认或改选 → 写回 std_position_id + 归一方式 + 操作人 + 时间
```

**设计约束：**

- 归一结果**只能由 governance 服务写入**，其他服务只读。
- 未归一的职位**不生成月度需求**（BI-04、DC-04），因此看板的岗位排行天然不含未归一数据，不需要额外过滤。
- 归一是人工动作，系统只给建议（D-11）。建议的来源可以是规则匹配，也可以是向量相似度（DV-03），但**建议必须可解释**：界面要显示「因为匹配到别名『Java 开发』」。

**标签映射的候选集构造（REQ-15、AC-54/55，2026-11-26 裁决）：**

课程标签规模上千（NFR-08 上限 2000），整表送模型既超长又降低准确率。外部标签 → 候选集按三级顺序构造，**前一级命中就停**：

| 级 | 方法 | 触发条件 | 规则 |
| --- | --- | --- | --- |
| 1 | 归一后精确匹配 | 始终先跑 | `name_norm` 相等 → 直接给唯一候选，**不调用模型**（省调用且零歧义） |
| 2 | 字面相似度 | 1 未命中 | 归一后做「包含 / 前缀 / 编辑距离」评分：词长 ≤4 用编辑距离 ≤1，词长 ≥5 用 ≤3；同分按维度一致优先；取 Top 50 送模型 |
| 3 | 向量余弦 | 2 的候选 < 3 且 `postCount` 在 Top 500 | 只对高频外部标签计算，用 `DV-03` 的应用层余弦；仍取 Top 50 |

**为什么先字面后向量：** 字面结果可解释（能回答「为什么推荐它」），也不需为 2000 条标签建索引；向量只在前两级召回不足时兜底。若实测人工改选率 > 30%，再扩大向量范围——这是一个可观测的换挡判据，不是凭感觉。

> 编辑距离阈值必须按词长分级：`Java` 与 `JavaScript` 距离为 6，但 `Java` 与 `Jvaa` 距离仅 1；固定阈值会让短词互相误配，直接污染紧缺统计。

### 5.3 AI 抽取失败降级（BI-09，最容易做错的一条）

spec 明确：AI 不可用时**数据照常入库、标记「未抽取」、恢复后补抽**，且「未抽取」必须可识别、可统计，**不得以空值伪装成「无技能」**。

实现方式：

| 环节 | 做法 |
| --- | --- |
| 写入 | 抽取失败时 `skill_extract_state = 未抽取`，**不写空标签、不写 null** |
| 首抽触发 | analysis 的 `ExtractJob`（XXL-Job）定时扫 `v_post_pending_extract`，谓词 `skill_extract_state = '未抽取' AND extract_retry_count = 0`，单次取 **≤100 条**。100 是**扫描上限**，不是模型调用批次——送模型仍按字符数切批（下文第 2 条），否则 100 条超长 JD 照样能撑爆上下文 |
| 队列 | **不另建队列表**。重试状态就在 `job_post.extract_retry_count` / `extract_next_retry_at` 两列上，由 `ix_post_extract` 支撑；analysis 只经视图读这两列，写入走 E-02 回写接口（它对 `job_post` 无任何写权限，见 4.1 规则 1） |
| 补抽 | `ExtractRetryJob` 扫同一视图的 `extract_retry_count BETWEEN 1 AND 4 AND extract_next_retry_at <= NOW()`，指数退避（1min / 5min / 30min / 2h）；第 5 次失败后置 `extract_next_retry_at = NULL` 转「人工介入」（`CK-19` 已把上限定在 5） |
| 统计 | MET-02 等技能类指标**必须能区分**「已抽取」与「未抽取」，并在界面提示未抽取占比 |
| 三态区分 | 已抽取 / 未抽取 / 无可抽取内容 三态不可合并（B.8 枚举）——JD 过短确实没有技术词，与「服务挂了」是两件事 |

> **首抽与补抽覆盖不相交的行集**：首抽取 `retry_count = 0`，补抽取 `retry_count ≥ 1`。这条不是洁癖——两个 Job 若谓词重叠，同一条帖子会被两条链路同时喂给模型，而两边的退避策略不同（首抽不退避、补抽退避），结果是谁最后写谁赢。
>
> **前置条件：本期各服务单实例部署，XXL-Job 路由策略固定 `FIRST`，Job 内串行处理。** 多实例部署前必须先加领取机制（`UPDATE … LIMIT 1` 抢占或分布式锁），否则同一批帖会被两个实例各抽一遍——**重复抽取不脏数据**（标签按 `post_id` 覆盖写，见 6.1），但白烧一倍 token，且两边同时回写会让重试计数互相覆盖。

> 这条如果实现成「失败就留空」，所有技能类指标会系统性偏低，而且**没有任何地方看得出偏低**。所以它不是容错细节，是不变量的落地。

**调用形态与提示词模板见 `ai-prompts.md`**（T-01~T-06）。与本节直接相关的四条口径：

1. **抽取与标准化分两步。** T-01 只产「原文词」（保留 `SpringBoot2.x` 的原样），T-02 才做「外部标签 → 课程标签」的建议映射。合并会让模型既抽取又判断，错误无法归因，且 `map_suggested_id` / `mapped_to_id` 两列语义会混。
2. **按字符数切批，不按固定条数。** `jd_text` 长度差异可达百倍，固定条数会让单批 token 数在 3k~40k 之间浮动。
3. **解析失败（非法 JSON、id 对不上、字段类型不符）归「未抽取」并进同一退避队列**，不新增第四态。**已裁决（2026-11-26）：不与「服务不可用」区分**，理由是改 B.8 枚举的代价大于排障便利。落地要求：每次失败必须记日志，字段至少含 `traceId`、`batchId`、`postId`、失败类型（超时/HTTP 错误/JSON 非法/字段不符）、原始响应前 500 字符；验收被问「怎么证明是模型问题」时用日志 + `traceId` 回答，而不是靠库里多一个状态。
4. **判定类任务输出三态，不落 0 兜底。** T-03 按**标准岗位**判定（输入取该岗位下代表 JD 的聚合结果），结果写 `std_position.is_ai_related`：1=是 / 0=否 / NULL=未判定。调用失败、置信度不足、人工未复核一律留 NULL，**不得写 0**；MET-03 分子只数 1，NULL 在返回中单列「未判定」，占比无法计算时按 BI-12 显式返回「不可计算」，不输出 0%（D-35、DC-07）。

### 5.4 看板指标查询（SCN-03、MET-01~10）

```
请求（指标 + 筛选条件）
  → Redis 查缓存（指纹 = 指标编号 + 筛选条件哈希）
  → 未命中：MySQL 取基础聚合（本期/同期/上期）
  → MetricCalculator 计算派生值
  → 返回 { value, delta, deltaType(同比/环比/PP), calculatorVersion }
  → 回写缓存
```

**必须做的三件事：**

1. **每个指标返回 `calculatorVersion`**，界面在关键指标上展示口径版本（或至少可查）。这解决「同一数字不同人算出不同值」的争议。
2. **不可计算要显式**：分母为 0、清单缺失（MET-05 目标企业清单）、有效期未定义（BI-06）时，返回 `{ value: null, reason: "..." }`，界面显示「不可计算」+原因，**不得显示 0**（BI-12）。
3. **计数单位写在接口字段里**（posts / positions / demands），因为 MET-06 与 MET-01 的数值必然不同，界面要能解释差异（spec 讨论过这一点）。

### 5.5 报告生成（SCN-08）

| 点 | 做法 |
| --- | --- |
| 异步 | 生成走 RocketMQ，前端轮询或站内通知；年度报告是长篇文档，生成耗时为分钟级，不可能同步返回 |
| 数据快照 | 生成时锁定数据范围（起止月份、口径版本），并把快照信息写入报告元数据。后续数据修正**不改已生成报告** |
| 格式 | Word（docx 模板渲染）、PDF（由 docx 或 HTML 转换）、Excel（明细数据）；三格式内容同源，避免三套逻辑 |
| 归档 | 生成即入 `annual_report`，一年一份（D-17），重复生成覆盖同版本而非新增并列记录 |

---

## 6. 接口契约

### 6.1 通用约定

| 项 | 约定 |
| --- | --- |
| 风格 | RESTful，路径 `/api/v1/{domain}/{resource}`，domain 取服务名（collection / governance / analysis / resource / report / system） |
| 鉴权 | `Authorization: Bearer <JWT>`；由 gateway 统一校验，服务内不重复验签（但**服务内仍要校验数据范围**） |
| 响应体 | `{ "code": 0, "message": "ok", "data": {...}, "traceId": "..." }`；`code != 0` 即失败 |
| 分页 | 入参 `page`（从 1 起）、`size`（默认 20，上限 200）；出参 `{ list, total, page, size }` |
| 时间 | 统一东八区，ISO-8601（`2026-11-23T10:30:00+08:00`）；统计月份格式 `YYYY-MM` |
| 错误码 | `0` 成功；`4xxxx` 业务错误（`40001` 参数、`40401` 不存在、`40901` 状态冲突、`40301` 无权限）；`5xxxx` 系统错误 |
| 幂等 | 所有写接口接受 `Idempotency-Key` 头；导入、生成报告类接口必须支持 |
| 禁止 | 不返回裸数组；不在 `data` 里混入 `code`；不用 HTTP 200 包业务失败 |

### 6.2 关键接口清单（按场景）

只给**路由骨架与核心字段**，字段级 schema 以 OpenAPI 为准。场景编号写在「功能描述」前缀里，便于与 SCN 对齐；异常列给「HTTP 状态 / 业务码」，业务码体系见 6.1。

| 接口路径 (URL) | Method | 功能描述 | 核心 Request | 核心 Response | 异常状态码 |
| --- | --- | --- | --- | --- | --- |
| `/api/v1/collection/import-tasks` | POST | [SCN-01] 创建导入任务（异步，立即返回） | `file`、`sourceChannel`、`collectedAt` | `{taskId, status}` | `400/40001` 模板结构/格式错误（整批拒绝，附 `errors[]`）；`403/40301` |
| `/api/v1/collection/import-tasks/{id}` | GET | [SCN-01] 查任务状态与进度 | — | `{status, total, success, failed, progress}` | `404/40401` |
| `/api/v1/collection/import-tasks/{id}/field-map` | PUT | [SCN-01] 提交字段映射（人工确认项） | `mappings[{sourceColumn, targetField}]` | `{status}` | `400/40001`、`404/40401`、`409/40901` |
| `/api/v1/collection/import-tasks/{id}/rows` | GET | [SCN-01] 逐行结果（失败清单可导出） | `page`、`size`、`status`（可选） | `{list[{rowNo, status, errorField, reason}], total}` | `404/40401` |
| `/api/v1/collection/posts` | POST | [SCN-01] 手工补录单条 | `sourceChannel`、`collectedAt`、`originUrl`、`title`、`jdText` | `{postId, snapshotVersion}` | `400/40001`（缺原始出处）；`403/40301` |
| `/api/v1/governance/job-titles/pending` | GET | [SCN-01] 待归一队列 | `page`、`size`、`keyword` | `{list[{id, rawName, suggestions[]}], total}` | `403/40301` |
| `/api/v1/governance/job-titles/{id}/normalize` | POST | [SCN-01] 确认归一（写操作人与时间） | `{stdPositionId, note}` | `{normalizedAt}` | `404/40401`、`409/40901` 状态冲突 |
| `/api/v1/governance/dq-issues` | GET | [SCN-02] 质量问题台账 | `status`、`issueType`、`page` | `{list, total}` | `403/40301` |
| `/api/v1/governance/dq-issues/{id}/handle` | POST | [SCN-02] 处理并留痕 | `{action, remark}` | `{}` | `404/40401`、`409/40901` |
| `/api/v1/governance/posts/{id}/trace` | GET | [SCN-02] 逐条溯源 | — | `{source, snapshots[], fixes[]}` | `404/40401` |
| `/api/v1/analysis/metrics/{metricCode}` | GET | [SCN-03] 单项指标（MET-01~10） | `region`、`positionId`、`from`、`to` | `{value, delta, deltaType, reason, calculatorVersion}` | `400/40001`、`404/40401` 指标编码不存在 |
| `/api/v1/analysis/metrics/batch` | GET | [SCN-03] 看板首屏批量取（一次请求取 10 项） | `metricCodes`（逗号分隔）、`region`、`from`、`to` | `{metricCode: MetricValue}` | `400/40001` |
| `/api/v1/analysis/trends` | GET | [SCN-03] 趋势序列 | `metricCode`、`granularity`、`from`、`to` | `{points[{period, value}]}` | `400/40001` |
| `/api/v1/analysis/metric-catalog` | GET | [SCN-03] 口径目录（审计与前端展示） | — | `[{metricCode, version, params, isConfirmed}]` | — |
| `/api/v1/analysis/extract/retry` | POST | [SCN-04] 批量补抽未抽取数据 | `{postIds[]}` | `{queued}` | `400/40001` |
| `/api/v1/governance/tags/unmapped` | GET | [SCN-04] 未映射外部标签（紧缺口径输入） | `page` | `{list, total}` | `403/40301` |
| `/api/v1/governance/tags/{id}/map` | POST | [SCN-04] 确认映射（人工优先于系统建议） | `{targetTagId}` | `{}` | `409/40901` 已映射 |
| `/api/v1/analysis/skills/{tagId}/cooccurrence` | GET | [SCN-04] 单技能 Top N 同现（D-31） | `topN`、`dimension` | `{items[{tagId, count, support}]}` | `404/40401` |
| `/api/v1/collection/posts/skill-extract-status` | PUT | [SCN-04] **内部**：批量回写抽取状态 | `{items[{postId, state, retryCount, nextRetryAt}]}` ≤500 条 | `{updated}` | `403/40301`（非服务间令牌） |
| `/api/v1/analysis/forecast-jobs` | POST | [SCN-05] 发起预测（异步） | `{scope, horizon}` | `{batchId, status}` | `400/40001` |
| `/api/v1/analysis/forecast-jobs/{id}` | GET | [SCN-05] 取预测结果与所用数据范围 | — | `{status, scope, results[]}` | `404/40401` |
| `/api/v1/analysis/model-versions` | POST | [SCN-05] 登记模型版本与调整理由（人工优化留痕，D-34） | `{modelCode, version, reason}` | `{modelVersionId}` | `409/40901` 版本重复 |
| `/api/v1/resource/courses` | GET / POST | [SCN-06] 课程列表 / 新建课程 | `page`；`{code, name, ...}` | `{list, total}`；`{courseId}` | `400/40001` |
| `/api/v1/resource/courses/{id}` | PUT | [SCN-06] 修改课程 | 课程字段 | `{}` | `404/40401` |
| `/api/v1/resource/knowledge-points` | GET / POST / PUT | [SCN-06] 知识技能点（含与标签关联） | `courseId`；`{code, name, tagIds[]}` | `{list}`；`{kpId}` | `400/40001`、`404/40401` |
| `/api/v1/resource/project-cases` | GET / POST / PUT | [SCN-06] 项目案例（与知识点多对多，D-30） | `{name, kpIds[], resources[]}` | `{list}`；`{caseId}` | `400/40001`、`404/40401` |
| `/api/v1/resource/coverage` | GET | [SCN-06] 知识技能点覆盖率（D-32） | `courseId` | `{covered, total, rate, reason}` | `400/40001` |
| `/api/v1/resource/suggestions` | GET / POST | [SCN-07] 调整建议（含依据与配套案例清单） | `year`、`status`；`{content, basis, caseIds[]}` | `{list}`；`{suggestionId}` | `400/40001` |
| `/api/v1/resource/suggestions/{id}/review` | POST | [SCN-07] 审批（通过 / 驳回，须填理由） | `{decision, reason}` | `{}` | `409/40901` 状态冲突 |
| `/api/v1/report/generate` | POST | [SCN-08] 生成年度报告（异步，三格式） | `{reportYear, formats[]}` | `{reportId, status}` | `400/40001`、`409/40901` 已锁版 |
| `/api/v1/report/{id}` | GET | [SCN-08] 报告元数据与数据范围快照 | — | `{meta, snapshot}` | `404/40401` |
| `/api/v1/report/{id}/download` | GET | [SCN-08] 下载（pdf / docx / xlsx） | `format` | 文件流 | `404/40401` |
| `/api/v1/system/users` | GET / POST | [SCN-09] 账号列表 / 新建账号 | `page`；`{username, roles[]}` | `{list}`；`{userId}` | `403/40301`、`409/40901` |
| `/api/v1/system/roles/{id}/perms` | PUT | [SCN-09] 角色权限点维护 | `{permIds[]}` | `{}` | `403/40301` |
| `/api/v1/system/perm-requests` | POST | [SCN-09] 授权申请（系统管理员提交） | `{userId, permIds[], reason}` | `{requestId}` | `403/40301` |
| `/api/v1/system/perm-requests/{id}/approve` | POST | [SCN-09] 二级审批（安全管理员） | `{decision}` | `{}` | `403/40301`、`409/40901` |
| `/api/v1/system/op-logs` | GET | [SCN-09] 审计查询（仅审计员，只读） | `userId`、`bizType`、`from`、`to` | `{list, total}` | `403/40301` |
| `/api/v1/system/params` | GET / PUT | [SCN-09] 参数与确认状态 | `keys`；`{key, value}` | `{list[{key, value, isConfirmed}]}` | `403/40301` |

**为什么「逐行结果」单独给一个接口。** AC-01/AC-02 的验收对象**就是逐行结果本身**（哪 3 行被拒、为什么），把它藏在任务详情的聚合字段里，前端只能展示「成功 17 失败 3」而无法解释。单独开 `/rows` 也让「失败清单导出」有明确的数据源。

**关于回写接口（E-02 的裁决）。** spec B.4 把「技能抽取状态」定为发布帖字段，抽取逻辑在 analysis，而 3.3 R1 禁止 analysis **写** collection 的表——读可以经视图（4.1），写不行。三条同时成立时，唯一不破坏任何一条的做法是：**字段留在拥有方，由 analysis 调接口回写**。

四个设计要点：

1. **批量而非逐条。** 一万条导入按 100 条一批抽取、500 条一批回写，全程约 20 次调用。逐条回写是 1 万次 HTTP，在 NFR-07 的 5 分钟预算里占比过高。
2. **幂等。** 语义是「把这批帖子的状态置为 X」，不是增量更新，重试无副作用。状态只从「未抽取」流向「已抽取 / 无可抽取内容」，同值覆盖合法。**重试簿记同样置值、不累加**：报文里的 `retryCount` / `nextRetryAt` 是绝对值，服务端直接覆盖。若做成自增，重放一次就多加一次，`CK-19` 的「5 次」会被重试本身吃掉——置值要求调用方先读视图里的当前值再加一，这一步在 `ExtractRetryService` 里做，服务端不猜。
3. **不对前端开放。** 开放后等于给了绕过抽取流程直接改状态的入口。鉴权走服务间令牌，网关侧不路由该路径。
4. **调用方在 `infra/client/` 做协议翻译，切批与重试留在应用层。** analysis 侧不把 `@FeignClient` 注入业务代码：`domain/port/SkillExtractStateWriter` 表达「把一批帖子的抽取状态置为 X」，`infra/client/FeignSkillExtractStateWriter` 用 `@FeignClient(name = "ti-collection")` + `client/dto/` 的最小报文模型实现，路径、HTTP 方法与报文 `{items[{postId, state, retryCount, nextRetryAt}]}` **逐字对齐** 6.2 表的 `PUT /api/v1/collection/posts/skill-extract-status`（S-06：报文模型就地定义，不复用 collection 的 `interfaces/dto`）。切批（500）、幂等重放、失败只重试单批由 `application` 的 `ExtractWriteBackService` 负责——**协议翻译错在联调期才暴露，切批与重试错在单测里就该暴露**，混在一起就只能等联调。报文的四个字段各有归属：`postId` 定位行、`state` 是事实、`retryCount` / `nextRetryAt` 是**调用方算出的调度建议**（失败类型只有 analysis 知道：5xx 与解析失败都进同一退避，但次数要由它数）。`extract_at` **不进报文**——那是「什么时候完成的」这一行事实，由服务端在收到 `state` 时置 `NOW(3)`，不信任调用方时钟。

**为什么不用消息回写。** 它更贴合 R3 的异步原则，但开发环境不启 RocketMQ（DV-07），`SpringEventPublisher` 出不了进程（C2 是 6 个独立 JVM），会造成开发期与验收期两套行为——正是 TR-06 警告的情形。同步批量 HTTP 在两种形态下行为一致。**若将来常驻 MQ，可平滑改为事件回写：接口保留、调用点删掉即可，不构成返工。**

### 6.3 前端架构与页面划分

**分层与职责**：`views/`（页面，只做布局与交互）→ `components/`（可复用展示件）→ `composables/`（取数与状态编排）→ `api/`（每域一个 `*.ts`，与 6.2 的接口一一对应）→ `stores/`（跨页共享态）。**页面不直接 `axios`**，统一走 `api/` 封装的 `request`。

**目录落点**（`frontend/` 的内部结构，与 2.6 的一级目录对应）

```text
frontend/
├── index.html
├── package.json / vite.config.ts / vitest.config.ts / tsconfig.json
├── .env.development / .env.production   # VITE_API_BASE_URL 与 Nginx location /api 同源（6.4）
└── src/
    ├── main.ts、App.vue
    ├── router/index.ts       # 19 条路由，以本小节表格为准（与 tasks.md 1.5.4 的「19 条路由占位」一致）
    ├── layouts/              # 侧边栏 + 顶栏；菜单按权限点渲染，仅控制可见性，不作安全边界（7.1）
    ├── views/                # 页面：只做布局与交互，不写取数逻辑
    ├── components/           # 可复用展示件：图表、筛选器、状态标签、空态
    ├── composables/          # useAsync（三态与请求取消在此统一）；分页归 DataTable，筛选态归 useFilterStore
    ├── api/                  # 每域一个 *.ts，与 6.2 一一对应
    ├── stores/               # Pinia：auth、metric、import、normalize、issue、tag、forecast、course、suggestion、report
    ├── types/                # 由后端 OpenAPI 生成或逐字段核对（6.4）
    └── styles/               # 变量、Element Plus 主题覆盖
```

**两条与后端同构的规则**：① `views/` 不越过 `composables/`+`api/` 直接取数，也不直接引用 `types/` 里的 DTO 做双向绑定（6.5 的禁止项）；② `stores/` 只放跨页共享态，页面内状态留在组件——否则看板、导入、归一三页的筛选条件会互相串味。

| 页面 | 路由 | 视图（`views/`） | 主要 Store / Composable | 关键状态与交互 |
| --- | --- | --- | --- | --- |
| 登录 | `/login` | `LoginView.vue` | `useAuthStore` | 令牌过期自动跳登录；失败给出具体原因而非「登录失败」 |
| 数据看板 | `/dashboard` | `DashboardView.vue` | `useMetricStore` + `useFilterStore` | 首屏一次 `metrics/batch`；筛选项进 URL，可分享；无数据显示「无符合条件数据」而非 0（AC-17） |
| 数据导入 | `/import`（结果页子路由 `/import/:taskId/rows`，同视图渲染） | `ImportView.vue` | `useImportStore` | 上传→映射确认→进度轮询（3s，可取消）；完成后展示逐行统计与「查看失败清单」；按状态筛选、导出 CSV，错误字段与原因分列（AC-01/AC-02） |
| 查询分析 | `/analysis/query` | `AnalysisView.vue` | `useFilterStore` + `api/query.ts` | 五维组合查询；汇总表与分布图共用一次请求；省→市下钻，合计不一致时显式告警 |
| 技能分析 | `/analysis/skills` | `SkillAnalysisView.vue` | `useFilterStore` + `api/skills.ts` | 热度榜 + 趋势 + 单技能 Top N 同现（共现次数/支持度，D-31）；**不显示紧缺指数**（D-23） |
| 紧缺 | `/analysis/shortage` | `ShortageView.vue` | `useFilterStore` + `api/skills.ts` | 课程覆盖缺口口径（D-32）+ 下钻到技能与原文；**无「紧缺指数」列、无状态分级**（D-23） |
| 预测 | `/analysis/forecast` | `ForecastView.vue` | `useForecastStore` | 提交后轮询；展示所用数据范围与模型版本（D-34） |
| 待归一区 | `/governance/normalize` | `NormalizeView.vue` | `useNormalizeStore` | 建议排序 + 命中依据展示（D-11）；批量确认；键盘可达 |
| 质量台账 | `/governance/issues` | `GovernanceView.vue` | `useIssueStore` | 质量评分卡 + 问题台账；待处理优先，处理后仍可溯源（AC-12） |
| 标签映射 | `/governance/tags` | `TagMappingView.vue` | `useTagStore` | 未映射数量作为待办角标（R-08）；改选率由 `map_suggested_id` 与 `map_confirmed_*` 差异统计 |
| 课程与知识点 | `/resource/courses` | `CourseView.vue` | `useCourseStore` | 左侧课程树 / 右侧知识点与标签；未关联标签单独标出 |
| 项目案例 | `/resource/cases`（覆盖率为页内 Tab，不单开路由） | `ProjectCaseView.vue` | `useCourseStore` | 与知识点多对多维护（D-30）；覆盖率 Tab 显示分子/分母/未关联标签数（D-32） |
| 调整建议 | `/resource/suggestions` | `SuggestionView.vue` | `useSuggestionStore` | 草稿→提交→审批；驳回须填理由；年度 ≥4 条校验 |
| 年度报告 | `/reports` | `ReportView.vue` | `useReportStore` | 生成中/成功/失败三态；三格式分别下载；归档标注当时的指标口径版本 |
| 账号与角色 | `/system/users` | `UserRoleView.vue` | `useAuthStore` + `api/system.ts` | 账号与角色维护；冲突授权即时提示违反的约束（BI-07） |
| 授权审批 | `/system/approvals` | `ApprovalView.vue` | `useAuthStore` + `api/system.ts` | 申请与生效分离，二级审批；驳回须填理由；申请态不生效 |
| 参数与字典 | `/system/params` | `ParamView.vue` | `useDictStore` + `api/system.ts` | 参数显示 `isConfirmed`；**未确认项不得作为验收依据**（11.4） |
| 审计日志 | `/system/audit-logs` | `AuditLogView.vue` | `api/system.ts` | 界面无编辑/删除入口；查询与导出本身即为审计对象（REQ-36） |
| 个人信息 | `/profile` | `ProfileView.vue` | `useAuthStore` | 本人改密（7.4）；**不在 `/system/*` 下**——六角色均可达，菜单可见性 ≠ 安全边界（7.1） |

**19 个视图 = 19 条路由，本表与 `tasks.md` 的 19 个 `views/*.vue`、1.5.4 的「19 条路由占位」一一对应**（原 14 条与 19 个视图的差异即 P-01，已于 2026-11-26 闭合：补 3 页、拆 1 行、合 2 行）。四处判断需要说明：

1. **`/system/*` 拆成 5 行，不再用通配。** 通配写法掩盖了 5 页的权限面差异——账号角色是系统管理员、授权审批是安全管理员、审计日志是审计员、参数是系统管理员、个人信息是**全部六角色**。写在一行里，评审无法核对「谁该看到哪一页」，也容易把 `/profile` 误当作管理端页面。五页的菜单与按钮一律由权限点控制**可见性**，但**不作为安全边界**——真正的边界在网关与服务端（7.1）。
2. **「逐行结果」保留路由、不另立视图。** AC-01/AC-02 的验收对象就是这一屏，因此它必须有**独立可分享的 URL**（`/import/:taskId/rows`）；但它是导入四步流程的第 4 步，独立文件会让「同一任务」被拆成两处状态。故同一 `ImportView.vue` 按路由参数渲染结果态，`ImportErrorTable.vue`（6.5.5）承载逐行明细。
3. **「覆盖率」并入项目案例页。** 两者共用 `courseId` 这一个筛选维度、数据同源（`resource/coverage`），单开页面会让同一筛选传两遍、且两处各存一份筛选态；做成 Tab 后切页不重新取整页。
4. **命名口径统一为两类，不再混用。** 跨页筛选态在 Pinia（`useFilterStore`，即 `tasks.md` 1.5.5 的 `stores/filter.ts`）；页面级取数编排在 `composables/`（`useAsync`，6.2.6）。分页状态归 `DataTable.vue`（6.2.3），不另立 `usePagination`——否则同一件事会存在 store、composable、组件三份实现。

**四条统一策略**（避免每个页面各写一套）：

1. **加载/空/错误三态**：由 `useAsync` 统一提供，页面只声明文案；空态必须区分「无数据」与「不可计算」。
2. **请求取消**：筛选条件变化时 `AbortController` 取消前一次请求，避免慢请求覆盖新结果。
3. **错误提示**：业务码统一 Toast（带 `reason` 文案），`5xxxx` 统一弹窗并展示 `traceId` 供报障（6.4）。
4. **图表**：ECharts 按需引入（`echarts/core` + 具体图表），不用全量包；图表与汇总表**共用同一份接口数据**，杜绝「图上一个数、表上一个数」（BI-11）。

### 6.4 前后端联动验证约束

| 约束目标 | 约束内容 | 验证/落地方式建议 |
| --- | --- | --- |
| **环境与配置** | 前端 API Client 的 baseURL 必须与后端服务/代理配置一致 | 前端 `VITE_API_BASE_URL` 与 Nginx `location /api` 同源于 compose 环境变量；启动时打印实际 baseURL，开发代理与生产反代各一份配置 |
| **类型契约** | 前端 TypeScript 类型定义必须与后端 DTO 保持完全一致 | 后端 DTO 在**各服务的 `interfaces/dto` 包**（`*Req`/`*Resp`，6.5），**不存在独立的 `api` 模块**（2.6 已定：9 个模块里没有它）；CI 导出 OpenAPI，前端 `types/` 由其生成或人工逐字段核对；评审时以 6.2 表为基准比对 |
| **异常拦截** | 前端 Store/Service 必须统一拦截 API 错误，不得向 UI 层抛出未处理异常 | `request.ts` 统一 catch：按业务码分流（`4xxxx` → Toast，`5xxxx` → 弹窗 + traceId），组件层只处理 `ok` 分支 |
| **错误反馈** | API 返回 4xx/5xx 或业务异常时，前端必须有明确的用户级错误提示 | 统一错误码→文案映射表（`40001` 参数、`40301` 无权限、`40901` 状态冲突、`50000` 系统错误）；禁止出现裸「操作失败」 |
| **契约同步** | 后端 API 路由或参数变更时，必须强制同步更新前端 Service | 接口变更的评审清单含「前端 `api/*.ts` 与 `types/` 是否同步」；`tasks.md` 中每条接口任务与其前端 Service 任务成对出现 |

### 6.5 模型映射

**HTTP 输入不直接进领域层**，DTO 也不直接绑到页面。

| 层 | 形态 | 转换位置 | 规则 |
| --- | --- | --- | --- |
| HTTP 入参 | `*Req` DTO | `interfaces` 层 Controller | 只做格式校验（`@Valid`），不含业务判断 |
| 应用入参 | `Command` / `Query` | Controller → `application`（MapStruct） | 值对象在此组装（`StatMonth`、`SourceRef`），保证下游拿到的是合法值 |
| 领域 | 实体 / 值对象 | `domain` | 无 `@TableName`、无 HTTP 注解（3.8） |
| 出参 | `*Resp` DTO | `interfaces` 层 Assembler | 只暴露接口所需字段；**不可计算时 `value=null` + `reason`**（BI-12） |
| 页面模型 | 前端 `types/*.ts` + `view-model` | `api/*.ts` 适配 | 后端字段原样保留，格式化（百分比、万级单位、颜色）只在前端 view-model 做 |

**两条禁止项**：① 页面组件不得直接引用后端实体类名与字段名做绑定（后端改名会连带改页面）；② 前后端都不做「用 `0` 代替空」的兜底——这是 BI-12 在映射层的落点。

---

## 7. 安全设计

### 7.1 认证与授权模型

`Spring Security + JWT + RBAC + 数据范围`。三层缺一不可：

1. **功能权限**：角色 → 权限点（`REQ-33`）。gateway 校验 token 有效性，服务内校验权限点。
2. **数据权限**：同一个接口，不同角色看到的数据范围不同（如教师不可见校外企业明细，BI-08）。
3. **字段权限**：同一行数据，部分字段对某些角色不可见（如对教师隐藏企业名称原文）。

### 7.2 三员分立的落地（BI-07）

| 角色 | 可做 | 明确不可做 |
| --- | --- | --- |
| 系统管理员 | 账号、角色、参数、任务调度、备份 | **不得审批授权、不得查看/修改业务数据、不得读审计日志** |
| 安全管理员 | 安全策略、授权审批（对系统管理员提交的授权申请做二级审批） | 不得创建账号、不得看业务数据 |
| 审计员 | 查日志、导出审计报表 | **全部只读**，无任何写权限 |

实现要点：授权审批做成**两步**——系统管理员提交申请，安全管理员审批后生效（D-02、spec 4.4「● 提出申请 / ● 审批」）。若只让系统管理员一步到位，三员分立就是一句空话。

### 7.3 数据范围控制

**必须在服务端强制，不能靠前端隐藏。** 实现方式：MyBatis 拦截器在 SQL 末尾注入数据范围条件，范围由当前用户的角色 + 所属院系决定。

| 角色 | 可见范围 | 注入条件 |
| --- | --- | --- |
| 教师 | 校内明细 + 校外聚合 | 明细查询追加 `enterprise.is_internal = 1`；聚合查询不加限制但**不得返回企业级明细字段** |
| 专业负责人 | 本校 + 长三角区域 | 不加企业过滤 |
| 数据分析员 | 授权范围内的原始与治理数据 | 按授权数据源过滤 |
| 审计员 | 全量只读 | 只读拦截 |

> 「能唯一定位到某校外企业」即属明细（spec 4.3）。所以聚合接口在返回前要做一次字段级检查：企业名称、帖子链接、企业标识一律不出现。这条靠代码评审守，测试用 AC-13 一类用例卡。

### 7.4 审计

| 项 | 做法 |
| --- | --- |
| 记录范围 | 登录/登出、权限变更、数据导入、归一/映射确认、批量删除、导出、报告生成 |
| 存储 | `sys_op_log`，只增不改不删；应用账号对该表**只有 INSERT 与 SELECT 权限** |
| 留存 | ≥6 个月（NFR-10，《网络安全法》第二十一条） |
| 传输 | 全站 HTTPS；密码 BCrypt；JWT 有效期 2 小时 + 刷新令牌 |
| 敏感信息 | 原始 JD 中若含联系方式，入库前脱敏（spec 有合规要求） |

---

## 8. 非功能实现方案

spec 第 9 章给了目标值。本章只说**怎么达到**，不复述目标值。

### 8.1 非功能实现一览

| 编号 | 目标 | 实现手段 | 风险 |
| --- | --- | --- | --- |
| NFR-01 | 分层松耦合 B/S | 前端 SPA + 6 微服务 + 网关；服务间**写**只走接口与消息，**读**经显式授权视图（3.3 R1、4.1） | — |
| NFR-02 | 本地化部署、集中式或主备 | 开发联调按 9.1 裁剪；最小部署 Docker Compose 单机（9.2）；目标部署双机主备（9.3） | 单机达不到 99% |
| NFR-03 | 校园网访问、代理白名单 | Nginx 反向代理；服务出网统一走代理，配置项外置 | 大模型 API 可能被墙，需白名单 |
| NFR-04 | 管理/业务分区、最小端口 | 两个 Nginx server 块（管理端口仅校内网段）；对外只开 443 | — |
| NFR-05 | 备份与恢复演练 | `mysqldump` 每日全备 + binlog 增量；恢复演练脚本季度执行 | 演练易流于形式 |
| NFR-06 | 主流浏览器兼容 | Vite 构建 target 设 `es2018`；Element Plus 兼容 Chrome/Edge 末两个大版本 | — |
| NFR-07 | P95 3s / 统计 5s；并发 100 / 统计 20；1 万条导入 5min | 上述索引（4.3）＋ Redis 缓存（4.4）＋ 批量写（5.1）＋ 统计类查询限定时间窗 | 全量时间范围查询仍会慢，需前端强制选时间范围 |
| NFR-08 | 100 万帖、年增 20 万、5 年 | InnoDB 单表（约 200 万行，不分区，理由见 4.3）；`stat_month` 索引支撑时间序列；超过 5 年的过期帖按「逻辑删除 + 分批物理清理」归档；ES 只做检索不分摊统计压力 | 磁盘容量需按年增长预留；若单表超千万行须重评归档策略 |
| NFR-09 | 99% 可用、RPO 24h、RTO 4h | 主备 + 每日全备。**RTO 4h 依赖备份可恢复，必须演练过才算达成** | 单机（含 9.1 开发环境）只能做到「可恢复」，判定见 9.5 |
| NFR-10 | 日志 6 个月、三员分立、传输加密 | 7.2、7.4 | — |

### 8.2 可观测性

| 项 | 一期 | 二期 |
| --- | --- | --- |
| 日志 | JSON 行日志 + 按天滚动，全链路 traceId | 接 ELK（DV-05） |
| 指标 | Spring Boot Actuator + Micrometer，暴露 `/actuator/prometheus` | Prometheus + Grafana 面板 |
| 告警 | 关键任务失败落库 + 站内通知 | 接入告警通道 |

### 8.3 防御性设计：Result 与 Exception 的边界

分界线只有一条：**「调用方必须处理的可预期结果」用返回值，「不该发生或不处理就应中断的故障」用异常。**

| 情形 | 类型 | 后端处理 | 前端表现 |
| --- | --- | --- | --- |
| 业务规则冲突（重复导入命中、状态已归一、唯一键冲突、审批已处理） | 可预期结果 | 返回业务码 `40901` + 具体原因 | 明确提示「该数据已归一」等，不弹系统错误 |
| 参数/格式不合法（模板结构错、必填缺失） | 可预期结果 | `40001` + 逐条错误 | 定位到行/字段 |
| **不可计算**（分母为 0、清单缺失、有效期未定义） | **正常返回，不是错误** | `200` + `{value: null, reason}` | 显示「不可计算」+ 原因，**不显示 0**（BI-12） |
| 权限不足 | 可预期结果 | `40301` | 提示无权限，不自动跳转掩盖 |
| 数据不存在 | 可预期结果 | `40401` | 空态 + 返回入口 |
| 基础设施故障（DB 不可达、LLM 超时、ES 宕） | 系统故障 | 抛异常 → `50000` + `traceId`，不吞异常 | 通用错误弹窗 + `traceId`；**不显示堆栈** |
| 数据不一致（发现应不可能的状态） | 系统故障 | 抛异常并告警，不做「猜测性修复」 | 同上 |

**三条禁令**：① 不用异常表达业务分支（`if` 能判断的事不抛异常）；② 不吞异常后返回 `null`——`null` 在业务上没有语义，只有「不可计算」才有（BI-12）；③ 不用默认值掩盖缺失（缺 `headcount` 就是 NULL + 未标注状态，不填 0）。

### 8.4 配置与环境

| 配置项 | 来源 | 启动期校验 | 缺失/错误时 |
| --- | --- | --- | --- |
| 数据库连接 | 环境变量 → `application-db.yml` | 连接池初始化失败即启动失败 | 直接退出，不进入「半可用」状态 |
| Flyway 开关与账号 | `ti_migrator`，仅 collection 启用 | 其余服务 `enabled=false` 且有 `ddl-auto=validate` | 版本不符由 Hibernate 拦下（4.5） |
| Nacos 地址 | `bootstrap.yml` + 开关 | 开发期可整机关闭（9.1 决定 3） | 关闭时走本地地址，不影响启动 |
| 大模型 API（地址/密钥/超时） | 环境变量 | 首次调用前不校验（避免启动依赖外网） | 调用失败 → 三态降级（5.3） |
| ES / RocketMQ 开关 | 环境变量 | 关闭时不初始化客户端（`SearchGateway`/`MessagePublisher` 降级实现） | 检索退化 MySQL、消息退化为同步（9.1 决定 2） |
| 统计参数（热度权重、有效期长度） | `sys_param` 表 | `is_confirmed=0` 时指标标「参数未确认」 | 不填默认值冒充已确认 |

三套形态的差异只在**配置与部署清单**，不在代码分支：同一份 jar，靠环境变量切换（DV-07、9.5）。

---

## 9. 部署拓扑

本章给**三套形态**：开发联调环境（9.1，本地虚机）、最小部署（9.2，单机 8C/16G，演示与验收用）、目标部署（9.3，双机主备）。三者的差别不是「配置高低」，而是**形态不同**——开发环境按需裁剪组件（ES 与 RocketMQ 并不同时常驻），且受单点限制，不是最小部署的缩水版。**哪套达标、哪套不达标，在 9.5 逐项写清。**

### 9.1 开发联调环境（本地 VMware，单台 Ubuntu 虚机）

**环境事实**（2026-11-23 现场采集：`nproc`、`free -h`、`df -h`、`systemctl get-default`、`docker inspect`。**下列各项均为实机实测，无估算值**）：

| 项 | 实测值 | 备注 |
| --- | --- | --- |
| 系统 | Ubuntu 22.04.5 LTS，默认 target = `graphical.target`，主机名 `ubuntu-dev` | **图形桌面在跑**，实耗 = 7.7 − 6.4 ≈ **1.3 GiB**（不是 1 GiB，预算须按 1.3 计） |
| 宿主机 | Windows 侧：AMD Ryzen 7 5800H（8 核 16 线程）、物理内存 15.9 GB | 虚机资源从这里切分；宿主机同时要跑 IDE 与浏览器 |
| CPU | **8 vCPU**（`nproc` = 8，实测） | 取自宿主机 16 线程的一半，配比合理；但 **vCPU 是共享调度，不等于物理 8 核独享**，故 NFR-07 的判定见 9.5 |
| 内存 | 分配 8 GiB / **系统识别 7.7 GiB / 桌面在跑时 available 6.4 GiB**（实测；used 1.1 GiB、buff/cache 0.9 GiB、swap 2.1 GiB 未用） | 占宿主机物理内存 50%，**已是上限**，再高会挤压 Windows 侧并引发宿主机换页。桌面空载实耗约 1.2 GiB，与预算假设一致 |
| 磁盘 | `/dev/sda3` 39 GB，已用 20 GB，**可用 18 GB（53%）** | 早前「20 GB」是分配量口径，实际分区 39 GB；虚拟磁盘上限 40 GB，仍有 1 GB 未分配 |
| Docker | 引擎在跑；既有 4 个容器已全部 `stop`（退出码 143） | 原属 compose 工程 `2505273120`（b2c_mall，已结项） |
| 本地已有镜像 | `mysql:8.0` 1.1 GB、`nacos-server:v2.2.3` 1.25 GB、`redis:7-alpine` 58.5 MB、`eclipse-temurin:17-jre` 432 MB、`nginx:1.25` 276 MB | **无需拉取**，TalentInsight 直接复用；镜像层已占 4~5 GB |
| 定位 | 开发联调；**不承担任何 NFR 验收**（9.5） | |

**配置核对（依据 2026-11-23 用户提供的 VMware 设置截图，四处需注意）**

1. **CPU 型号与核数已核实。** VMware 设置截图里「处理器数量 1 × 每个处理器的内核数量 2」与「内核总数 8」自相矛盾，实机 `nproc` 输出 **8**，证实那个「2」是下拉框未刷新的显示残留。配置本身正确：单 socket × 8 核（优于多 socket，后者会让部分软件按物理处理器计数）。**记录这条是因为它差点被当成真实配置**——若真是 1×2=2，比原来的 4 核更少，会直接推翻预算表。
2. **改动须重启虚机才生效。** 内存与 CPU 属启动期分配，VMware 对运行中虚机改这两项需关机，否则只是写进配置、下次开机才用上。改完务必 `free -h` + `nproc` 双确认，二者才是系统真实识别的数字。
3. **CD/DVD 仍挂载 ISO 文件**（`D:\浏览器下载\U...`）。不影响运行，但会独占锁定该文件（在 Windows 侧无法移动或删除），且虚机启动若从光驱引导可能弹「找不到引导设备」。建议在设置里改为「自动检测」并取消「启动时连接」。
4. **虚拟化引擎两个复选框均未勾选**（Intel VT-x/EPT、CPU 性能计数器）。它们只为**嵌套虚拟化**与性能剖析工具服务，Docker 与 JVM 都不需要，**保持未勾选是对的**。若日后要在虚机内跑 KVM / WSL2 才需勾第一项。

**结论：从 4 核 / 3.8 GiB 提到 8 vCPU / 8 GiB，改变的是「能跑什么」和「能不能看出量级问题」，仍不改变「能不能作为验收依据」。**4 GiB 下必须合并进程、不启 ES；8 GiB 下这两条都不再是硬约束。CPU 从 4 核到 8 vCPU 则让性能从「完全测不了」变成「可量级验证」——但仍不能作达标依据，因为 vCPU 是共享调度、磁盘是桌面级、宿主机负载不可控（9.5）。磁盘仍只有 18 GB 可用、机器仍只有一台，容量与可用性两项结论一个字都不变。

**预算表数字无需重算。**实测 available 6.4 GiB 与 v0.4 的估算值完全一致，故 C1（≈5.0 GiB，余 1.4）、C2（≈4.3 GiB，余 2.1）两套数字由「估算」转为「实测支撑」，直接可用。

**两种组合（实测 available 6.4 GiB，桌面开销已含其中）**

| 项 | C1：ES 组合 | C2：独立进程组合（推荐日常） |
| --- | --- | --- |
| 业务服务形态 | 6 服务合并为 1 进程（`profile: standalone`） | **6 个独立 JVM**，真实微服务形态 |
| MySQL 8.0 | 1.0 GiB（`innodb_buffer_pool_size=512M`） | 1.0 GiB（同上） |
| Redis | 128 MB（`maxmemory 96mb`、`allkeys-lru`） | 128 MB（同上） |
| Nacos standalone | 512 MB（`-Xms512m -Xmx512m`） | 512 MB（同上） |
| 业务应用 | 1.5 GiB（合并，`-Xmx1g`） | 6 × 384 MB ≈ 2.3 GiB（每个 `-Xmx256m`） |
| 网关（WebFlux，独立进程） | 384 MB | 384 MB |
| Elasticsearch | 1.5 GiB（`ES_JAVA_OPTS=-Xms768m -Xmx768m`） | **不启** |
| 合计 | ≈5.0 GiB | ≈4.3 GiB |
| 余量 | ≈1.4 GiB | ≈2.1 GiB |
| 用途 | 验证检索、核对 TR-04（检索与统计口径不一致）时 | 日常开发、联调、跑 AC 用例 |

**为什么不把 ES 和 RocketMQ 一起开（C3）**：C2 + ES 1.5 + RocketMQ 1.3 ≈ 7.1 GiB，可用只有 6.4 GiB，开不起来。RocketMQ 只在验证导入异步时临时启，且必须先停 ES。

**推荐日常走 C2，但不是为了省内存。**理由是**能看到真实形态**：服务注册、Feign 调用、网关路由、超时与熔断，这些在「合并进程」下全被掩盖，拆开跑才会暴露。代价是 8 vCPU 要同时扛 7 个 JVM——启动慢、CPU 容易打满，实际做法是只起当前要改的服务，其余用配置指向已起的实例。

**降配退路（8 GiB 已实测生效，本节仅备日后回调）**：若因宿主机吃紧把虚机内存降回 4 GiB，必须同时回到「合并进程 + 不启 ES」，预算 1.35 GB（保留桌面）/ 1.68 GB（切 `multi-user.target`），即 v0.3 口径。降配与切桌面的命令：

```bash
sudo systemctl set-default multi-user.target   # 改默认，下次启动进字符界面
sudo systemctl isolate multi-user.target       # 本次立即切换（当前图形会话会被关闭，SSH 不受影响）
# 回滚：sudo systemctl set-default graphical.target
```

**磁盘预算（可用 18 GB）**

| 项 | 预算 | 说明 |
| --- | --- | --- |
| 镜像 | 已占 4~5 GB，**不新增** | mysql / nacos / redis / temurin / nginx 全在本地，复用现有镜像 |
| MySQL 数据（首年 20 万帖） | ≈500 MB | 含索引；binlog 另留 200M、保留 7 天 |
| 容器日志 | ≤1.5 GB | 必须配 `json-file` 的 `max-size=100m`、`max-file=3`，**不配会静默吃满磁盘** |
| 原始导入文件与导出件 | ≤3 GB | 超出的按批次清理 |
| 构建缓存 | **0** | 不在虚机内构建（决定 1） |
| 合计增量 | ≈5~6 GB | 18 GB 可用，留 12 GB 缓冲；紧但不会爆 |

**可回收空间（只登记，不执行）**：镜像列表里还有一批历史实验镜像——`hello-multi:v1` 684MB、`hello-single:v1` 684MB、`cpu-loop:v1` 684MB、`maven:3.9-eclipse-temurin-8` 532MB、`my-centos:v1.0` 与 `centos:7` 各 301MB、`my-nginx:v1` 273MB，以及 daocloud / 1ms.run 的重复别名 tag。保守估计可回收 2.5~3 GB。**这些不属于 TalentInsight，本方案不删**，需要时由环境责任人确认后清理。

**四条工程决定**

0. **网关不与业务服务合并。** TR-01 写的「单进程多模块」有个技术前提：Spring Cloud Gateway 基于 WebFlux（响应式），业务服务基于 Servlet，两者不能同进程共存。所以即便走合并模式，也是「1 个网关 + 1 个合并后的业务进程」= **2 个 JVM**，不是 1 个。8 GiB 下默认走 C2（不合并），此约束只在退路情形下生效。这是对 TR-01 措辞的修正，不改其结论。
1. **构建在宿主机、运行在虚机。** 虚机内跑 `mvn` + `npm` 会额外占 1.5~2 GB（`~/.m2`、`node_modules`），18 GB 可用盘也经不起反复构建。做法：宿主机产出 jar 与前端 `dist`，经共享目录或 `scp` 进虚机，虚机只执行 `docker compose up`。
2. **ES 按需启，RocketMQ 不常驻。** ES 只在验证检索链路与 TR-04 时以 C1 组合启（1.5 GiB），日常关闭，检索退化为 MySQL 全文索引；RocketMQ 合计约 1.3 GiB，只为「导入异步 + 站内通知」常驻不划算，验证时临时启且必须先停 ES。**两者都必须藏在接口后面**：`SearchGateway`、`MessagePublisher`，启用与否只改配置、不改调用点——这条与 8 GiB 无关，是防止「代码绑死某个中间件」。
3. **开发期允许关闭 Nacos。** 单机没有注册发现需求，服务地址走本地配置（`spring.cloud.nacos.discovery.enabled=false`）。开关放在配置里，业务代码不感知。

以上裁剪登记为 **DV-07**（2.3）。


### 9.2 最小部署（单机 8C/16G，演示与验收用）

```
校内服务器（1 台，8C/16G/500G）
└── Docker Compose
    ├── nginx            （443，托管前端静态资源 + 反向代理）
    ├── gateway          （Spring Cloud Gateway）
    ├── collection / governance / analysis / resource / report / system
    ├── mysql:8.0        （数据卷持久化）
    ├── redis            （缓存 + 向量索引）
    ├── elasticsearch    （检索）
    ├── rocketmq         （nameserver + broker）
    └── nacos            （注册 + 配置）
```

**资源测算：** 7 个 Java 进程（网关 + 6 业务服务，各 512MB~1GB）+ MySQL（2G）+ ES（2G）+ RocketMQ（1G）+ Nacos（512M），合计约 10~12G 内存，8C/16G 可跑但无余量。**若服务器不足 16G，必须先砍 ES 与 ELK**，检索退化为 MySQL 全文索引——这是 DV-02 的备选路径，也说明 DV-05 分期是必要的。

### 9.3 目标部署（主备）

两台服务器，MySQL 主从 + 应用双活（Nginx 上游轮询）。这才满足 NFR-09 的 99%。**主备不是部署时顺手加的，需要独立的实施与演练工作量**，故在一期列为可选。

### 9.4 备份与恢复

| 项 | 策略 |
| --- | --- |
| 全备 | 每日 02:00 `mysqldump --single-transaction`，保留 30 天 |
| 增量 | binlog 保留 7 天 |
| 文件 | 原始导入文件、报告文件同步至备份目录 |
| 演练 | 季度一次，恢复到临时库并校验行数与关键指标，**输出演练记录** |

### 9.5 环境效力边界：哪套达标、哪套不达标

三套环境不是「同一件事的三个档位」，能验证的东西不一样。下表是为了防止一件事：**拿开发环境的结果去充抵验收**。

| 环境 | 形态 | 能验证 | 明确验证不了 | 达标判定 |
| --- | --- | --- | --- | --- |
| 9.1 开发联调 | 单虚机 8 vCPU / 8 GiB（实测 available 6.4 GiB）/ 可用 18 GB；默认 C2（不合并、不启 ES），按需切 C1 | AC 全部可跑（功能与接口正确性）、NFR-01/02（集中式）/03/04/06；C1 下可验检索链路与 TR-04；NFR-07 可做**量级验证** | NFR-07 性能（**仅量级参考**：vCPU 共享宿主机 16 线程、桌面级磁盘、宿主机负载不可控）、NFR-08 容量（**受限**：18 GB 盘，首年数据可装、5 年历史不可）、NFR-09 可用性（**不达标**：单点） | **仅量级参考 1 项 + 受限 1 项 + 不达标 1 项，且不得以其结果充抵** |
| 9.2 最小部署 | 单机 8C/16G，全组件 | NFR-01~08 可验；NFR-09 只能验「可恢复」 | NFR-09 的 99% 与故障自动切换 | **仅 NFR-09 不达标** |
| 9.3 目标部署 | 双机主备，MySQL 主从 + 应用双活 | NFR-01~09 全部 | — | 达标；但 RTO ≤4h 须有演练记录才成立 |

**三种结论不能混用，它们的处置方式完全不同：**

| 判定 | 含义 | 能不能靠本方案的动作解决 | 处置 |
| --- | --- | --- | --- |
| **仅量级参考** | 能测，但测试环境与被测目标不对等，结果只能判断有无数量级偏差 | 不能，须换到对等环境才算数 | NFR-07：8 vCPU 取自宿主机 16 线程的共享调度，磁盘为桌面级，且压测期间宿主机仍在跑 Windows 与 IDE。可做「1 万条导入耗时」「100 并发抽样」，结果**只用于发现「差 3 倍以上」这类硬伤，不作达标依据** |
| **受限** | 能验，但有明确边界，边界外不成立 | 靠数据裁剪或分期 | NFR-08：首年 20 万帖可验；5 年历史需扩盘，扩盘前不许诺 |
| **不达标** | 方案本身缺东西，加资源也不解决 | **不能**，只能加冗余（9.3） | NFR-09：如实登记未达成 + 给出达标路径 |

把这三者都写成「不达标」是错的：让「仅量级参考」看起来像缺陷，会让评审去追一个根本不存在的实现问题；让「不达标」看起来像环境问题，则会掩盖真实的架构缺口。

**为什么 NFR-07 的判定随 CPU 上调而改变，但不跟着变成「达标」。** 4 核时连量级都测不出——CPU 先打满，测到的是瓶颈不是系统能力，所以原来登记为「不可验」。8 vCPU 后能测出量级了，但对等性仍不成立：宿主机 8 核 16 线程要同时供给虚机与 Windows 侧，虚机的 8 vCPU 是**分时共享**的，压测期间宿主机一旦有编译或浏览器占用，数字就漂移；磁盘也是消费级 NVMe/SSD，随机 IO 与服务器盘不在一个量级。所以判定改为「仅量级参考」——**这不是措辞放宽，而是把「测得出什么、测不出什么」说得更细**。真正的达标验证仍在 9.2 规格环境。

**「不达标」的准确含义只有一条：NFR-09 的 99% 月度可用性。**按 30 天自然月折算，月度不可用上限约 7.2 小时；再叠加 spec 的工作日 8:00–22:00 口径，允许窗口更窄。

关键判断：**这是冗余问题，不是资源问题。**内存从 4G 加到 64G，宿主机重启或 Docker 挂掉时仍然没有第二台机器接走流量，只能人工恢复；而人工恢复的 RTO 是小时级。所以单机环境在「够不够快」上还可以讨论，在「断不断」上已经出局——不要试图用加内存解决它。

两个附注：
1. NFR-09 的 99% 本身仍属 spec OI-03 的**建议目标值**（第 9 章已声明未经采购人确认）。若最终确认值放宽，达标判定随之变化；但**任何 ≥99% 的要求，单点部署都达不到**，这一点与目标值取值无关。
2. 本方案对 NFR-09 的处置是「如实登记 + 给出达标路径（9.3）+ 不把『可恢复』说成『高可用』」，见 TR-02。

### 9.6 端口归属与环境共用约定

这台虚机原先跑着另一个项目（b2c_mall，compose 工程 `2505273120`），四个容器已于 2026-11-23 全部 `stop`。端口因此全部释放，TalentInsight 可直接使用，不需要 namespace 隔离或改端口绕行。

| 端口 | 归属 | 现状 |
| --- | --- | --- |
| 22 | sshd | 在用，TalentInsight 与之无关 |
| 80 / 443 | Nginx（前端静态 + 反向代理） | 空闲，规划给 TalentInsight |
| 8080 | gateway | 空闲（原 b2c_mall 用 8090） |
| 8101~8106 | collection / governance / analysis / resource / report / system（按此顺序） | 空闲；固定分配，全部可被环境变量覆盖 |
| 8848 | Nacos | 原 b2c_mall 占用，**已随容器停止释放**；TalentInsight 直接占 8848 |
| 8081 | 原 `2505273120-shop` | 已释放，不规划给 TalentInsight（与 8101~8106 保持距离，避免误配） |
| 3306 | MySQL | **不发布到宿主机**，仅 compose 网络内可达；确需宿主直连时绑 `127.0.0.1:3306` |
| 6379 | Redis | 同上，不对外发布 |

三条共用约定：

1. **一个工程只占自己那组端口，冲突时改映射不改代码。** 端口全部通过 `docker-compose.yml` 的 `ports` 与 `application-*.yml` 外置，不写死在代码里。
2. **`restart` 一律 `unless-stopped`。** 已核实 b2c_mall 四个容器均为该策略；`unless-stopped` 的特点是**手动 `stop` 后不会随 Docker 自启**，故无需额外 `docker update --restart=no`。唯一的例外情形是执行 `docker start`——那一恢复就等于「手动启动」，此后会跟随自启。
3. **两套项目不同时运行。** 8 vCPU / 8 GiB 不足以支撑两套 Spring Cloud 堆栈并行（各自的 7 个 JVM + 中间件叠加接近 9 GiB）；Nacos 也不共用（谁用谁起，不复用注册表，避免服务列表互相污染）。切换以 `docker compose up/stop` 完成，数据卷保留。

### 9.7 首次部署与验收前回归清单

**首次部署（按序执行，顺序错了会白等一遍超时）**

| 步 | 动作 | 判据 |
| --- | --- | --- |
| 1 | 建目录：`/opt/talentinsight/{compose,data,logs,import}`，属主设为运行 Docker 的用户 | 目录存在、权限正确，后续卷挂载不出 `permission denied` |
| 2 | 校验镜像：`docker images` 里确认 mysql / nacos / redis / temurin / nginx 五项齐备 | 五个镜像都在（本机已有），缺的才拉 |
| 3 | **先起基础层**：`docker compose up -d mysql redis nacos` | `docker compose ps` 三个都 `healthy`；Nacos 控制台 8848 可访问 |
| 4 | 再起应用层：6 个服务 + gateway | 启动日志无 `Connection refused`；网关 `/actuator/health` 返回 UP |
| 5 | 迁移与种子：随应用启动由 Flyway 自动执行（4.5） | `flyway_schema_history` 有 `V1` 与 `R__` 记录；重复启动不重复插入 |
| 6 | 采样基线：`docker stats --no-stream` + `free -h` | 5 个容器的实际占用不得超 9.1 的预算值，超出即调 `mem_limit` 或降 `-Xmx` |

**为什么必须「先基础层、后应用层」**：Spring Cloud 服务启动即注册，Nacos 没就绪会触发重试风暴，日志被刷满且注册可能幻影失败（Nacos 当时不在，心跳却报成功）。健康检查依赖（`depends_on: condition: service_healthy`）能解决大半，但 compose 的依赖只管启动顺序，不管「应用是否真的连上了」。

**验收前回归（在 9.2 规格环境执行，不在开发虚机）**

| # | 项 | 对应 | 判据 |
| --- | --- | --- | --- |
| 1 | 1 万条导入 | NFR-07、AC-01~04 | ≤5 分钟，逐条落库且失败可定位到行号 |
| 2 | 并发 100 / 统计并发 20 | NFR-07 | P95 ≤3s / ≤5s |
| 3 | 备份恢复演练 | NFR-05 | 恢复到临时库，行数与关键指标一致，出演练记录 |
| 4 | 权限矩阵抽检 | 4.4 矩阵、BI-07 | 6 角色 × 抽样功能，●○△— 与矩阵一致；管理员不能碰业务数据 |
| 5 | 口径核对 | BI-11、MET-01~10 | 抽 3 个指标，手写 SQL 与接口返回一致；不可计算时返回原因码而非 0 |
| 6 | 重启后自愈 | NFR-09 相关 | 虚机重启后容器按 `unless-stopped` 自动恢复，数据不丢 |

第 6 项要和 9.5 连起来读：**能自动恢复不等于 99% 高可用**——恢复过程是分钟级，且期间服务不可用。它是「可恢复」的证据，不是「高可用」的证据。

---

## 10. 测试驱动与验收契约

本阶段不写用例全文（属 `tasks.md` 与代码），但必须定清三件事：**谁测什么、怎样算 Done、怎么反查覆盖**。测试是验收契约的一部分，不是收尾工作。

### 10.1 分层测试目标

| 层 | 测什么 | 明确不测 | 工具 | 运行时机 |
| --- | --- | --- | --- | --- |
| `domain` 单元 | 不变量与计算规则：归一判定、指标公式、不可计算分支、状态流转合法性 | Spring、DB、HTTP | JUnit 5 + AssertJ，纯 POJO | 每次提交（秒级） |
| `application` | 编排顺序、事务边界（3.7）、幂等语义 | SQL 正确性 | JUnit 5 + Mockito（mock Repository / Gateway / Clock） | 每次提交 |
| `interfaces`（API） | 路由、参数校验、错误码、鉴权与数据范围 | 业务算法 | `@SpringBootTest` + MockMvc + Testcontainers(MySQL) | 合并前（分钟级） |
| `infra` | Mapper SQL、视图可用性、统计口径 | 业务判断 | 集成测试连真库 | 合并前 |
| 权限 / 架构 | 账号边界、模块依赖 | — | `DbPrivilegeTest`、`ArchitectureTest` | **CI 门禁，失败即红** |
| 前端 | 关键页面的交互与三态（看板 / 导入 / 归一三页） | 像素级视觉 | Vitest + Vue Test Utils | 合并前 |
| 端到端 | 9.7 的回归 6 项 | — | 脚本 + 手工 | 验收前 |

**为什么 domain 层必须脱离 Spring**：指标公式与归一判定是本系统最容易算错的地方，若测试要起容器，跑一次 30 秒，开发者就不会写——覆盖率下降不是态度问题，是工具成本问题。

### 10.2 表格驱动测试设计（核心逻辑）

**表 1：导入行受理（AC-01 / AC-02、BI-01、DC-01）**

| # | 来源渠道 | 采集时间 | 原始出处 | 发布时间 | 期望结果 | 依据 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 有 | 有 | 有 | ≤采集时间 | 入库，逐行状态=成功 | AC-01 |
| 2 | 有 | 有 | **空** | 正常 | **拒收**：缺原始出处 | AC-02、BI-01 |
| 3 | **空** | 有 | 有 | 正常 | 拒收：缺来源渠道 | BI-01 |
| 4 | 有 | **空** | 有 | 正常 | 拒收：缺采集时间 | BI-01 |
| 5 | 有 | 有 | 有（与已有帖子同 URL） | 正常 | 命中更新，`snapshot_version+1`，**不新增行** | BI-02 |
| 6 | 有 | 有 | 有 | **> 采集时间** | 拒收：时序矛盾 | DC-01 |
| 7 | 有 | 有 | 有 | 正常 | 该行通过但 `skill_extract_state=未抽取`（AI 不可用） | BI-09 |

**表 2：指标不可计算（BI-12，最容易实现成「返回 0」的地方）**

| 场景 | 本期值 | 同期值 | 目标企业清单 | 期望返回 |
| --- | --- | --- | --- | --- |
| 正常同比 | 120 | 100 | 有 | `value=120, delta=+20%, deltaType=同比` |
| 基数为 0 | 120 | **0** | 有 | `value=120, delta=null, reason=基数为0` |
| 清单缺失 | — | — | **无** | `value=null, reason=目标企业清单未提供`（MET-05） |
| 有效期未定义 | 有数据 | — | — | 趋势返回 `reason=有效期长度未确认`（D-14、BI-06） |
| 样本不足 | 3 | 2 | 有 | `delta=null, reason=样本不足`，**不输出伪精确值** |

**表 3：归一建议匹配（D-11，建议必须可解释）**

| 输入职位名 | 基线 / 别名 | 期望建议 | 可解释依据 |
| --- | --- | --- | --- |
| `Java 开发工程师` | 精确命中 | 该标准岗位 | 精确名 |
| `Java开发` | 别名 | 该标准岗位 | 别名「Java开发」 |
| `JAVA 开发工程师` | 归一后精确 | 该标准岗位 | 归一后精确（大小写、全半角） |
| `前端工程师` | 无匹配 | 空建议，进待归一区 | — |
| `售前技术支持` | 关键词「技术」命中多条 | 候选列表按分排序 | 关键词 + 各自得分 |

### 10.3 AC → 测试策略映射

| 场景 | AC 范围 | 条数 | 主要验证层 | 判定 Done 的行为 |
| --- | --- | --- | --- | --- |
| SCN-01 导入 | AC-01~06 | 6 | API 集成 + 逐行结果断言 | 20 条样本 3 拒 17 入库，逐行原因可查 |
| SCN-02 治理 | AC-07~12 | 6 | API + SQL | 4 条缺关键字段全部检出并逐条列出字段名 |
| SCN-03 看板 | AC-13~17、44~53、56、57 | 17 | API + 口径对照 | 同指标接口值与手写 SQL 一致；不可计算返回原因码 |
| SCN-04 技能 | AC-18~22、54、55、58 | 8 | application + API | 三态可区分；未抽取占比可见；共现支持度可算 |
| SCN-05 预测 | AC-23~28、62~64 | 9 | application + API | 批次可重放；两期指标可比；模型版本留痕 |
| SCN-06 课程资源 | AC-29~32、59~61 | 7 | API | 建议状态流转正确、审批留痕；覆盖率分母口径正确 |
| SCN-07 调整建议 | AC-33~36 | 4 | API | 一年一包；≥4 条建议；配套案例可回溯 |
| SCN-08 报告 | AC-37~39 | 3 | API + 文件 | 三格式内容同源，均可下载 |
| SCN-09 权限 | AC-40~43 | 4 | API + 权限断言 | 越权返回 403；审计日志可查且不可改 |
| **合计** | AC-01~64 | **64** | — | 每条 AC 至少一个自动化用例，或标注手工验收 + 判据 |

> **逐条 Given/When/Then 的可执行矩阵在 `tasks.md` §13**（46 条 REQ × 64 条 AC 全覆盖）。本文只定「分层 + Done 判据」，不重复展开用例——这是本阶段的边界，也是避免两份文档各写一套 AC 的唯一办法。

### 10.4 追踪闭环

`Spec(REQ/AC)` → `Plan(3.2 服务映射 + 10.3 测试策略)` → `tasks(任务行「追踪」列)` → `Test(类名锚定 AC)` → `Code`

三条硬规则：

1. **测试类名锚定 AC 编号**：`{REQ}Ac{AC}_{场景}Test`，如 `REQ01Ac02_MissingSourceRejectedTest`。名字不带 AC，就无法从失败用例反查到需求。
2. **每条 AC 至少一个自动化用例**；确实无法自动化的（如报告排版观感）必须在 `tasks.md` 标注「手工验收 + 判据」，不允许静默缺席。
3. **CI 门禁四项**：ArchUnit 分层规则、`DbPrivilegeTest` 权限断言、API 契约测试、覆盖率不下降（只防回退，不设绝对阈值——绝对阈值会催生无断言的凑数用例）。

---

## 11. 实施路径与里程碑

### 11.1 里程碑划分

每个里程碑都要求**端到端可运行**，不是「模块写完了」。判据写的是「能跑通什么」，不是「写了多少代码」。

| 里程碑 | 目标（端到端能力） | 退出判据 | 对应 `tasks.md` Phase |
| --- | --- | --- | --- |
| **M0 地基** | 空库一键建起、7 账号权限生效、网关 + 6 服务可启动、前端骨架可登录 | `flyway_schema_history` 有 `V1`/`R__`；`DbPrivilegeTest` 绿；`/actuator/health` UP | Phase 0~1 |
| **M1 数据入口** | 上传模板 → 逐行结果 → 归一确认 → 库里能查到一条完整帖子链路 | AC-01/02/06 通过；10 条样本 3 拒 7 入库且原因可查 | Phase 2~3 |
| **M2 指标看板** | MET-01~10 可算、可筛、可下钻，不可计算显式 | AC-13/14/16/17 通过；接口值与手写 SQL 一致 | Phase 4 |
| **M3 教学侧** | 课程 / 知识点 / 案例 / 覆盖率 / 建议审批闭环 | AC-29~36 通过；覆盖率分母口径可核对 | Phase 5 |
| **M4 权限与报告** | 三员分立生效、年度报告三格式可下载 | AC-40~43、AC-37~39 通过；越权返回 403 | Phase 6 |
| **M5 部署验收** | 9.2 规格环境跑完 9.7 回归 6 项 | 回归全绿 + 备份恢复演练记录 | Phase 7 |

### 11.2 顺序约束（关键路径）

- **硬依赖链**：建库（1.3.1）→ 导入与逐行受理（3.1）→ 归一（3.2）→ 月度需求物化（3.3.15~18）→ 指标查询（4.4）。这条链上任何一环延后，后面全部顺延。
- **可并行**：权限与审计、报告模板、前端骨架在 M1 完成后即可并行——它们不依赖指标口径定稿。
- **不可压缩**：M3 的资源验收不能早于 M2 的标签映射完成。知识点覆盖率的分子来自「知识点↔技能标签」关联，标签词表未定则分母无意义（D-32）。
- **一次性动作**：数据库基线（1.3.1 / 1.3.6~1.3.10）与七账号授权只有一次机会——发布后改结构必须走新迁移版本（4.5），不能改 `V1`。

### 11.3 本期明确不引入的复杂度

| 不引入 | 理由 | 若将来需要 |
| --- | --- | --- |
| CQRS / 读写分离 | 单库、量级小；读写分离的同步延迟会直接威胁 BI-11 的口径唯一 | 单表千万级再评估 |
| 领域事件 / Outbox | 无跨聚合最终一致性需求；抽取回写已用幂等接口解决 | 常驻 MQ 后可改为事件回写（6.2） |
| BFF / 微前端 | 单一前端应用、六角色、页面数不足 20 | 出现多端时再抽 |
| 独立向量库 | 千级标签，应用层余弦足够（DV-03） | 标签上万再评估 |
| 自动重训 / 调参 | D-34 明确由人工依据评估记录执行 | 不在本期承诺 |
| 配置化采集器 / 定时采集 | D-19 已裁决本期不响应 | 二期 |

---

## 12. 技术风险与未决项

### 12.1 技术风险

| 编号 | 风险 | 影响 | 应对 |
| --- | --- | --- | --- |
| TR-01 | 微服务拆分对本项目规模偏重（教师约百人） | 运维与调试成本高于收益 | 服务边界按业务划清，但**允许开发期合并为单进程多模块启动**（profile: standalone），生产再拆。代码不变，只改部署形态。**网关除外**——WebFlux 与 Servlet 不能同进程，见 9.1 决定 0 |
| TR-02 | 单机部署达不到 NFR-09 的 99% | 验收不达标 | 在 2.4 与 9.5 如实登记，不把「可恢复」说成「高可用」 |
| TR-03 | 大模型 API 不稳定或不可达 | 抽取中断 | 5.3 的降级链路（BI-09）已覆盖 |
| TR-04 | ES 与 MySQL 双写不一致 | 检索结果与统计不一致 | ES 只做检索（DV-02），并在界面标注「检索结果可能与统计口径不同」；同步用异步补偿 + 每日对账任务 |
| TR-05 | 归一/映射的人工工作量被低估 | 上线后数据质量长期不达标 | 提供批量操作与建议排序；把「待归一/待映射数量」做成看板可见指标（R-08） |
| TR-06 | 开发环境（8 vCPU / 8 GiB，vCPU 与宿主机共享、组件按需）与验收环境（8C/16G 或双机）差距过大 | 开发期全绿，验收环境才暴露容量与并发问题 | 验收前必须按 9.2 规格与 9.7 回归清单完整跑一次，不以开发环境结果代替；两套环境的「能验什么」已在 9.5 写死 |
| TR-07 | 月度需求按每日 02:00 全量重算（4.4 的临时选型） | 数据量增长后单次重算耗时上升，可能挤占资源或跑不完；看板最多滞后一个调度周期 | 按统计月份分批提交，单批失败不回滚其他月份；监控单次耗时，**超过 10 分钟即切换为增量重算**（B.5 表结构与查询接口不变）。手动触发端点保证联调不必等周期 |
| TR-08 | R1 的边界靠 MySQL 账号权限维持，而 `ti_migrator` 拥有全库 DDL 权限 | 有人为图省事给 `ti_analysis` 加上 `job_post` 的写权限，边界当场失效——且**不产生任何代码变更**，评审看不出来 | 权限变更必须走迁移脚本（`V*.sql`），进评审范围；`DbPrivilegeTest` 在 CI 中对真实库断言权限，改宽了就红 |

### 12.2 未决项（承接 spec 的 OI，仅列影响本方案的）

| OI | 内容 | 对本方案的影响 |
| --- | --- | --- |
| OI-07 | 有效期长度未定 | `mth_demand.is_in_valid_period` 字段留空为「未判定」，过滤逻辑做成开关，不写死天数 |
| OI-10 | 「有效职位」定义 | 影响 5.4 的计数单位；接口已按 `posts/positions/demands` 区分返回，定义确定后只改一处计算函数 |
| OI-11 | 热度三项权重 | `MetricCalculator` 中权重外置为配置项（默认 50/30/20 为建议值，非验收基准），改动留痕 |
| OI-12 | 目标企业清单 | MET-05 分母缺失时返回「不可计算」，**不以系统内企业总数代替** |
| OI-19 | 导入去重粒度（同日 vs 当月） | 影响 5.1 判重键；当前按 BI-03 实现（帖子级去重 + 月度聚合），同日合并逻辑封装为策略类，可切换 |

### 12.3 与 spec 的冲突登记

**无「未登记」冲突**，但有两处已登记并已按优先级链处置，逐条列出以免被当成「零冲突」：

| 编号 | 冲突 | spec 侧表述 | 处置 | 状态 |
| --- | --- | --- | --- | --- |
| CF-01 | B.5「是否在有效期内」定为布尔，却又要求「有效期未定义时全为未判定」——布尔装不下第三态 | 附录 B.5 同一行内自相矛盾 | 实现用三态列 `validity_state`（有效期内/已过期/未判定）；**需回补 spec 措辞**（`db-design` DBCR-04） | 实现已定，文档待 CR |
| CF-02 | AC-01/AC-02 要求逐行受理（3 行拒收、17 行入库），早期本文 5.1 写「任一行不合规则整批拒绝」 | 以 spec 为准（AC-01/02） | 5.1 已改为「行级受理 + 仅格式级整批拒绝」，见 v0.10 变更记录 | **已闭环** |

另有一处**不是冲突**但易被误判的：spec B.4 把「技能抽取状态」定为发布帖字段，而抽取逻辑在 `analysis`。已用「字段留拥有方 + analysis 调接口回写」解决（6.2），**spec 不需要改**。

若后续发现新冲突，一律先改 spec 再改实现，不得在本文件里「就地解决」——那会让需求事实源失效。

---

## 13. 本方案的取舍说明

写在这里，是因为一年后没人记得为什么这么定。

1. **为什么保留微服务而不做单体。** 原文明确要求 Spring Cloud Alibaba + Nacos + Gateway，且这是★实质性响应内容，不能因为项目小就简化。但允许开发期合并启动（TR-01），把「架构合规」和「开发效率」分开处理——这是唯一能同时满足两者的做法。

2. **为什么统计不走 ES。** 见 4.1。多一个数据源就多一处口径不一致的可能，而 BI-11 是明文不变量。

3. **为什么向量检索不引独立组件。** 千级标签的相似度计算不值得一个 Milvus。用 Redis Stack 满足「有向量检索能力」这个要求，同时不增加运维面（DV-03）。

4. **为什么 AI 失败要单独设计一条链路。** 见 5.3。这条不是容错，是 BI-09 的实现；做错了会让所有技能类指标静默偏低。

5. **为什么单机也写进方案。** 因为课程作业与实际环境大概率只有一台机器。把「能跑起来的最小部署」写清楚，比画一个漂亮的主备图更有用；同时如实标注它达不到 99%（TR-02），不糊弄。

6. **为什么开发环境单列一套，而不是「把最小部署缩一缩」。** 缩一缩的写法会让人以为验收时「再加点内存」就行。事实是两回事：开发环境是**按需裁剪**（ES 与 RocketMQ 不同时常驻、且只有一台机器），缺的是能力边界；最小部署缺的是**冗余**，那是架构缺口。混成一段，等于同时误导开发和验收（9.5）。

7. **为什么把「仅量级参考 / 受限 / 不达标」拆成三个词。** 见 9.5。同一个「没达成」，原因和出路完全不同：仅量级参考要换到对等环境才作数，受限要扩盘或分期，不达标只能加冗余。三种都写成「不达标」，评审就会去追一个不存在的实现问题，而真正的架构缺口被埋在中间。

---

## 14. 变更记录

| 版本 | 日期 | 变更 |
| --- | --- | --- |
| v0.1 | 2026-11-23 | 首版：技术选型以需求文档表3 为主，登记 6 项偏差（DV-01~06）；确定 6 微服务边界与 9 SCN 映射；给出 7 类实体物理表要点、索引与分区；设计导入/归一/抽取降级/指标查询/报告五条关键链路；定义接口契约、安全模型与部署拓扑 |
| v0.2 | 2026-11-23 | 部署章改为三套形态：新增 9.1 开发联调环境（本地 VMware 单台 Ubuntu，4G/20G）与 9.5 环境效力边界（逐套写清达标/不达标），原 9.1~9.3 顺延为 9.2~9.4；新增 DV-07（开发环境不启 ES 与 RocketMQ）、TR-06（开发与验收环境差距）；修正 TR-01 措辞——网关为 WebFlux，不能与 Servlet 业务服务合并为单进程；2.4 服务器数量一项更新为已确认 |
| v0.3 | 2026-11-23 | 9.1 由「用户口述的 4G/20G」换为**现场实测值**（Ubuntu 22.04.5 `graphical.target`、4 核、3.8 GiB 可用 2.5 GiB、39 GB 盘可用 18 GB、镜像已本地化）；预算表拆为「保留桌面 / 切 multi-user」两情形并推荐后者；新增 9.6 端口归属与共用约定（8848/8081/8090 随 b2c_mall 停容器释放，`unless-stopped` 手动停后不自启）；登记可回收镜像空间 2.5~3 GB（不执行） |
| v0.4 | 2026-11-23 | 内存上调至 8 GiB（**待 `free -h` 复核，已标注**）：9.1 预算表改为 C1（合并 + ES）/ C2（6 服务独立、不启 ES）两组合，日常走 C2，6 服务不再需要合并启动；DV-07 由「ES/RocketMQ 均不启」收窄为「ES 可启、RocketMQ 不常驻，两者不可同开」；9.5 引入「不可验 / 受限 / 不达标」三分法并逐项归位；新增 2.5 版本基线（已由镜像决定的 5 项 + 待锁定规则的 6 项，并确认 DV-03 走应用层相似度退路）、4.5 数据库版本化（Flyway，原文未涉及）与 9.7 首次部署 + 验收前回归清单 |
| v0.5 | 2026-11-23 | CPU 由 4 核上调至 8 vCPU（来源：VMware 设置截图，待 `nproc` 复核），并补充宿主机事实（AMD Ryzen 7 5800H / 8 核 16 线程 / 物理内存 15.9 GB）；9.1 新增「配置核对」四条（CPU 数字 1×2≠8 须现场核实、改内存与 CPU 须重启生效、CD/DVD 挂载 ISO 建议断开、虚拟化引擎复选框无需勾）；**NFR-07 判定由「不可验」改为「仅量级参考」**——8 vCPU 是共享调度、磁盘为桌面级、宿主机负载不可控，故能测量级但不能作达标依据，9.5 三分法的第一个词随之替换并补「为什么不跟着变成达标」说明；2.4、9.6、TR-06 与第 11 章三条的「4 核」口径同步 |
| v0.6 | 2026-11-23 | **8 GiB / 8 vCPU 由「待复核」转为实测确认**（`free -h`：识别 7.7 GiB、available 6.4 GiB、used 1.1 GiB、swap 2.1 GiB 未用；`nproc` = 8，证实 VMware 设置截图里的「2 核」为下拉框显示残留）；桌面实耗由「约 1 GiB」修正为**实测约 1.3 GiB**（7.7 − 6.4）；确认 C1/C2 预算表数字与估算完全一致、无需重算；「若 8 GiB 未生效的退路」改写为「降配退路（8 GiB 已生效，仅备回调）」；全文「待复核」标注清零 |
| v0.7 | 2026-11-24 | 撰写 `tasks.md` 时与本文核对，修正四处内部不一致：① 3.2 的 analysis 承载需求由 `REQ-37~45` 改为 `REQ-37~46`（遗漏 MET-10 数据覆盖与质量）；② 4.1「7 类实体」与 4.5「8 类实体」统一为**附录 B 的 9 个实体**（B.1~B.7，B.7 含课程、知识技能点、项目案例）；③ 5.1 删除「一万条以内同步完成」——与 NFR-07 的 5 分钟目标矛盾，同步 HTTP 必在网关超时，改为**全异步**；④ 5.5 删除无出处的「86 页报告」，改为按生成耗时定性。四处均为本文内部不一致，不涉业务需求，按宪法第 5 章先改文档 |
| v0.8 | 2026-11-24 | **裁决 `tasks.md` 提出的四条执行约定并回写本文**（E-01~E-04），另补两处会卡住实现的空白：① 4.4 新增「派生值不落库」的界线表——DC-08 只约束指标值，B.5 月度需求是**中间聚合实体必须落库**，判据是「是否被其他计算引用」；同时定下月度需求的物化时机为**每日 02:00 全量重算 + 手动触发端点**，并显式标注为「最小可运行的临时选型」、给出不改表结构即可转增量的演进路径；② 3.2 补实体归属表（按数据产生方），并单列两处易错点（标签词表 vs 抽取关联、月度需求为何归 analysis）；③ 4.1 补库与 schema 划分——**一期单实例单库**，R1 无物理约束，改由 ArchUnit 规则在构建期守；④ 4.5 硬约束由三条增至四条，明确 Flyway 只由 `ti-collection` 执行；⑤ 6.2 补两条接口——`PUT /collection/posts/skill-extract-status`（批量、幂等、不对前端开放）与 `GET /analysis/metric-catalog`，并说明为何不用消息回写；⑥ 9.6 补 8101~8106 端口分配；⑦ 新增 TR-07（全量重算随数据量增长超时）、TR-08（单库下 R1 靠纪律易被违反）；10.3 说明 B.4 字段归属冲突已用接口回写解决、不构成 spec 变更 |
| v0.9 | 2026-11-24 | **撰写 `db-design.md` 时发现 4.3 与 MySQL 8.0 事实不符，据实回改**（DB-DV-01~03）：① **取消 `job_post` 年度 RANGE 分区**——分区表要求唯一键含分区列、且不支持外键，与 REQ-03/BI-02 的「重复导入不产生重复行」直接冲突；判定去重正确性优先于归档便利，归档改「逻辑删除 + `ti_migrator` 分批物理清理」；② `job_post` 删去 `(stat_month, std_position_id)`、`(enterprise_id, stat_month)` 两条索引——附录 B.4 没有这两列，为凑索引而冗余会在归一改判时双写，漏写即违反 BI-04；岗位/企业维度索引落在 `job_title`，月度序列索引落在 `job_post(stat_month)`；③ `job_title` 的「部分索引」改普通索引 `(std_position_id)`（MySQL 无部分索引，`IS NULL` 走 range 等价）；④ 补明唯一键的物理载体是 `(source_channel, url_hash)`（长 URL 超 3072 字节上限）。本节结论已与 `db-design.md` §6.3、§12.3 对齐 |
| v0.10 | 2026-11-24 | **5.1 由「整批拒绝」改为「逐行受理」**（DB-CF-04）：原文「任一行不合规则整批拒绝」与 spec AC-02「3 行缺出处被拒、其余 17 行入库」不可能同时成立，按优先级链以 spec 为准。改法不是简单删掉"整批"二字，而是**按错误性质分层**：结构/格式错误（模板列缺失、列名不符、文件损坏、解析不出表头）→ 整批拒绝且给逐行错误说明；**行级规则不合规**（缺原始出处、必填缺失、日期越界）→ 该行拒收、其余行照常入库。同步改三处配套描述：① 5.1 流程图改为逐阶段标注，不再用一条"整批拒绝"箭头覆盖全部失败；② 新增「逐行结果留痕」——每批次逐行落 `imp_row_result`，失败清单可导出，避免"部分**静默**入库"（真正要防的是静默，不是部分）；③ 批量写由「单事务」改为「每批 500 行独立事务 + 冲突行降级逐行重试」——否则前面按行判完、最后一步整体回滚，行级受理在持久层失守 |
| v0.11 | 2026-11-24 | **按 `plan-prompt-web-java.md` v3.1 补齐全案缺口**（保留原 12 章编号，218 处下游引用零改动）：① 新增 1.1 系统定位、1.2 Spec 审查结论（已明确/缺失/假设/阻塞/开放问题）、1.3 合宪性承接、1.4 核心架构决策 AD-01~05（含备选与代价）；② 新增 3.4 领域建模（实体/值对象/聚合/领域服务/仓储，明确轻量 DDD 边界）、3.5 状态机与 12 条不变量的守护位置（**含 2 个 Mermaid 状态图**，此前全文无 Mermaid）、3.6 关键抽象、3.7 事务边界与并发控制、3.8 Lombok/MapStruct/MyBatis-Plus 的使用边界；③ 6.2 改为 prompt 指定的六列表格（URL/Method/描述/Request/Response/异常码，38 条路由（同资源多方法合并为一行）），**并修复原表格被段落打断、SCN-05~09 无法渲染的破损**；新增 6.3 前端页面与 Store 划分、6.4 前后端联动验证约束（5 条）、6.5 模型映射；④ 新增 8.3 Result 与 Exception 的边界（含"不可计算不是错误"）、8.4 配置与环境启动期校验；⑤ **新增第 10 章测试驱动与验收契约**（分层测试目标、3 张表格驱动用例表、64 条 AC 按 SCN 归集映射、追踪闭环与 CI 门禁）与**第 11 章实施路径与里程碑**（M0~M5 端到端判据、关键路径、本期不引入的复杂度）；⑥ 原 10/11/12 章顺延为 12/13/14，仅一处内部引用（12.3）随之调整；⑦ 新增附录 A「prompt 要求 → 本文位置」对照表 |
| v0.12 | 2026-11-26 | 5.3 补三条调用口径并指向新文档 `ai-prompts.md`（六个提示词模板 T-01~T-06）：① **抽取与标准化分两步**（T-01 只产原文词、T-02 才做映射建议），理由是合并后模型既抽取又判断、错误无法归因，且 `map_suggested_id` 与 `mapped_to_id` 语义会混；② **切批按字符数不按固定条数**（`jd_text` 长度差异可达百倍，固定条数会让单批 token 在 3k~40k 浮动）；③ **解析失败归「未抽取」并进同一退避队列**，不新增第四态，代价是库里分不清「服务挂了」与「返回脏 JSON」，需靠日志与 traceId，若要区分须改 B.8 枚举。本文档的 Prompt 正文、输入输出 schema、逐模板后端校验清单、与原模板的差异登记均在 `ai-prompts.md`，本文不重复 |
| v0.13 | 2026-11-26 | 落实三项 AI 裁决：① 5.2 补**标签映射候选集三级构造**（归一精确 → 字面相似度分级编辑距离 → 向量余弦兜底），并给出换挡判据（人工改选率 > 30% 才扩大向量）；② 5.3 第 3 条改为**已裁决不区分**解析失败与服务不可用，补可执行的失败日志字段要求（traceId/batchId/postId/失败类型/响应前 500 字符）；③ 5.3 新增第 4 条**判定类任务三态不落 0**：T-03 按标准岗位判定，`std_position.is_ai_related` 取 1/0/NULL，MET-03 未判定单列且占比按 BI-12 显式返回。上游 `spec.md` v1.8 同步「是否 AI 协同类」布尔→三态（D-35），`db-design.md` v0.2 同步列定义与 DB-CF-06；④ 3.6 关键抽象表把 `LlmClient` 定位为 **`ti-common` 共享基础设施**（analysis 与 governance 共用），3.2 补一段说明「governance 依赖 LLM 是设计选择，边界看的是谁能改哪张表」，`tasks.md` v1.4 同步 5.5.1~5.5.3 路径并新增 3.4.11/3.4.12；⑤ 4.1 的 `v_post_for_analysis` 补 `is_ai_related` 列，避免「指标有定义、视图读不到」 |
| v0.14 | 2026-11-26 | **回写 `tasks.md` 的 R-05 等登记项（补工程目录结构，关闭其 §0.3 的 `[待确认]`）**：① 新增 **2.6 工程目录结构**——仓库一级结构（9 个 Maven 模块 + `frontend/` + `deploy/{dev,prod}/` + `SDD/`）、六业务模块的同构分层（`interfaces`/`application`/`domain`/`infra`）、`ti-common` 共享设施的十一个子包、以及可被 ArchUnit 断言的结构约束 S-01~S-05（含「迁移脚本只有 `ti-collection` 一处」E-01、「业务模块不互相依赖」3.3 R1）；② 6.3 补前端 `frontend/src` 目录落点（原先只有一句分层描述，无目录依据），并标出与 `tasks.md` 19 视图中 6 个未列视图的 R-01 关系；③ 顺带修正两处过期引用：1.1 与附录 A 的「337 条任务」→ **353**（`tasks.md` v2.0 实际条数，即 R-03 的事项）；④ 文首状态行 `v0.11` 与 1 章「文档版本 v0.13」不一致，统一为 v0.14。**本轮零业务变更**：无新需求、无验收标准变化、无选型变化 |
| v0.15 | 2026-11-26 | **6.3 视图与路由对齐（R-01 闭合）**：原表 14 行 ↔ `tasks.md` 19 个 `views/*.vue` 对不上，根因是三处口径混用（`/system/*` 用通配吞掉 5 页；「逐行结果」「覆盖率」有路由但无独立视图）。改为**一行一视图**共 19 行，并新增「视图（`views/`）」列使漂移可核对：① **补 3 页**——查询分析（`/analysis/query` + `AnalysisView`）、技能分析（`/analysis/skills` + `SkillAnalysisView`）、紧缺（`/analysis/shortage` + `ShortageView`），三者分别对应 REQ-10~12 与 `api/query.ts`、`api/skills.ts`，并把 D-23（不显示紧缺指数）写进关键状态；② **拆 1 行**——`/system/*` 拆为账号角色、授权审批、参数字典、审计日志、个人信息五页，因为五页的权限面不同（系统管理员／安全管理员／审计员／六角色），通配写法无法核对「谁看到哪一页」，且 `ProfileView` 被误读为管理端；③ **合 2 行**——「逐行结果」保留子路由 `/import/:taskId/rows`（AC-01/02 需要可分享 URL）但由 `ImportView.vue` 渲染结果态，「覆盖率」改为项目案例页的 Tab（同源 `courseId`、数据同源 `resource/coverage`）。**能力零删减**：19 个视图覆盖原 14 行涉及的全部页面，路由数由 14 升至 19，与 `tasks.md` 1.5.4 的「19 条路由占位」一致；④ **命名口径统一**——表内 `useFilter` 改为 `useFilterStore`（对齐 `tasks.md` 1.5.5 的 `stores/filter.ts`），`composables/` 去掉 `usePagination`（分页归 `DataTable.vue`），否则「筛选态是 store 还是 composable」无解，属与 P-07 同类的隐性缺口 |
| v0.16 | 2026-11-26 | **回写 `tasks.md` 的 R-02、R-04（措辞与登记，无架构变更）**：① **R-02 DTO 位置统一**——6.4 原写「后端 DTO 放 `ti-*/api` 模块」，与 2.6（9 个模块中没有 `api`）、3.8、6.5（DTO 在 `interfaces` 层）三处冲突，改为「DTO 在各服务 `interfaces/dto` 包，**不存在独立的 `api` 模块**」；同一缺陷另有两条：3.8 的 MapStruct 行「`api` DTO」改为「`interfaces/dto` 的 `*Req`/`*Resp`」，4.1 的 ArchUnit 门禁原写「只允许引用对方 `api` 模块的 DTO 与 Feign 接口」，与 S-02「业务模块之间不直接依赖」相悖，改为**业务模块之间零类引用、因此不存在跨模块共享的 DTO**；② **R-04 补登实现层库**——2.5 新增「实现层库」表，登记 EasyExcel（4.x 补丁版，POI 由其传递引入、不单独声明）、Testcontainers（版本随 Boot BOM）、ArchUnit（只在 `ti-arch-test` 声明）、Jackson 定制（随 Boot，定制点集中在 `ti-common/config`），此前这四项只在 `tasks.md` 出现、本文无出处；③ 文首「上游依据 `spec.md` v1.7」更正为 **v1.8**（与 `tasks.md`、`db-design.md` 的指针一致）。**零业务变更**：需求、验收标准、技术选型、表结构均未动 |
| v0.17 | 2026-11-26 | **补上跨服务回写的调用方（E-02 的单边缺陷）**：E-02 裁了「analysis 调 collection 的接口回写抽取状态」，但本文只定义了被调用的接口，**没定调用方用什么客户端、报文模型放哪**——`tasks.md` 侧也只有 collection 提供方（4.2.4）而没有 analysis 调用方，按此实施 3.4.x 的抽取链路根本跑不起来。① **2.5 补登 OpenFeign**（版本随 Spring Cloud 成套锁定，服务间同步调用只用它；外部大模型接口仍走 `LlmClient` 自控超时与降级）；② **2.6 结构落点**：业务模块 `infra/` 增 `client/`、`domain/` 增 `port/`，新增 **S-06**——出站调用只在 `infra/client/`、`@FeignClient` 与报文模型（`client/dto/`）都在调用方模块内定义、不复用对方 `interfaces/dto`、`application` 只依赖 `domain/port/`；结构约束由五条变六条，ArchUnit 断言见 `tasks.md` 1.1.12 的 ⑤；③ **3.6 新增抽象 `SkillExtractStateWriter`**（第十项，放 `ti-analysis/domain/port/`；只有一个消费者，进 `ti-common` 会变成无人使用的公共设施）——不抽端口则切批、幂等重放、单批重试这些分支无法脱网测试；④ **6.1 的 E-02 由三个设计要点扩为四点**：调用方在 `infra/client/` 做协议翻译、`application` 做切批 500 与重试，二者分开的原因是「协议错在联调期暴露、切批与重试错在单测里就该暴露」。**零业务变更**：需求、验收标准、表结构、选型（除补登 OpenFeign）均未动；`tasks.md` 相应 353 → 357（3.4.13~3.4.15、5.8.7） |
| v0.18 | 2026-11-26 | **落定「导入后谁触发抽取」（tasks OI-A 选 A1），并新增 `v_post_pending_extract` 视图**：① **4.1 规则 2** 补「视图按消费目的划、不按表划」——抽取任务要读 JD 正文，另建只含 5 列、只返 `skill_extract_state='未抽取'` 行的 `v_post_pending_extract`，**不给聚合视图加列**（加列等于把全量 JD 正文的读权限发给所有已授权账号，而聚合不需要正文）；② **5.3 表格重写「首抽触发 / 队列 / 补抽」三行**：首抽由 `ExtractJob` 定时扫视图、单次 ≤100 条（100 是扫描上限，送模型仍按字符数切批）；**不另建 `extract_retry_queue` 队列表**——原写「落一条记录」，但那张表归属不清，与 4.1「写权限只给拥有方」相悖，重试状态改为由 `job_post.extract_retry_count` / `extract_next_retry_at` 两列承担（索引 `ix_post_extract` 本来就是这个用途）；补抽谓词写实为 `retry_count BETWEEN 1 AND 4 AND next_retry_at <= NOW()`，并写明**首抽与补抽的行集不相交**（若重叠，同一帖会被两条退避策略不同的链路同时抽，谁最后写谁赢）以及**单实例 + XXL-Job 路由 `FIRST`** 前置条件（多实例前必须先加领取机制）；③ **6.2 回写接口报文**由 `{items[{postId, state}]}` 扩为 `{items[{postId, state, retryCount, nextRetryAt}]}`——重试簿记没有第二个落地通道（analysis 对 `job_post` 无写权限），6.1 第 2、4 点同步写明**置值不累加**（自增会让重放多吃一次重试额度）与 `extract_at` 由服务端置 `NOW(3)`（不信任调用方时钟）；④ **3.6 新增第十一项抽象** `PendingExtractReader`（`ti-analysis/domain/port/`，Fake 支撑 5.7.3 脱库测试）；⑤ 修正 3.2 实体归属表把 `job_post.skill_extract_state` 误写为 `skill_extract_status`。**零业务变更**：REQ、64 条 AC、9 个实体与 48 张表均未动；`tasks.md` 357 → 360（5.7.3~5.7.5） |

---

## 附录 A：与 plan-prompt v3.1 的对照

prompt 规定 6 章输出结构，本文保留 12 章骨架——原因是**章节号已被下游消费**：`tasks.md` 124 处、`db-design.md` 94 处引用 `plan 4.2` / `plan 5.1` 这类编号，重排会让追踪链当场断裂。故改为「补齐内容 + 保持编号」，并要求评审按本表走查。

| prompt 章节 | 具体要求 | 本文位置 | 状态 |
| --- | --- | --- | --- |
| 1 审查结论与架构决策 | 文档信息与上下文 | 第 1 章表格 + 1.1 | 已补 |
| | Spec 审查结果（明确/缺失/假设/阻塞） | 1.2 | 已补 |
| | 合宪性承接 | 1.3 | 已补 |
| | 核心架构决策 3~5 条（含取舍与来源） | 1.4（AD-01~05）+ 13 章 | 已补 |
| 2 领域建模与核心抽象 | 实体 / 值对象 / 聚合 / 领域服务 | 3.4 | 已补 |
| | 状态流转与不变量（**强制 Mermaid**） | 3.5（图 1 归一、图 2 建议审批）+ 抽取三态说明 | 已补 |
| | 系统结构建议（分层与允许/禁止依赖） | 3.1、3.2、3.3 | 原有 |
| | 工程目录结构（模块、包、分层落点，依赖约束 S-01~S-06） | 2.6（全仓）+ 6.3（前端子树） | 已补 |
| | 关键抽象 | 3.6 | 已补 |
| | 事务边界与并发控制（prompt 四·后端强制） | 3.7 | 已补 |
| | Lombok / 代码生成工具边界（prompt 四·后端） | 3.8 | 已补 |
| 3 前后端边界与 API 契约 | 页面与前端架构、路由、Store、三态策略 | 6.3 | 已补 |
| | REST 路由骨架（**指定六列表格**） | 6.2（38 行 / 覆盖 9 个 SCN） | 已改 |
| | 前后端联动验证约束（5 条） | 6.4 | 已补 |
| | 模型映射 | 6.5 | 已补 |
| 4 非功能性设计 | 防御性 Fail-Fast：Result 与 Exception 边界 | 8.3 | 已补 |
| | 配置与环境（多环境差异、启动期校验） | 8.4 + 2.4 + 9.1 | 已补 |
| | 可观测性 | 8.2 | 原有 |
| 5 测试驱动与验收契约 | 各层测试目标与工具 | 10.1 | 已补 |
| | **表格驱动测试设计示例** | 10.2（3 张表） | 已补 |
| | AC 逐一映射到测试策略 | 10.3（64 条按 SCN 归集；逐条 Given/When/Then 矩阵在 `tasks.md` §13） | 已补 |
| | Spec → Plan → Tests → Code 追踪闭环 | 10.4 | 已补 |
| 6 实施路径与风险限制 | 里程碑划分（端到端可运行） | 11.1（M0~M5） | 已补 |
| | 技术限制与假设、不引入的复杂设计 | 2.3/2.4/2.5、11.3、12.1 | 原有 + 已补 |

**三处与 prompt 的偏离，均为阶段边界或既有约束所致，非遗漏：**

| 偏离 | 原因 | 替代位置 |
| --- | --- | --- |
| 不按 1~6 章重排 | 218 处下游章节引用会失效（见上） | 本附录做等价对照 |
| 不做详细数据库表设计 | prompt 一·阶段边界明确排除；且已单独成文 | `db-design.md`（48 张表） |
| 不做原子化任务拆分、不写用例全文 | 同上，属下游阶段 | `tasks.md`（360 任务、64 条 AC 矩阵） |
| 前端测试仅覆盖 3 个核心页 | 全页面组件测试收益低（本项目交互复杂度集中在导入与看板） | 10.1 已注明边界 |
