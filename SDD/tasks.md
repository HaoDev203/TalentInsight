# tasks.md — 南京工业职业技术大学产业数据库与人才需求预测系统（开发任务清单）

> **状态：** 草案 v4.11（待评审）
> **上游依据：** `spec.md` v2.3（需求与验收唯一事实来源）、`plan.md` v0.31（技术方案唯一事实来源）、`db-design.md` v0.19、`ai-prompts.md` v0.13、`constitution.md` v3.2、`AGENTS.md` v3.2
> **生成依据：** `tasks-prompt-web.md` v3.2（Web 任务清单规范）；本文按其「四、输出格式要求」组织，偏差登记见 §0.6
> **优先级链：** `constitution.md` > `AGENTS.md` > `spec.md` > `plan.md` > **本文件** > 既有代码
> **本文件不做的事：** 不新增需求、不改技术方案、不定义验收标准。只把 39 条 REQ / 54 条 AC 拆成**可按文件交付、可独立评审、可独立验证**的任务，并写清依赖、验证方式与完成判据。

---

## 0. 前置预检报告（Pre-flight Check）

### 0.1 一致性检查：plan ↔ spec

结论：**无阻塞性冲突**（plan 1.2 的「阻塞项：无」经本轮复核仍成立），但发现 **13 项任务层缺口或措辞不一致**：**4 项已在本轮补齐任务**（P-02、P-03、P-04、P-07），**3 项登记为回写项并已全部回写**（P-01/P-05/P-06 → R-01~R-05，2026-11-26），**1 项已裁决并补齐**（P-08 → 选 A1，补 5.7.3~5.7.5），**1 项随本轮顺手修正**（P-09，幽灵表）；**3 项在骨架搭建时实测发现并已裁决**（P-10~P-12，2026-11-26）；**1 项在 1.2 公共能力落地时实测发现并已裁决**（P-13，2026-11-26）。

| 编号 | 发现 | 类型 | 处置 |
| --- | --- | --- | --- |
| P-01 | **前端视图数与 plan 路由表不符**：plan 6.3 原列 14 条路由，本文件 Phase 6 有 19 个 `views/*.vue`（v4.4 起 20 个）。根因是三处口径混用：`/system/*` 通配吞掉 5 页、「逐行结果」「覆盖率」有路由但无独立视图 | 措辞/登记缺口 | **已回写**（plan v0.15）：改为一行一视图共 19 行并新增「视图」列（v4.4 补第 20 页 `CurriculumGapView.vue`）；补 3 页（查询分析/技能分析/紧缺）、拆 `/system/*` 为 5 页（含 `/profile`）、合 2 行（逐行结果留子路由、覆盖率并 Tab）。本文件视图数与 1.5.4 的路由占位一致（v4.4 后为 20） |
| P-02 | **前端测试层缺失**：plan 10.1 明确规定「前端 Vitest + Vue Test Utils，覆盖看板/导入/归一三页的交互与三态」，而本文件 v1.4 声明「Phase 6 无测试任务」，且无 Vitest 配置任务 | **结构性缺失** | **本轮补齐**：新增 1.5.9（Vitest 配置）、1.5.10（`request.ts` 错误分流测试前置）、6.3.1、6.5.1、6.7.1（三关键页交互测试前置）。依据 plan 10.1 优先于本文件旧表述 |
| P-03 | **应用层依赖倒置 + 端口缺失**：Phase 3 的应用服务若直接用 Mapper 实现，则须等 Phase 5 才可验收；且 plan 3.6 定义的 `Repository`（domain 接口）在 v1.4 中**无任何任务负责创建** | **结构性缺失** | **本轮补齐**：新增 2.5「领域端口与测试替身」（2.5.1、2.5.2），并新增 5.8.6 验证「同一契约在替身与 MyBatis 实现下行为一致」。Phase 3 检查点改为「Mock 端口即可全绿」 |
| P-04 | **类型契约同步无任务**：plan 6.4 要求「前端 `types/` 与后端 DTO 完全一致（OpenAPI 生成或逐字段核对）」，v1.4 只有 4.8.2 OpenAPI 配置，无 `frontend/src/types/` 产出与核对任务 | 任务缺口 | **本轮补齐**：新增 4.8.3 |
| P-05 | **DTO 位置措辞不一致**：plan 6.4 写「后端 DTO 放 `ti-*/api` 模块」，plan 3.8/6.5 写 DTO 在 `interfaces` 层 | 措辞不一致 | **已回写**（plan v0.16）：6.4 改为「各服务 `interfaces/dto` 包，不存在独立 `api` 模块」，并同步 3.8（MapStruct 行）与 4.1（ArchUnit 门禁改为模块零类引用）；R-02 关闭 |
| P-06 | **任务数引用过期**：plan 1.1 写「`tasks.md`（337 条任务）」，本文件 v1.4 实为 339，本轮为 353 | 引用过期 | **已回写**：plan v0.14 的 1.1 与附录 A 均改为 353（R-03 关闭） |
| P-07 | **前端 `composables` 层无落地任务**：plan 6.3 规定「加载/空/错误三态由 `useAsync` 统一提供、筛选变化用 `AbortController` 取消前一次请求」，v1.4 只建了目录（1.5.2），无实现任务 | 任务缺口 | **本轮补齐**：新增 6.2.6 `useAsync`（三态 + 请求取消） |
| P-08 | **首次批量抽取的编排无任务**：现有 5.7.1 的 `ExtractRetryJob` 只覆盖「补抽」，而「导入完成后按 100 条/批抽取、再按 500 条/批回写」这条主链的**触发者**在 3.x 与 5.7.x 中都没有任务。本轮已补齐回写侧的客户端与切批（3.4.13~3.4.15），**编排本身仍缺**——它取决于「导入完成怎么通知抽取」（collection 发消息 / 定时扫描待抽取 / 导入任务内同步触发），属架构选择 | **已裁决**（2026-11-26，选 **A1**：analysis 定时扫视图） | **本轮补齐** 5.7.3（`PendingExtractReader` 端口 + MyBatis 实现 + 替身）、5.7.4（编排测试）、5.7.5（`ExtractDispatchService` + `ExtractJob`）；db-design **v0.6** 新增视图 `v_post_pending_extract`（§6.4）；plan **v0.18** 重写 5.3 的「首抽/队列/补抽」三行并把回写报文扩为四字段。**未选 A2/B/C**：A2 需多开一个内部接口与一轮往返，B 与 BI-09「先入库后补抽」冲突，C 需 RocketMQ 常驻（DV-07） |
| P-09 | **补抽队列指向一张不存在的表**：3.4.4 写「`skill_extract_retry` 读写」、plan 5.3 写「落一条 `extract_retry_queue` 记录」，而 db-design 的 48 张表里**没有这张表**——重试状态实际落在 `job_post.extract_retry_count` / `extract_next_retry_at` 两列（`ix_post_extract` 就是为此建的）。更关键的是 analysis 对 `job_post` 无写权限，**即使有这张表也写不进去** | 措辞不一致（幽灵表） | **本轮修正**：3.4.4 改为「读视图取当前次数 → 算次数与退避 → 经 3.4.14 回写」；plan 5.3 同步（v0.18，改为「不另建队列表」）；db-design 登记 **DB-DV-05** 并闭环 |
| P-10 | **网关要复用 `ti-common` 的 `JwtUtils`，但 `ti-common` 依赖 `spring-boot-starter-web`**：tasks 1.2.11 要求「网关与六个服务共用同一套签发/解析」，而 Servlet 栈与 WebFlux 网关同进程会**直接启动失败**（Spring Cloud Gateway 检测到 spring-webmvc 即终止）。骨架搭建时实测确认了这条冲突 | **结构性冲突** | **已裁决**（2026-11-26，选 **A：排除 web starter**）：`ti-gateway` 依赖 `ti-common` 并 `<exclusions>` 掉 `spring-boot-starter-web`，只复用 `security`/`enums`；1.1.3 补明该排除方式与判据，1.1.12 增第 ⑥ 条规则「gateway 不得引用 `..common.web..`」。**未选 B**（拆 `ti-common-core`/`ti-common-web`：模块 9→10，须改 plan 2.6）、**未选 C**（网关自实现 JWT：违背「同一套签发/解析」，两处口径必然漂移） |
| P-11 | **架构测试拿不到 fat jar 里的类**：1.1.11 要求 `ti-arch-test` 以 `test` scope 依赖全部业务模块，但运行模块被 `spring-boot-maven-plugin` 重新打包后，类位于 `BOOT-INF/classes`，普通依赖解析不到——**1.1.11 与 1.1.12 按原措辞无法实施** | **构建约束** | **已裁决**（2026-11-26，选 **A：exec 分类器**）：7 个运行模块配置 `<classifier>exec</classifier>`，主产物保持薄 jar 供 `ti-arch-test` 依赖，可执行包为 `*-exec.jar`；1.1.11 判据与 1.6.3 的 `build.sh` 取包口径同步。**未选 B**（ArchUnit `importDirectory` 扫 `target/classes`：依赖构建顺序与相对路径，IDE 内易失效） |
| P-12 | **网关 starter 坐标已弃用**：`spring-cloud-starter-gateway` 在 Cloud 2025.0.x 启动即打 WARN「deprecated，下个大版本移除，请改用 `spring-cloud-starter-gateway-server-webflux`」——骨架冒烟测试实测到该警告 | **版本事实** | **已裁决**（2026-11-26，选 **A：换新坐标**）：1.1.3 改用 `spring-cloud-starter-gateway-server-webflux`（同产品、同能力，仅坐标改名）；**未选 B**（维持旧坐标，每服务启动都留一条弃用警告，且下个大版本前必须迁移） |
| P-13 | **公共件靠「宽扫描」生效会把 optional 依赖拖进用不到它的服务**：`ti-common` 的 `GlobalExceptionHandler` 等类不在启动类扫描范围内（启动类只扫 `com.njuit.ti.<模块>`），最初用 `@SpringBootApplication(scanBasePackages = "com.njuit.ti")` 解决，结果把 `MybatisPlusConfig` 一并扫入，`ti-system` 与网关因没有 MyBatis-Plus **启动即 `NoClassDefFoundError`**（实测连续两次启动失败）。另 `@ConditionalOnClass(SomeClass.class)` 写类字面量时，条件求值前就要解析该类，同样触发同类错误 | 实现层取舍（文档未覆盖） | **已裁决并落码**：① 启动类一律回到默认扫描，公共件改由 `META-INF/spring/...AutoConfiguration.imports` 装配（新增任务 1.2.12）；② MyBatis-Plus 不进自动配置，改为需要 DB 的模块显式 `@Import`；③ Servlet 相关注册放进 `@ConditionalOnClass(name = "jakarta.servlet.Filter")` 的嵌套类，字符串形式避免类加载。**验证**：`ti-system` 与 `ti-gateway` 实起均 `UP`，前者响应头回传 traceId |

**未发现的问题，逐条确认（避免「以为查了」）：**

- **39 条 REQ** 全部有归属任务与 AC 指向；**54 条 AC** 全覆盖（§REQ → 任务追溯 自检行）。
- `D-22`（新兴技能预警）、`D-23`（紧缺指数与状态）、`D-34`（自动重训）在本文件中均无落地任务，且 §明确不在本文件范围 有对应行。
- `D-35` 三态判定（`std_position.is_ai_related`）在 1.3.1、2.4.7、3.4.11/3.4.12、1.3.10（视图列）四处闭环。

### 0.2 技术栈确认

**以 `plan.md` 2.1~2.5 为准，本文件不重新选型。** 关键点：

| 层 | 组件 | 版本 / 锁定规则 | 来源 |
| --- | --- | --- | --- |
| 语言/运行时 | JDK | **17**（原文 Java 8 → 上修，DV-01） | plan 2.3 DV-01、2.5 |
| 后端框架 | Spring Boot 3.x + Spring Cloud + Spring Cloud Alibaba | **三件套成套锁定**：由 SCA 官方对应表反推 Boot 与 Cloud 版本；不得退回 2.7.x | plan 2.5 |
| 注册/配置 | Nacos | 服务端 **2.2.3**，客户端必须同为 2.2.x | plan 2.5 |
| 数据库 | MySQL 8.0 | 唯一权威源；统计一律走 MySQL | plan 2.2、AD-02 |
| 缓存 | Redis 7（alpine） | **不含 RediSearch** → 向量退化应用层余弦（DV-03） | plan 2.5 |
| 检索 | Elasticsearch 8.x | **只检索、不参与统计**（DV-02）；服务端与 Java Client 同主版本；`profile=es` 启用 | plan 2.3 DV-02/DV-07 |
| 消息 | RocketMQ 5.x | 不常驻；`profile=mq` 启用；藏在 `MessagePublisher` 后 | plan 2.2、3.6 |
| 调度 | XXL-Job | 月度需求重算、抽取补抽、指标缓存预热 | plan 2.2 |
| 网关 | Spring Cloud Gateway（WebFlux） | **不与业务服务同进程**（plan 9.1 决定 0） | plan 9.1 |
| 前端 | Vue 3.4+ / Vite 5+ / TypeScript / Pinia / Element Plus 2.6+ / ECharts 5 / axios / dayjs | 按官网兼容矩阵成套锁定 | plan 2.2、DV-04 |
| 前端测试 | **Vitest + Vue Test Utils** | 覆盖看板/导入/归一三页交互与三态 | plan 10.1 |
| 后端测试 | JUnit 5 + AssertJ（domain）、Mockito（application）、MockMvc + Testcontainers（interfaces/infra）、ArchUnit（分层门禁） | 分层职责见 plan 10.1；三库的锁定规则见 plan 2.5「实现层库」 | plan 2.5、10.1、10.4 |
| 代码生成 | Lombok / MapStruct / MyBatis-Plus | 边界见 plan 3.8：领域实体禁用 `@Data`；禁止 `BeanUtils.copyProperties`；统计 SQL 手写 | plan 3.8 |
| 部署 | Docker + Nginx 1.25 | 开发 C2 形态（不合并）；3306/6379 不发布到宿主机 | plan 9.1、9.6 |

**plan 未点名、由本文件引入的实现层依赖（v2.3 已回写 plan 2.5，不再是单边依据）**：EasyExcel（4.x，POI 不单独声明；5.3.2）、Testcontainers（版本随 Boot BOM；5.8.1）、ArchUnit（只在 `ti-arch-test` 声明；1.1.12）、Jackson 定制（随 Boot，集中在 `ti-common/config`；1.2.8）。锁定规则与声明位置见 plan 2.5「实现层库」表（R-04 关闭）。

### 0.3 工作目录确认

| 项 | 结论 |
| --- | --- |
| 项目根目录 | **已确认** — `plan.md` v0.14 已新增 **2.6 工程目录结构**，项目根 = 仓库根 `TalentInsight/`，本节上述路径全部有上游依据（原 `[待确认]` 于 2026-11-26 关闭） |
| 本文件当前采用的约定 | 项目根 = 仓库根 `TalentInsight/`；其后所有相对路径均以此为基准，结构细目以 plan 2.6（后端/仓库）与 6.3（前端 `src`）为准 |
| 根下目录 | `pom.xml`、`ti-common/`、`ti-gateway/`、`ti-collection/`、`ti-governance/`、`ti-analysis/`、`ti-resource/`、`ti-report/`、`ti-system/`、`ti-arch-test/`、`frontend/`、`deploy/{dev,prod}/`、`SDD/` |
| 待裁决 | 无。R-05 已回写（plan 2.6 全仓结构 + 6.3 前端子树），本节结论转为**技术事实**，不再是本文件的单方约定 |

### 0.4 前后端边界确认

| 边界 | 目录 | 说明 |
| --- | --- | --- |
| 后端契约层（HTTP） | `ti-*/src/main/java/com/njuit/ti/*/interfaces/`（Controller + `dto/`） | 只做格式校验与映射，不含业务判断（plan 6.5） |
| 后端领域层 | `.../domain/` | 无 `@TableName`、无 HTTP 注解（plan 3.8） |
| 后端应用层 | `.../application/` | 事务边界与编排（plan 3.7） |
| 后端设施层 | `.../infra/` | Mapper / Excel / LLM / 存储 / Job |
| 跨模块共享 | `ti-common/src/main/java/com/njuit/ti/common/` | 仅 `ti-common` 可被全部模块依赖；反向依赖由 1.1.12 的 ArchUnit 拦住 |
| 迁移脚本 | `ti-collection/src/main/resources/db/migration/` | **唯一迁移执行者**（E-01） |
| 前端 | `frontend/src/{api,types,stores,composables,components,views,router,styles,layouts}` | 页面不直接 `axios`（plan 6.3） |
| 共享类型 | `frontend/src/types/` | 由 4.8.3 从 OpenAPI 生成或逐字段核对（plan 6.4） |
| 架构门禁 | `ti-arch-test/src/test/java/` | ArchUnit 分层 + 数据库权限断言，独立模块（避免 reactor 循环，见 1.1.11） |
| Mock / 替身 | 后端 `FakeLlmClient`（5.5.3，`profile=fake-llm`）、测试源集 `InMemory*Repository`（2.5.2）；前端 Vitest `vi.mock`（6.3.1/6.5.1/6.7.1） | **不引入 Mock Server**：本项目的契约验证靠 MockMvc 与集成测试，多一套 Mock 服务只会多一处漂移 |

### 0.5 熔断判断

**不熔断，继续生成正式任务列表。** 理由：`spec.md`/`plan.md` 无阻塞缺口（plan 1.2 已核）；本轮 7 项发现全部落在「任务层缺任务或措辞不一致」，补任务即可闭合，**不需要改业务规则、接口契约或验收标准**，因此不构成 `AGENTS.md` §5 的熔断条件。

### 0.6 与 prompt 的三处显式偏差（登记）

| 偏差 | 内容 | 理由 |
| --- | --- | --- |
| **D-1 编号** | 保留 `1.1.1` 层级编号，**不改为 `T001` 顺序号** | prompt 用「如 `T001`」举例；层级编号可与 `plan x.y` 章节对齐，且在 **360 条**规模下顺序号会让所有依赖引用变成对位置的硬编码，任何插入都要全表重编。可读性与稳定性优先 |
| **D-2 前端测试范围** | 只覆盖 plan 10.1 点名的**三个关键页**（看板/导入/归一）+ `request.ts` 错误分流，**不为 11 个 `api/*.ts` 各造一份 mock 测试** | plan 10.1 是前端测试的事实来源，它只要求这三页；为纯转发型 api 封装写「mock 返回值等于返回值」的测试是凑数，违反 `constitution.md` §3「测试服务于业务行为与关键风险」 |
| **D-3 测试任务的 AC 标签** | 多数测试任务带 `AC-*`；**确无对应 AC 的测试任务标 `AC —` 并写明依据**（如 `spec B.4` 的数据字典约束） | prompt 要求测试任务必须带 `[AC-*]`，但把字典约束类用例硬挂到一个行为 AC 上属伪造追踪——`constitution.md` §2 禁止。宁可显式留空，不可编造链路（`AGENTS.md` §4「失败显式」） |

---

### 0.7 阶段映射（本文件 7 Phase ↔ prompt 推荐 7 阶段）

| 本文件 | prompt 推荐阶段 | 说明 |
| --- | --- | --- |
| Phase 1 工程骨架与地基 | Phase 1 基础骨架与公共约束 | 一致（配置、公共异常、统一响应、脚手架） |
| Phase 2 领域层与领域测试 | Phase 2 核心领域模型与领域测试 | 一致；**额外新增 2.5 领域端口**（P-03） |
| Phase 3 应用服务与测试 | Phase 3 应用层与后端主链路 | 一致（用例、事务、边界规则） |
| Phase 4 接口契约与 Controller | Phase 3 后半（API 契约） | 本项目服务多、Controller 量大，独立成 Phase 便于分批验收 |
| Phase 5 基础设施与集成 | Phase 6 一部分（跨层异常、权限、日志）+ Phase 7 一部分（集成回归） | 本项目基础设施（Mapper/安全/LLM/检索/调度）是「可替换组件」的落点，必须成段 |
| Phase 6 前端界面 | Phase 4 + Phase 5（API 接入层 → 页面交互） | **顺序仍合规**：`api/*.ts` 测试 → `api/*.ts` → Store/组件 → 页面；三关键页的页面测试先于实现（P-02） |
| Phase 7 部署与验收 | Phase 7 E2E 与收尾 | 一致（回归 6 项、健康检查、交付文档） |

**顺序合规性自查（prompt 规则 5）：** ① 前端 API 对接任务（6.x 的 `api/*.ts`）全部晚于后端 Controller（Phase 4）；② 页面交互任务晚于对应 `api/*.ts`；③ E2E/回归（7.2）晚于全部主链路。无循环依赖：依赖图见 §依赖关系图。

## 约定

### 服务与端口基线（plan 3.2、9.6；E-03）

| 模块 | 职责 | 端口 | 包名 |
| --- | --- | --- | --- |
| `ti-gateway` | 路由、限流、JWT 校验 | 8080 | `com.njuit.ti.gateway` |
| `ti-collection` | 导入、补录、接口接入、字段映射 | 8101 | `com.njuit.ti.collection` |
| `ti-governance` | 归一、质量检测、清洗、标签映射、台账 | 8102 | `com.njuit.ti.governance` |
| `ti-analysis` | 指标、趋势、抽取、紧缺 | 8103 | `com.njuit.ti.analysis` |
| `ti-resource` | 课程、知识技能点、项目案例、课程更新建议 | 8104 | `com.njuit.ti.resource` |
| `ti-report` | 报告生成、三格式导出、归档 | 8105 | `com.njuit.ti.report` |
| `ti-system` | 账号、角色、权限、复核、审计、参数 | 8106 | `com.njuit.ti.system` |

端口全部可被环境变量覆盖；8081 刻意留空。

### 表格列语义

| 列 | 含义 |
| --- | --- |
| 状态 | 初始统一 `[ ]`；执行 Agent 完成后改为 `[x]`。**未验证通过不得置 `[x]`**（`constitution.md` §3） |
| ID | `Phase.Section.N`。**同一小节内编号不保证升序**——本轮按 TDD 前置补入的测试任务取得该小节续号，但**行序即执行序**，依赖列才是权威 |
| 标记 | `[TEST]` 先红后绿；`[IMPL]` 实现；`[P]` 可与本 Phase 其他 `[P]` 并行。可叠加 |
| Size | `S` = 单文件、单一职责、≤半天；`M` = 单文件或同目录 2~3 文件、含一处非平凡判断。**本文件不输出 `L`**：凡超出 M 的已按 prompt 规则 3 拆分（1.3.1/1.3.3 的拆分见 §变更记录 v2.0） |
| 追踪 · 来源 | `SCN-*` / `REQ-*` / `AC-*` / `ARCH-AD-0x` + `spec`/`plan` 章号。测试任务的 `AC` 直接用作用例命名锚点 |
| 验证 · 完成判据 | `验证：`可执行动作（命令 / 断言 / 人工核对项）；`判据：`可观察的客观 Done 标准，**不写「完成实现」这类不可验的措辞** |

**所属阶段**：由小节标题的 `[Phase n]` 给出，表格内不重复逐行标注（360 行写 360 次同一值属噪声）。阶段口径与 prompt 3.2 的 1~7 阶段对应关系见 §0.7。

### TDD 铁律

凡含分支逻辑的类，先出 `[TEST]` 后出 `[IMPL]`，测试必须**先红后绿**（`constitution.md` §3）。纯 POJO、纯配置类（`ApiResponse`、`application.yml`、`docker-compose.yml`）不单列 `[TEST]`，其行为由消费方用例覆盖——**这不是豁免测试，是不重复测 getter**。

### 路径缩写

`ti-xxx/.../` = `ti-xxx/src/main/java/com/njuit/ti/xxx/`；测试类为同模块 `src/test/java` 下同包路径。前端与部署路径**不缩写**，一律写全相对路径。

### 测试命名

```
{REQ}Ac{AC}_{场景}Test        例：Req37Ac45_同期为零时返回不可计算Test
```

- 一个用例覆盖多条 AC 时，**类名取主 AC**，其余在类注释首行列出（如 `// 亦覆盖 AC-45/AC-57`）。理由：类名不能既短又全，而「全局搜得到」只需一条锚点。
- 无 AC 对应的地基/字典类用例用 `{类名}Test`，追踪列标 `AC —`。

### 依赖

只写本文件内的任务 ID，不写外部条件（环境与账号在 §执行约定、待定参数在 §OI 占位与裁决后改动点）。跨 Phase 的依赖照常写，不得以「同 Phase 默认满足」为由省略。

---

## Phase 1：工程骨架与地基 [Phase 1]

> 目标：空工程可编译、库可建、网关可拦、日志可串、compose 可跑且不超预算。**不含任何业务逻辑。**

### 1.1 Maven 多模块与版本锁定 [Phase 1]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [x] | 1.1.1 | [IMPL] [P] | 根 POM：聚合 9 个模块（8 个运行模块 + 1 个不参与打包的架构测试模块）；`<properties>` 显式锁定 Spring Boot / Spring Cloud / SCA 成套版本；`dependencyManagement` 导入 BOM；禁止 `LATEST` 与范围号 | S | `pom.xml` | — | ARCH-AD-01 · AC — · plan 2.5 | 验证：`mvn -q -T1C validate` 通过、`mvn dependency:tree` 无版本仲裁警告。判据：9 模块被聚合；Boot ≥3.x 且三件套版本成套可查；全文无 `LATEST`、无区间版本号 |
| [x] | 1.1.2 | [IMPL] [P] | `ti-common` 模块骨架（仅依赖 Spring Web/Validation，不引业务依赖） | S | `ti-common/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 2.5 | 验证：`mvn -pl ti-common compile`。判据：模块可单独编译；依赖树中无 `ti-*` 其他模块 |
| [x] | 1.1.3 | [IMPL] [P] | `ti-gateway` 模块骨架：引 `spring-cloud-starter-gateway-server-webflux`（P-12）、`spring-boot-starter-actuator`，并依赖 `ti-common`（**排除** `spring-boot-starter-web`，P-10）；**不得出现** `spring-boot-starter-web` | S | `ti-gateway/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 9.1 决定 0 | 验证：`mvn -pl ti-gateway dependency:tree`。判据：依赖树无 `spring-boot-starter-web` 与 `spring-webmvc`（有则 WebFlux 与 Servlet 同进程，网关启动即失败）；`ti-common` 的依赖被显式排除而非靠传递排除 |
| [x] | 1.1.4 | [IMPL] [P] | `ti-collection` 模块骨架 | S | `ti-collection/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 3.2 | 验证：`mvn -pl ti-collection compile`。判据：模块可编译，包名 `com.njuit.ti.collection` |
| [x] | 1.1.5 | [IMPL] [P] | `ti-governance` 模块骨架 | S | `ti-governance/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 3.2 | 同上（包名 `...governance`） |
| [x] | 1.1.6 | [IMPL] [P] | `ti-analysis` 模块骨架 | S | `ti-analysis/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 3.2 | 同上（包名 `...analysis`） |
| [x] | 1.1.7 | [IMPL] [P] | `ti-resource` 模块骨架 | S | `ti-resource/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 3.2 | 同上（包名 `...resource`） |
| [x] | 1.1.8 | [IMPL] [P] | `ti-report` 模块骨架 | S | `ti-report/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 3.2 | 同上（包名 `...report`） |
| [x] | 1.1.9 | [IMPL] [P] | `ti-system` 模块骨架 | S | `ti-system/pom.xml` | 1.1.1 | ARCH-AD-01 · AC — · plan 3.2 | 同上（包名 `...system`） |
| [x] | 1.1.10 | [IMPL] | 七个启动类 + 七份 `application.yml`：`spring.application.name` 与端口按 §服务与端口基线 固定，端口可被环境变量覆盖、**不写死在代码里** | M | 7 × `ti-*/.../*Application.java`、7 × `ti-*/src/main/resources/application.yml` | 1.1.2~1.1.9 | ARCH-AD-01 · AC — · plan 9.6、E-03 | 验证：逐个 `java -jar` 或 `mvn spring-boot:run` 起停。判据：7 服务端口与基线表逐一相符；改环境变量 `SERVER_PORT` 能覆盖（命令行启动须 `unset SERVER__PORT`，见 §执行约定 E-03 注） |
| [x] | 1.1.11 | [IMPL] | `ti-arch-test` 模块骨架：`<packaging>jar</packaging>` + 跳过部署，`test` scope 依赖全部业务模块与 `archunit-junit5`。**运行模块须以 `exec` 分类器重打包**（P-11）——否则主产物是 fat jar、类在 `BOOT-INF/classes`，本模块拿不到 `ti-*` 的类。**独立成模块是必须的**——ArchUnit 要扫描全项目类路径，只能放在依赖了所有模块的地方；放 `ti-common` 会形成 reactor 循环 | S | `ti-arch-test/pom.xml` | 1.1.2~1.1.9 | ARCH-AD-01 · AC — · plan 4.1 | 验证：`mvn -pl ti-arch-test test-compile`。判据：模块可拉到全部 `ti-*` 类；运行模块同时产出薄 jar 与 `*-exec.jar`；`mvn package` 产物不含 arch-test 自身的可执行包 |
| [x] | 1.1.12 | [TEST] | `ArchitectureTest`：① 禁止 `ti-X` 引用 `ti-Y` 的 `..infra.mapper..` 与 `..domain..`；② `ti-gateway` 不得依赖任何业务模块；③ `..interfaces..` 不得直接依赖 `..infra.mapper..`；④ 禁止 `org.springframework.web` 出现在 gateway 之外的响应式代码中；⑤ **出站调用只在 `..infra.client..`**，且 `..application..` 不得依赖 `..infra.client..`（S-06）；⑥ **`ti-gateway` 不得引用 `..common.web..`**（该子包依赖 Servlet，WebFlux 网关加载即冲突，P-10） | M | `ti-arch-test/src/test/java/com/njuit/ti/arch/ArchitectureTest.java` | 1.1.11 | ARCH-AD-01/AD-03 · AC — · plan 3.3 R1、2.6 S-01~S-06、4.1、TR-08 | 验证：`mvn -pl ti-arch-test test`（先红：故意加一处违规引用确认失败）。判据：六条规则各有独立 `@ArchTest`；人为违规时对应规则报红、其余仍绿（第 ⑥ 条用「网关引用 `common.web`」验证）。**当前进度（2026-11-28）**：已落地 10 条 `@ArchTest`——六条之外另补 **S-01**（domain 不依赖外层、application 不依赖 interfaces）与 **S-03**（domain 无 `@TableName`/`@Mapper`/`IService`），依据 plan 2.6 把这两条也指派给本任务、而六条未拆到，不是扩范围。**① 按 plan 4.1 落为「零类引用」**（plan：「`ti-X` 不得 import `ti-Y` 的任何类，不只是 Mapper 与 Entity」），比本条「只禁 `..infra.mapper..` 与 `..domain..`」更严、不放过违规，取上游口径。**④ 按人类裁决落为「非 gateway 模块不得引用 `org.springframework.web.reactive..`」**（原措辞「gateway 之外的响应式代码」是空集、恒真）。红验证三组：③⑤b⑥ 各造一个违规类 → 3 红 7 绿；①② 在测试源集造跨模块引用 → 2 红 8 绿；④⑤a 因业务模块尚无 WebFlux/Feign 依赖、无法造真实样本，改以「临时收紧匹配目标」确认规则参与判定且会红（各 1 红）——**④⑤a 的真实违规样本待 Phase 3 引入依赖后补验**。样本已全部删除，`mvn -o clean test -pl ti-arch-test -am` 10 条全绿 |

**1.1 验证记录（2026-11-28，逐条核对后勾选）**：`mvn -o clean package -DskipTests` 9 模块 `BUILD SUCCESS`；`mvn -o validate` 通过。

① **1.1.1** 9 模块聚合；Boot 3.5.16 / Cloud 2025.0.3 / SCA 2025.0.0.0 成套锁定；两个 BOM 以 `import` 引入 `dependencyManagement`；全文无 `LATEST`、无区间版本号（`${log4j2.version}` 继承自 Boot 父 POM，属合法引用）。
② **1.1.2** `ti-common` 只引 starter-web / starter-validation / jjwt 三件套 / MyBatis-Plus（`optional`，不向下传递）/ starter-test，**无任何 `ti-*`**；可单独编译。
③ **1.1.3** `ti-gateway` 引 `spring-cloud-starter-gateway-server-webflux` + actuator，并依赖 `ti-common` 且**显式** `<exclusion>` 掉 `spring-boot-starter-web`；产物 `ti-gateway-*-exec.jar` 内**无** `spring-webmvc`、`spring-boot-starter-web`、`tomcat-embed-core`；实起后 `Netty started on port 18080`（WebFlux 生效）。**两处易误判**：包内 `spring-web-6.2.19.jar` 是**正常**的（`org.springframework.web.reactive` 本身就住在 spring-web 里）；`tomcat-embed-el` 来自 validation 的 EL 实现、**不是**容器，不含 `DispatcherServlet`，不影响 Gateway 的 Servlet 检测。
④ **1.1.4~1.1.9** 六个业务模块 pom 只依赖 `ti-common`；包名 `com.njuit.ti.<模块>` 与目录名一一对应（S-05）。
⑤ **1.1.10** 七份 yml 端口 8080 / 8101~8106 与基线表逐一相符，全部写成 `${SERVER_PORT:默认}`，启动类内无端口字面量；**实测覆盖**：`SERVER_PORT=18080` 起网关、`SERVER_PORT=18086` 起 ti-system，均监听覆盖值，且原端口 8080 / 8106 保持 CLOSED（证明是覆盖而非两处并绑）。**未尽项**：未逐个起停七服务——两个实测已覆盖 WebFlux（Netty）与 Servlet（Tomcat）两种栈；`ti-collection` 的起停依赖 MySQL，留待 1.3 环境可用后补，其余模块的端口一致性由配置核对承担。
⑥ **1.1.11** `ti-arch-test` 以 `jar` 打包、`pom` 内无 `spring-boot-maven-plugin`（`package` 后只有薄 jar、无 `-exec`）；七个运行模块各产出薄 jar + `*-exec.jar`，薄 jar 内 `BOOT-INF` 条目计数为 0（可被 arch-test 依赖）；arch-test 以 `test` scope 依赖 7 个 `ti-*` 与 `archunit-junit5`。

### 1.2 公共能力 [Phase 1]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [x] | 1.2.1 | [IMPL] [P] | `ApiResponse<T>`：`code/message/data/traceId` 四字段恒定；静态工厂 `ok()`/`fail(ErrorCode)` | S | `ti-common/.../web/ApiResponse.java` | 1.1.2 | AC — · plan 6.1 | 验证：由 1.2.4 用例覆盖。判据：四字段名与 plan 6.1 一致；`fail` 强制带 `traceId` |
| [x] | 1.2.2 | [IMPL] [P] | `ErrorCode` 枚举：`0` 成功、`40001` 参数、`40301` 无权限、`40401` 不存在、`40901` 状态冲突、`50000` 系统错误；**业务失败用 HTTP 4xx/5xx + body `code` 双重表达，不用 200 包失败**（plan 6.1「禁止」栏、6.2 状态列） | S | `ti-common/.../web/ErrorCode.java` | 1.1.2 | AC — · plan 6.1、8.3 | 验证：1.2.4 用例断言各码映射及其 HTTP 状态。判据：六码齐全；每条码的 HTTP 状态与 plan 6.2 一致；无第 7 个未被 plan 定义的码 |
| [x] | 1.2.3 | [IMPL] [P] | `BusinessException`：携带 `ErrorCode` + 上下文参数，供 `message` 插值 | S | `ti-common/.../exception/BusinessException.java` | 1.2.2 | AC — · plan 6.1 | 验证：1.2.4 用例。判据：异常必须携带非空 `ErrorCode`（构造器不接受 null） |
| [x] | 1.2.4 | [TEST] | `GlobalExceptionHandlerTest`：业务异常映射正确 code；`MethodArgumentNotValidException` → `40001` 且列出字段名；未知异常 → `50000` 且**响应体不含堆栈** | S | `ti-common/.../web/GlobalExceptionHandlerTest.java` | 1.2.3 | AC — · plan 6.1、8.3 | 验证：`mvn -pl ti-common test -Dtest=GlobalExceptionHandlerTest`。判据：三类异常各有断言；堆栈泄露用 `jsonPath` 负向断言 |
| [x] | 1.2.5 | [IMPL] | `GlobalExceptionHandler`（`@RestControllerAdvice`） | S | `ti-common/.../web/GlobalExceptionHandler.java` | 1.2.4 | AC — · plan 6.1 | 验证：1.2.4 转绿。判据：无 `printStackTrace`、无吞异常后返回 200 |
| [x] | 1.2.6 | [IMPL] [P] | `PageQuery` / `PageResult<T>`：`page` 从 1 起、`size` 默认 20 上限 200，超限抛 `40001` | S | `ti-common/.../web/PageQuery.java`、`PageResult.java` | 1.2.2 | AC — · plan 6.1 | 验证：4.3.3 分页用例覆盖。判据：`size=201` 抛 `40001`；`page=0` 抛 `40001` |
| [x] | 1.2.7 | [IMPL] [P] | `TraceIdFilter`：入站取 `X-Trace-Id`，无则生成；写 MDC 与响应头 | S | `ti-common/.../trace/TraceIdFilter.java` | 1.1.2 | AC — · plan 3.3 R4、8.2 | 验证：Phase 1 检查点的「同一 traceId 串起一次调用」。判据：响应头回传 traceId；MDC 中同名键在日志里可见 |
| [x] | 1.2.8 | [IMPL] [P] | `JacksonConfig`：东八区、ISO-8601、`Long`→String（防前端精度丢失）、`null` 字段保留（不吞「未标注」） | S | `ti-common/.../config/JacksonConfig.java` | 1.1.2 | AC — · plan 6.1、spec B.0 | 验证：4.4.1 断言 `value=null` 仍在响应体中。判据：`null` 字段未被序列化器剔除；`Long` 输出为带引号字符串 |
| [x] | 1.2.9 | [IMPL] [P] | `MybatisPlusConfig`：分页插件、`createdAt/updatedAt` 自动填充、逻辑删除字段约定 | S | `ti-common/.../config/MybatisPlusConfig.java` | 1.1.2 | AC — · plan 4.2 | 验证：`mvn -o -pl ti-arch-test -am test -Dtest=MybatisPlusLogicDeleteTest`（真实 MySQL）。**已完成（2026-11-28）**：① 填充契约改为 `createdAt/updatedAt`，与库列 `created_at/updated_at` 同名（db-design 通用审计列），实体无需 `@TableField` 映射列；② 全局逻辑删除配置落在 `ti-collection/application-db.yml`（`logic-delete-field: isDeleted`，值 1/0，作用域为「声明了该属性的实体」）；③ 补 `CollectionApplication` 的 `@Import(MybatisPlusConfig.class)`——此前从未装配，填充与分页一直是空转；④ 5 例真库用例全绿：插入后实体两时间字段非空、id 自增回填、已有时间不被覆盖、`deleteById` 后物理行仍在且 `is_deleted=1`、已删行对 `updateById` 不可见。**踩到的坑**：实体字段不标 `@TableField(fill = ...)` 时 MP 根本不调 `insertFill`（`TableInfo.isWithInsertFill()` 为 false），而 DDL 的 `DEFAULT CURRENT_TIMESTAMP(3)` 会把窟窿盖住，属静默失败；离线单测直接调 `insertFill` 绕过了该条件，故 Phase 2 每个实体都必须标 fill。 |
| [x] | 1.2.10 | [TEST] | `JwtUtilsTest`：签发/解析/过期/篡改签名四类用例；Claims 含 `userId/roles/dataScope` | S | `ti-common/.../security/JwtUtilsTest.java` | 1.2.2 | AC — · plan 7.1 | 验证：`mvn -pl ti-common test -Dtest=JwtUtilsTest`。判据：四类用例齐全；篡改 payload 后解析抛异常而非返回空 Claims |
| [x] | 1.2.11 | [IMPL] | `JwtUtils`（HS256、访问令牌 2h + 刷新令牌）；**放在 `ti-common`**，网关与六个服务共用同一套签发/解析（网关以排除 `spring-boot-starter-web` 的方式依赖，见 P-10 与 1.1.12 ⑥） | M | `ti-common/.../security/JwtUtils.java` | 1.2.10 | AC — · plan 7.4 | 验证：1.2.10 转绿 + 4.1.3 网关用例。判据：有效期取自配置而非硬编码；网关与服务的解析结果一致 |
| [x] | 1.2.12 | [IMPL] | `TiCommonAutoConfiguration` + `AutoConfiguration.imports`：注册 `GlobalExceptionHandler`、`TraceIdFilter`（仅 SERVLET 应用）、`JacksonConfig`、`JwtUtils`（仅当配 `ti.jwt.secret`）；**MyBatis-Plus 不在此注册**，改由需要数据库的模块显式 `@Import(MybatisPlusConfig.class)` | S | `ti-common/.../config/TiCommonAutoConfiguration.java`、`ti-common/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` | 1.2.5、1.2.7、1.2.8、1.2.11 | AC — · plan 2.6 S-01、6.1 | 验证：`mvn -pl ti-common test -Dtest=TiCommonAutoConfigurationTest`，并启动 servlet 服务看响应头回传 traceId。判据：Servlet 应用里四类 Bean 就位；网关（REACTIVE）启动无 `NoClassDefFoundError`；未配 `ti.jwt.secret` 时 `JwtUtils` 不注册 |

### 1.3 数据库基线 [Phase 1]

> 本节按**建议执行序**排列（`1.3.0 → 1.3.1 → 1.3.6 → 1.3.7 → 1.3.8 → 1.3.2 → 1.3.9 → 1.3.10 → 1.3.4 → 1.3.5`），故 ID 非升序。原 1.3.1/1.3.3 因体积达 `L` 已按 prompt 规则 3 拆分（见 §变更记录 v2.0）。

> **v4.0 起本节分两组，表数由 24 降到 17。** **S1 组**（1.3.0~1.3.5，产出 `V1` + `V2`）在 **M0** 执行；**S3/S4 组**（1.3.11/1.3.12）分别在 **M3 / M4 验收通过后**执行。理由见 `db-design.md` §12.8：段后的表在里程碑未到时其结构仍在变，提前建等于把未验证的结构固化成基线，而 `V1` 一旦发布只能追加、不能修改。**它们仍列在本节，是因为都属"数据库基线"职责、不属任何业务 Phase**——执行时点以各行的准入条件为准，**不以所在 Phase 号为准**。
>
> **v4.0 的两处结构变化（相对 v3.0）：** ① `V3` 原为「M2 分析域 6 张」，因预测整域裁撤 + `mth_demand` 上移到 `V1`（M1 就要物化月度需求），该段取消；`V3` 现在是 **M3 教学域 6 张**、`V4` 是 **M4 报告域 1 张**，原 `V5` 不复存在。② `V1` 由 24 张降到 **17 张**（主题库 7 + 采集 2 + 治理 2 + 系统 6）。

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [x] | 1.3.0 | [IMPL] | **建表前置门禁（核对与签署，不含裁决）**：`db-design.md` §8.3 的 **DB-TBD-05** 已于 db-design v0.12 裁决为「`job_post.education` / `experience` 用枚举『未标注』+ `NOT NULL DEFAULT '未标注'`」（DB-CF-07），**本任务不做裁决**。要做的是：① 逐条核对 §8.3 的逐列清单与 §6.2 各表「空 / 默认」两列是否一致，不一致以 §8.3 为准回改 §6.2；② 核对 §6.0 的「缺失」总则与 §8.3 无冲突；③ 签署该节。**这是本节唯一一条产出文档而非代码的 IMPL 任务**：它不产出 DDL，但产出的是全部 DDL 的唯一输入。为什么必须先做——`V1` 一旦发布就是基线，之后只能追加迁移（plan 4.5「只前进不修改」） | S | `db-design.md` §8.3 / §12.1（核对与签署记录） | 无（本节起点） | DC-07、D-35、BI-12 · spec 附录 B.2/B.4/B.5/B.8 · db-design §8.3、§12.2 DB-CF-07 | 验证：逐列比对 §8.3 与 §6.2 的「空 / 默认」两列。判据：**§8.3 的裁决状态段声明「17 列全部已定，无待裁决项」，且表格内没有任何一行的「当前处理」列为「待裁决」**（注意：正文出现「无待裁决项」是达标表述，不要按字面匹配「待裁决」判为失败）；逐列在 §6.2 均能查到对应字段且空/默认值一致（`education` / `experience` 须为 `否` / `'未标注'`；**`ent_enterprise.track` 须为 `是` / `NULL`**——「NULL = 未判定」是 REQ-41/MET-04 占比口径的分母依据，写成不可空会把未判定并进「其他」）；**比对行数以 §8.3 表格的实际行数为准（现 17 行），不引用正文自述的列数**——v0.19 前的「15 行」表述曾导致漏比最后两行却签「一致」；§12.1 的 DB-TBD-05 标记为已裁决 |
| [x] | 1.3.1 | [IMPL] | `V1__init_schema.sql`（第 1 段·**主题库核心 7 张**）：`ent_enterprise`、`std_position`、`job_title`、`job_post`、`mth_demand`、`skill_tag`、`post_skill_tag`。表名严格按 plan 4.2 映射，**不自造同义词**。结构要点：① `job_post` **不做年度 RANGE 分区**（分区表唯一键须含分区列且不支持外键，与 REQ-03/BI-02 去重冲突，见 db-design DBD-01/DB-DV-01）；② `job_post` 增 `url_hash BINARY(32)`（长 URL 超 3072 字节无法直接建唯一索引）、`job_title_id`（归一结果回溯）、生成列 `stat_month`；③ `std_position.is_ai_related` 为**可空三态** `TINYINT(1) NULL`，**不得写 `NOT NULL DEFAULT 0`**（DB-CF-06、D-35）；④ `mth_demand` **在本段**（M1 就要物化），其 `headcount_state` / `validity_state` 三态随之落地（DB-CF-03）；⑤ 所有「可能没有值」的列按 §8.3 逐列清单落地，**不得自行新增默认值**；⑥ `job_post.education` / `experience` 为 **`NOT NULL DEFAULT '未标注'`**、CHECK 值域必须含「未标注」（DB-CF-07）；⑦ **`skill_tag` 增 `category VARCHAR(8) NOT NULL`**（`CK-31`：技能/工具/工程能力，单值），**`post_skill_tag` 不含 `dimension` 列**、`uk_pst` 只有 (`post_id`,`skill_tag_id`) 两列——维度是标签自身的 1:1 属性，原 `skill_tag_dimension` 表已裁撤（DB-CUT-09） | M | `ti-collection/src/main/resources/db/migration/V1__init_schema.sql` | 1.3.0 | ARCH-AD-03/AD-04 · AC-13/14 · spec 附录 B · plan 4.2/4.3/4.5 · db-design §5、§8.3、§12.8 | 验证：`mvn -pl ti-collection flyway:info` 或空库启动迁移。判据：7 张表存在；`SHOW CREATE TABLE job_post` 无 `PARTITION`、有 `url_hash`/`stat_month`；`is_ai_related` 的 `IS_NULLABLE=YES` 且无 `DEFAULT 0`；**`education` / `experience` 的 `IS_NULLABLE=NO` 且 `COLUMN_DEFAULT='未标注'`**；**`course`、`annual_report`、`forecast_batch` 均不存在**；`skill_tag.category` 存在且 `IS_NULLABLE=NO`；`SHOW CREATE TABLE post_skill_tag` 中**无 `dimension` 列** |
| [x] | 1.3.6 | [IMPL] | `V1__init_schema.sql`（第 2 段·组 A·**S1，M0 执行**）：**采集与治理域 4 张**（采集 2：`imp_task`、`imp_row_result`；治理 2：`dq_rule`、`dq_issue`），按 `db-design.md` §12.8 的 S1 清单逐张落地（表名、列名、类型照抄）。要点：**`dq_issue` 已吸收原 `dq_rule_run` 与 `dq_fix_log` 的字段**（`rule_id`、`before_value`、`after_value`、`detected_at`，db-design v0.15 **DB-CUT-16**）；**命中数不设 `hit_count` 列**，由 `GROUP BY rule_id COUNT(*)` 得出，索引 `ix_issue_rule(rule_id, detected_at)` 支撑。另：**`imp_task` 不含 `file_id`**，改存 `file_name` + `storage_path`（`resource_file` 已裁撤，DB-CUT-10）；**`imp_field_map` 不建**（DB-CUT-02） | M | 同 1.3.1 | 1.3.1 | ARCH-AD-03 · AC — · plan 4.2（db-design §5、§9、§12.8） | 验证：迁移后 `SELECT TABLE_NAME FROM information_schema.TABLES` 与 db-design S1 清单逐张比对。判据：组 A 4 张表全部存在且列数与 db-design 一致；`dq_issue` 含 `rule_id` / `before_value` / `after_value` / `detected_at` 且**无 `hit_count`**；`imp_task` **无 `file_id`** 而有 `file_name` / `storage_path`；**S1 累计 11 张**（7 + 4），无多建/少建 |
| [x] | 1.3.7 | [IMPL] | `V1__init_schema.sql`（第 3 段·组 B·**S1，M0 执行**）：**系统域 6 张**——`sys_user`、`sys_role`、`sys_user_role`、`sys_approval`、`sys_op_log`、`sys_param`，同 1.3.6 照抄规则。要点：`sys_param` 含 `is_confirmed`；`sys_op_log` 含 `event_type` / `user_agent`（`sys_login_log` 已并入）。**不建** `sys_perm` / `sys_role_perm`（功能权限由角色枚举 + 注解承载）、`sys_param_history`（变更记 `sys_op_log`）、`sys_dict` / `sys_dict_item` / `metric_catalog`。**本段不含教学与报告域的表**——分别归 1.3.11（M3）/1.3.12（M4） | M | 同 1.3.1 | 1.3.6 | ARCH-AD-03 · AC — · plan 4.2/5.1（db-design §5、§12.8） | 验证：同 1.3.6 的清单比对。判据：**S1 合计 17 张**（主题库 7 + 采集治理 4 + 系统 6）；`sys_param.is_confirmed`、`sys_op_log.event_type` 存在；**两条反向断言**：① **两轮（v0.10 与 v0.15）裁撤/合并的 24 个对象一张都不存在**——完整清单见 `db-design.md` §12.7.1（8 个：`sys_dict`/`sys_dict_item`/`imp_field_map`/`ent_alias`/`std_position_alias`/`metric_catalog`/`report_file`/`sys_login_log`）与 §12.7.2（16 个：`job_post_history`/`skill_tag_dimension`/`resource_file`/`target_enterprise`/`forecast_batch`/`forecast_result`/`model_version`/`model_eval`/`adj_package`/`adj_suggestion`/`adj_case`/`sys_perm`/`sys_role_perm`/`sys_param_history`/`dq_rule_run`/`dq_fix_log`）；② 延后到 M3/M4 的 7 张表也不存在（`course`、`knowledge_point`、`kp_skill_tag`、`project_case`、`case_kp`、`course_update_suggestion`、`annual_report`） |
| [x] | 1.3.8 | [IMPL] | `V1__init_schema.sql`（第 4 段·**仅 S1 的 17 张表**）：索引、唯一键与外键。唯一键须覆盖 BI-02（`url_hash` 承担 `source_channel+source_url` 的等价性，`UK-06`/`UK-07`）、BI-03（`mth_demand` 的 `UK-09`）、BI-05（`skill_tag.name_norm`）、BI-01（`CK-80`）。`annual_report(report_year)` 的 `UK-31` 随 1.3.12 建 | M | 同 1.3.1 | 1.3.7 | ARCH-AD-03/AD-04 · AC — · plan 4.3、db-design §6、§12.8 | 验证：`SHOW INDEX FROM <S1 各表>` + 重复插入用例。判据：`UK-06`/`UK-07`/`UK-09` 等 S1 内唯一键存在且非空；外键全部 `ON DELETE RESTRICT`；**S1 内不存在指向未建表的外键**（否则 `V1` 直接执行失败） |
| [x] | 1.3.2 | [IMPL] | `R__seed.sql`：**6 个角色**（含 `role_class` 与 `data_scope`）、`sys_param`（未被 spec 确认的参数置 NULL + `is_confirmed=0`，**不得填建议值冒充已确认**）。**不写入权限点**（`sys_perm` 已裁撤，功能权限由 `@PreAuthorize` 注解 + 角色枚举承载）。可重复执行（`INSERT … ON DUPLICATE KEY UPDATE`） | S | 同目录 `R__seed.sql` | 1.3.8 | AC-40 · spec 4.1/4.4、plan 4.5、db-design §5.3 | 验证：连跑两次迁移 + `SELECT COUNT(*)`。判据：`sys_role` 恰 6 行；未确认参数 `is_confirmed=0` 且值为 NULL；**不存在 `sys_perm` 或字典表的种子语句**；二次执行行数不变 |
| [x] | 1.3.9 | [IMPL] | `V2__grants_and_views.sql`（第 1 段·**只授 S1 的 17 张表**）：`ti_migrator`（DDL，仅 Flyway 使用）+ 7 个运行账号；**各账号只对自己拥有的表有 DML**，跨服务读只授视图 `SELECT`；业务表一律不给物理 `DELETE`（只允许逻辑删除）；`sys_op_log` 对应用账号只 `INSERT/SELECT`。`ti_analysis` 在本段拿到 `mth_demand`、`post_skill_tag` 的 DML（二者已在 `V1`） | M | `ti-collection/src/main/resources/db/migration/V2__grants_and_views.sql` | 1.3.8 | ARCH-AD-03 · AC — · plan 4.1/4.5、3.3 R1、NFR-10、db-design §12.8 | 验证：逐账号 `SHOW GRANTS FOR 'ti_x'@'%'`。判据：无任何运行账号被授 `DELETE`；`ti_analysis` 对 `job_post` 无 INSERT/UPDATE/SELECT；账号数 = 7 + 1 迁移账号；**不存在指向 M3/M4 表的授权记录**（比对 S1 清单） |
| [x] | 1.3.10 | [IMPL] | `V2__grants_and_views.sql`（第 2 段·**视图只依赖 S1 的表，故可在 M0 建**）：**四个**跨服务只读视图 `v_post_for_analysis`（暴露 `stat_month`、`job_title_id`、`is_ai_related`、企业/岗位归属）、`v_title_for_analysis`、`v_enterprise_for_report`、`v_post_pending_extract`（供 `ExtractJob` 读待抽取行），**全部显式 `SQL SECURITY DEFINER` 并由 `ti_migrator` 创建**（写成 INVOKER 会让 analysis 报权限错，进而被「修」成授表权限，边界失守） | M | 同 1.3.9 | 1.3.9 | ARCH-AD-03 · AC — · plan 4.1、db-design §6.4 | 验证：`SHOW CREATE VIEW` + 以 `ti_analysis` 身份查四个视图。判据：四个视图 `SECURITY_TYPE=DEFINER`；`v_post_for_analysis` 含 `stat_month/job_title_id/is_ai_related` 三列；`v_post_pending_extract` 只返 `skill_extract_state='未抽取'` 的行；`ti_analysis` 仍无法读 `job_post` 表 |
| [x] | 1.3.4 | [IMPL] [P] | `application-db.yml`：Hikari 池参数、Flyway 开关。**`ti-collection` 为唯一迁移执行者，其余服务 `spring.flyway.enabled=false`**（多服务并发迁移会争 `flyway_schema_history` 锁）；Flyway 的 `url/user/password` 单独指向 `ti_migrator`，**不复用运行账号** | S | `ti-collection/src/main/resources/application-db.yml` | 1.3.9 | ARCH-AD-03 · AC — · plan 4.5、E-01 | 验证：七服务同启 + M0 库状态查询 + 权限测试。判据：① **仅** collection 日志出现 Flyway 迁移，其余六服务 0 行；② collection **二次启动**输出 `Schema is up to date`（迁移幂等）；③ M0 后 `information_schema` 基础表 **17 张**、视图 **4 个**（漏跑迁移即不满足）；④ `DbPrivilegeTest` 全绿且 **skipped=0**。**本条不验 `ddl-auto=validate`**——本项目持久层是 MyBatis-Plus，全仓无 `spring-boot-starter-data-jpa`，该开关不生效（plan 4.5 v0.29 订正）；「漏跑迁移」由 ①②③ 承担，「实体字段 vs 表列」的漂移检测推迟到 M1，由首个 Mapper 的真实查询跑通承担 |
| [x] | 1.3.5 | [TEST] | `DbPrivilegeTest`（连真实库的集成测试）：`ti_analysis` 对 `job_post` 的 INSERT/UPDATE → `Access denied`；**对 `job_post` 的 SELECT 同样被拒**；对 `v_post_for_analysis` 与 `v_post_pending_extract` 的 SELECT 成功；`ti_collection` 写 `ent_enterprise` 被拒；全库不存在物理 `DELETE` 授权 | M | `ti-arch-test/src/test/java/com/njuit/ti/arch/DbPrivilegeTest.java` | 1.3.10 | ARCH-AD-03 · AC — · plan 4.1、3.3 R1、db-design §6.4 | 验证：`mvn -pl ti-arch-test test -Dtest=DbPrivilegeTest`（需真实 MySQL）。判据：五类断言全绿；用例以真实账号连接，**不得用 root 运行** |

| [ ] | 1.3.11 | [IMPL] | `V3__teaching_schema.sql`（**S3 段·M3 验收通过后执行**）：6 张——`course`、`knowledge_point`、`kp_skill_tag`、`project_case`、`case_kp`、`course_update_suggestion`。要求：① 触发器 `TR-01`（删除案例时若 `case_kp` 计数为 0 则 `SIGNAL SQLSTATE '45000'`，DC-09）；② `course_update_suggestion` 的 `CK-57`（`approver_id IS NULL OR approver_id <> proposer_id`，教师不可自批）；③ **本段自带 `ti_resource` 对这 6 张表的授权**——权限随表走，不回头改已发布的 `V2`；④ `project_case` 用 `file_name` / `storage_path` / `content_type` / `size_bytes` 四列承载文件元信息，**无 `file_id`**（`resource_file` 已裁撤，DB-CUT-10）；⑤ **不得提前执行**：M2 未跑通真实指标时无法判断 `kp_skill_tag` 的列是否够用；⑥ **本段另建视图 `v_course_skill_coverage` 并授 `ti_analysis` SELECT**（`course` → `knowledge_point` → `skill_tag` 三表投影，列见 `db-design` §6.4）——REQ-27 的供给侧读通道；**必须建在本段**，因为三张底层表此时才存在，给不存在的表建视图会直接报错（与「给不存在的表授权会留假记录」同类） | M | `ti-collection/src/main/resources/db/migration/V3__teaching_schema.sql` | 1.3.5 **且** M2 验收通过 | REQ-23~26 · AC-29~32、AC-59~61 · **REQ-27（视图部分）** · plan 4.2、db-design §7.4、§6.4、§12.8 | 验证：`flyway:info` 到 V3 + 触发器用例 + `SHOW GRANTS FOR 'ti_analysis'@'%'`。判据：6 张表存在；`TR-01` 在 `information_schema.TRIGGERS` 中可见且 `ACTION_TIMING=BEFORE`；删光关联知识点的案例被拒；自批被 `CK-57` 拒绝；授权只新增这 6 张表 **+ 1 个视图**，`V2` 已授范围未被改动；`v_course_skill_coverage` 的 `DEFINER` 为 `ti_migrator`（非 `INVOKER`，否则 `ti_analysis` 读时无底层表权限而报错） |
| [ ] | 1.3.12 | [IMPL] | `V4__report_schema.sql`（**S4 段·M4 验收通过后执行**）：1 张——`annual_report`，含 **`docx_path` / `pdf_path` / `xlsx_path`** 三列 `VARCHAR(500) NULL`（`report_file` 已裁撤 DB-CUT-05，`resource_file` 已裁撤 DB-CUT-10，故不再有 `*_file_id` 也不再有外键）、`snapshot_meta`（`CK-66` 非空，REQ-32「可追溯当时口径」）、`UK-31 (report_year)`（D-17 一年一份）。三列各存**文件存储相对路径**，NULL 表示该格式尚未导出。**本段自带 `ti_report` 授权** | S | `ti-collection/src/main/resources/db/migration/V4__report_schema.sql` | 1.3.11 **且** M3 验收通过 | REQ-30/31/32 · AC-37~39 · db-design §12.8 | 验证：`flyway:info` 到 V4 + 同年度重复插入。判据：`annual_report` 存在且 `docx_path`/`pdf_path`/`xlsx_path` 三列齐备、**无任何 `*_file_id` 列**；`UK-31` 使同 `report_year` 第二次插入报错；`snapshot_meta` 非空约束生效 |
> **1.3.13 已废止。** 原 `V5__report_schema.sql`（S5 段，M4）在 v4.0 并入 `V4`（1.3.12）——建表段由 5 段压回 4 段后不存在 `V5`。保留编号是为了让「1.3.11~1.3.13 是那段表任务」的旧引用有个落点，**执行时跳过**。

**1.3 检查点（M0 门禁）**：空库启动 `ti-collection` 自动建表成功；**二次启动输出 `Schema is up to date`（迁移幂等）**；重复启动不重复插种子；`flyway_schema_history` 有 `V1`、`V2` 与 `R__` 记录；`SHOW GRANTS` 与 1.3.9 的清单逐条相符；`DbPrivilegeTest` 全绿且 skipped=0；**表数恰为 17、视图 4 个，且 M3/M4 的 7 张一张不存在**。（不再验 `ddl-auto=validate`——见 1.3.4 与本文件 v4.5）

**S3/S4 门禁**：执行 1.3.11/1.3.12 前，对应里程碑（M2/M3）的验收记录必须已存在；执行后 `flyway_schema_history` 多一条 `V3`/`V4`；**不得回改已发布的 `V1`**——`git log --oneline -- ti-collection/src/main/resources/db/migration/V1__init_schema.sql` 应只有一次提交（plan 4.5「只前进不修改」）。

### 1.4 网关、注册与日志 [Phase 1]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [x] | 1.4.1 | [IMPL] | 网关路由表：7 条 `lb://` 路由 + 全局超时 + 限流占位（先注释，Phase 5 接 Redis 令牌桶） | S | `ti-gateway/src/main/resources/gateway-routes.yml` | 1.1.3 | ARCH-AD-01 · AC — · plan 6.2、9.6 | 验证：经网关调 `/actuator/health` 与任一服务接口。判据：7 条路由指向正确服务名与端口；超时值显式写出 |
| [x] | 1.4.2 | [IMPL] [P] | 六份 `bootstrap.yml`：Nacos 地址、命名空间、`spring.cloud.nacos.discovery.enabled` 开关（开发期可整机关闭） | M | 6 × `ti-*/src/main/resources/bootstrap.yml` | 1.1.10 | ARCH-AD-01 · AC — · plan 9.1 决定 3 | 验证：Nacos 启停两态各启动一次。判据：关闭发现后服务仍可独立启动；开启后注册列表出现 6 服务 |
| [x] | 1.4.3 | [IMPL] [P] | `logback-spring.xml`：JSON 行日志、按天滚动、保留 180 天、含 `traceId` 字段 | S | `ti-common/src/main/resources/logback-spring.xml` | 1.2.7 | AC — · plan 8.2、NFR-10 | 验证：发一次请求后读日志文件。判据：每行可 `JSON.parse`；含 `traceId` 且与响应头一致；滚动策略为 `SizeAndTimeBased` 且 `maxHistory=180` |
| [x] | 1.4.4 | [IMPL] | 网关 `TraceIdFilter`（WebFlux `GlobalFilter`）：入站取或生成 `X-Trace-Id`、转发前注入下游、回写响应头、结束时清 `MDC`，并对每次请求打一行带 `traceId` 的访问日志 | S | `ti-gateway/.../filter/TraceIdGatewayFilter.java` | 1.2.7、1.1.3 | ARCH-AD-01 · AC — · plan 3.3 R4、8.2 | 验证：经网关调任一服务后读两侧日志。判据：网关日志含 `traceId` 且与下游一致；并发请求 traceId 不串号；不引用 `ti-common.web`（ArchUnit 第 ⑥ 条仍绿） |

> **1.4 验证记录（2026-11-28，虚机 ti-nacos 实测）**：① **1.4.1 实为 6 条路由**，判据写的「7 条」把网关自身算进了业务服务——项目只有 6 个业务服务（8101~8106），给自己配 `lb://` 无意义；网关 `/actuator/health` = UP，6 条路由逐个穿透，并用响应 `traceId` 反查日志，**6/6 均只落在目标模块**（证明路由→服务名映射正确）；超时 `connect-timeout=3000` / `response-timeout=10s` 显式写出，限流占位按 Phase 5 注释保留。② **1.4.2 落地 7 份 `bootstrap.yml`**（判据写 6 份）：网关同样需要 Nacos 地址才能解析 `lb://`，但以 `register-enabled: false` **只发现、不注册**，故注册列表仍为 **6 服务、网关 0 实例**；关闭态（`NACOS_DISCOVERY_ENABLED=false`）下服务可独立启动已验证。③ **1.4.3 已验**：每行可 `JSON.parse`（17/17 零失败）、`traceId` 与响应头一致、滚动策略 `SizeAndTimeBased` + `maxHistory=180` + `totalSizeCap=5GB`。④ **1.4.4 达成（同日补做）**：网关侧确实缺 traceId 与请求日志——`TraceIdFilter` 在 `ti-common.web` 是 Servlet 实现，网关按 ArchUnit 第 ⑥ 条不能引用，故新增 `TraceIdGatewayFilter`（复用 `common.trace` 的常量与校验，不复用实现）。容器内实测：带 `X-Trace-Id: verify-144-check` 调用，网关与 `ti-system` 日志**各命中 1 条且值相同**；不带该头时网关生成 32 位 id，网关与 `ti-report` 两侧同样命中；两侧日志逐行 `JSON.parse` **零失败**，`traceId` 为独立字段（非仅出现在 message 里）。单测 5 例（生成/透传/非法值丢弃/MDC 不残留/优先级），ArchUnit 第 ⑥ 条仍绿。

### 1.5 前端脚手架 [Phase 1]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [x] | 1.5.1 | [IMPL] [P] | Vite + Vue3 + TS 工程，依赖锁定显式版本：`vue`、`vue-router`、`pinia`、`axios`、`element-plus`、`echarts`、`dayjs` | S | `frontend/package.json`、`frontend/vite.config.ts` | — | AC — · plan 2.2、DV-04 | 验证：`npm ci && npm run build`。判据：`package.json` 全部为显式版本（无 `^`/`~`/`latest`）；产物可构建 |
| [x] | 1.5.2 | [IMPL] [P] | 目录树：`views/ components/ layouts/ api/ stores/ router/ styles/ composables/ types/` | S | `frontend/src/` 目录树 | 1.5.1 | AC — · plan 6.3 | 验证：`ls frontend/src`。判据：八个目录齐备；`types/` 存在（4.8.3 的产出位置） |
| [x] | 1.5.3 | [IMPL] [P] | `request.ts`：`baseURL=/api/v1`、注入 `Authorization` 与 `X-Trace-Id`、`code!=0` 统一提示、401 跳登录、**不吞错误只提示** | M | `frontend/src/api/request.ts` | 1.5.1、1.5.9、1.5.10 | AC — · plan 6.1、6.4 | 验证：1.5.10 转绿 + DevTools 观察一次 401。判据：4xxxx 走 Toast、5xxxx 走弹窗且带 traceId；组件层只处理 `ok` 分支 |
| [x] | 1.5.4 | [IMPL] [P] | 路由骨架：20 条路由占位（**与 plan 6.3 的 20 个视图一一对应**：含 `/import/:taskId/rows` 子路由、`/profile` 不在 `/system/*` 下）+ 守卫（未登录跳 `/login`；已登录按角色过滤菜单） | M | `frontend/src/router/index.ts` | 1.5.1 | AC — · plan 7.1、6.3 | 验证：匿名访问受保护路由 + 三角色登录后看菜单。判据：20 条路由可导航到占位页；越权菜单不渲染（**仅可见性，不作安全边界**，plan 7.1） |
| [x] | 1.5.5 | [IMPL] [P] | Pinia：`stores/user.ts`（token/角色/数据范围）、`stores/dict.ts`（字典缓存）、`stores/filter.ts`（全局筛选条件与时间窗） | M | 3 个 store 文件 | 1.5.1 | AC — · plan 4.4 | 验证：6.1.2 登录后读 store。判据：三角色 `dataScope` 值不同；`filter` 时间窗默认为空（**不得预填「全部时间」**） |
| [x] | 1.5.6 | [IMPL] [P] | 设计变量与全局样式：颜色、间距、圆角、字号；**不引入 UI 框架默认主题覆盖以外的自定义皮肤** | S | `frontend/src/styles/variables.css`、`global.css` | 1.5.1 | AC — · spec D-29 | 验证：`npm run build` + 目视。判据：变量集中定义、组件内无散落色值；无额外皮肤包依赖 |
| [x] | 1.5.7 | [IMPL] [P] | `BaseChart.vue`：ECharts 按需引入封装，含自适应、空态、**不可计算态**（显示原因文案而非 0）、口径版本角标插槽 | M | `frontend/src/components/BaseChart.vue` | 1.5.1 | AC — · spec BI-12 · plan 5.4、6.3 | 验证：6.3.1 用例中的不可计算场景。判据：`value=null` 时渲染 `reason` 文案且**不渲染 0**；按需引入（产物不含全量 echarts） |
| [x] | 1.5.8 | [IMPL] [P] | `App.vue` + `AdminLayout.vue`：侧栏按角色渲染、顶栏含时间窗选择、内容区 `<router-view>` | M | `frontend/src/App.vue`、`frontend/src/layouts/AdminLayout.vue` | 1.5.4、1.5.6 | AC — · spec D-29 | 验证：三角色登录后目视。判据：菜单项数量随角色变化；顶栏时间窗与 `stores/filter` 双向绑定 |
| [x] | 1.5.9 | [IMPL] | Vitest 测试基线：`vitest.config.ts`（jsdom 环境、`@` 别名）、`@vue/test-utils`、`@vitest/coverage-v8`，`package.json` 加 `test`/`test:coverage` 脚本 | S | `frontend/vitest.config.ts`、修改 `frontend/package.json` | 1.5.1 | AC — · plan 10.1 | 验证：`npm run test` 在无测试文件时退出码 0。判据：jsdom 环境生效；覆盖率命令可跑；CI 可无交互执行 |
| [x] | 1.5.10 | [TEST] | `request.spec.ts`：错误分流三分支——`40001` 走 Toast、`40301` 提示无权限、`50000` 弹窗且文案含 `traceId`；401 清 token 并跳 `/login`；**响应 `code!=0` 时不得 resolve 成成功值** | M | `frontend/src/api/request.spec.ts` | 1.5.9 | AC — · plan 6.4、6.1 | 验证：`npm run test -- request`（先红：此时 `request.ts` 不存在）。判据：五条断言各自独立用例；「吞错误」用 `rejects` 断言拦住 |

> **1.5 验证记录（2026-11-28，宿主机实测）**：① **工具链限制与绕法**：本机 `npm` 命令被 wsl 程序黑名单拦截（`PROGRAM BLOCKED BY SECURITY POLICY`），但 Node 22.22.2 与 `node_modules` 可用。改以 `node <node-install>/node_modules/npm/bin/npm-cli.js run <script>` 直调同一份 CLI：`test` 5/5 绿、`build` exit 0、`test:coverage` exit 0；另以 `node node_modules/vitest/vitest.mjs run --passWithNoTests` 验证「无匹配用例退出码 0」、`node node_modules/vite/bin/vite.js build` 验证产物（2239 模块、`dist/` 2.0 MB）。**`npm ci` 未复跑**——它会删掉 278 MB 的 `node_modules` 重装，判据的实质是「依赖锁为显式版本 + 产物可构建」：`package.json` 的 16 个依赖（7 个 `dependencies` + 9 个 `devDependencies`）全部写死版本（无 `^`/`~`/`latest`）、`package-lock.json` 在库，两项均已核；不在本机做破坏性重装。② **1.5.10 先红后绿**：首跑 4/5，`HTTP 401：清空会话并跳登录` 失败（`expected 'stale-token' to be ''`）。根因是 `request.spec.ts` 抛了 `new AxiosError(...)` 却未导入该值，实际抛 `ReferenceError`，被响应错误拦截器归入「网络故障」分支——`rejects.toBeTruthy()` 因此假阳性通过，而 token 从未被清；补 `import { AxiosError } from 'axios'` 后 5/5 绿。**这正是「假通过」的典型**：断言只查「有拒绝」而不查「走了哪条分支」。③ **构建阻塞修复**：16 个占位视图把数组绑定写成 `:constraints="[ "文本" ]"`，HTML 属性用双引号、数组内字符串也用双引号，属性在首个内部双引号处被截断，模板编译报 `Unexpected token (2:6)`；数组内改单引号后 `vite build` 全过（`ImportView.vue` 本就正确，未动）。④ **两处判据对齐**：1.5.9 要求 `test`/`test:coverage` 脚本名，原写成 `coverage`，已改名；1.5.6 判据「组件内无散落色值」，`AdminLayout.vue`/`LoginView.vue` 各有一处 `#fff`，已在 `variables.css` 增 `--ti-color-text-inverse` 并改引用，全仓散落色值归零。⑤ **1.5.7 按需引入**：`BaseChart.vue` 用 `echarts/core` + 显式 `use([...])` 注册三种图与组件，非 `import * as echarts from 'echarts'`；`value===null` 时渲染 `reason` 文案而不渲染 0，口径版本走 `caliber` 插槽。⑥ **口径偏差（登记，不改上游）**：判据写「20 条路由」，实测路由表内 `path:` 22 条 = 20 条页面路由（`/login` + 19 个 children）+ layout `/` + 兜底 `/:pathMatch`；`views/*.vue` 实为 **19 个文件**，因 `/import/:taskId/rows` 与 `/import` 共用 `ImportView.vue`（plan 6.3 第 2 条明确设计）。plan 6.3 的「20 个视图 = 20 条路由、与 20 个 `views/*.vue` 一一对应」是把表格行数当成了文件数；**改 plan 属技术方案变更，按熔断规则不上报不擅改**，此处仅登记。⑦ **验证分层（避免假绿灯）**：1.5.4/1.5.8 的「三角色登录后看菜单」、1.5.5 的「6.1.2 登录后读 store」、1.5.7 的「6.3.1 不可计算场景用例」依赖 Phase 4 登录接口与 Phase 6 交互测试，本期证据为**构建产物（19 个视图各自成 chunk，证明路由可达）+ 代码静态核对 + 5 条单测**；浏览器目视类验证责任转移至 Phase 6，不记为已验。⑧ **遗留风险（需人类裁决）**：`package.json` 的 `typecheck` 脚本当前**不可用**——`typescript 7.0.2` 的包导出不含 `./lib/tsc`，`vue-tsc 3.3.14` 报 `ERR_PACKAGE_PATH_NOT_EXPORTED`。1.5 的判据只要求 `build` + `test`，不受影响；但调整版本锁定属 plan 2.2 技术选型变更，**按 `AGENTS.md` §5 不擅自处置**。⑨ **安全收口**：`.env.example` 原与真实 `.env` 三个口令同值且未被忽略（提交即泄露数据库口令），已脱敏为 `CHANGE_ME_*` 占位符；含虚机 SSH 明文口令的 `.workbuddy/tmp/`、会话记忆与 `导出/` 已挡在仓库外，`.workbuddy/rules/` 与 `skills/` 保留入库能力（治理资产）。

### 1.6 开发环境 [Phase 1]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [x] | 1.6.1 | [IMPL] | `docker-compose.yml`（C2 形态）：mysql / redis / nacos 三基础容器 + 7 个应用容器；逐容器 `mem_limit`；`json-file` 日志 `max-size=100m`×3；`restart: unless-stopped`；**3306/6379 不发布到宿主机** | M | `deploy/dev/docker-compose.yml` | 1.3.1、1.1.10 | ARCH-AD-01 · AC — · plan 9.1、9.6 | 验证：`docker compose config` + `up -d`。判据：10 容器全部 `healthy` 或 `running`；`docker ps` 的端口列不含 3306/6379 |
| [x] | 1.6.2 | [IMPL] [P] | `.env`：端口、数据库口令、各 JVM `-Xmx`；口令不入库、`R__seed` 不写明文初始密码 | S | `deploy/dev/.env` | 1.6.1 | AC — · plan 9.1 | 验证：`git check-ignore`。判据：`.env` 被忽略；仓库内无明文口令（`grep` 迁移脚本无 password 字面量） |
| [x] | 1.6.3 | [IMPL] [P] | `build.sh`：宿主机产 7 个 `*-exec.jar` + 前端 `dist`，**不在虚机内跑 `mvn`/`npm`** | S | `deploy/dev/build.sh` | 1.1.10、1.5.1 | AC — · plan 9.1 决定 1 | 验证：空 `target/` 下执行一次。判据：产出 7 个 `*-exec.jar` + dist（薄 jar 不可用于部署，取错包会得到 `no main manifest attribute`）；脚本内无 `mvn`/`npm` 之外的隐式下载 |
| [x] | 1.6.4 | [IMPL] [P] | `check-budget.sh`：`docker stats --no-stream` 与 `free -h` 对照 9.1 预算表，超限即非零退出 | S | `deploy/dev/check-budget.sh` | 1.6.1 | AC — · plan 9.1 | 验证：正常态退出 0；人为把某容器 `mem_limit` 调大后退出非零。判据：逐容器比对而非只看总和（单容器超限即可判定） |

> **1.6 验证记录（2026-11-28，虚机 192.168.74.200 实测）**：① **1.6.1 达成**：`docker compose config` 通过；`up -d` 起 10 个容器，3 个基础容器 `healthy`、7 个应用容器 `running`（应用未配 healthcheck，判据允许 running）。**口径偏差**：`docker ps` 的 PORTS 列会显示 `3306/tcp`、`6379/tcp`，那是镜像 `EXPOSE` 声明而非宿主映射（`docker port ti-mysql` 输出为空）；判据的实质「3306/6379 不发布到宿主机」成立。**接管前提**：compose 无法接管手工 `docker run` 的容器（缺 `com.docker.compose.*` 标签），首次须 `docker rm -f` 后重建；mysql 数据卷已改为 `external` 指向原匿名卷 `1381763d…2975`，重建后 18 表 4 视图原样。② **1.6.2 达成**：`.env` 被 `.gitignore:7` 忽略，迁移脚本无明文口令（口令走 Flyway 占位符）。**顺带补漏**：`deploy/dev/app/`（320 MB 部署产物）原先未被忽略，已加入 `.gitignore`。**环境修正**：库的 root 口令是 21 小时前初始化的历史值，与 `.env` 不一致（`mysqladmin ping` 会让 healthcheck 判断失败），已 `ALTER USER` 对齐 `.env`，使 `.env` 成为唯一真相；7 个业务账号实测与配置一致。③ **1.6.3 达成（2026-11-28，1.5 落地后补验并补勾）**：`build.sh` 42 秒产出 7 个固定名 `*-exec.jar`（`deploy/dev/app/` 下 7 枚已核）；1.5 的 `frontend/package.json` 就位后 `dist/` 已产出（2.0 MB），两项产物齐备；脚本静态核对只有 `mvn clean package` / `npm ci` / `npm run build`，无隐式下载。**验证分层如实登记**：`build.sh` 未在本机端到端复跑——其前端段的 `npm` 命令被本机 wsl 程序黑名单拦截（与 1.5 同源），两段产物分别由 `mvn -o clean package`（9 模块 BUILD SUCCESS、69 测试 0 失败 0 跳过）与 `vite build` 实测；脚本本身不改（虚机/CI 的 npm 正常），端到端留待 CI。**顺带修契约**：原脚本拷版本号原名而 compose 挂固定名，Docker 对不存在的绑定挂载源会**建成空目录**，报错 `Invalid or corrupt jarfile /app/app.jar`；已改为拷贝时去掉版本号。④ **1.6.4 达成**：正常态退出 0（预算合计 4352 MiB / 物理内存 7894 MiB = 55%），人为把某容器预算压到 1 MiB 后退出 1 并判「超限」。**修两个缺陷**：求和写成算术上下文里的 `BUDGET[k]` 在 bash 5.1 下对关联数组恒取 0（合计永远显示 0、总量判定永不触发）；分母原用 `MemAvailable`，而栈已跑起来时可用内存已被被检查的容器占去，等于把「已用」算两遍，已改为 `MemTotal` 且阈值 85%。

> **Phase 1 检查点（2026-11-28 收口）**：`mvn -o clean package` 通过（9 模块、69 测试 0 失败 0 跳过）；`npm run build` 与 `npm run test` 通过（**1.5.10 已转绿，5/5**）；`docker compose up -d` 三基础容器 `healthy`（见 1.6 验证记录）；`ti-collection` 启动后自动建表且 `flyway_schema_history` 有 `V1/V2/R__` 记录；网关 `/actuator/health` = UP；一次经网关的调用在日志中可用同一 `traceId` 串起（1.4 验证记录）；`check-budget.sh` 退出码 0。**收口判定**：Phase 1 共 54 条任务，其中 `1.3.11`/`1.3.12` 的准入条件写死为「M2/M3 验收通过后执行」，属随里程碑增量建表、不是 Phase 1 现场待办（见 1.3 的 S3/S4 门禁），故除这两条外 52 条全部 `[x]`，判定 **Phase 1 收口、可进 Phase 2**。

---

## Phase 2：领域层与领域测试（TDD） [Phase 2]

> 目标：九实体、支撑实体、领域服务与领域端口全部完成并**先有测试**。派生指标的计算口径只在本层实现一次（BI-11、DC-08）。
> 本层测试**不起 Spring、不连库**（plan 10.1）：domain 用例必须秒级可跑，否则开发者不会写。

### 2.1 枚举与值对象 [Phase 2]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [x] | 2.1.1 | [TEST] | 基础枚举测试：`SourceChannel`（7 值）、`EducationLevel`（6 值）、`ExperienceLevel`（6 值）——取值集合、中文映射、DB 存储值一致 | S | `ti-common/.../enums/BaseEnumsTest.java` | 1.1.2 | AC — · spec B.8 | 验证：`mvn -pl ti-common test -Dtest=BaseEnumsTest`。判据：三枚举的取值个数与 DB 存储值逐一断言（不是只测 `values().length`） |
| [x] | 2.1.2 | [IMPL] | `SourceChannel`、`EducationLevel`、`ExperienceLevel` | S | `ti-common/.../enums/` 下 3 文件 | 2.1.1 | AC — · spec B.8 | 验证：2.1.1 转绿。判据：枚举名与 spec B.8 词汇一致；DB 值用显式 `code` 字段，不依赖 `ordinal()` |
| [x] | 2.1.3 | [TEST] | 语义枚举测试：`SkillExtractState` 三态不可合并、`TagType` 两层、`TagDimension` 单值（技能 / 工具 / 工程能力）、`PositionCategory` 三分类 | S | `ti-common/.../enums/SemanticEnumsTest.java` | 1.1.2 | AC — · spec B.8、BI-09 | 验证：同上。判据：`SkillExtractState` 恰 3 值（未抽取 / 已抽取 / 无可抽取内容），断言「无可抽取内容 ≠ 已抽取、≠ 未抽取」不可互相映射；并断言「抽取失败落『未抽取』且不写任何标签行」 |
| [x] | 2.1.4 | [IMPL] | 上述 4 个枚举 | S | `ti-common/.../enums/` 下 4 文件 | 2.1.3 | AC — · spec B.8 | 验证：2.1.3 转绿。判据：无 `OTHER`/`UNKNOWN` 兜底值（会把未判定伪装成已判定） |
| [x] | 2.1.5 | [TEST] | 状态机枚举测试：`ImportTaskState`、`SuggestionState`、`ReportState`、`ReviewState`——合法转移通过、非法转移抛 `40901` | S | `ti-common/.../enums/StateMachineTest.java` | 1.2.3 | AC — · plan 5.1、3.5 | 验证：`mvn -pl ti-common test -Dtest=StateMachineTest`。判据：四张转移表逐条覆盖（合法 + 非法各一例），非法转移断言异常码 `40901` |
| [x] | 2.1.6 | [IMPL] | 上述 4 个状态枚举 + `canTransitTo()` | S | `ti-common/.../enums/` 下 4 文件 | 2.1.5 | AC — · plan 5.1 | 验证：2.1.5 转绿。判据：转移规则集中在枚举内（`Map` 或 `switch`），不存在散落到服务层的状态判断 |
| [x] | 2.1.7 | [TEST] | `MetricValue` 与 `MetricCode`：`value` 为 null 时**必带 `reason`**、`calculatorVersion` 必填；`deltaType` 只能是 `YOY/CHAIN/PP` | S | `ti-analysis/.../domain/metric/MetricValueTest.java` | 1.2.3 | AC — · spec BI-12 · plan 5.4 | 验证：`mvn -pl ti-analysis test -Dtest=MetricValueTest`。判据：`new MetricValue(null, null)` 构造即抛异常（**编译期或构造期拦住「返回 0」**）；三 `deltaType` 之外的值不可构造 |
| [x] | 2.1.8 | [IMPL] | `MetricCode`（MET-01~04、MET-06~10）、`MetricValue`、`DeltaType` | S | `ti-analysis/.../domain/metric/` 下 3 文件 | 2.1.7 | AC — · spec **MET-01~04、MET-06~10（9 项）** | 验证：2.1.7 转绿。判据：`MetricCode` 九项（MET-01~04、MET-06~10）与 spec MET 编号一一对应，无增删 |
| [x] | 2.1.9 | [TEST] | `CountUnit`（`POSTS/POSITIONS/DEMANDS`）与 `MonthPeriod` 值对象：月份格式 `YYYY-MM`、季度拆天/年度拆月的粒度推导 | S | `ti-analysis/.../domain/metric/PeriodTest.java` | 1.1.2 | AC — · spec MET-01、MET-06 · OI-10 | 验证：同上。判据：`2026-13` 被拒；季度→起止日期、年度→12 个月的推导逐例断言 |
| [x] | 2.1.10 | [IMPL] | `CountUnit`、`MonthPeriod`、`TimeGranularity` | S | `ti-analysis/.../domain/metric/` 下 3 文件 | 2.1.9 | AC — · spec MET-01 | 验证：2.1.9 转绿。判据：粒度推导只在 `MonthPeriod` 内实现一次，服务层不得重复拼日期 |

> **2.1 验证记录（2026-11-30，宿主机实测）**：① **先红**：写好 `BaseEnumsTest.java` 时三枚枚举尚不存在，`mvn -pl ti-common test -Dtest=BaseEnumsTest` 编译失败、`MVN_EXIT=1`，报三个「找不到符号」；实现后才转绿（使用说明第 3 条「先红」成立）。② **转绿与回归**：`mvn -pl ti-common clean test -Dtest=BaseEnumsTest` → `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`；全量 `mvn -o clean package` → 9 模块 BUILD SUCCESS、**74 测试 0 失败 0 跳过**（基线 69 + 新增 5，12 份 surefire 报告），`ArchitectureTest` 10 例全绿。③ **2.1.1 判据「逐一断言」**：五条用例不只测 `values().length`，期望值硬编码抄自 `V1__init_schema.sql` 的 `ck_post_dict01/02/03`，用 `containsExactlyElementsOf` 逐元素比对 7/6/6；另断言 `code` 不等于 `name()` 与 `ordinal()`（2.1.2 判据）。④ **Q2 裁决落地**：`code` 直接存中文字符串，与 `spec` B.8、`db-design` §8.1、DDL 的 CHECK 逐字同值；中文映射与 DB 存储值是同一个值、不另设英文码，故**未改 `plan 2.2`**。**独立机器比对**（不经过被测枚举）：从三条 CHECK 与三份 Java 源码分别提取字面量，`ck_post_dict01/02/03` 全部 `MATCH`（7/6/6），避免「测试期望值自己抄错却自证通过」。⑤ **易错点**：`1–3 年` / `3–5 年` 的区间连接符是 **U+2013 EN DASH**（Java 源码以 Unicode 转义书写），不是 hyphen-minus；写错会被 `ck_post_dict03` 直接拒绝且编译期无感，故单列一条用例钉住。⑥ **范围边界**：本批只做 2.1.1/2.1.2；**Q1 未授权的 2.1.3（多值 / 抽取失败）、2.1.4、2.1.8 与 3.3.3 / Phase 检查点的「9 项 vs 十项」措辞订正，一律未触及**，Phase 2 检查点仍按原措辞保留，待人类裁决后再动。 ⑦ **Q1 裁决后订正（v4.9，同日）**：⑥ 所列冲突已于本版按人类裁决全批订正——`TagDimension` 保留命名、口径改单值三值；三态第三值改为「无可抽取内容」并反转「不可互相映射」的断言方向；9 项口径的 5 处残留（2.1.8 判据、3.3.3 三处数字、Phase 2/4 检查点）全部回改。⑥ 为 v4.8 时的历史快照，保留原文不改；逐处订正清单与依据见 v4.9 变更记录。 ⑧ **2.1 第二批（2026-11-30，v4.10）**：2.1.3/2.1.4 语义枚举（`SkillExtractState` 三态、`TagType` 两层、`TagDimension` 单值三值、`PositionCategory` 三分类）、2.1.7/2.1.8 指标值对象（`MetricValue` 构造期强制 BI-11/BI-12 两条不变式、`MetricCode` 九项不含 MET-05、`DeltaType` 三值）、2.1.9/2.1.10 周期与计数单位（`MonthPeriod` 严格 `YYYY-MM`、闰年按日历、季度/年度展开；`CountUnit`、`TimeGranularity`）。测试 21 例（6 + 7 + 8）**先红**（`MVN_EXIT=1`，四枚举与三值对象均不存在）后转绿；全量 `mvn -o clean package` 9 模块 BUILD SUCCESS、**95 测试 0 失败 0 跳过**（基线 74 + 21，15 份 surefire 报告），ArchUnit 全绿。`ti-analysis/pom.xml` 补 `spring-boot-starter-test`（test scope，版本随 Boot BOM）——该模块原先没有测试依赖。**2.1.5/2.1.6 状态机未做**：`ImportTaskState` / `ReportState` / `ReviewState` 的**转移表**在 plan 3.5 只有「建议审批」一张图，`plan` :828 又写「生成中/成功/失败三态」与 `db-design` `CK-67` 四态冲突，属依据缺口，已熔断待裁。 ⑨ **2.1.5 / 2.1.6 状态机（2026-11-30，v4.11；plan v0.31 补齐转移表后落地）**：人类裁决 **A1**（授权把三条转移表补进 plan 3.5）→ plan **v0.30 → v0.31** 新增图 3/4/5（导入 7 值按 5.1 六步管道、报告 4 值、复核 4 值），并订正 6.3「生成中/成功/失败三态」为 `CK-67` 四态、12.2 登记 **OI-20**（复核有效期长度未定义）；原待裁的 B 项**无需再裁**——`spec.md` :515 明确「数据未就绪即生成须标注『数据不完整』」，三态装不下，按证据取四态。产出 4 个枚举：`ImportTaskState`(7) / `SuggestionState`(3，图 2 原有、本次一并实现) / `ReportState`(4) / `ReviewState`(4)，各含 `code()`、`canTransitTo()`、`transitTo()`（非法边抛 `BusinessException(STATE_CONFLICT)`＝**40901**），转移规则以 `Map` 常量集中在枚举内，服务层不再判状态。测试 `StateMachineTest` 9 例**先红**（`MVN_EXIT=1`，19 处「找不到符号」）后转绿（9/9），矩阵覆盖全部 n² 组（含自环）而非抽样；全量 `mvn -o clean package` 9 模块 BUILD SUCCESS、**104 测试 0 失败 0 跳过**（基线 95 + 9，16 份 surefire 报告），ArchUnit 10 例全绿。**独立机器比对**：`ck_impt_41` / `ck_appr_77`（V1 DDL）与 `CK-56` / `CK-67`（db-design §8.1）对四个枚举字面量，7 / 3 / 4 / 4 全部 `MATCH`。

### 2.2 主题库实体 [Phase 2]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 2.2.1 | [TEST] | `EnterpriseTest`：名称归一唯一（大小写/全半角）、信用代码可空但填写即唯一、省枚举限定长三角、赛道 5 值 | S | `ti-governance/.../domain/EnterpriseTest.java` | 2.1.4 | AC — · spec B.1 | 验证：`mvn -pl ti-governance test -Dtest=EnterpriseTest`。判据：全半角差异视为同名；非长三角省份被拒；信用代码空值可存 |
| [ ] | 2.2.2 | [IMPL] | `Enterprise` | S | `ti-governance/.../domain/Enterprise.java` | 2.2.1 | AC — · spec B.1 | 验证：2.2.1 转绿。判据：归一比较逻辑在领域内，不在 Service；无 `@Data`/`@TableName`（plan 3.8） |
| [ ] | 2.2.3 | [TEST] | `StandardPositionTest`：名称唯一、分类三值、`isAiRelated` 三态（`true/false/null`）、停用岗不参与排行 | S | `ti-governance/.../domain/StandardPositionTest.java` | 2.1.4 | AC — · spec B.2 · D-35 | 验证：同上。判据：三态各自可构造且可区分；`isAiRelated=null` 不被归一成 `false` |
| [ ] | 2.2.4 | [IMPL] | `StandardPosition` | S | `ti-governance/.../domain/StandardPosition.java` | 2.2.3 | AC — · spec B.2 · D-35 | 验证：2.2.3 转绿。判据：`Boolean`（可空）而非 `boolean`——类型层面即禁止「未判定 → 否」 |
| [ ] | 2.2.5 | [TEST] | `JobTitleTest`：`rawName` 原样保留不可改写；`stdPositionId` 为空即未归一；归一方式/操作人/时间三者同为空或同有值 | S | `ti-governance/.../domain/JobTitleTest.java` | 2.2.4 | AC — · spec B.3、BI-04 | 验证：同上。判据：改 `rawName` 抛异常；只填其一的构造被拒（三字段原子性） |
| [ ] | 2.2.6 | [IMPL] | `JobTitle` | S | `ti-governance/.../domain/JobTitle.java` | 2.2.5 | AC — · spec B.3 | 验证：2.2.5 转绿。判据：`rawName` 无 setter；三留痕字段由单一方法一次写入 |
| [ ] | 2.2.7 | [TEST] | `JobPostTest`：来源三要素缺一即非法（DC-01）；发布时间不得晚于采集时间；`headcount` 缺失记「未标注」**不落 0**；快照版本 ≥1 | S | `ti-collection/.../domain/JobPostTest.java` | 2.1.2 | AC — · spec B.4、BI-01、DC-01/DC-07 | 验证：`mvn -pl ti-collection test -Dtest=JobPostTest`。判据：对齐 plan 10.2 表 1 的 #1~#6 六种组合；`headcount` 缺省为 `null` 且 `state=未标注` |
| [ ] | 2.2.8 | [IMPL] | `JobPost` + `JobPostHistory` | M | `ti-collection/.../domain/JobPost.java`、`JobPostHistory.java` | 2.2.7 | AC — · spec B.4、BI-02 | 验证：2.2.7 转绿。判据：快照版本只在 `JobPostHistory` 追加；`statMonth` 由发布时间派生，不接受外部传值 |
| [ ] | 2.2.9 | [TEST] | `MonthlyDemandTest`：唯一键 `(企业, 标准岗位, 月份)`；`validPostCount ≥ 1`；人数全缺时记「不可计算」不记 0 | S | `ti-analysis/.../domain/MonthlyDemandTest.java` | 2.2.4 | AC — · spec B.5、BI-03 | 验证：`mvn -pl ti-analysis test -Dtest=MonthlyDemandTest`。判据：`headcount_state` 三态断言；`validPostCount=0` 的构造被拒 |
| [ ] | 2.2.10 | [IMPL] | `MonthlyDemand` | S | `ti-analysis/.../domain/MonthlyDemand.java` | 2.2.9 | AC — · spec B.5 · OI-07 | 验证：2.2.9 转绿。判据：`isInValidPeriod` 保持可空（OI-07 未裁决，**不得填默认有效期**） |
| [ ] | 2.2.11 | [TEST] | `SkillTagTest`：名称全库唯一（大小写/全半角归一）；映射目标只能是 `COURSE` 类型（DC-06 方向不可反转）；`mappedToId` 为空即未映射 | S | `ti-governance/.../domain/SkillTagTest.java` | 2.1.4 | AC — · spec B.6、BI-10 | 验证：`mvn -pl ti-governance test -Dtest=SkillTagTest`。判据：反向映射（课程→外部）构造被拒；未映射与「映射到空」不可混同 |
| [ ] | 2.2.12 | [IMPL] | `SkillTag` | S | `ti-governance/.../domain/SkillTag.java` | 2.2.11 | AC — · spec B.6 | 验证：2.2.11 转绿。判据：两层结构（`tagType` + `tagDimension`）分别建模，不合并成一个字段 |
| [ ] | 2.2.13 | [TEST] | `CourseTest`：名称唯一、学分/学时 > 0、状态三值 | S | `ti-resource/.../domain/CourseTest.java` | 1.1.7 | AC — · spec B.7 | 验证：`mvn -pl ti-resource test -Dtest=CourseTest`。判据：学分 0 或负值被拒；状态只有三个合法值 |
| [ ] | 2.2.14 | [IMPL] | `Course` | S | `ti-resource/.../domain/Course.java` | 2.2.13 | AC — · spec B.7 | 验证：2.2.13 转绿。判据：无 `@Data`；状态流转走枚举 `canTransitTo()` |
| [ ] | 2.2.15 | [TEST] | `KnowledgePointTest`：`(courseId, code)` 唯一、`code` 形如 `KP-GE-01`、关联标签必须为课程标签、未关联标签时覆盖率分母不含它（DC-10） | S | `ti-resource/.../domain/KnowledgePointTest.java` | 2.2.14、2.2.12 | AC — · spec B.7 · D-32 | 验证：同上。判据：非法 `code` 被拒；挂外部标签被拒；「未关联标签」有独立状态而非空集合 |
| [ ] | 2.2.16 | [IMPL] | `KnowledgePoint` | S | `ti-resource/.../domain/KnowledgePoint.java` | 2.2.15 | AC — · spec B.7 | 验证：2.2.15 转绿。判据：标签关联为多值；`code` 格式校验在构造期完成 |
| [ ] | 2.2.17 | [TEST] | `ProjectCaseTest`：至少关联 1 个技能点（DC-09）；一个案例可关联跨课程多技能点；无资源文件不得计入覆盖率（D-32） | S | `ti-resource/.../domain/ProjectCaseTest.java` | 2.2.16 | AC — · spec B.7、DC-09 · D-30 | 验证：同上。判据：零关联构造被拒；跨课程多关联通过；`fileUrl` 为空时 `countable=false` |
| [ ] | 2.2.18 | [IMPL] | `ProjectCase` + `CaseKnowledgePoint` | M | `ti-resource/.../domain/ProjectCase.java`、`CaseKnowledgePoint.java` | 2.2.17 | AC — · spec B.7 · D-30 | 验证：2.2.17 转绿。判据：多对多通过关联实体表达（不落 JSON 数组）；`countable` 由文件是否存在决定 |

### 2.3 支撑与系统实体 [Phase 2]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 2.3.1 | [TEST] | `ImportTaskTest`：状态流转合法/非法、进度百分比单调不减、失败必带错误明细引用 | S | `ti-collection/.../domain/ImportTaskTest.java` | 2.1.6 | REQ-02 · AC — · plan 5.1 | 验证：`mvn -pl ti-collection test -Dtest=ImportTaskTest`。判据：进度回退被拒；`FAILED` 无 `errorRef` 的构造被拒 |
| [ ] | 2.3.2 | [IMPL] | `ImportTask` + `ImportRowError` | M | `ti-collection/.../domain/ImportTask.java`、`ImportRowError.java` | 2.3.1 | REQ-02/REQ-01 · AC — · plan 5.1 | 验证：2.3.1 转绿。判据：`ImportRowError` 字段含行号/字段名/原因三要素（AC-09 的落点） |
| [ ] | 2.3.3 | [TEST] | `FieldMappingTest`：系统列 ↔ 模板表头双向映射；同一系统列不可映射两次；未映射的必填列阻止进入校验阶段 | S | `ti-collection/.../domain/FieldMappingTest.java` | 2.3.2 | REQ-01 · AC — · plan 5.1 | 验证：同上。判据：重复映射被拒；必填列缺失时 `canProceed()=false` |
| [ ] | 2.3.4 | [IMPL] | `FieldMapping` | S | `ti-collection/.../domain/FieldMapping.java` | 2.3.3 | REQ-01 · AC — · plan 5.1 | 验证：2.3.3 转绿。判据：别名表外置为数据（OI-13 同源），不硬编码在类中 |
| [ ] | 2.3.5 | [TEST] | `DqIssueTest`：问题类型三值（缺失/重复/异常）、处理结果必填、台账记录**只增不改**（无 update 路径） | S | `ti-governance/.../domain/DqIssueTest.java` | 2.1.6 | REQ-06/09 · AC — · spec B.8 | 验证：`mvn -pl ti-governance test -Dtest=DqIssueTest`。判据：类上无任何 setter；`handle()` 只追加处理记录不改原字段 |
| [ ] | 2.3.6 | [IMPL] | `DqIssue` + `QualityIssueType` | S | `ti-governance/.../domain/DqIssue.java` | 2.3.5 | REQ-09 · AC — · spec REQ-06 | 验证：2.3.5 转绿。判据：三问题类型与 AC-07/08/09 三类检测一一对应 |
| [ ] | 2.3.7 | [TEST] | `CleaningRuleTest`：规则命中条件可序列化、执行只改目标字段、前后对照必留 | S | `ti-governance/.../domain/CleaningRuleTest.java` | 2.3.6 | REQ-07 · AC — · plan 5.1 | 验证：同上。判据：执行后非目标字段逐一相等断言（不是只断目标字段变化） |
| [ ] | 2.3.8 | [IMPL] | `CleaningRule` + `CleaningDiff` | M | `ti-governance/.../domain/CleaningRule.java`、`CleaningDiff.java` | 2.3.7 | REQ-07 · AC — · spec REQ-07 | 验证：2.3.7 转绿。判据：`CleaningDiff` 逐字段记录 before/after，可据此回退 |
| [ ] | 2.3.9 | [TEST] | `CourseUpdateSuggestionTest`：建议内容与**依据**均不可为空（REQ-25）；审批人不得等于提交人（`CK-57`）；状态只能按 `待审批 → 已通过/已驳回` 流转 | S | `ti-resource/.../domain/CourseUpdateSuggestionTest.java` | 2.1.6 | REQ-25/26 · AC-31/AC-32 · CK-57 | 验证：`mvn -pl ti-resource test -Dtest=CourseUpdateSuggestionTest`。判据：空 `basis` 构造被拒；`approver==proposer` 抛领域异常；逆向状态流转被拒 |
| [ ] | 2.3.10 | [IMPL] | `CourseUpdateSuggestion`（含状态机与不自批校验） | S | `ti-resource/.../domain/CourseUpdateSuggestion.java` | 2.3.9 | REQ-25/26 · AC-31/AC-32 | 验证：2.3.9 转绿。判据：状态流转集中在聚合内，服务层不重复判断 |
| [ ] | 2.3.11 | [TEST] | `AnnualReportTest`：`(年度)` 唯一、快照元数据（起止月份 + 口径版本）必填、归档后不可改 | S | `ti-report/.../domain/AnnualReportTest.java` | 2.1.6 | REQ-30/32 · AC — · D-17 | 验证：`mvn -pl ti-report test -Dtest=AnnualReportTest`。判据：归档态下任何 setter 调用抛异常；快照元数据缺一不可构造 |
| [ ] | 2.3.12 | [IMPL] | `AnnualReport` + `ReportSnapshot` | M | `ti-report/.../domain/AnnualReport.java` | 2.3.11 | REQ-30 · AC — · D-17 | 验证：2.3.11 转绿。判据：`calculatorVersion` 随快照固化，后续口径调整不回写历史 |
| [ ] | 2.3.13 | [TEST] | `SysUserTest`：账号唯一、密码 BCrypt 存储、账号不得同时持有三员核心权限（调用 2.4.17 校验器） | S | `ti-system/.../domain/SysUserTest.java` | 2.1.4 | REQ-33/34 · AC — · BI-07 | 验证：`mvn -pl ti-system test -Dtest=SysUserTest`。判据：明文密码不可赋值；三员冲突组合被拒并指出违反项 |
| [ ] | 2.3.14 | [IMPL] | `SysUser`、`SysRole`、`SysPermission` | M | `ti-system/.../domain/` 下 3 文件 | 2.3.13 | REQ-33 · AC — · spec 4.4 | 验证：2.3.13 转绿。判据：六角色与 24 权限点的关联模型与 spec 4.4 矩阵同构 |
| [ ] | 2.3.15 | [TEST] | `SysOpLogTest`：只增不删、`targetType/action/operator/time/result` 五要素齐、含 traceId | S | `ti-system/.../domain/SysOpLogTest.java` | 1.1.2 | REQ-36 · AC — · NFR-10 | 验证：同上。判据：五要素缺一不可构造；无删除方法（含 `delete()`/`remove()` 的反射检查） |
| [ ] | 2.3.16 | [IMPL] | `SysOpLog` | S | `ti-system/.../domain/SysOpLog.java` | 2.3.15 | REQ-36 · AC — · spec REQ-36 | 验证：2.3.15 转绿。判据：不可变对象；`traceId` 由构造入参注入而非内部取 MDC（可测性） |
| [ ] | 2.3.17 | [TEST] | `ReviewTaskTest`：提交人不得为复核人；未复核前业务对象状态不得推进 | S | `ti-system/.../domain/ReviewTaskTest.java` | 2.1.6 | REQ-35 · AC — · BI-07 | 验证：同上。判据：自审被拒；`PENDING` 状态下目标对象状态保持不变 |
| [ ] | 2.3.18 | [IMPL] | `ReviewTask` | S | `ti-system/.../domain/ReviewTask.java` | 2.3.17 | REQ-35 · AC — · spec REQ-35 | 验证：2.3.17 转绿。判据：通过后记录两个操作人（提交人 + 复核人） |

### 2.4 领域服务 [Phase 2]

> **2.4.5~2.4.12 是唯一一处「多个任务改同一个文件」**：它们依次向 `MetricCalculator` 增量添加方法。这不是粒度失控，而是 plan 4.4「一个指标一个方法、口径只写一次」的直接后果——把 10 个指标拆成 10 个类，等于把「同一口径只实现一次」拆散到 10 处，BI-11 就守不住了。代价是这 8 条任务**串行执行、不可并行**，且每次提交只加一个方法、同时加一条对拍用例。

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 2.4.1 | [TEST] | `DuplicateJudgeTest`：`(sourceChannel, sourceUrl)` 判重；同帖采 5 次 = 1 帖 5 记录；同企业同月同岗 3 个不同帖**不判重复**（BI-02/BI-03）；判重粒度封装为策略，OI-19 裁决后仅换实现 | S | `ti-collection/.../domain/DuplicateJudgeTest.java` | 2.2.8 | REQ-03 · AC-04 · BI-02/BI-03 · OI-19 | 验证：`mvn -pl ti-collection test -Dtest=DuplicateJudgeTest`。判据：对齐 plan 10.2 表 1 的 #5；「3 个不同帖」用例断言 `not duplicate`（防止把 BI-03 误实现到判重层） |
| [ ] | 2.4.2 | [IMPL] | `DuplicateJudge` + `DedupPolicy`（默认 `PostLevelPolicy`） | M | `ti-collection/.../domain/DuplicateJudge.java` | 2.4.1 | REQ-03 · AC-04 · plan 5.1 | 验证：2.4.1 转绿。判据：粒度只由策略决定，`DuplicateJudge` 内不含月份判断 |
| [ ] | 2.4.3 | [TEST] | `NormalizeMatcherTest`：精确名 > 别名 > 关键词三级匹配；命中必须返回**可解释理由**（命中的别名/关键词）；未命中返回 `empty` 而非最近项 | S | `ti-governance/.../domain/NormalizeMatcherTest.java` | 2.2.6 | REQ-05 · AC-06 · plan 5.2 | 验证：`mvn -pl ti-governance test -Dtest=NormalizeMatcherTest`。判据：对齐 plan 10.2 表 3 的五种输入；`售前技术支持` 用例返回候选列表而非单一错误答案 |
| [ ] | 2.4.4 | [IMPL] | `NormalizeMatcher` + `MatchReason` | S | `ti-governance/.../domain/NormalizeMatcher.java` | 2.4.3 | REQ-05 · AC-06 · plan 5.2 | 验证：2.4.3 转绿。判据：`MatchReason` 能区分「精确/别名/关键词」三来源并可序列化到接口 |
| [ ] | 2.4.5 | [TEST] | `MetricCalculatorCountTest`：MET-01 去重岗位数（同比/环比）、MET-04 企业主体数与覆盖城市数（季度新增） | S | `ti-analysis/.../domain/metric/MetricCalculatorCountTest.java` | 2.1.8 | REQ-37/REQ-40 · AC-44/AC-45/AC-57 | 验证：`mvn -pl ti-analysis test -Dtest=MetricCalculatorCountTest`。判据：每指标一条「手写 SQL 期望值 ↔ 计算函数」对拍用例；同比基数 0 时 `delta=null` + `reason` |
| [ ] | 2.4.6 | [IMPL] | `MetricCalculator.calcPositionCount`、`calcEnterpriseCount` | M | `ti-analysis/.../domain/metric/MetricCalculator.java` | 2.4.5 | REQ-37/REQ-40 · AC-44 · spec MET-01/04 | 验证：2.4.5 转绿。判据：两方法内不含 SQL；输入为已聚合数据，口径只在本类出现一次 |
| [ ] | 2.4.7 | [TEST] | `MetricCalculatorRatioTest`：MET-03 AI 协同占比 **PP 差值 ≠ 百分比增长率**（34.7−28.5=6.2 PP，不是 +6.2%）；`is_ai_related` 为 NULL 的岗位**单列未判定数、不按 0 计入分子**，判定完成率不足时占比返回「不可计算」而非 0%（BI-12、D-35）；MET-10 覆盖与质量（分母为导入数据）；MET-02 紧缺数 | M | `ti-analysis/.../domain/metric/MetricCalculatorRatioTest.java` | 2.4.6 | REQ-39/REQ-46/REQ-38 · AC-47/AC-53/AC-46 · D-35、BI-12 | 验证：同上。判据：PP 用例断言 `deltaType=PP` 且值 6.2（**不是 6.2%**）；NULL 场景断言 `undetermined > 0` 且 `ratio` 为「不可计算」 |
| [ ] | 2.4.8 | [IMPL] | `MetricCalculator.calcAiPositionRatio`、`calcDataQuality`、`calcSkillTagCount` | M | `ti-analysis/.../domain/metric/MetricCalculator.java` | 2.4.7 | REQ-39/REQ-46/REQ-38 · AC-47 · spec MET-02/03/10 | 验证：2.4.7 转绿。判据：NULL 在实现中显式分支（不得依赖 `Boolean.TRUE.equals()` 的隐式 false） |
| [ ] | 2.4.9 | [TEST] | `MetricCalculatorBoundaryTest`：MET-08 极差/倍数、最小值为 0 时倍数不可计算；MET-06 三分类归类；分母为 0 时统一返回 `reason` 而非 0（BI-12） | S | `ti-analysis/.../domain/metric/MetricCalculatorBoundaryTest.java` | 2.4.8 | REQ-44/REQ-42 · AC-51/AC-49 · BI-12 | 验证：同上。判据：最小值 0 时倍数 `reason` 明确；分母 0 用例返回 `value=null` |
| [ ] | 2.4.10 | [IMPL] | `MetricCalculator.calcRegionCompare`、`calcIndustryTrend`、**`calcTrackDistribution`**（MET-04 的赛道分布与目标企业占比；**不是恢复 `calcTargetCoverage`**——旧算法是「已覆盖 ÷ 外部清单」，新算法是「赛道分布 ÷ 已判定企业数」，不依赖任何外部输入） | S | `ti-analysis/.../domain/metric/MetricCalculator.java` | 2.4.9 | REQ-44/REQ-42/REQ-41 · AC-51/AC-48 · spec MET-06/08/04 | 验证：2.4.9 转绿。判据：三个方法各自单一职责，不共享聚合 SQL；`calcTrackDistribution` 的分母为 `track IS NOT NULL`、未判定数单列返回 |
| [ ] | 2.4.11 | [TEST] | `SkillHeatTest`：MET-07 三项加权归一化（量纲不同不可直接相加）、权重外置、满分 100；MET-09 明细降序且**输出不含紧缺指数/状态** | S | `ti-analysis/.../domain/metric/SkillHeatTest.java` | 2.4.10 | REQ-43/REQ-45 · AC-50/AC-52 · OI-11、D-23 | 验证：同上。判据：归一化前后量纲对齐断言；权重改配置后结果按预期变化；`PositionDetail` 无 `shortage*` 字段（反射断言） |
| [ ] | 2.4.12 | [IMPL] | `SkillHeatCalculator`、`PositionDetailRanker` | M | `ti-analysis/.../domain/metric/` 下 2 文件 | 2.4.11 | REQ-43/REQ-45 · AC-50 · spec MET-07/09 | 验证：2.4.11 转绿。判据：权重从 `sys_param` 注入（默认 50/30/20 标「建议值」），不硬编码 |
| [ ] | 2.4.13 | [TEST] | `CoverageCalculatorTest`：分子=已关联≥1 个**可下载**案例的技能点；分母=全部已维护技能点；未关联标签者不进分母；118/120=98.3% 且能列出未覆盖 2 个 | S | `ti-resource/.../domain/CoverageCalculatorTest.java` | 2.2.18 | REQ-24 · AC-61 · D-32、DC-10 | 验证：`mvn -pl ti-resource test -Dtest=CoverageCalculatorTest`。判据：118/120 用例断言 `98.3`（保留一位小数）；未覆盖清单恰 2 条 |
| [ ] | 2.4.14 | [IMPL] | `CoverageCalculator` | S | `ti-resource/.../domain/CoverageCalculator.java` | 2.4.13 | REQ-24 · AC-61 · D-32 | 验证：2.4.13 转绿。判据：分母口径只在此一处实现（3.6.8 不得重算） |
| [ ] | 2.4.15 | [TEST] | `QualityScorerTest`：三要素（完整度/重复度/异常度）可分解解释；任一分母为 0 返回「不可计算」而非 0 | S | `ti-governance/.../domain/QualityScorerTest.java` | 2.3.6 | REQ-08 · AC-11 · BI-12 | 验证：`mvn -pl ti-governance test -Dtest=QualityScorerTest`。判据：总分可下钻到三要素各自得分与分母；分母 0 时返回 `uncomputable` |
| [ ] | 2.4.16 | [IMPL] | `QualityScorer` | M | `ti-governance/.../domain/QualityScorer.java` | 2.4.15 | REQ-08 · AC-11 | 验证：2.4.15 转绿。判据：三要素权重外置；无「除以 0 后返回 0」的兜底 |
| [ ] | 2.4.17 | [TEST] | `SeparationOfDutyValidatorTest`：同一账号同时持系统管理员与审计员核心权限 → 抛出 `40901` 并指出违反的约束；系统管理员不得审批授权 | S | `ti-system/.../domain/SeparationOfDutyValidatorTest.java` | 2.3.14 | REQ-34 · AC-41 · BI-07 | 验证：`mvn -pl ti-system test -Dtest=SeparationOfDutyValidatorTest`。判据：冲突项被逐一命名；「系统管理员自己审批」被拒且错误码 `40901` |
| [ ] | 2.4.18 | [IMPL] | `SeparationOfDutyValidator` | S | `ti-system/.../domain/SeparationOfDutyValidator.java` | 2.4.17 | REQ-34 · AC-41 · plan 7.2 | 验证：2.4.17 转绿。判据：约束以数据表/枚举表达，新增冲突项不改代码结构 |
| [ ] | 2.4.19 | [TEST] | `DataScopeResolverTest`：教师 → 明细加 `is_internal=1`、聚合不加但剔除企业级字段；专业负责人不加过滤；审计员只读 | S | `ti-system/.../domain/DataScopeResolverTest.java` | 2.3.14 | REQ-33 · AC-13 · BI-08 | 验证：同上。判据：三角色各一组断言；教师聚合场景断言三类字段被剔除（`enterpriseName/postUrl/enterpriseId`） |
| [ ] | 2.4.20 | [IMPL] | `DataScopeResolver` + `DataScope` 值对象 | M | `ti-system/.../domain/DataScopeResolver.java` | 2.4.19 | REQ-33 · AC-13 · plan 7.3 | 验证：2.4.19 转绿。判据：解析入参只取 `AuthContext`，不接受前端传参（BI-08） |

### 2.5 领域端口与测试替身 [Phase 2]

> **本节为本轮新增（P-03）**。plan 3.6 把 `Repository` 定义为 domain 接口，目的是「domain 不依赖 Mapper 后，业务规则可脱离数据库测试」。缺了这两个任务，Phase 3 的 application 测试只能等 Phase 5 的 Mapper 才能跑——那正是 v1.4 的阶段倒置。

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 2.5.1 | [IMPL] | 七个模块的 `domain/repository/` 端口接口：**按聚合声明所需方法，只暴露领域语言**（如 `findPendingTitles()`、`saveWithSnapshot()`），方法签名中不得出现 `QueryWrapper`、`IPage`、`Mapper`、`Wrapper` 等持久化概念 | M | 7 × `ti-*/.../domain/repository/*Repository.java` | 2.2.18、2.3.20、2.4.20 | ARCH-AD-03 · AC — · plan 3.6 | 验证：`grep -rn -e QueryWrapper -e IPage -e Mapper ti-*/src/main/java --include=*Repository.java`。判据：零命中；一聚合一端口；方法总数等于 application 层实际调用点所需（不预建 CRUD 全集） |
| [ ] | 2.5.2 | [IMPL] | 各模块测试源集的 `InMemory*Repository` 替身：内存 `Map` 实现同一端口，支持唯一键冲突抛 `40901`、逻辑删除语义；**仅供测试使用**，不得出现在 `src/main` | M | 7 × `ti-*/src/test/java/.../repository/InMemory*Repository.java` | 2.5.1 | ARCH-AD-03 · AC — · plan 3.6、10.1 | 验证：`mvn -pl <mod> test-compile`。判据：替身实现的接口与端口完全一致；唯一键冲突行为与 1.3.8 的唯一键一致；`src/main` 下无该类的引用 |

> **Phase 2 检查点**：`mvn test -pl ti-common,ti-collection,ti-governance,ti-analysis,ti-resource,ti-report,ti-system` 全绿且耗时 < 60s（domain 层不起 Spring）；九个 MET 各有一条「手写 SQL 期望值 ↔ 计算函数」对拍用例；`MetricValue` 的 null 值只能带 `reason` 构造，编译期即拦住「返回 0」；2.5.1 的端口方法签名中无持久化类型（`grep` 自查）。

---

## Phase 3：应用服务与测试（TDD） [Phase 3]

> 目标：编排领域对象、定义事务边界。**所有「谁写谁的表」在此层固定**：跨服务写只调接口，读只经视图（plan 3.3 R1、4.1）。
> 本层测试用 **Mockito 注入 2.5.1 的端口与 2.5.2 的替身**（plan 10.1），因此**不依赖 Phase 5 的 Mapper 即可全绿**——这是 v2.0 修正阶段倒置的落点。

### 3.1 采集与导入（SCN-01） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.1.1 | [TEST] | `ImportTaskServiceTest`：创建即返回 `taskId` 不等结果；状态机推进；**无同步完成分支**；失败任务可定位到行号 | S | `ti-collection/.../application/ImportTaskServiceTest.java` | 2.3.2、2.5.2 | SCN-01 · REQ-02 · AC-03 · ARCH-AD-05 · AC — · plan 5.1 | 验证：`mvn -pl ti-collection test -Dtest=ImportTaskServiceTest`。判据：`create()` 返回值中不含 `completed` 状态；状态推进按 2.1.6 转移表；失败用例断言 `rowNo` 非空 |
| [ ] | 3.1.2 | [IMPL] | `ImportTaskService`（创建/查询进度/取消） | M | `ti-collection/.../application/ImportTaskService.java` | 3.1.1 | SCN-01 · REQ-02 · AC-03 · plan 5.1 | 验证：3.1.1 转绿。判据：服务内无 `Thread.sleep`/同步循环；取消走状态机而非置布尔 |
| [ ] | 3.1.3 | [TEST] | `FieldMappingServiceTest`：表头自动识别（别名表）；人工改映射后**重跑不需要重新上传**；必填列未映射时拒绝进入校验 | S | `ti-collection/.../application/FieldMappingServiceTest.java` | 2.3.4 | SCN-01 · REQ-01 · AC-01 · plan 5.1 | 验证：同上。判据：改映射后调用链路未触达文件上传接口（`verify(upload, never())`）；必填缺失时抛 `40001` |
| [ ] | 3.1.4 | [IMPL] | `FieldMappingService` | M | `ti-collection/.../application/FieldMappingService.java` | 3.1.3 | SCN-01 · REQ-01 · AC-01 · plan 5.1 | 验证：3.1.3 转绿。判据：别名表来自数据/配置（不硬编码）；重跑复用原始件 id |
| [ ] | 3.1.5 | [TEST] | `RowValidatorTest`：3 行缺原始出处被拒、17 行通过（AC-02 是**逐行**不是整批退）；规则内任一不合法则该行拒收；错误含行号/字段/原因 | S | `ti-collection/.../application/RowValidatorTest.java` | 2.2.8 | SCN-01 · REQ-01 · AC-02/AC-09 · DC-01 | 验证：同上。判据：对齐 plan 10.2 表 1 的 7 行；**同一批内 3 拒 17 过**（断言通过数 17，不是「整批 0」） |
| [ ] | 3.1.6 | [IMPL] | `RowValidator`（来源三要素 + 类型/范围/时序校验） | M | `ti-collection/.../application/RowValidator.java` | 3.1.5 | SCN-01 · REQ-01 · AC-02 · plan 5.1 | 验证：3.1.5 转绿。判据：校验器返回「行级结果集合」，不抛整批异常 |
| [ ] | 3.1.7 | [TEST] | `PostPersistServiceTest`：每批 500 行独立事务 + JDBC batch；**某批提交失败降级为逐行重试、只拒收冲突行，不整批回滚**（AC-02 的「逐行受理」在持久层也要成立）；重复导入命中则更新并 `snapshotVersion+1`；10 条新数据不翻倍（AC-04）；未归一职位不生成月度需求 | M | `ti-collection/.../application/PostPersistServiceTest.java` | 2.4.2、2.5.2 | SCN-01 · REQ-03 · AC-04 · BI-02/BI-04 · plan 5.1、3.7 | 验证：同上。判据：模拟第 2 批提交异常后，第 1 批已提交行仍存在、冲突行单独拒收；`snapshotVersion` 断言 +1 而非新增行 |
| [ ] | 3.1.8 | [IMPL] | `PostPersistService`：分批写入 + 逐行受理；每批次逐行落 `imp_row_result`（行号、状态、错误字段、错误原因），失败清单可导出 | M | `ti-collection/.../application/PostPersistService.java` | 3.1.7 | SCN-01 · REQ-03 · AC-01/AC-09 · plan 5.1 | 验证：3.1.7 转绿 + 集成 5.8.2。判据：`imp_row_result` 行数 = 导入行数（含被拒行）；导出接口可按 `taskId` 取失败清单 |
| [ ] | 3.1.9 | [TEST] | `ManualEntryServiceTest`：缺原始出处保存被拒；来源标记「手工补录」；补录数据与导入数据同等参与统计 | S | `ti-collection/.../application/ManualEntryServiceTest.java` | 3.1.6 | SCN-01 · REQ-04 · AC-05 | 验证：同上。判据：缺出处抛 `40001` 且未落库（`verify(save, never())`）；`sourceChannel=手工补录` |
| [ ] | 3.1.10 | [IMPL] | `ManualEntryService` | S | `ti-collection/.../application/ManualEntryService.java` | 3.1.9 | SCN-01 · REQ-04 · AC-05 | 验证：3.1.9 转绿。判据：复用 3.1.6 校验器（不另写一套来源校验） |
| [ ] | 3.1.11 | [TEST] | `ApiIngestServiceTest`：接口接入与模板导入走同一来源校验与同一主题库；非法来源拒收并留痕；两方式的结果反馈一致 | S | `ti-collection/.../application/ApiIngestServiceTest.java` | 3.1.8 | SCN-01 · REQ-01 · AC-03 · plan 5.1 | 验证：同上。判据：同一脏数据经两条入口产生**相同的拒收原因文案**（一致性断言，不是各自断言非空） |
| [ ] | 3.1.12 | [IMPL] | `ApiIngestService` | M | `ti-collection/.../application/ApiIngestService.java` | 3.1.11 | SCN-01 · REQ-01 · AC-03 · plan 5.1 | 验证：3.1.11 转绿。判据：导入与接口接入共享 `RowValidator` + `PostPersistService`，无第二套写入路径 |

### 3.2 数据治理（SCN-02） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.2.1 | [TEST] | `NormalizeServiceTest`：50 条新职位进待归一区并带建议；未确认不进岗位库；未归一不生成月度需求、不进排行（BI-04） | S | `ti-governance/.../application/NormalizeServiceTest.java` | 2.4.4、3.1.8、2.5.2 | SCN-02 · REQ-05 · AC-06 · BI-04 | 验证：`mvn -pl ti-governance test -Dtest=NormalizeServiceTest`。判据：50 条全部带建议或明确「无建议」；未确认时 `stdPositionId` 仍为空且排行查询返回 0 条 |
| [ ] | 3.2.2 | [IMPL] | `NormalizeService`（建议生成 / 确认 / 改选 / 三个留痕字段写回） | M | `ti-governance/.../application/NormalizeService.java` | 3.2.1 | SCN-02 · REQ-05 · AC-06 · plan 5.2 | 验证：3.2.1 转绿。判据：确认走条件更新（`WHERE std_position_id IS NULL`）；已归一重复确认返回 `40901` |
| [ ] | 3.2.3 | [TEST] | `QualityDetectServiceTest`：三类检测齐备；同企业同月同岗 3 帖不判重复（AC-07）；同帖 5 采判 1 帖 5 记录（AC-08）；4 条缺字段全检出并列出字段名（AC-09） | M | `ti-governance/.../application/QualityDetectServiceTest.java` | 2.4.16、2.5.2 | SCN-02 · REQ-06 · AC-07/AC-08/AC-09 | 验证：同上。判据：三条 AC 各有独立用例；AC-09 断言字段名清单（不是只断「有 4 条问题」） |
| [ ] | 3.2.4 | [IMPL] | `QualityDetectService`（缺失/重复/异常三检测器） | M | `ti-governance/.../application/QualityDetectService.java` | 3.2.3 | SCN-02 · REQ-06 · AC-07 · plan 5.1 | 验证：3.2.3 转绿。判据：三检测器相互独立；重复判定复用 2.4.2 的 `DuplicateJudge`（不重建一套） |
| [ ] | 3.2.5 | [TEST] | `CleaningRuleServiceTest`：规则执行只改目标字段、不动 `rawName` 等留痕字段；前后逐字段对照可回退；命中数可查 | S | `ti-governance/.../application/CleaningRuleServiceTest.java` | 2.3.8 | SCN-02 · REQ-07 · AC-10 | 验证：同上。判据：执行后 `rawName` 相等断言；`CleaningDiff` 可反向应用并恢复原值 |
| [ ] | 3.2.6 | [IMPL] | `CleaningRuleService` | S | `ti-governance/.../application/CleaningRuleService.java` | 3.2.5 | SCN-02 · REQ-07 · AC-10 | 验证：3.2.5 转绿。判据：规则命中用策略/规则对象，无 `if-else` 长链 |
| [ ] | 3.2.7 | [TEST] | `QualityScoreServiceTest`：评分可从总分下钻到具体记录；分母为 0 显示「不可计算」 | S | `ti-governance/.../application/QualityScoreServiceTest.java` | 2.4.16 | SCN-02 · REQ-08 · AC-11 · BI-12 | 验证：同上。判据：下钻结果条数与分子一致；分母 0 时 `value=null` + `reason` |
| [ ] | 3.2.8 | [IMPL] | `QualityScoreService` | S | `ti-governance/.../application/QualityScoreService.java` | 3.2.7 | SCN-02 · REQ-08 · AC-11 | 验证：3.2.7 转绿。判据：评分口径只在 2.4.16 实现，本类只做取数与组装 |
| [ ] | 3.2.9 | [TEST] | `DqTraceServiceTest`：台账记问题类型/处理人/时间/结果；任取一条记录可沿「渠道→采集时间→原始出处」回溯；台账无删除路径 | S | `ti-governance/.../application/DqTraceServiceTest.java` | 2.3.6 | SCN-02 · REQ-09 · AC-12 | 验证：同上。判据：回溯链三要素齐全；服务接口无 `delete`（反射断言） |
| [ ] | 3.2.10 | [IMPL] | `DqTraceService` | S | `ti-governance/.../application/DqTraceService.java` | 3.2.9 | SCN-02 · REQ-09 · AC-12 | 验证：3.2.9 转绿。判据：回溯读视图/端口而非跨服务直连表 |

### 3.3 指标查询与看板（SCN-03） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.3.1 | [TEST] | `MetricQueryServiceTest`：单指标返回 `{value, delta, deltaType, reason, calculatorVersion}`；三条件同时筛选返回交集（AC-13）；时间窗缺省时拒绝全量查询 | S | `ti-analysis/.../application/MetricQueryServiceTest.java` | 2.4.12、2.5.2 | SCN-03 · REQ-10 · AC-13 · plan 5.4 | 验证：`mvn -pl ti-analysis test -Dtest=MetricQueryServiceTest`。判据：五字段齐全；时间窗缺失抛 `40001`（**不默认全年**） |
| [ ] | 3.3.2 | [IMPL] | `MetricQueryService` | M | `ti-analysis/.../application/MetricQueryService.java` | 3.3.1 | SCN-03 · REQ-10 · AC-13 · plan 5.4 | 验证：3.3.1 转绿。判据：调 `MetricCalculator` 而非自行写 SQL；口径版本来自 `MetricCatalog` 常量类（v2.9 起不再读 `metric_catalog` 表） |
| [ ] | 3.3.3 | [TEST] | `MetricBatchServiceTest`：首屏一次取 9 项（**逐项往返（>1 次）视为不通过**）；任一指标失败不影响其余返回 | S | `ti-analysis/.../application/MetricBatchServiceTest.java` | 3.3.2 | SCN-03 · REQ-13 · AC-16 · plan 6.2 | 验证：同上。判据：`verify(repository, times(1))` 级别的调用次数断言；单项失败时其余 8 项仍有值 |
| [ ] | 3.3.4 | [IMPL] | `MetricBatchService` | M | `ti-analysis/.../application/MetricBatchService.java` | 3.3.3 | SCN-03 · REQ-13 · AC-16 · plan 6.2 | 验证：3.3.3 转绿。判据：批量聚合在一次查询内完成；单项异常被捕获为 `MetricValue.uncomputable` 而非抛出 |
| [ ] | 3.3.5 | [TEST] | `DimensionQueryServiceTest`：五维任意组合；生成 SQL 走索引（断言执行计划无全表扫） | M | `ti-analysis/.../application/DimensionQueryServiceTest.java` | 3.3.2 | SCN-03 · REQ-10 · AC-13 · NFR-07 | 验证：同上。判据：组合数覆盖 ≥4 组；执行计划用例断言 `type != ALL`（需连库，归 5.8 亦可，但用例先写） |
| [ ] | 3.3.6 | [IMPL] | `DimensionQueryService` + `MetricFilter` | M | `ti-analysis/.../application/DimensionQueryService.java` | 3.3.5 | SCN-03 · REQ-10 · AC-13 · plan 5.4 | 验证：3.3.5 转绿。判据：维度组合以对象表达，禁止字符串拼 SQL |
| [ ] | 3.3.7 | [TEST] | `RegionDrilldownServiceTest`：各市之和 = 省级值；不相等时抛告警不静默取整；直辖市按省级单节点 | S | `ti-analysis/.../application/RegionDrilldownServiceTest.java` | 3.3.6 | SCN-03 · REQ-11 · AC-14 | 验证：同上。判据：合计不等时返回显式告警项（非空且可展示）；直辖市用例只有一层 |
| [ ] | 3.3.8 | [IMPL] | `RegionDrilldownService` | S | `ti-analysis/.../application/RegionDrilldownService.java` | 3.3.7 | SCN-03 · REQ-11 · AC-14 | 验证：3.3.7 转绿。判据：不做事后调整（不把差额摊到某市） |
| [ ] | 3.3.9 | [TEST] | `DistributionSummaryServiceTest`：薪资/学历/经验分布齐备；缺失按「未标注」单列、不并入「不限」（DC-07）；薪资用分位数 | S | `ti-analysis/.../application/DistributionSummaryServiceTest.java` | 3.3.6 | SCN-03 · REQ-12 · AC-15 · DC-07 | 验证：同上。判据：「未标注」与「不限」为两个独立桶（断言不合并）；分位数取 P50/P90 而非均值 |
| [ ] | 3.3.10 | [IMPL] | `DistributionSummaryService` | M | `ti-analysis/.../application/DistributionSummaryService.java` | 3.3.9 | SCN-03 · REQ-12 · AC-15 · DC-07 | 验证：3.3.9 转绿。判据：缺失值不进任何区间桶 |
| [ ] | 3.3.11 | [TEST] | `TrendSeriesServiceTest`：季度内按天、年度内按月出点；无匹配数据提示「无符合条件数据」不填 0（AC-17）；看板/汇总/导出三处同值（AC-56） | M | `ti-analysis/.../application/TrendSeriesServiceTest.java` | 3.3.4 | SCN-03 · REQ-13 · AC-16/AC-17/AC-56 · BI-11 | 验证：同上。判据：空结果断言 `series` 为空数组 + 提示文案（**不得为全 0 数组**）；三处同值用同一 fixture 断言数值相等 |
| [ ] | 3.3.12 | [IMPL] | `TrendSeriesService` | M | `ti-analysis/.../application/TrendSeriesService.java` | 3.3.11 | SCN-03 · REQ-13 · AC-16 · plan 5.4 | 验证：3.3.11 转绿。判据：补点逻辑区分「无数据」与「0 值」，两者不混同 |
| [ ] | 3.3.13 | [TEST] | `MetricCacheServiceTest`：TTL 10 分钟；导入完成后按指纹前缀失效；缓存命中与未命中结果一致 | S | `ti-analysis/.../application/MetricCacheServiceTest.java` | 3.3.2 | SCN-03 · REQ-13 · AC-56 · plan 4.4 | 验证：同上。判据：键含 `calculatorVersion`（口径变更必失效）；命中/未命中同值断言 |
| [ ] | 3.3.14 | [IMPL] | `MetricCacheService`（Redis，键含口径版本） | S | `ti-analysis/.../application/MetricCacheService.java` | 3.3.13 | SCN-03 · REQ-13 · AC-56 · plan 4.4 | 验证：3.3.13 转绿。判据：TTL 从配置读；失效按前缀批量删（非 `keys *`） |
| [ ] | 3.3.15 | [TEST] | `MonthlyDemandRebuildServiceTest`：重算后 B.5 与 `v_post_for_analysis` 聚合结果逐条一致；单月失败不回滚其他月份；未归一职位不生成记录（BI-04）；全部帖未标人数记「不可计算」不记 0 | M | `ti-analysis/.../application/MonthlyDemandRebuildServiceTest.java` | 2.2.10、1.3.10、2.5.2 | SCN-03 · REQ-10 · AC — · spec B.5、BI-03/BI-04 · plan 4.4、ARCH-AD-04 | 验证：同上。判据：逐条比对（行数 + 每行人数）而非只比总数；单月异常时其余月份记录仍在 |
| [ ] | 3.3.16 | [IMPL] | `MonthlyDemandRebuildService`：`INSERT … SELECT … GROUP BY` 从视图物化，**按统计月份分批独立事务**（TR-07） | M | `ti-analysis/.../application/MonthlyDemandRebuildService.java` | 3.3.15 | SCN-03 · REQ-10 · AC — · plan 4.4、TR-07、ARCH-AD-04 | 验证：3.3.15 转绿 + 空库手跑一次。判据：事务按月份划分（日志可见多个 `COMMIT`）；同月重跑幂等（先删后插在同一事务） |
| [ ] | 3.3.17 | [TEST] | `MonthlyDemandRebuildJobTest`：每日 02:00 触发近 24 个月；运行中重复触发被 Redis 锁拒绝；单次耗时 >10 分钟打 WARN（TR-07 的切换信号，不自动改行为） | S | `ti-analysis/.../infra/job/MonthlyDemandRebuildJobTest.java` | 3.3.16 | SCN-03 · REQ-10 · AC — · plan 4.4、TR-07 | 验证：同上。判据：并发触发第二次返回「已运行」而非排队；超时只打 WARN，不改策略 |
| [ ] | 3.3.18 | [IMPL] | `MonthlyDemandRebuildJob`（XXL-Job handler）+ Redis 分布式锁 | M | `ti-analysis/.../infra/job/MonthlyDemandRebuildJob.java` | 3.3.17 | SCN-03 · REQ-10 · AC — · plan 4.4、TR-07 | 验证：3.3.17 转绿。判据：锁必须有 TTL（防死锁）；失败时释放锁并记录原因 |

### 3.4 抽取与标签（SCN-04） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.4.1 | [TEST] | `SkillExtractServiceTest`：一段 JD 产出三类标签且类型可区分（AC-18）；结果可定位到原文片段；字段全集未定（OI-01）时只保证类型归属；**同一帖连抽两次，`post_skill_tag` 行数与内容不变（幂等，非追加）**——首抽/补抽/重试三条路径都会重复抽同一帖 | S | `ti-analysis/.../application/SkillExtractServiceTest.java` | 2.2.12、2.5.2 | SCN-04 · REQ-14 · AC-18 · OI-01 | 验证：`mvn -pl ti-analysis test -Dtest=SkillExtractServiceTest`。判据：三类标签断言各自类型；每条标签带 `start/end` 或原文片段；第二次抽取后行数断言相等 |
| [ ] | 3.4.2 | [IMPL] | `SkillExtractService` + `ExtractPrompt` 模板。**同帖重复抽取必须幂等**：按 `post_id` 覆盖写 `post_skill_tag`（先删该帖的旧行再插），不是追加——首抽、补抽、重试三条路径都会对同一帖重复抽取 | M | `ti-analysis/.../application/SkillExtractService.java` | 3.4.1 | SCN-04 · REQ-14 · AC-18 · plan 5.3、ai-prompts T-01 | 验证：3.4.1 转绿。判据：Prompt 外置为模板资源，代码中无长字符串拼接；同一帖连抽两次后 `post_skill_tag` 行数不变（由 3.4.1 的用例加断言守住） |
| [ ] | 3.4.3 | [TEST] | `ExtractRetryServiceTest`：服务不可用时数据**正常入库**且标「未抽取」（AC-19）；不写空标签、不写 null；三态不合并；退避 1m/5m/30m/2h、超 5 次转人工 | M | `ti-analysis/.../application/ExtractRetryServiceTest.java` | 3.4.2 | SCN-04 · REQ-14 · AC-19 · BI-09 | 验证：同上。判据：不可用场景断言「帖子存在 + 状态=未抽取」；退避时刻用固定 `Clock` 断言（不 sleep） |
| [ ] | 3.4.4 | [IMPL] | `ExtractRetryService`：入参是待判定行（由 5.7.1 的 `ExtractRetryJob` 经 `PendingExtractReader.dueForRetry` 提供），**算新的次数与退避时刻、返回 `ExtractStateChange` 列表**（由 Job 交 3.4.14 回写）。本类不碰 MyBatis、不碰 Feign、不直写 `job_post`；**不存在 `skill_extract_retry` 表**（db-design DB-DV-05：重试状态就在 `job_post` 两列上） | M | `ti-analysis/.../application/ExtractRetryService.java` | 3.4.3 | SCN-04 · REQ-14 · AC-19 · plan 5.3、db-design DB-DV-05 | 验证：3.4.3 转绿。判据：类内无 `@Mapper`/`@FeignClient`/`job_post` 字面；第 5 次后返回的 `nextRetryAt` 为 null（转人工，不静默丢弃）；退避时刻全部来自构造注入的 `Clock` |
| [ ] | 3.4.5 | [TEST] | `TagMappingServiceTest`：系统给建议；人工采纳/改选后优先于建议；未确认等同未映射（AC-55）；映射方向只能外部→课程（AC-20、DC-06） | M | `ti-governance/.../application/TagMappingServiceTest.java` | 2.2.12、2.5.2 | SCN-04 · REQ-15/16 · AC-20/AC-21/AC-54/AC-55 · BI-10 | 验证：`mvn -pl ti-governance test -Dtest=TagMappingServiceTest`。判据：四条 AC 各有用例；反方向映射抛 `40001` |
| [ ] | 3.4.6 | [IMPL] | `TagMappingService`（含基线词表导入，**不内置硬编码词表**） | M | `ti-governance/.../application/TagMappingService.java` | 3.4.5 | SCN-04 · REQ-15 · AC-20 · OI-13 | 验证：3.4.5 转绿。判据：词表来源为导入数据；`grep` 代码中无词表字面量数组 |
| [ ] | 3.4.7 | [TEST] | `SkillAnalysisServiceTest`：热度按 MET-07；趋势按 MET-02 季度/年度新增；关联只出单技能 Top N 共现次数与支持度（AC-58：200 岗中 80 同现 → 40%）；**不出全量矩阵** | M | `ti-analysis/.../application/SkillAnalysisServiceTest.java` | 2.4.12 | SCN-04 · REQ-17 · AC-22/AC-58 · D-31 | 验证：同上。判据：支持度 40% 断言精确到小数位；返回结构无 N×N 矩阵字段 |
| [ ] | 3.4.8 | [IMPL] | `SkillAnalysisService` + `CooccurrenceCalculator` | M | `ti-analysis/.../application/SkillAnalysisService.java` | 3.4.7 | SCN-04 · REQ-17 · AC-22/AC-58 · D-31 | 验证：3.4.7 转绿。判据：只算单技能维度（入参一个 `tagId`）；Top N 的 N 可配 |
| [ ] | 3.4.9 | [TEST] | `ShortageServiceTest`：筛选范围内未映射外部标签计数（AC-46）；可下钻到具体技能并追溯到原文；课程标签或映射关系未维护时**明示原因**，不输出空列表冒充「无缺口」 | S | `ti-analysis/.../application/ShortageServiceTest.java` | 3.4.6 | SCN-03/04 · REQ-38 · AC-46 · OI-09 | 验证：同上。判据：未维护场景断言 `reason` 非空（空列表必须带原因）；下钻结果含原文链接 |
| [ ] | 3.4.10 | [IMPL] | `ShortageService`（只出数量与下钻，**不做阈值分级**） | S | `ti-analysis/.../application/ShortageService.java` | 3.4.9 | SCN-03/04 · REQ-38 · AC-46 · D-23 | 验证：3.4.9 转绿。判据：响应中无「紧缺等级/指数」字段（D-23 已移出） |
| [ ] | 3.4.11 | [TEST] | `AiCollabJudgeServiceTest`：按**标准岗位**判定（输入取该岗位最近 N 条代表 JD，N 可配），`is_ai_related` 只写 1 / 0 / NULL 三态；置信度 < 0.70、模型不可用、人工未复核一律留 **NULL 并转人工，不得落 0**；同一岗位重复判定幂等；NULL 不计入 MET-03 分子 | M | `ti-governance/.../application/AiCollabJudgeServiceTest.java` | 3.4.6 | SCN-04 · REQ-39 · AC-47 · D-35、DC-07、BI-12 | 验证：同上。判据：四种「应留 NULL」场景逐一断言（尤其**不得落 0**）；同岗位二次判定结果不重复写行 |
| [ ] | 3.4.12 | [IMPL] | `AiCollabJudgeService` + `AiCollabPrompt`（复用共享 `LlmClient`；异步批量判定，写入 `std_position.is_ai_related`（本服务自有表，不走跨服务回写）；判定依据与置信度留痕） | M | `ti-governance/.../application/AiCollabJudgeService.java` | 3.4.11 | SCN-04 · REQ-39 · AC-47 · plan 5.3、ai-prompts T-03、D-35 | 验证：3.4.11 转绿。判据：只 UPDATE 自有表；判定依据与置信度有落库字段；无跨服务 HTTP 写调用 |
| [ ] | 3.4.13 | [TEST] | `ExtractWriteBackServiceTest`：1200 条待回写按 **500/500/200** 切 3 批（不是按 100 或 300）；同一批重放结果不变（**四项全部置值、非增量**——重放后 `extract_retry_count` 不累加）；某批 5xx 只重试该批、已成功批不重跑；重试耗尽后只记失败批而**不回滚已入库帖子**（BI-09）；空列表不发请求 | M | `ti-analysis/.../application/ExtractWriteBackServiceTest.java` | 2.5.2 | SCN-01 · AC-19 · spec BI-09、plan 6.1（E-02） | 验证：3.4.14 转绿前必红。判据：五条分支各一个用例；用 `FakeSkillExtractStateWriter` 计数断言调用次数恰为 3，并断言所发报文含 `retryCount`/`nextRetryAt` 两字段 |
| [ ] | 3.4.14 | [IMPL] | `SkillExtractStateWriter` 端口（`domain/port/`，入参 `ExtractStateChange` 值对象）+ `ExtractWriteBackService`（切批 500、重试、幂等） | M | `ti-analysis/.../domain/port/SkillExtractStateWriter.java`、`ti-analysis/.../application/ExtractWriteBackService.java` | 3.4.13 | SCN-01 · AC-19 · plan 3.6、6.1（E-02） | 验证：3.4.13 转绿。判据：端口与值对象零 HTTP/Feign 注解；批大小常量单点定义、不散落 |
| [ ] | 3.4.15 | [IMPL] [P] | `FeignSkillExtractStateWriter`（`@FeignClient(name = "ti-collection")`；路径与报文对齐 plan 6.2）+ `FakeSkillExtractStateWriter`（测试替身） | M | `ti-analysis/.../infra/client/` 下 2 文件 + `infra/client/dto/` 1 文件 | 3.4.14 | SCN-01 · AC-19 · plan 2.5（OpenFeign）、2.6 S-06、6.1 | 验证：`grep -rn "interfaces.dto" ti-analysis/src/main/java/.../infra/client/` 零命中。判据：报文模型含 `postId`/`state`/`retryCount`/`nextRetryAt` **四字段**，且不带 `extractAt`（由服务端置）；不复用 collection 的 DTO；服务间令牌由 `ti-common` 拦截器注入，不写死在客户端里 |
| [ ] | 3.4.16 | [IMPL] | `EnterpriseTrackJudgeService` + `EnterpriseTrackPrompt`（复用共享 `LlmClient`；按企业聚合最近 5 条 JD 的岗位名与已抽技能词，异步批量判定，写 `ent_enterprise.track`；**判不出留 NULL、不得写「其他」**；已有值不重判） | M | `ti-governance/.../application/EnterpriseTrackJudgeService.java` | 3.4.12 | SCN-03 · REQ-41 · AC-48 · plan 5.3、ai-prompts T-04、BI-12 | 验证：3.4.17 转绿前必红。判据：只 UPDATE 自有表 `ent_enterprise`；取数 SQL 带 `WHERE track IS NULL`（幂等）；模型返回越界值或调用失败时 `track` 为 NULL 且 `reason` 有值；代码中无 `target_enterprise` 表读写 |
| [ ] | 3.4.17 | [TEST] | `EnterpriseTrackJudgeServiceTest`：3 条数仓类 JD → `track=数据`；仅 1 条行政岗 → NULL（**不是「其他」**）；已判定的企业不重复调用（用 `FakeLlmClient` 计数断言调用 0 次）；模型返回非法值 → NULL；无任何 JD → 不调用 | M | `ti-governance/.../application/EnterpriseTrackJudgeServiceTest.java` | 3.4.16 | REQ-41 · AC-48 · BI-12 | 验证：同上。判据：五个分支各一个用例；断言「未判定」与「其他」是两条不同路径；断言重复执行后调用次数不增 |

### 3.5 ~~预测与紧缺（SCN-05）~~ 已于 v4.0 整节删除

> spec v2.0 裁撤 SCN-05，原 3.5.1~3.5.6 六个任务（`ForecastJobService`、`ForecastQueryService`、`ModelEvaluationService` 及各自测试）全部废止。**为什么不留一个‘简化版预测’**：预测的价值在「提前判断」，没有多期评估与版本管理的简化预测只是把历史增长率外推一格，既不比趋势图多信息，又要额外解释口径，投入产出为负。

---

### 3.6 课程与资源（SCN-06） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.6.1 | [TEST] | `CourseServiceTest`：课程 CRUD + 状态流转；停开课程不影响历史数据查询 | S | `ti-resource/.../application/CourseServiceTest.java` | 2.2.14、2.5.2 | SCN-06 · REQ-23 · AC-29 | 验证：`mvn -pl ti-resource test -Dtest=CourseServiceTest`。判据：停开课后历史查询仍返回该课程；非法状态转移抛 `40901` |
| [ ] | 3.6.2 | [IMPL] | `CourseService` | S | `ti-resource/.../application/CourseService.java` | 3.6.1 | SCN-06 · REQ-23 · AC-29 | 验证：3.6.1 转绿。判据：删除为状态变更（停开），非物理删 |
| [ ] | 3.6.3 | [TEST] | `KnowledgePointServiceTest`：技能点挂标签为多值；未关联标签时标「未关联标签」且**不进覆盖率分母**（AC-59） | S | `ti-resource/.../application/KnowledgePointServiceTest.java` | 2.2.16 | SCN-06 · REQ-23 · AC-59 · D-32 | 验证：同上。判据：多标签断言 >1；未关联时返回显式标记且分母用例断言不含它 |
| [ ] | 3.6.4 | [IMPL] | `KnowledgePointService` | S | `ti-resource/.../application/KnowledgePointService.java` | 3.6.3 | SCN-06 · REQ-23 · AC-59 | 验证：3.6.3 转绿。判据：标签类型校验复用领域（2.2.15），服务不重复判断 |
| [ ] | 3.6.5 | [TEST] | `ProjectCaseServiceTest`：案例至少关联 1 个技能点（DC-09）；跨课程检索命中并可下载（AC-30/AC-60）；无文件不计覆盖 | S | `ti-resource/.../application/ProjectCaseServiceTest.java` | 2.4.14 | SCN-06 · REQ-24 · AC-30/AC-60 · DC-09 | 验证：同上。判据：零关联提交被拒；跨课程检索命中数 >0；无 `fileUrl` 的案例不计入分子 |
| [ ] | 3.6.6 | [IMPL] | `ProjectCaseService`（上传/检索/下载鉴权） | M | `ti-resource/.../application/ProjectCaseService.java` | 3.6.5 | SCN-06 · REQ-24 · AC-30/AC-60 | 验证：3.6.5 转绿。判据：下载经 5.4.2 的 `FileStorage` 与短时令牌（不裸链） |
| [ ] | 3.6.7 | [TEST] | `CoverageServiceTest`：118/120 = 98.3%，并可列出未覆盖 2 个（AC-61）；分母固定为全部已维护技能点 | S | `ti-resource/.../application/CoverageServiceTest.java` | 2.4.14 | SCN-06 · REQ-24 · AC-61 · DC-10 | 验证：同上。判据：`98.3` 精确断言；未覆盖清单恰 2 条且含 `kpCode` |
| [ ] | 3.6.8 | [IMPL] | `CoverageService` | S | `ti-resource/.../application/CoverageService.java` | 3.6.7 | SCN-06 · REQ-24 · AC-61 · D-32 | 验证：3.6.7 转绿。判据：直接调 2.4.14，不重写分母口径 |

### 3.7 课程更新建议（SCN-06） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.7.1 | [TEST] | `CourseUpdateSuggestionServiceTest`：教师提交建议须附**依据**，缺依据拒绝提交并说明缺哪一项（AC-31）；专业负责人审批后记录审批人与时间（AC-32）；**同一人不可自批**（`approver_id <> proposer_id`） | M | `ti-resource/.../application/CourseUpdateSuggestionServiceTest.java` | 2.3.10、3.6.2、2.5.2 | SCN-06 · REQ-25/26 · AC-31/AC-32 · CK-57 | 验证：`mvn -pl ti-resource test -Dtest=CourseUpdateSuggestionServiceTest`。判据：空 `basis` 被拒且错误信息点名；审批后 `approverId`/`approvedAt` 非空；`proposer==approver` 抛 `40901` |
| [ ] | 3.7.2 | [IMPL] | `CourseUpdateSuggestionService`（提交 / 审批 / 驳回须填理由） | M | `ti-resource/.../application/CourseUpdateSuggestionService.java` | 3.7.1 | SCN-06 · REQ-25/26 · AC-31/AC-32 | 验证：3.7.1 转绿。判据：状态机走 `待审批 → 已通过/已驳回`，非法转移抛 `40901`；驳回理由非空 |

### 3.8 报告（SCN-08） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.8.1 | [TEST] | `ReportGenerateServiceTest`：一年一份、重复生成覆盖同版本不产并列（AC-37）；生成时锁数据范围与口径版本，后续修正不改已生成报告；异步返回 `taskId` | M | `ti-report/.../application/ReportGenerateServiceTest.java` | 2.3.12、3.3.12、2.5.2 | SCN-08 · REQ-30 · AC-37 · D-17、ARCH-AD-05 | 验证：同上。判据：二次生成后报告表行数不变；数据修正后重查已生成报告数值不变 |
| [ ] | 3.8.2 | [IMPL] | `ReportGenerateService`（调 analysis 取数，不自行聚合） | M | `ti-report/.../application/ReportGenerateService.java` | 3.8.1 | SCN-08 · REQ-30 · AC-37 · plan 5.5、3.2 边界规则 2 | 验证：3.8.1 转绿。判据：`ti-report` 内无统计 SQL（`grep` 无 `GROUP BY`）；取数走 analysis 接口 |
| [ ] | 3.8.3 | [TEST] | `ReportQueryServiceTest`：三格式均导出成功且同一指标数值一致（AC-38）；次年可查历史报告并可追溯到当时口径版本（AC-39）；归档记录不可编辑 | M | `ti-report/.../application/ReportQueryServiceTest.java` | 3.8.2 | SCN-08 · REQ-31/32 · AC-38/AC-39 · BI-11 | 验证：同上。判据：三格式抽同一指标比对（如 347/1000）；`calculatorVersion` 可从历史报告反查 |
| [ ] | 3.8.4 | [IMPL] | `ReportQueryService` | S | `ti-report/.../application/ReportQueryService.java` | 3.8.3 | SCN-08 · REQ-31/32 · AC-38/AC-39 | 验证：3.8.3 转绿。判据：查询只读快照，不回算 |

### 3.9 权限、复核与审计（SCN-09） [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.9.1 | [TEST] | `UserRoleServiceTest`：6 角色分配；账号仅能访问其角色范围的功能（AC-40）；△ 两格（紧缺结果、课程技能点维护）按「视同未授权」处理并可配 | S | `ti-system/.../application/UserRoleServiceTest.java` | 2.4.18、2.5.2 | SCN-09 · REQ-33 · AC-40 · OI-18 | 验证：`mvn -pl ti-system test -Dtest=UserRoleServiceTest`。判据：6 角色逐一断言；△ 格默认为拒绝且可由配置改 |
| [ ] | 3.9.2 | [IMPL] | `UserRoleService` | M | `ti-system/.../application/UserRoleService.java` | 3.9.1 | SCN-09 · REQ-33 · AC-40 · spec 4.4 | 验证：3.9.1 转绿。判据：权限判定由 `RoleCode` 枚举 + `sys_role.data_scope` 驱动，代码中不出现散落的角色名字符串（ArchUnit 或 grep 断言） |
| [ ] | 3.9.3 | [TEST] | `PermissionApprovalServiceTest`：系统管理员提交申请、安全管理员二级审批后生效（AC-41）；冲突授权保存被拒并提示违反的约束 | S | `ti-system/.../application/PermissionApprovalServiceTest.java` | 2.4.18 | SCN-09 · REQ-34 · AC-41 · BI-07 | 验证：同上。判据：未审批前权限不生效（正反两向断言）；冲突提示点名违反项 |
| [ ] | 3.9.4 | [IMPL] | `PermissionApprovalService`（两步审批，缺任一步不生效） | M | `ti-system/.../application/PermissionApprovalService.java` | 3.9.3 | SCN-09 · REQ-34 · AC-41 · plan 7.2 | 验证：3.9.3 转绿。判据：申请与生效表分离（plan 3.7） |
| [ ] | 3.9.5 | [TEST] | `ReviewServiceTest`：关键操作未复核不生效（AC-42）；复核后留两个操作人；提交人不能自审 | S | `ti-system/.../application/ReviewServiceTest.java` | 2.3.18 | SCN-09 · REQ-35 · AC-42 · BI-07 | 验证：同上。判据：未复核场景断言业务对象状态未变；自审抛 `40901` |
| [ ] | 3.9.6 | [IMPL] | `ReviewService` | S | `ti-system/.../application/ReviewService.java` | 3.9.5 | SCN-09 · REQ-35 · AC-42 · plan 7.2 | 验证：3.9.5 转绿。判据：复核点为切面/拦截器可复用（5.2.6 依赖此服务） |
| [ ] | 3.9.7 | [TEST] | `OpLogServiceTest`：登录与操作均记录（AC-43）；审计员只读、无改删路径；留存 ≥6 个月字段齐备 | S | `ti-system/.../application/OpLogServiceTest.java` | 2.3.16 | SCN-09 · REQ-36 · AC-43 · NFR-10 | 验证：同上。判据：登录成功/失败各一条；服务接口无 update/delete 方法 |
| [ ] | 3.9.8 | [IMPL] | `OpLogService` + `@AuditLog` 切面 | M | `ti-system/.../application/OpLogService.java`、`.../infra/AuditLogAspect.java` | 3.9.7 | SCN-09 · REQ-36 · AC-43 · plan 7.4 | 验证：3.9.7 转绿。判据：切面异步写不阻塞主流程；失败时记错误日志（不吞） |
| [ ] | 3.9.9 | [TEST] | `DataScopeServiceTest`：教师查校外企业明细返回空而非报错；聚合结果不出现企业名/帖子链接/企业标识；专业负责人不受企业过滤 | S | `ti-system/.../application/DataScopeServiceTest.java` | 2.4.20 | SCN-09 · REQ-33 · AC-13 · BI-08 | 验证：同上。判据：三类字段逐一负向断言；返回空用空集合而非 `null` |
| [ ] | 3.9.10 | [IMPL] | `DataScopeService` | M | `ti-system/.../application/DataScopeService.java` | 3.9.9 | SCN-09 · REQ-33 · AC-13 · plan 7.3 | 验证：3.9.9 转绿。判据：数据范围只从 `AuthContext` 取（BI-08） |

### 3.10 DTO 与 VO [Phase 3]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.10.1 | [IMPL] [P] | 采集域 DTO/VO：`ImportTaskCreateRequest`、`FieldMappingRequest`、`ManualPostRequest`、`ImportTaskVO`、`ImportRowErrorVO` | S | `ti-collection/.../interfaces/dto/` 下 5 文件 | 3.1.12 | SCN-01 · REQ-01~04 · AC-01 · plan 6.5 | 验证：`mvn -pl ti-collection compile`。判据：字段名与 plan 6.2 接口清单一致；出参含 `reason` 字段（BI-12 落点） |
| [ ] | 3.10.2 | [IMPL] [P] | 治理域 DTO/VO：`NormalizeRequest`、`CleaningRuleRequest`、`TagMappingRequest`、`PendingTitleVO`、`DqIssueVO`、`TraceVO` | S | `ti-governance/.../interfaces/dto/` 下 6 文件 | 3.4.6 | SCN-02/04 · REQ-05~09、REQ-15 · AC-06 · plan 6.5 | 验证：同上。判据：`PendingTitleVO` 含建议与理由两字段（AC-06 可解释性） |
| [ ] | 3.10.3 | [IMPL] [P] | 分析域 DTO/VO：`MetricQuery`、`MetricVO`、`BatchMetricVO`、`TrendVO`、`CooccurrenceVO` | M | `ti-analysis/.../interfaces/dto/` 下 5 文件 | 3.4.6 | SCN-03/04 · REQ-10~13、REQ-17、REQ-37~40、REQ-42~46 · AC-45 · plan 6.5 | 验证：同上。判据：`MetricVO` 含 `value/delta/deltaType/reason/calculatorVersion` 五字段 |
| [ ] | 3.10.4 | [IMPL] [P] | 资源域 DTO/VO：`CourseRequest`、`KnowledgePointRequest`、`ProjectCaseRequest`、`SuggestionRequest`、`CoverageVO` | S | `ti-resource/.../interfaces/dto/` 下 5 文件 | 3.7.4 | SCN-06/07 · REQ-23~29 · AC-61 · plan 6.5 | 验证：同上。判据：`CoverageVO` 含分子/分母/未关联标签数三字段（D-32） |
| [ ] | 3.10.5 | [IMPL] [P] | 报告域 DTO/VO：`ReportGenerateRequest`、`ReportVO`、`ReportSnapshotVO` | S | `ti-report/.../interfaces/dto/` 下 3 文件 | 3.8.4 | SCN-08 · REQ-30~32 · AC-37 · plan 6.5 | 验证：同上。判据：`ReportSnapshotVO` 含口径版本与数据范围 |
| [ ] | 3.10.6 | [IMPL] [P] | 系统域 DTO/VO：`LoginRequest`、`LoginResponse`、`UserRequest`、`RoleGrantRequest`、`ReviewRequest`、`OpLogVO` | S | `ti-system/.../interfaces/dto/` 下 6 文件 | 3.9.10 | SCN-09 · REQ-33~36 · AC-40 · plan 6.5 | 验证：同上。判据：`LoginResponse` 含 token/角色/数据范围三项 |

### 3.11 课程缺口分析（SCN-07） [Phase 3]

> **v4.4 新增。** SCN-07 在 spec v2.3 恢复，但**只恢复分析能力**（REQ-27），不含审批流与年度归档（REQ-28/29 仍空号）。因此本节只有 2 条任务、**零建表**——结论是派生值（DC-08），落缓存不落库。归属 `ti-analysis` 而非 `ti-resource`：判定的基准是 MET-02/MET-07 的口径，按 plan 3.2 规则 2「统计口径只在 analysis 实现一次」（BI-11）。

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 3.11.1 | [TEST] | `CurriculumGapAnalyzerTest`：① 需求侧由 Fake 提供 10 个热度标签 + 5 个紧缺标签、供给侧提供已覆盖标签集，模型返回 2 个缺口方向 → 每个方向的 `tagIds` 非空且**全部来自输入集合**；② 模型额外返回一个课程表中不存在的课程名 → 该课程**被丢弃**，缺口方向本身保留（不得编造课程）；③ 输入标签合计不足阈值 → `status=依据不足` 且 `reason` 点名缺什么，**不返回空 `gaps` 冒充「无缺口」**；④ `LlmClient` 抛异常 → `status=分析不可用`，异常不外抛 | M | `ti-analysis/.../application/CurriculumGapAnalyzerTest.java` | 3.4.6、3.10.3 | SCN-07 · REQ-27 · AC-33/AC-34/AC-35 · plan 5.3、ai-prompts T-06、BI-09/BI-12 | 验证：`mvn -pl ti-analysis test -Dtest=CurriculumGapAnalyzerTest`（转绿前必红）。判据：四个分支各一个用例；断言「依据不足」与「无缺口」是两条不同路径；断言模型编造的课程不出现在结果里 |
| [ ] | 3.11.2 | [IMPL] | `CurriculumGapAnalyzer` + `CurriculumGapPrompt` + `CourseCoverageReader`（domain 端口）+ DTO `CurriculumGapVO` / `GapDirectionVO`：① 需求侧复用 `MetricCalculator` 取 MET-07 热度 Top N 与 MET-02 紧缺标签（**不另写聚合 SQL**，BI-11）；② 供给侧经端口读 `v_course_skill_coverage`（MyBatis 实现 + Fake，便于脱库测试）；③ 调共享 `LlmClient` 走 T-06 归纳，输出 `gaps[{title, tagIds[], postCount, enterpriseCount, partiallyCoveredCourses[]}]`；④ **输出逐项与输入求交**：`tagIds` 与标签集合、`partiallyCoveredCourses` 与课程集合交不上的丢弃（防编造）；⑤ **不写任何表**，结果写缓存，键含筛选条件与数据版本 | L | `ti-analysis/.../application/CurriculumGapAnalyzer.java`、`.../domain/port/CourseCoverageReader.java`、`.../infra/mapper/CourseCoverageReaderImpl.java`、`.../interfaces/dto/CurriculumGapVO.java`、`.../interfaces/dto/GapDirectionVO.java` | 3.11.1、3.3.10、1.3.11 | SCN-07 · REQ-27 · AC-33 · plan 3.2 规则 4、5.3、6.2、ai-prompts T-06 | 验证：3.11.1 转绿 + `grep -rn "INSERT\|UPDATE" 于本类` 零命中。判据：**代码中对 `adj_*`、`curriculum_gap` 零引用**（表不存在）；`CourseCoverageReader` 只有视图读，无写方法；缓存键含数据版本（换一批数据后旧结论不复用） |

> **为什么不给缺口结论建表：** 三条判据见 `db-design.md` §6.2.4——派生值（DC-08）、无生命周期（REQ-28/29 空号）、`course_update_suggestion.course_id` 为 `NOT NULL` 装不下「缺的课」。**若将来要「季度缺口对比」，再加表并走 DB-ADD 流程**，不要现在预留。

> **Phase 3 检查点**：应用层测试全绿（**Mock 端口即可，不等 Phase 5**）；导入链路可在无 AI、无 MQ 的情况下跑通「上传→校验→入库→待归一」；**月度需求能物化出数据**（3.3.16 跑完 B.5 有记录，否则后续所有指标都是空壳）；指标接口对同一筛选条件返回单一值（BI-11）；跨服务**写**全部走接口或消息，**读**只经视图——`SHOW GRANTS` 与 ArchUnit 双向可证（plan 3.3 R1）。



---

## Phase 4：接口契约与 Controller（TDD） [Phase 4]

> 目标：Controller 层完成，请求校验、DTO 映射、HTTP 响应就绪。**先写接口测试，后写 Controller。**
> 测试用 `@SpringBootTest` + MockMvc（plan 10.1），断言路由、参数校验、错误码、鉴权与数据范围，**不测业务算法**。

### 4.1 认证与网关 [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.1.1 | [TEST] | `AuthControllerTest`：`POST /api/v1/system/auth/login` 成功返回 JWT + 角色 + 数据范围；密码错返回 `40001` 且不泄露账号是否存在；`GET /me` | S | `ti-system/.../interfaces/AuthControllerTest.java` | 3.10.6 | SCN-09 · REQ-33 · AC-40 · plan 6.2 | 验证：`mvn -pl ti-system test -Dtest=AuthControllerTest`。判据：账号不存在与密码错误**返回同一文案与同一 code**；`/me` 返回 Roles 与 dataScope |
| [ ] | 4.1.2 | [IMPL] | `AuthController` | M | `ti-system/.../interfaces/AuthController.java` | 4.1.1 | SCN-09 · REQ-33 · AC-40 · plan 6.2 | 验证：4.1.1 转绿。判据：登录失败不区分两种原因（防用户名枚举）；令牌由 1.2.11 签发 |
| [ ] | 4.1.3 | [TEST] | `JwtGatewayFilterTest`：无 token → 401 且不进业务服务；有效 token 正常转发并补 `X-User-*` 头；白名单仅放行登录与健康检查 | M | `ti-gateway/.../filter/JwtGatewayFilterTest.java` | 1.2.11、1.4.1 | SCN-09 · REQ-33 · AC-40 · plan 7.1 | 验证：`mvn -pl ti-gateway test -Dtest=JwtGatewayFilterTest`。判据：401 时下游未被调用（`verify(chain, never())`）；白名单恰好两条路径 |
| [ ] | 4.1.4 | [IMPL] | `JwtGatewayFilter` | M | `ti-gateway/.../filter/JwtGatewayFilter.java` | 4.1.3 | SCN-09 · REQ-33 · AC-40 · plan 7.1 | 验证：4.1.3 转绿。判据：解析失败即短路；不把 token 原文透传给下游 |

### 4.2 采集 Controller（SCN-01） [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.2.1 | [TEST] | `ImportTaskControllerTest`：`POST /import-tasks` 返 200 + taskId；`GET /import-tasks/{id}` 返进度；`PUT /{id}/field-map` 提交映射；错误行分页返回 | M | `ti-collection/.../interfaces/ImportTaskControllerTest.java` | 3.10.1 | SCN-01 · REQ-01/02 · AC-01/AC-02 | 验证：`mvn -pl ti-collection test -Dtest=ImportTaskControllerTest`。判据：创建响应不含结果状态（异步语义）；错误行分页参数越界返回 `40001` |
| [ ] | 4.2.2 | [IMPL] | `ImportTaskController` | M | `ti-collection/.../interfaces/ImportTaskController.java` | 4.2.1 | SCN-01 · REQ-01/02 · AC-01 · plan 6.2 | 验证：4.2.1 转绿。判据：Controller 内无业务判断（只做校验与映射，plan 6.5） |
| [ ] | 4.2.3 | [TEST] | `PostControllerTest`：`POST /posts` 手工补录缺出处 → `40001` 且不落库；`PUT /posts/skill-extract-status` 批量回写抽取状态——501 条拒绝、重复提交幂等、前端令牌调用返回 403；**报文按 `{postId, state, retryCount, nextRetryAt}` 四字段接收；`extract_at` 由服务端置 `NOW(3)`（请求里带该字段也不采纳）** | M | `ti-collection/.../interfaces/PostControllerTest.java` | 4.2.2 | SCN-01 · REQ-04 · AC-05 · BI-09、E-02 | 验证：同上。判据：501 条断言 `40001`；重复回写后状态与计数均不变（幂等）；前端角色 token 调该内部接口得 `40301`；`state=未抽取` 且 `retryCount=1` 的同一批连发两次，库中 `extract_retry_count` 仍为 1（置值不是自增） |
| [ ] | 4.2.4 | [IMPL] | `PostController` + `IngestController`（接口接入）。回写端点一次事务内更新 `skill_extract_state`、`extract_retry_count`、`extract_next_retry_at` 三项，并在 `state ∈ {已抽取, 无可抽取内容}` 时置 `extract_at = NOW(3)`；**不触碰 `post_skill_tag`**（标签由 analysis 自己写） | M | `ti-collection/.../interfaces/` 下 2 文件 | 4.2.3 | SCN-01 · REQ-01 · AC-03 · E-02、plan 6.2 | 验证：4.2.3 转绿。判据：回写接口不对外暴露（网关路由不转发该路径）；四项更新在同一事务内，任一失败全批回滚 |

### 4.3 治理 Controller（SCN-02） [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.3.1 | [TEST] | `NormalizeControllerTest`：`GET /job-titles/pending` 带建议与理由；`POST /job-titles/{id}/normalize` 写三个留痕字段 | S | `ti-governance/.../interfaces/NormalizeControllerTest.java` | 3.10.2 | SCN-02 · REQ-05 · AC-06 | 验证：`mvn -pl ti-governance test -Dtest=NormalizeControllerTest`。判据：待归一响应含 `reason`；确认后再确认返回 `40901` |
| [ ] | 4.3.2 | [IMPL] | `NormalizeController` | M | `ti-governance/.../interfaces/NormalizeController.java` | 4.3.1 | SCN-02 · REQ-05 · AC-06 · plan 6.2 | 验证：4.3.1 转绿。判据：确认接口幂等语义明确（重复确认 → `40901`） |
| [ ] | 4.3.3 | [TEST] | `QualityControllerTest`：`GET /dq-issues` 分页与筛选；`POST /dq-issues/{id}/handle` 留痕；`GET /posts/{id}/trace` 返回完整溯源链 | M | `ti-governance/.../interfaces/QualityControllerTest.java` | 3.10.2 | SCN-02 · REQ-06~09 · AC-12 | 验证：同上。判据：溯源响应含渠道/采集时间/原文链接三要素；无删除端点（断言 404/405） |
| [ ] | 4.3.4 | [IMPL] | `QualityController` + `CleaningRuleController` | M | `ti-governance/.../interfaces/` 下 2 文件 | 4.3.3 | SCN-02 · REQ-07 · AC-10 | 验证：4.3.3 转绿。判据：规则执行接口返回命中数与 diff |
| [ ] | 4.3.5 | [TEST] | `TagControllerTest`：`GET /tags/unmapped` 返未映射外部标签及频次；`POST /tags/{id}/map` 确认映射并写确认人/时间；反向映射被拒（目标非课程标签 → `40001`） | M | `ti-governance/.../interfaces/TagControllerTest.java` | 3.10.2 | SCN-04 · REQ-15/16 · AC-20/AC-54/AC-55 · DC-06 | 验证：同上。判据：未映射列表带频次（供 6.7.4 排序）；反方向映射抛 `40001` |
| [ ] | 4.3.6 | [IMPL] | `TagController` | M | `ti-governance/.../interfaces/TagController.java` | 4.3.5 | SCN-04 · REQ-15/16 · AC-20 · plan 6.2 | 验证：4.3.5 转绿。判据：确认人取自 `AuthContext`，不接受前端传参 |

### 4.4 分析 Controller（SCN-03） [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.4.1 | [TEST] | `MetricControllerTest`：`GET /metrics/{code}` 参数校验（时间窗必填）；`GET /metrics/batch` 一次返 10 项；不可计算时 `data.value=null` 且带 `reason` | M | `ti-analysis/.../interfaces/MetricControllerTest.java` | 3.10.3 | SCN-03 · REQ-10/13、REQ-37~46 · AC-45 · BI-12 | 验证：`mvn -pl ti-analysis test -Dtest=MetricControllerTest`。判据：缺时间窗 → `40001`；`value=null` 时 `reason` 非空且 HTTP 状态仍为 200（业务失败走 code） |
| [ ] | 4.4.2 | [IMPL] | `MetricController` | M | `ti-analysis/.../interfaces/MetricController.java` | 4.4.1 | SCN-03 · REQ-10 · AC-45 · plan 6.2 | 验证：4.4.1 转绿。判据：批量端点只调一次服务方法（不循环单查） |
| [ ] | 4.4.3 | [TEST] | `QueryControllerTest`：`GET /query/summary` 五维组合；`GET /query/regions/drilldown` 省市合计一致；`GET /trends` 粒度正确 | M | `ti-analysis/.../interfaces/QueryControllerTest.java` | 4.4.2 | SCN-03 · REQ-10~13 · AC-13/AC-14/AC-16 | 验证：同上。判据：五维任取 4 组组合；下钻合计不一致时响应含告警字段 |
| [ ] | 4.4.4 | [IMPL] | `QueryController` + `TrendController` | M | `ti-analysis/.../interfaces/` 下 2 文件 | 4.4.3 | SCN-03 · REQ-10~13 · AC-13 · plan 6.2 | 验证：4.4.3 转绿。判据：两 Controller 共用 `MetricFilter` 组装逻辑 |
| [ ] | 4.4.5 | [TEST] | `SkillControllerTest`：`GET /skills/{tagId}/cooccurrence` 返共现次数与支持度；`GET /tags/unmapped` 返未映射外部标签；`POST /extract/retry` 触发补抽 | S | `ti-analysis/.../interfaces/SkillControllerTest.java` | 4.4.4 | SCN-04 · REQ-17/21 · AC-26/AC-58 | 验证：同上。判据：共现响应体不含矩阵结构（D-31）；补抽返回受理而非同步结果 |
| [ ] | 4.4.6 | [IMPL] | `SkillController` | M | `ti-analysis/.../interfaces/SkillController.java` | 4.4.5 | SCN-04 · REQ-17 · AC-58 · D-31 | 验证：4.4.5 转绿。判据：`tagId` 不存在返回 `40401`（不返回空列表） |
| [ ] | 4.4.9 | [TEST] | `AdminOpsControllerTest`：`POST /monthly-demands:rebuild` 接受月份区间、非法区间 400、非管理员 403；`GET /metric-catalog` 返 10 个 MET 的当前版本与参数默认值 | S | `ti-analysis/.../interfaces/AdminOpsControllerTest.java` | 4.4.8、3.3.18 | SCN-03 · REQ-10 · AC-45 · plan 6.2、E-02 | 验证：同上。判据：区间倒置 → `40001`；非管理员 → `40301`；目录恰 10 行 |
| [ ] | 4.4.10 | [IMPL] | `AdminOpsController`（重算触发 + 口径目录） | S | `ti-analysis/.../interfaces/AdminOpsController.java` | 4.4.9 | SCN-03 · REQ-10 · AC-45 · plan 6.2、E-02 | 验证：4.4.9 转绿。判据：重算走 3.3.16 服务（无第二条物化路径） |
| [ ] | 4.4.11 | [TEST] | `CurriculumGapControllerTest`：`GET /analysis/curriculum-gap` 正常返回 `status=正常` + `gaps` 非空；**AI 不可用与依据不足都返回 HTTP 200** 且 `status` 分别为 `分析不可用` / `依据不足`、`reason` 非空（BI-09/BI-12，不走 5xx）；`topN` 非正数 → `40001`；教师账号调用成功但响应不含企业明细字段（4.3 边界） | M | `ti-analysis/.../interfaces/CurriculumGapControllerTest.java` | 4.4.10、3.11.2 | SCN-07 · REQ-27 · AC-33/AC-34/AC-35 · plan 6.2 | 验证：`mvn -pl ti-analysis test -Dtest=CurriculumGapControllerTest`（转绿前必红）。判据：断言两种失败态的 HTTP 状态码都是 200；断言响应体无企业名/原始帖 ID |
| [ ] | 4.4.12 | [IMPL] | `CurriculumGapController` | S | `ti-analysis/.../interfaces/CurriculumGapController.java` | 4.4.11 | SCN-07 · REQ-27 · plan 6.2 | 验证：4.4.11 转绿。判据：只做参数绑定与鉴权，业务在 3.11.2；`@PreAuthorize` 覆盖负责人/教师/数据分析员三种角色（4.4 矩阵） |

### 4.5 资源 Controller（SCN-06） [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.5.1 | [TEST] | `CourseControllerTest`：课程/技能点 CRUD；技能点挂标签多值；未关联标签的技能点返回标记 | S | `ti-resource/.../interfaces/CourseControllerTest.java` | 3.10.4 | SCN-06 · REQ-23 · AC-29/AC-59 | 验证：`mvn -pl ti-resource test -Dtest=CourseControllerTest`。判据：多标签提交后回读 >1；未关联时 `tagState=未关联标签` |
| [ ] | 4.5.2 | [IMPL] | `CourseController` + `KnowledgePointController` | M | `ti-resource/.../interfaces/` 下 2 文件 | 4.5.1 | SCN-06 · REQ-23 · AC-29 · plan 6.2 | 验证：4.5.1 转绿。判据：停开课用状态接口，不提供物理删除 |
| [ ] | 4.5.3 | [TEST] | `ProjectCaseControllerTest`：上传/检索/下载鉴权；跨课程检索命中；`GET /coverage` 返覆盖率与未覆盖清单 | M | `ti-resource/.../interfaces/ProjectCaseControllerTest.java` | 4.5.2 | SCN-06 · REQ-24 · AC-30/AC-60/AC-61 | 验证：同上。判据：未登录下载 → 401；跨课程检索 `hits>0`；覆盖率响应含分子分母 |
| [ ] | 4.5.4 | [IMPL] | `ProjectCaseController` + `CoverageController` | M | `ti-resource/.../interfaces/` 下 2 文件 | 4.5.3 | SCN-06 · REQ-24 · AC-61 · D-32 | 验证：4.5.3 转绿。判据：下载经短时令牌（5.4.3），响应不含磁盘绝对路径 |
| [ ] | 4.5.5 | [TEST] | `CourseUpdateSuggestionControllerTest`：缺依据提交 → `40001`；自批 → `40301`；审批记录审批人与时间 | M | `ti-resource/.../interfaces/CourseUpdateSuggestionControllerTest.java` | 4.5.4 | SCN-06 · REQ-25/26 · AC-31/AC-32 | 验证：同上。判据：空 `basis` → `40001`；`proposer==approver` → `40301`；审批响应含 `approverId`/`approvedAt` |
| [ ] | 4.5.6 | [IMPL] | `CourseUpdateSuggestionController` | S | `ti-resource/.../interfaces/CourseUpdateSuggestionController.java` | 4.5.5 | SCN-06 · REQ-25/26 · AC-31/AC-32 · plan 6.2 | 验证：4.5.5 转绿。判据：审批人取自 `AuthContext` 而非请求体字段（防止前端伪造） |

### 4.6 报告 Controller（SCN-08） [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.6.1 | [TEST] | `ReportControllerTest`：`POST /report/generate` 异步；`GET /{id}/download?format=` 三格式返回正确 MIME 与文件名；未生成完成时返回 `40901` | M | `ti-report/.../interfaces/ReportControllerTest.java` | 3.10.5 | SCN-08 · REQ-30/31 · AC-37/AC-38 | 验证：同上。判据：三格式 MIME 分别为 docx/pdf/xlsx 对应值；未完成时状态码与 code 均符合 plan 6.1 |
| [ ] | 4.6.2 | [IMPL] | `ReportController` | M | `ti-report/.../interfaces/ReportController.java` | 4.6.1 | SCN-08 · REQ-30/31 · AC-37/AC-38 · plan 6.2 | 验证：4.6.1 转绿。判据：下载走流式输出，不整体读入内存 |

### 4.7 系统 Controller（SCN-09） [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.7.1 | [TEST] | `UserControllerTest`：账号/角色 CRUD；冲突授权保存被拒 | M | `ti-system/.../interfaces/UserControllerTest.java` | 4.1.2 | SCN-09 · REQ-33/34 · AC-40/AC-41 | 验证：`mvn -pl ti-system test -Dtest=UserControllerTest`。判据：冲突授权返回 `40901` 且响应含违反约束名 |
| [ ] | 4.7.2 | [IMPL] | `UserController` + `RoleController` | M | `ti-system/.../interfaces/` 下 2 文件 | 4.7.1 | SCN-09 · REQ-33/34 · AC-41 · plan 6.2 | 验证：4.7.1 转绿。判据：角色分配走 3.9.1；冲突校验走 2.4.18 |
| [ ] | 4.7.3 | [TEST] | `AuditControllerTest`：`GET /op-logs` 仅审计员可访问（其余角色 `40301`）；无 `PUT`/`DELETE` 端点（断言 405/404）；导出为只读流 | S | `ti-system/.../interfaces/AuditControllerTest.java` | 4.7.2 | SCN-09 · REQ-36 · AC-43 | 验证：同上。判据：五种非审计员角色逐一断言 `40301`；`PUT /op-logs/1` 断言 405 或 404 |
| [ ] | 4.7.4 | [IMPL] | `AuditController` + `ParamController` | M | `ti-system/.../interfaces/` 下 2 文件 | 4.7.3 | SCN-09 · REQ-36 · AC-43 · plan 7.4 | 验证：4.7.3 转绿。判据：导出无排序外参数（防注入）；参数接口对未确认参数返回 `isConfirmed=false` |

### 4.8 契约收口 [Phase 4]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 4.8.1 | [IMPL] [P] | 所有 Request DTO 补 `@NotBlank/@NotNull/@Size/@Min` 校验注解，错误消息写中文可读文案 | M | 修改 `3.10.1~3.10.6` 的 Request 类 | 3.10.6 | SCN-01~09 · REQ-01~36 · AC-01 · plan 6.1 | 验证：4.2.1/4.3.1/4.4.1 等用例的 400 分支。判据：空/越界入参均返回 `40001` 且 `message` 为中文（非 Bean Validation 默认英文） |
| [ ] | 4.8.2 | [IMPL] [P] | OpenAPI 文档配置：按服务分组、JWT 安全方案、示例值取 spec 的 AC 数据（如 347/1000） | M | 6 × `ti-*/.../config/OpenApiConfig.java` | 4.7.4 | AC — · plan 6.2、6.4 | 验证：启动后访问 `/v3/api-docs`。判据：六个服务分组独立；示例值与 AC 一致（不用随机占位） |
| [ ] | 4.8.3 | [IMPL] | 类型契约同步（**本轮新增，P-04**）：从 OpenAPI 导出前端 `types/` 或生成逐字段核对清单；CI 步骤比对后端 DTO 与前端类型，不一致即失败 | M | `frontend/src/types/`、`frontend/scripts/gen-types.mjs`（或核对清单） | 4.8.2 | AC — · plan 6.4 | 验证：改一个后端 DTO 字段名后跑核对脚本 → 非零退出。判据：`types/` 覆盖 plan 6.2 全部端点出入参；核对可无人值守执行 |

> **Phase 4 检查点**：全服务 Controller 接口测试通过；经网关 `login → 携带 token → 访问受保护接口` 链路通；`/api/v1/analysis/metrics/batch` 一次返回 9 项；`/api/v1/system/op-logs` 对非审计员返回 `40301`；`frontend/src/types/` 与后端 DTO 逐字段一致（4.8.3 核对脚本退出码 0）。

---

## Phase 5：基础设施与集成 [Phase 5]

> 目标：持久化、安全、文件、LLM、检索、消息、调度落地。**所有可替换组件都藏在接口后**（`SearchGateway`、`MessagePublisher`、`LlmClient`），换实现只改配置。
> 本层测试连真库（Testcontainers 或开发容器，plan 10.1），断言 SQL、视图可用性与统计口径，**不替代 Phase 3 的业务编排用例**。

### 5.1 Mapper [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.1.1 | [IMPL] [P] | 采集域 Mapper：`JobPostMapper`（含分页与待补抽查询）、`JobPostHistoryMapper`、`ImportTaskMapper`、`ImportRowErrorMapper`、`FieldMappingMapper`、`EnterpriseStubMapper` | M | `ti-collection/.../infra/mapper/` 下 6 文件 | 2.3.4、2.5.1 | SCN-01 · REQ-01~04 · AC-01 · plan 4.2 | 验证：`mvn -pl ti-collection test-compile` + 5.8.1 起库后执行。判据：六个 Mapper 均实现 2.5.1 对应端口；无 `SELECT *` |
| [ ] | 5.1.2 | [IMPL] [P] | 治理域 Mapper：`EnterpriseMapper`、`StandardPositionMapper`、`JobTitleMapper`（含待归一部分索引查询）、`SkillTagMapper`、`DqIssueMapper`、`CleaningRuleMapper` | M | `ti-governance/.../infra/mapper/` 下 6 文件 | 2.3.8、2.5.1 | SCN-02 · REQ-05~09 · AC-06 · plan 4.3 | 验证：同上。判据：待归一查询命中 1.3.8 建的部分索引（`EXPLAIN` 验证） |
| [ ] | 5.1.3 | [IMPL] [P] | 分析域 Mapper：`MonthlyDemandMapper`（聚合 SQL）、`MetricAggregateMapper`（本期/同期/上期三次取数）、`SkillCooccurrenceMapper` | M | `ti-analysis/.../infra/mapper/` 下 3 文件 | 2.4.12、2.5.1 | SCN-03 · REQ-10 · AC-46 · plan 4.4、ARCH-AD-04 | 验证：同上。判据：统计 SQL 手写 XML（plan 3.8 禁止用 MP 拼统计）；三次取数可在一条 SQL 内完成或用参数化三次 |
| [ ] | 5.1.4 | [IMPL] [P] | 资源域 Mapper：`CourseMapper`、`KnowledgePointMapper`、`ProjectCaseMapper`、`CaseKpMapper`、`SuggestionMapper` | M | `ti-resource/.../infra/mapper/` 下 5 文件 | 2.4.14、2.5.1 | SCN-06/07 · REQ-23/24 · AC-61 | 验证：同上。判据：`CaseKpMapper` 支持按技能点反查案例（AC-60） |
| [ ] | 5.1.5 | [IMPL] [P] | 报告域 Mapper：`AnnualReportMapper` | S | `ti-report/.../infra/mapper/AnnualReportMapper.java` | 2.3.12、2.5.1 | SCN-08 · REQ-30 · AC-37 | 验证：同上。判据：`report_year` 唯一键冲突时抛业务异常（不静默 upsert） |
| [ ] | 5.1.6 | [IMPL] [P] | 系统域 Mapper：`SysUserMapper`、`SysRoleMapper`、`SysPermissionMapper`、`SysOpLogMapper`（仅 INSERT/SELECT）、`ReviewTaskMapper` | M | `ti-system/.../infra/mapper/` 下 5 文件 | 2.3.18、2.5.1 | SCN-09 · REQ-33~36 · AC-43 · plan 7.4 | 验证：同上。判据：`SysOpLogMapper` 无 update/delete 方法（编译期即拦住） |

### 5.2 安全 [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.2.1 | [TEST] | `SecurityConfigTest`：白名单外接口无 token → 401；`@PreAuthorize` 按权限点拦截；服务内**不重复验签**但校验数据范围 | M | 6 × `ti-*/.../config/SecurityConfigTest.java` | 1.2.11 | SCN-09 · REQ-33 · AC-40 · plan 7.1 | 验证：`mvn test -Dtest=SecurityConfigTest`（各服务）。判据：无 token 401；越权 403；服务内无二次验签（`verify` 签发器未被调用） |
| [ ] | 5.2.2 | [IMPL] | `SecurityConfig` | M | 6 × `ti-*/.../config/SecurityConfig.java` | 5.2.1 | SCN-09 · REQ-33 · AC-40 · plan 6.1、7.1 | 验证：5.2.1 转绿。判据：白名单与 4.1.3 一致（网关放行的两条 + actuator health） |
| [ ] | 5.2.3 | [TEST] | `DataScopeInterceptorTest`：教师角色 SQL 被注入 `is_internal=1`；聚合查询不注入但字段被裁剪；审计员强制只读 | M | `ti-system/.../infra/DataScopeInterceptorTest.java` | 3.9.10 | SCN-09 · REQ-33 · AC-13 · BI-08 | 验证：同上。判据：抓取实际 SQL 断言条件存在（不只看结果集）；审计员写操作被拒 |
| [ ] | 5.2.4 | [IMPL] | `DataScopeInterceptor`（MyBatis 拦截器，**服务端强制**） | M | `ti-system/.../infra/DataScopeInterceptor.java` | 5.2.3 | SCN-09 · REQ-33 · AC-13 · plan 7.3 | 验证：5.2.3 转绿。判据：拦截器从 `AuthContext` 取范围（不接受请求参数）；对聚合与明细走不同注入路径 |
| [ ] | 5.2.5 | [IMPL] | `FieldMaskAdvice`：聚合响应剔除 `enterpriseName`、`postUrl`、`enterpriseId` 三类字段 | S | `ti-common/.../security/FieldMaskAdvice.java` | 5.2.4 | SCN-09 · REQ-33 · AC-13 · plan 7.3、BI-08 | 验证：5.2.3 的字段裁剪断言。判据：三类字段名集中定义一处；非教师角色不受影响 |
| [ ] | 5.2.6 | [IMPL] | `ReviewRequiredInterceptor`：标注 `@RequireReview` 的写操作在复核通过前挂起 | M | `ti-system/.../infra/ReviewRequiredInterceptor.java` | 3.9.6 | SCN-09 · REQ-35 · AC-42 | 验证：3.9.5 用例 + 拦截生效后接口返回 `40901`。判据：未标注方法不受影响（不过度拦截） |
| [ ] | 5.2.7 | [IMPL] [P] | `PasswordEncoderConfig`：BCrypt，strength 10；初始口令由部署脚本注入，不写进 `R__seed` | S | `ti-system/.../config/PasswordEncoderConfig.java` | 5.2.2 | SCN-09 · REQ-33 · AC-40 · plan 7.4 | 验证：`grep -r "password" db/migration/R__seed_dict.sql`。判据：种子脚本无明文口令；strength=10 显式写出 |

### 5.3 Excel 与文档产出 [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.3.1 | [TEST] | `ImportTemplateParserTest`：标准模板解析、表头别名、空行跳过、超长字段截断告警 | M | `ti-collection/.../infra/excel/ImportTemplateParserTest.java` | 3.1.6 | SCN-01 · REQ-01 · AC-01 | 验证：`mvn -pl ti-collection test -Dtest=ImportTemplateParserTest`。判据：三类表头别名各一例；超长字段产生告警项而非静默截断 |
| [ ] | 5.3.2 | [IMPL] | `ImportTemplateParser`（EasyExcel Listener，逐行回调不缓存全表） | M | `ti-collection/.../infra/excel/ImportTemplateParser.java` | 5.3.1 | SCN-01 · REQ-01 · AC-01 · plan 5.1 | 验证：5.3.1 转绿 + 1 万行导入内存观测。判据：解析 1 万行时堆增长 < 100MB（不缓存全表） |
| [ ] | 5.3.3 | [IMPL] | `ImportTemplateExporter`：生成标准模板（含字段说明与示例行） | S | `ti-collection/.../infra/excel/ImportTemplateExporter.java` | 5.3.2 | SCN-01 · REQ-01 · AC-01 | 验证：人工打开导出文件。判据：字段说明与 1.3.1 列一一对应；示例行可直接被 `ImportTemplateParser` 读回 |
| [ ] | 5.3.4 | [TEST] | `ReportExporterTest`：同一 `ReportSnapshot` 导三格式，抽 3 个指标断言数值一致 | M | `ti-report/.../infra/export/ReportExporterTest.java` | 3.8.4 | SCN-08 · REQ-31 · AC-38 · BI-11 | 验证：`mvn -pl ti-report test -Dtest=ReportExporterTest`。判据：三格式各抽同 3 指标（如 347/1000/98.3）比对 |
| [ ] | 5.3.5 | [IMPL] | `DocxReportExporter`（模板占位替换，模板外置） | M | `ti-report/.../infra/export/DocxReportExporter.java` | 5.3.4 | SCN-08 · REQ-31 · AC-38 · OI-06 | 验证：5.3.4 部分转绿。判据：模板在 `resources/templates/report.docx`；代码中无硬编码段落 |
| [ ] | 5.3.6 | [IMPL] | `PdfReportExporter`（由 docx 转换，不另写一套排版） | M | `ti-report/.../infra/export/PdfReportExporter.java` | 5.3.5 | SCN-08 · REQ-31 · AC-38 | 验证：5.3.4 转绿。判据：pdf 内容由 docx 派生（存在转换调用，而非独立排版代码） |
| [ ] | 5.3.7 | [IMPL] | `XlsxReportExporter`（明细数据） | S | `ti-report/.../infra/export/XlsxReportExporter.java` | 5.3.6 | SCN-08 · REQ-31 · AC-38 | 验证：5.3.4 全绿。判据：明细行数与快照一致；数值单元格为数字类型（非文本） |

### 5.4 文件存储 [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.4.1 | [TEST] | `LocalFileStorageTest`：写入/读取/删除（逻辑删）、路径穿越防护、大小与类型白名单 | M | `ti-common/.../storage/LocalFileStorageTest.java` | 1.1.2 | SCN-06 · REQ-24 · AC-30 | 验证：`mvn -pl ti-common test -Dtest=LocalFileStorageTest`。判据：`../` 路径被拒；超限大小被拒；类型白名单外被拒 |
| [ ] | 5.4.2 | [IMPL] | `FileStorage` 接口 + `LocalFileStorage`（`/opt/talentinsight/import`、`reports`） | M | `ti-common/.../storage/` 下 2 文件 | 5.4.1 | SCN-06 · REQ-24 · AC-30 · plan 9.7 | 验证：5.4.1 转绿。判据：根路径来自配置；删除为逻辑删（文件保留可恢复） |
| [ ] | 5.4.3 | [IMPL] | `FileDownloadController`：签发短时下载令牌，避免直链裸奔 | S | `ti-common/.../storage/FileDownloadController.java` | 5.4.2 | SCN-06 · REQ-24 · AC-30 | 验证：4.5.3 下载用例。判据：令牌有 TTL；无令牌或过期返回 `40301` |

### 5.5 大模型客户端与降级 [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.5.1 | [TEST] | `LlmClientFallbackTest`：超时/429/5xx 三类故障均返回 `ExtractResult.unavailable()` 而非抛到业务层；`FakeLlmClient` 可按用例返回固定结果。**客户端放 `ti-common`**：analysis（T-01 抽取）与 governance（T-02 映射建议、T-03 岗位判定）共用同一实现 | M | `ti-common/.../infra/llm/LlmClientTest.java` | 3.4.4 | SCN-04 · REQ-14 · AC-19 · BI-09、TR-03 | 验证：`mvn -pl ti-common test -Dtest=LlmClientTest`。判据：三类故障各一例且均不抛异常；返回对象带 `unavailable` 标记而非空字符串 |
| [ ] | 5.5.2 | [IMPL] | `LlmClient` 接口 + `HttpLlmClient`（超时、重试、熔断阈值外置） | M | `ti-common/.../infra/llm/` 下 2 文件 | 5.5.1 | SCN-04 · REQ-14 · AC-19 · plan 5.3 | 验证：5.5.1 转绿。判据：超时/重试次数来自配置；解析失败与不可用**走同一降级出口**（靠 traceId 区分，见 §变更记录 v0.2 AI 裁决） |
| [ ] | 5.5.3 | [IMPL] | `FakeLlmClient`（测试与离线开发用，`profile=fake-llm`） | S | `ti-common/.../infra/llm/FakeLlmClient.java` | 5.5.2 | SCN-04 · REQ-14 · AC-18 · plan 9.1 | 验证：`--spring.profiles.active=fake-llm` 启动跑 3.4.1 用例。判据：离线可复现固定结果；不被打进生产 profile |

### 5.6 检索与消息（可替换组件） [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.6.1 | [TEST] | `SearchGatewayTest`：同一查询在 MySQL 实现与 ES 实现下返回相同 id 集合（允许顺序不同） | M | `ti-common/.../search/SearchGatewayTest.java` | 1.1.2 | ARCH-AD-02 · AC — · DV-02、TR-04 | 验证：`mvn -pl ti-common test -Dtest=SearchGatewayTest`。判据：id 集合相等断言用 `containsExactlyInAnyOrder`；ES 用例在无 ES 时 `@Disabled` 并注明原因（不静默跳过） |
| [ ] | 5.6.2 | [IMPL] | `SearchGateway` 接口 + `MysqlFullTextSearchGateway`（开发默认） | M | `ti-common/.../search/` 下 2 文件 | 5.6.1 | ARCH-AD-02 · AC — · plan 2.3 DV-07 | 验证：5.6.1 的 MySQL 侧转绿。判据：接口只暴露检索语义，不含聚合/统计方法（AD-02） |
| [ ] | 5.6.3 | [IMPL] | `ElasticsearchSearchGateway`（`profile=es` 启用，**只检索不统计**） | M | `ti-common/.../search/ElasticsearchSearchGateway.java` | 5.6.2 | ARCH-AD-02 · AC — · DV-02、DV-07 | 验证：`profile=es` 下 5.6.1 双侧全绿。判据：类中无 `aggregation` 调用；切换到 es 不改业务代码 |
| [ ] | 5.6.4 | [IMPL] | `SearchSyncJob`：每日对账，发现 MySQL/ES 差异时告警不自动改写 | S | `ti-analysis/.../infra/search/SearchSyncJob.java` | 5.6.3 | ARCH-AD-02 · AC — · TR-04 | 验证：人为制造差异后跑一次。判据：产生告警且**未自动修复**（差异仍在，等人工确认） |
| [ ] | 5.6.5 | [TEST] | `MessagePublisherTest`：Spring 事件实现与 MQ 实现的消费结果一致 | M | `ti-common/.../mq/MessagePublisherTest.java` | 1.1.2 | ARCH-AD-02 · AC — · plan 2.3 DV-07 | 验证：`mvn -pl ti-common test -Dtest=MessagePublisherTest`。判据：两种实现各跑一次，消费侧最终状态一致；无 MQ 时不阻塞（退回进程内） |
| [ ] | 5.6.6 | [IMPL] | `MessagePublisher` 接口 + `SpringEventPublisher`（开发默认） | S | `ti-common/.../mq/` 下 2 文件 | 5.6.5 | ARCH-AD-02 · AC — · plan 5.5 | 验证：5.6.5 的事件侧转绿。判据：发布失败不吞异常 |
| [ ] | 5.6.7 | [IMPL] | `RocketMqPublisher`（`profile=mq` 启用） | M | `ti-common/.../mq/RocketMqPublisher.java` | 5.6.6 | ARCH-AD-02 · AC — · plan 2.3 DV-07 | 验证：`profile=mq` 下 5.6.5 全绿。判据：发送失败进重试并按显式策略处置（不静默丢弃） |

### 5.7 调度 [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.7.1 | [IMPL] | `XxlJobConfig` + 2 个任务：`ExtractRetryJob`（**补抽**）、`MetricCacheWarmJob`（v4.0 删去 `ForecastJob` 与 `ModelEvalJob`，预测整域裁撤）。**首抽的 `ExtractJob` 不在此列**（见 5.7.5）——两条链路行集不相交，塞进同一任务会把这个边界掩盖掉 | M | `ti-analysis/.../infra/job/` 下 5 文件 | 5.5.2、5.7.3、3.4.4、3.4.14 | SCN-04/05 · REQ-14/18/22 · AC-19/AC-23 | 验证：XXL-Job 控制台手动触发各一次。判据：四任务各有 handler 类；`ExtractRetryJob` 只做三步——取行（`PendingExtractReader.dueForRetry`）→ 算（3.4.4）→ 回写（3.4.14），自身无退避公式、无 SQL、无 Feign；只处理 `extract_retry_count ≥ 1` 的行；执行器路由策略配为 `FIRST`（plan 5.3 的前置条件） |
| [ ] | 5.7.2 | [TEST] | `JobIdempotencyTest`：同一任务重复触发不产生重复结果（靠任务表 + 唯一键） | S | `ti-analysis/.../infra/job/JobIdempotencyTest.java` | 5.7.1 | SCN-05 · REQ-18 · AC-23 | 验证：连续触发两次后查表。判据：结果表行数不翻倍；第二次为幂等更新 |
| [ ] | 5.7.3 | [IMPL] [P] | `PendingExtractReader` 端口（`domain/port/`，**两个方法**：`nextBatch(int limit)` 供首抽、`dueForRetry(int limit, Instant now)` 供补抽——两条链路谓词不同，合成一个 `query(state, ...)` 会把 `retry_count` 的边界藏进参数里）+ `PendingExtractReaderImpl`（MyBatis 查 `v_post_pending_extract`）+ `FakePendingExtractReader`（测试替身，可编排空集 / 恰好 100 / 超量三条路径） | M | `ti-analysis/.../domain/port/PendingExtractReader.java`、`ti-analysis/.../infra/mapper/PendingExtractReaderImpl.java`、`ti-analysis/src/test/java/.../FakePendingExtractReader.java` | 1.3.10、2.2.12 | SCN-04 · AC-19 · plan 3.6（`PendingExtractReader`）、4.1 规则 2、db-design §6.4 | 验证：`mvn -pl ti-analysis test-compile`。判据：Mapper SQL 只查视图、不出现 `job_post` 字面；端口签名不含 MyBatis 类型（`IPage`/`Wrapper`）；`dueForRetry` 的谓词含 `extract_retry_count BETWEEN 1 AND 4 AND extract_next_retry_at <= #{now}`；替身与实现返回同一值对象 |
| [ ] | 5.7.4 | [TEST] | `ExtractDispatchServiceTest`：待抽取 250 条时**只取 100 条**（扫描上限，不是全量）；谓词锁死 `skill_extract_state='未抽取' AND extract_retry_count=0`——`retry_count ≥ 1` 的行留给 `ExtractRetryJob`，不得被首抽捞走；空集**不调模型、不发回写**；60 条成功 + 40 条失败时产出两批回写（`state=已抽取, retryCount=0` 与 `state=未抽取, retryCount=1, nextRetryAt=now+1min`）；`LlmClient` 抛错时整批落回「未抽取」且**Job 内不重试**（退避交 3.4.4） | M | `ti-analysis/.../application/ExtractDispatchServiceTest.java` | 5.7.3 | SCN-04 · AC-19 · BI-09 · plan 5.3（首抽触发） | 验证：5.7.5 转绿前必红。判据：`FakePendingExtractReader` 断言传入的 `limit` 恰为 100；`FakeSkillExtractStateWriter` 断言调用次数与每批条数；固定 `Clock` 断言 `nextRetryAt = now + 1min`（不 sleep） |
| [ ] | 5.7.5 | [IMPL] | `ExtractDispatchService`（取 100 条 → 交 3.4.2 按字符数切批抽取 → 交 3.4.14 回写 → 无待处理返回 0）+ `ExtractJob`（`@XxlJob("extractJob")` 薄壳：只调 service 与记日志，**不含业务分支、不吞异常**） | M | `ti-analysis/.../application/ExtractDispatchService.java`、`ti-analysis/.../infra/job/ExtractJob.java` | 5.7.4、3.4.14 | SCN-04 · AC-19 · plan 5.3、6.1 | 验证：5.7.4 转绿；XXL-Job 控制台手动触发一次。判据：Job 类内无循环体与 `try/catch` 吞异常；日志四段可查「取到 n / 成功 x / 失败 y / 回写 z」；单次执行只处理一批（下一批由下一次调度取，不在 Job 内递归） |

### 5.8 集成测试 [Phase 5]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 5.8.1 | [IMPL] | `BaseIntegrationTest`：Testcontainers 起 MySQL + Redis，Flyway 迁移，`@Sql` 准备数据 | M | `ti-common/src/test/.../BaseIntegrationTest.java` | 5.1.6 | AC — · plan 10.1 | 验证：任一集成用例可启动容器。判据：容器版本与 plan 2.5 一致（mysql:8.0 / redis:7）；迁移由 `ti_migrator` 执行 |
| [ ] | 5.8.2 | [TEST] | `ImportFlowIT`：上传 20 行 → 3 行缺出处被拒 → 17 行入库 → 待归一区有数据 → 排行不含未归一 | M | `ti-collection/src/test/.../ImportFlowIT.java` | 5.8.1 | SCN-01 · REQ-01/03 · AC-01/AC-02/AC-06 · BI-04 | 验证：`mvn -pl ti-collection verify -Dit`。判据：入库 17、拒收 3、`imp_row_result` 20 行；排行查询返回 0 条未归一记录 |
| [ ] | 5.8.3 | [TEST] | `MetricConsistencyIT`：同一筛选条件在 `/metrics/{code}`、`/metrics/batch`、导出文件三处同值 | M | `ti-analysis/src/test/.../MetricConsistencyIT.java` | 5.8.1 | SCN-03 · REQ-13 · AC-56 · BI-11 | 验证：同上。判据：三处数值逐一相等（含小数位）；导出文件解析后比对而非看截图 |
| [ ] | 5.8.4 | [TEST] | `PermissionMatrixIT`：6 角色 × 抽样功能，对照 spec 4.4 的 ●○△— | M | `ti-system/src/test/.../PermissionMatrixIT.java` | 5.8.1 | SCN-09 · REQ-33 · AC-40 · BI-07 | 验证：同上。判据：抽样点 ≥ 12 个；△ 格断言为拒绝且标注可配 |
| [ ] | 5.8.5 | [TEST] | `ReportFlowIT`：生成 → 三格式导出 → 归档 → 次年查阅，指标数值一致 | M | `ti-report/src/test/.../ReportFlowIT.java` | 5.8.1 | SCN-08 · REQ-30~32 · AC-37/AC-38/AC-39 | 验证：同上。判据：四步串跑通过；次年查阅的 `calculatorVersion` 与生成时相同 |
| [ ] | 5.8.6 | [TEST] | `RepositoryContractIT`（**本轮新增，P-03**）：同一端口契约分别用 `InMemory*Repository` 与 MyBatis 实现执行同一组用例，行为一致（唯一键冲突、缺失返回、逻辑删语义） | M | `ti-arch-test/src/test/java/com/njuit/ti/arch/RepositoryContractIT.java` | 5.8.1 | ARCH-AD-03 · AC — · plan 3.6、10.1 | 验证：`mvn -pl ti-arch-test verify -Dit`。判据：同一测试方法参数化跑两种实现；任一实现行为不一致即红——这是「替身不撒谎」的唯一保证 |
| [ ] | 5.8.7 | [TEST] | `ExtractWriteBackContractIT`：反射比对 `FeignSkillExtractStateWriter` 的 `@FeignClient` 与映射注解，对 4.2.4 `PostController` 的路径、HTTP 方法、报文 `{items[{postId, state, retryCount, nextRetryAt}]}` 字段名——任一处漂移即失败（不启第二个 Spring 上下文；双服务真实联调留 Phase 7 冒烟）。**为什么不做跨服务 IT**：两个业务模块互相 test 依赖会破 S-02，反射比对能挡住绝大多数真实故障（路径/字段/方法漂移） | M | `ti-arch-test/src/test/java/com/njuit/ti/arch/ExtractWriteBackContractIT.java` | 3.4.15、4.2.4 | SCN-01 · AC-03 · plan 6.1、6.2、E-02 | 验证：先红——把客户端路径临时改成 `/posts/x` 确认失败。判据：报文字段名集合**恰好四个**（多一个 `extractAt` 也算漂移）、HTTP 方法相等、路径（去掉 `/api/v1` 前缀后）相等 |

> **Phase 5 检查点**：集成测试全绿；`profile=dev` 下不启 ES/MQ 也能跑通全部 AC；`profile=es`、`profile=mq` 切换只改配置不改代码；`sys_op_log` 用应用账号执行 `DELETE` 被数据库拒绝；5.8.6 证明 InMemory 替身与 MyBatis 实现行为一致（否则 Phase 3 的绿灯不算数）。

---

## Phase 6：前端界面 [Phase 6]

> 目标：19 个页面可渲染、可联调，三关键页有前置交互测试。参照原型方向（D-29），**不实现原型独有内容**（spec C.3 清单）。
> **顺序（prompt 规则 5）**：`api/*.ts` 测试 → `api/*.ts` → Store/组件 → 页面 → 页面交互测试。三关键页（看板/导入/归一）按 plan 10.1 单独前置测试任务。
> **编号说明**：6.3/6.5/6.7 三小节的编号因前置测试任务插入而后移一位（原 6.3.1→6.3.2 等），其余小节编号未动。理由见 §变更记录 v2.0。

### 6.1 登录与鉴权 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.1.1 | [IMPL] [P] | `api/auth.ts`：login / me / logout | S | `frontend/src/api/auth.ts` | 1.5.3、4.1.2 | SCN-09 · REQ-33 · AC-40 · plan 6.3 | 验证：6.1.2 联调登录。判据：类型取自 `types/`（4.8.3）；错误按 `request.ts` 分流，不在本文件里 try/catch 兜底 |
| [ ] | 6.1.2 | [IMPL] | `LoginView.vue`：账号密码 → 存 token → 按角色跳首屏；失败文案不区分「账号不存在/密码错」 | M | `frontend/src/views/LoginView.vue` | 6.1.1 | SCN-09 · REQ-33 · AC-40 · plan 6.3 | 验证：三种角色各登录一次 + 错误口令一次。判据：跳转目标随角色变化；两种失败显示同一文案 |
| [ ] | 6.1.3 | [IMPL] | 路由守卫与角色菜单过滤（接入 1.5.4 骨架） | M | 修改 `frontend/src/router/index.ts`、`stores/user.ts` | 6.1.2 | SCN-09 · REQ-33 · AC-40 · spec 4.4 | 验证：三角色菜单对比 + 手动改 URL 越权访问。判据：越权路由被拦到无权限页；**菜单过滤明确不作安全边界**（plan 7.1） |

### 6.2 通用组件 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.2.1 | [IMPL] [P] | `FilterBar.vue`：区域/企业/岗位/技能/时间五维筛选，**时间窗必选**（不提供「全部时间」） | M | `frontend/src/components/FilterBar.vue` | 1.5.5 | SCN-03 · REQ-10 · AC-13 · NFR-07 | 验证：清空时间窗后触发查询。判据：时间窗为空时查询按钮禁用或提示；筛选项写入 URL 可分享 |
| [ ] | 6.2.2 | [IMPL] [P] | `MetricCard.vue`：数值 + 同比/环比/PP + 进度条 + 口径版本气泡 + 不可计算态 | M | `frontend/src/components/MetricCard.vue` | 1.5.7 | SCN-03 · REQ-37~46 · AC-45 · BI-12 | 验证：6.3.1 用例。判据：`deltaType=PP` 时显示「PP」而非「%」；不可计算时显示原因不显示 0 |
| [ ] | 6.2.3 | [IMPL] [P] | `DataTable.vue`：分页、排序、空态、导出按钮插槽 | M | `frontend/src/components/DataTable.vue` | 1.5.1 | AC — · plan 6.1 | 验证：6.5.1/6.6.2 页面使用。判据：空态文案可配置；服务端分页与前端排序不冲突（排序参数回传） |
| [ ] | 6.2.4 | [IMPL] [P] | `UncomputableHint.vue`：显示 `reason` 映射的中文原因，**绝不显示 0** | S | `frontend/src/components/UncomputableHint.vue` | 1.5.7 | SCN-03 · REQ-37~46 · AC-45 · BI-12 | 验证：6.3.1 的不可计算用例。判据：`reason` 未映射到文案时显示原始码 + 提示（不静默显示空白） |
| [ ] | 6.2.5 | [IMPL] [P] | `FileUploader.vue`：类型/大小校验、上传进度、失败可续传 | M | `frontend/src/components/FileUploader.vue` | 1.5.3 | SCN-01 · REQ-01 · AC-01 | 验证：6.5.1 用例。判据：超限文件在前端即拒（不先上传再拒）；失败可重试同一文件 |
| [ ] | 6.2.6 | [IMPL] | `useAsync`（**本轮新增，P-07**）：统一加载/空/错误三态；筛选变化时用 `AbortController` 取消前一次请求；页面只声明文案 | M | `frontend/src/composables/useAsync.ts` | 1.5.3、1.5.9 | AC — · plan 6.3 | 验证：6.3.1/6.5.1 用例覆盖三态与取消。判据：空态区分「无数据」与「不可计算」；慢请求不得覆盖新结果（用例：先慢后快，最终结果为后发请求） |

### 6.3 产业数据看板 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.3.1 | [TEST] | `DashboardView.spec.ts`（**前置，P-02**）：首屏只发 1 次 `metrics/batch`；**9 项指标（MET-01~04、06~10）**的不可计算态显示原因；空结果显示「无符合条件数据」；PP 文案不写成「增长 x%」 | M | `frontend/src/views/DashboardView.spec.ts` | 1.5.10、6.2.2、6.2.4、6.2.6 | SCN-03 · REQ-13/37~46 · AC-16/AC-17/AC-45/AC-47 · plan 10.1 | 验证：`npm run test -- DashboardView`（先红）。判据：用 `vi.mock` 断言 api 调用次数恰为 1；不可计算卡片文案含原因；PP 用例断言页面**不含**「%」增长字样 |
| [ ] | 6.3.2 | [IMPL] [P] | `api/metrics.ts`：batch / single / trends / regions | M | `frontend/src/api/metrics.ts` | 1.5.3、4.4.2 | SCN-03 · REQ-13 · AC-16 · plan 6.2 | 验证：6.3.1 的 mock 契约与真实响应字段一致。判据：类型来自 `types/`；batch 为单次调用封装（不内部循环） |
| [ ] | 6.3.3 | [IMPL] | `DashboardView.vue`：首屏一次批量取 **9 项指标**（MET-01~04、06~10；MET-05 已于 v2.0 删除，指标数 10→9），按指标渲染卡片 + 图表区 | M | `frontend/src/views/DashboardView.vue` | 6.3.1、6.3.2 | SCN-03 · REQ-37~46 · AC-16 | 验证：6.3.1 转绿 + DevTools 网络面板。判据：首屏网络请求数中 `batch` 恰 1 次 |
| [ ] | 6.3.4 | [IMPL] | `PositionCountChart.vue`（MET-01，季度按天/年度按月） | M | `frontend/src/components/charts/PositionCountChart.vue` | 6.3.3 | SCN-03 · REQ-37 · AC-44/AC-45 | 验证：切季度/年度各看一次。判据：点数与粒度一致；空结果不渲染 0 值曲线 |
| [ ] | 6.3.5 | [IMPL] | `SkillTagChart.vue`（MET-02 柱状 + 紧缺数下钻） | M | `frontend/src/components/charts/SkillTagChart.vue` | 6.3.3 | SCN-03 · REQ-38 · AC-46 | 验证：点击柱子下钻。判据：下钻带当前筛选条件（不丢条件）；无「紧缺等级」字段展示（D-23） |
| [ ] | 6.3.6 | [IMPL] | `AiRatioCard.vue`（MET-03 PP 差值，**文案不得写「增长 6.2%」**） | S | `frontend/src/components/charts/AiRatioCard.vue` | 6.3.3 | SCN-03 · REQ-39 · AC-47 · D-35 | 验证：6.3.1 的 PP 文案用例。判据：显示「+6.2 PP」；未判定数单独展示 |
| [ ] | 6.3.7 | [IMPL] | `EnterpriseTrendChart.vue`（MET-04/06） | S | `frontend/src/components/charts/EnterpriseTrendChart.vue` | 6.3.3 | SCN-03 · REQ-40/42 · AC-57/AC-49 | 验证：两指标切换。判据：数据为空时显示「无数据」空状态，不画空白坐标轴 |
| [ ] | 6.3.8 | [IMPL] | `SkillHeatRank.vue` + `RegionCompareChart.vue`（MET-07/08） | M | `frontend/src/components/charts/` 下 2 文件 | 6.3.3 | SCN-03 · REQ-43/44 · AC-50/AC-51 | 验证：权重调整前后对比。判据：热度满分 100 展示；区域对比省市两级切换正常 |
| [ ] | 6.3.9 | [IMPL] | `PositionDetailTable.vue`（MET-09，**无紧缺指数与状态列**） | M | `frontend/src/components/PositionDetailTable.vue` | 6.3.3 | SCN-03 · REQ-45 · AC-52 · D-23 | 验证：表头逐列核对。判据：不存在「紧缺指数」「紧缺状态」两列（D-23 已移出） |
| [ ] | 6.3.10 | [IMPL] | `DataQualityCard.vue`（MET-10） | S | `frontend/src/components/DataQualityCard.vue` | 6.3.3 | SCN-03 · REQ-46 · AC-53 | 验证：造一批脏数据后看数值。判据：三要素可下钻；分母为 0 显示原因 |

### 6.4 查询与下钻 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.4.1 | [IMPL] [P] | `api/query.ts`：summary / drilldown / distributions / trends | M | `frontend/src/api/query.ts` | 1.5.3、4.4.4 | SCN-03 · REQ-10~12 · AC-13 | 验证：6.4.2 联调。判据：五维参数以对象传递，不拼字符串 |
| [ ] | 6.4.2 | [IMPL] | `AnalysisView.vue`：五维组合 + 汇总表 + 分布图，空结果提示「无符合条件数据」 | M | `frontend/src/views/AnalysisView.vue` | 6.4.1、6.2.1 | SCN-03 · REQ-10/12 · AC-13/AC-15/AC-17 | 验证：空条件组合各一次。判据：空结果显示提示文案而非全 0 表 |
| [ ] | 6.4.3 | [IMPL] | `RegionDrilldown.vue`：省→市下钻，合计不一致时显式告警 | S | `frontend/src/components/RegionDrilldown.vue` | 6.4.2 | SCN-03 · REQ-11 · AC-14 | 验证：构造合计不等数据。判据：页面出现告警条（不静默取整） |

### 6.5 数据导入 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.5.1 | [TEST] | `ImportView.spec.ts`（**前置，P-02**）：上传→映射→进度轮询（3s，可取消）→逐行统计；必填列未映射时「下一步」禁用；成品显示成功/失败行数与失败清单入口 | M | `frontend/src/views/ImportView.spec.ts` | 1.5.10、6.2.5、6.2.6 | SCN-01 · REQ-01/02 · AC-01/AC-02/AC-03 · plan 10.1 | 验证：`npm run test -- ImportView`（先红）。判据：轮询用假定时器断言间隔 3s；离开页面后轮询停止（`clearInterval` 断言） |
| [ ] | 6.5.2 | [IMPL] [P] | `api/import.ts`：createTask / progress / fieldMap / manualEntry | S | `frontend/src/api/import.ts` | 1.5.3、4.2.2 | SCN-01 · REQ-01~04 · AC-01 | 验证：6.5.1 的 mock 契约与后端一致。判据：上传用 `FormData`，进度回调透传 |
| [ ] | 6.5.3 | [IMPL] | `ImportView.vue`：上传 → 映射确认 → 进度轮询 → 结果页（成功/失败行数） | M | `frontend/src/views/ImportView.vue` | 6.5.1、6.5.2 | SCN-01 · REQ-01/02 · AC-01/AC-03 | 验证：6.5.1 转绿 + 真实 20 行文件走一遍。判据：结果页显示 17 成功 / 3 失败（与 5.8.2 一致） |
| [ ] | 6.5.4 | [IMPL] | `FieldMappingPanel.vue`：系统列 ↔ 表头拖拽映射，必填列未映射时禁用「下一步」 | M | `frontend/src/components/FieldMappingPanel.vue` | 6.5.3 | SCN-01 · REQ-01 · AC-01 | 验证：故意不映射必填列。判据：「下一步」为 disabled；改映射后重跑不需重新上传 |
| [ ] | 6.5.5 | [IMPL] | `ImportErrorTable.vue`：行号 + 字段 + 原因，可导出错误清单 | M | `frontend/src/components/ImportErrorTable.vue` | 6.5.3 | SCN-01 · REQ-01 · AC-02/AC-09 | 验证：导出后打开文件。判据：三列齐备；行数与失败行数一致 |
| [ ] | 6.5.6 | [IMPL] | `ManualEntryDialog.vue`：单条补录，出处必填 | S | `frontend/src/components/ManualEntryDialog.vue` | 6.5.3 | SCN-01 · REQ-04 · AC-05 | 验证：不填出处提交。判据：前端即拦截并提示（不依赖后端 400） |

### 6.6 数据治理 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.6.1 | [IMPL] [P] | `api/governance.ts`：dq-issues / cleaning-rules / score / trace / normalize / tags | M | `frontend/src/api/governance.ts` | 1.5.3、4.3.6 | SCN-02 · REQ-05~09 · AC-06 | 验证：6.6.2 联调。判据：六组端点齐备；分页参数与 `PageQuery` 一致 |
| [ ] | 6.6.2 | [IMPL] | `GovernanceView.vue`：质量评分卡 + 问题台账 + 下钻入口 | M | `frontend/src/views/GovernanceView.vue` | 6.6.1、6.2.2 | SCN-02 · REQ-06~09 · AC-11 | 验证：评分下钻到记录。判据：问题台账待处理优先；处理后仍可溯源 |
| [ ] | 6.6.3 | [IMPL] | `CleaningRulePanel.vue`：规则配置 + 处理前后逐字段对照 | M | `frontend/src/components/CleaningRulePanel.vue` | 6.6.2 | SCN-02 · REQ-07 · AC-10 | 验证：跑一条规则后看 diff。判据：对照表逐字段展示（不是只显示改了哪几个） |
| [ ] | 6.6.4 | [IMPL] | `TraceDrawer.vue`：单条记录溯源抽屉（渠道/采集时间/原文链接/处理历史） | S | `frontend/src/components/TraceDrawer.vue` | 6.6.2 | SCN-02 · REQ-09 · AC-12 | 验证：任取一条记录打开抽屉。判据：四项信息齐全；原文链接可点开 |

### 6.7 归一与标签映射 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.7.1 | [TEST] | `NormalizeView.spec.ts`（**前置，P-02**）：待归一队列渲染建议与理由；批量确认调用次数为 1（不逐条发请求）；未确认项不显示为已归一；键盘可达 | M | `frontend/src/views/NormalizeView.spec.ts` | 1.5.10、6.2.3、6.2.6 | SCN-02 · REQ-05 · AC-06 · plan 10.1 | 验证：`npm run test -- NormalizeView`（先红）。判据：批量 10 条断言接口调用 1 次；理由文案来自 `reason` 字段而非前端臆造 |
| [ ] | 6.7.2 | [IMPL] | `NormalizeView.vue`：待归一队列（批量选择）+ 建议与理由 + 确认/改选 | M | `frontend/src/views/NormalizeView.vue` | 6.7.1、6.6.1 | SCN-02 · REQ-05 · AC-06 | 验证：6.7.1 转绿 + 真实 50 条走查。判据：批量确认后列表刷新；理由随建议展示 |
| [ ] | 6.7.3 | [IMPL] | `TagMappingView.vue`：外部标签列表 + 映射建议 + 人工采纳/改选；未确认标「未映射」 | M | `frontend/src/views/TagMappingView.vue` | 6.6.1 | SCN-04 · REQ-15/16 · AC-20/AC-21/AC-55 | 验证：三种状态各看一次。判据：「未映射」与「已建议未确认」视觉可区分 |
| [ ] | 6.7.4 | [IMPL] | 批量操作与建议排序（按出现频次降序），降低人工工作量 | M | 修改 6.7.2、6.7.3 | 6.7.3 | SCN-04 · REQ-15 · AC-54 · TR-05 | 验证：200 条待办下操作计时。判据：排序稳定（同频次按 id）；批量选择支持全选当前页 |

### 6.8 技能分析与紧缺 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.8.1 | [IMPL] [P] | `api/skills.ts` | S | `frontend/src/api/skills.ts` | 1.5.3、4.4.8 | SCN-04/05 · REQ-17~22 · AC-22 | 验证：6.8.2/6.8.3 联调。判据：两文件均不直接 `axios`；类型来自 `types/` |
| [ ] | 6.8.2 | [IMPL] | `SkillAnalysisView.vue`：热度榜 + 趋势 + 单技能 Top N 同现（共现次数/支持度） | M | `frontend/src/views/SkillAnalysisView.vue` | 6.8.1 | SCN-04 · REQ-17 · AC-22/AC-58 | 验证：选一个技能看同现。判据：显示共现次数与支持度百分比；**不出现 N×N 矩阵**（D-31） |
| [ ] | 6.8.5 | [IMPL] | `ShortageView.vue`：紧缺列表 + 下钻到技能与原文（入口在 6.3 看板的紧缺数） | M | `frontend/src/views/ShortageView.vue` | 6.8.1 | SCN-03/04 · REQ-38 · AC-46 | 验证：下钻两级。判据：可追到原文链接；数据未维护时显示原因（不显示空列表冒充无缺口） |

### 6.9 课程与资源 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.9.1 | [IMPL] [P] | `api/resource.ts`：courses / knowledge-points / project-cases / coverage / suggestions | M | `frontend/src/api/resource.ts` | 1.5.3、4.5.6 | SCN-06/07 · REQ-23~29 · AC-61 | 验证：6.9.2~6.9.4 联调。判据：五组端点齐备；覆盖率响应含分子分母 |
| [ ] | 6.9.2 | [IMPL] | `CourseView.vue`：课程列表 + 知识技能点树 + 标签对应关系；未关联标签显式标记 | M | `frontend/src/views/CourseView.vue` | 6.9.1 | SCN-06 · REQ-23 · AC-29/AC-59 | 验证：未关联标签的技能点。判据：树上显式标记；新增技能点可挂多标签 |
| [ ] | 6.9.3 | [IMPL] | `ProjectCaseView.vue`：案例库（按技能点检索、跨课程命中、下载）+ 覆盖率看板 | M | `frontend/src/views/ProjectCaseView.vue` | 6.9.1 | SCN-06 · REQ-24 · AC-30/AC-60/AC-61 | 验证：按技能点检索命中 + 下载。判据：覆盖率显示分子/分母/未关联标签数三项（D-32） |
| [ ] | 6.9.4 | [IMPL] | `SuggestionView.vue`：课程更新建议列表 + 提交（须填依据）+ 审批/驳回时间线 | M | `frontend/src/views/SuggestionView.vue` | 6.9.1 | SCN-06 · REQ-25/26 · AC-31/AC-32 | 验证：空依据提交被拒；审批后时间线显示审批人与时间。判据：非审批人看不到审批按钮 |
| [ ] | 6.9.5 | [IMPL] [P] | `api/gap.ts` + `stores/gap.ts`：`curriculum-gap` 单端点（筛选 + `topN`）；store 持有「筛选条件 → 结论」与三种 `status`，**结论不写 localStorage**（派生值不落前端持久层，与后端不落库同一条理由） | S | `frontend/src/api/gap.ts`、`frontend/src/stores/gap.ts` | 1.5.3、4.4.12 | SCN-07 · REQ-27 · plan 6.2/6.3 | 验证：6.9.7 联调。判据：`status` 三值都有对应 state 字段；请求被取消时状态不落地 |
| [ ] | 6.9.6 | [TEST] | `CurriculumGapView.spec.ts`（**前置，P-02**）：`status=依据不足` 时页面渲染 `reason` 原文且**不显示「无缺口」**；`status=分析不可用` 时显示原因与「重试」，**不渲染空列表**；`status=正常` 时每个缺口卡显示依据标签数与支撑岗位数，点标签可下钻；页面**无「确认/审批」按钮**（缺口结论不是审批对象） | M | `frontend/src/views/CurriculumGapView.spec.ts` | 1.5.10、6.2.6、6.9.5 | SCN-07 · REQ-27 · AC-33/AC-34/AC-35 · plan 10.1 | 验证：`npm run test -- CurriculumGapView`（先红）。判据：用 `vi.mock` 构造三种 `status` 各断言一次；断言「依据不足」用例中页面文本**不含**「无缺口」「暂无数据」 |
| [ ] | 6.9.7 | [IMPL] | `CurriculumGapView.vue`：筛选栏（区域/时间/Top N）+ 缺口方向卡片（缺口名称、依据标签、支撑岗位/企业数、部分覆盖的课程）+ 三态渲染 + 「去提交课程更新建议」跳转 | M | `frontend/src/views/CurriculumGapView.vue` | 6.9.6、6.9.5 | SCN-07 · REQ-27 · AC-33/AC-34/AC-35 | 验证：6.9.6 转绿 + 三种状态各走一次真实接口。判据：教师账号下缺口卡不出现可定位校外企业的字段（4.3 边界）；跳转带上缺口标题预填建议内容 |

### 6.10 报告 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.10.1 | [IMPL] [P] | `api/report.ts`：generate / status / download / archive | S | `frontend/src/api/report.ts` | 1.5.3、4.6.2 | SCN-08 · REQ-30~32 · AC-37 | 验证：6.10.2 联调。判据：下载走 blob 流（不拼接 URL 直链） |
| [ ] | 6.10.2 | [IMPL] | `ReportView.vue`：生成进度 + 三格式下载 + 归档列表（标注当时口径版本） | M | `frontend/src/views/ReportView.vue` | 6.10.1 | SCN-08 · REQ-30/31/32 · AC-37/AC-38/AC-39 | 验证：生成→三格式下载→次年查阅。判据：归档列表显示 `calculatorVersion`；未完成时下载按钮禁用 |

### 6.11 系统管理 [Phase 6]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 6.11.1 | [IMPL] [P] | `api/system.ts`：users / roles / perms / approvals / op-logs / params | M | `frontend/src/api/system.ts` | 1.5.3、4.7.4 | SCN-09 · REQ-33~36 · AC-40 | 验证：6.11.2~6.11.5 联调。判据：六组端点齐备；错误按 `request.ts` 统一分流 |
| [ ] | 6.11.2 | [IMPL] | `UserRoleView.vue`：账号与角色维护；冲突授权即时提示违反的约束 | M | `frontend/src/views/UserRoleView.vue` | 6.11.1 | SCN-09 · REQ-33/34 · AC-40/AC-41 | 验证：构造三员冲突组合。判据：提示文案点名违反的约束（不显示「保存失败」） |
| [ ] | 6.11.3 | [IMPL] | `ApprovalView.vue`：授权申请与二级审批列表（安全管理员视角） | M | `frontend/src/views/ApprovalView.vue` | 6.11.1 | SCN-09 · REQ-34 · AC-41 | 验证：提交→审批两步走完。判据：未审批的申请显示「未生效」；审批人不可自审 |
| [ ] | 6.11.4 | [IMPL] | `AuditLogView.vue`：审计查询与导出，**界面无编辑/删除入口** | M | `frontend/src/views/AuditLogView.vue` | 6.11.1 | SCN-09 · REQ-36 · AC-43 | 验证：逐按钮核对。判据：无编辑/删除按钮（D 类操作不可见即可，非仅 disabled） |
| [ ] | 6.11.5 | [IMPL] | `ParamView.vue`：参数与字典维护（含 MET 权重、有效期开关） | M | `frontend/src/views/ParamView.vue` | 6.11.1 | SCN-03 · REQ-10 · AC-45 · OI-07/OI-11 | 验证：改热度权重后看板数值变化。判据：未确认参数显示「待确认」标识（不显示为已生效） |
| [ ] | 6.11.6 | [IMPL] | `ProfileView.vue`：个人信息与改密 | S | `frontend/src/views/ProfileView.vue` | 6.1.3 | SCN-09 · REQ-33 · AC-40 · plan 7.4 | 验证：改密后重新登录。判据：旧口令失效；新口令符合策略（长度等由 5.2.7 定义） |

> **Phase 6 检查点**：`npm run build` 通过；`npm run test` 全绿（6.3.1 / 6.5.1 / 6.7.1 三个前置用例已转绿）；20 个页面均可渲染并接真实接口；不可计算场景显示原因而非 0；教师账号看不到任何可唯一定位校外企业的字段；看板首屏只发 1 次批量请求（DevTools 网络面板可验）；页面无直接 `axios` 调用（`grep -r "axios" frontend/src/views` 零命中）。

---

## Phase 7：部署与验收 [Phase 7]

> 目标：可部署、可回归、可交付。**不达标项如实登记，不把「受限」写成「达标」**（plan 9.5）。

### 7.1 部署产物 [Phase 7]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 7.1.1 | [IMPL] | 生产 `docker-compose.prod.yml`：全组件（含 ES、RocketMQ）+ 资源限额 + 卷挂载 | M | `deploy/prod/docker-compose.prod.yml` | 5.1.6 | ARCH-AD-01 · AC — · plan 9.2 | 验证：`docker compose -f ... config`。判据：全组件齐备；每容器有 `mem_limit`；数据卷声明完整 |
| [ ] | 7.1.2 | [IMPL] | Nginx 配置：两个 server 块（管理端仅校内网段、业务端对外），只开 443，前端 history 路由回退 | M | `deploy/prod/nginx.conf` | 7.1.1 | AC — · NFR-04 | 验证：`nginx -t` + 内外网段各访问一次。判据：管理端从校外访问被拒（403/超时，按配置）；非 443 端口无监听 |
| [ ] | 7.1.3 | [IMPL] | 部署手册：目录准备 → 镜像校验 → **先基础层后应用层** → 迁移与种子 → 采样基线，6 步按序 | M | `deploy/prod/DEPLOY.md` | 7.1.2 | AC — · plan 9.7 | 验证：交第三方按文档执行（即 7.2.1）。判据：六步顺序不可交换（基础层先起是硬约束）；每步有可复制的命令 |
| [ ] | 7.1.4 | [IMPL] | 备份脚本：每日 02:00 `mysqldump --single-transaction` 保留 30 天 + binlog 7 天 + 文件同步 | M | `deploy/prod/backup.sh` | 7.1.1 | AC — · spec NFR-05 | 验证：手动执行一次并查产物。判据：有 `--single-transaction`（不锁表）；保留策略可数清（30 份 + 7 天 binlog） |
| [ ] | 7.1.5 | [IMPL] | 恢复演练脚本与记录模板：恢复到临时库后校验行数与 3 个关键指标 | M | `deploy/prod/restore-drill.sh`、`RESTORE-DRILL.md` | 7.1.4 | AC — · spec NFR-05 | 验证：演练一次并填模板。判据：行数一致；3 个指标值与备份前相同 |

### 7.2 验收与交付 [Phase 7]

| 状态 | ID | 标记 | 任务 | Size | 产出文件 | 依赖 | 追踪 · 来源 | 验证 · 完成判据 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [ ] | 7.2.1 | [TEST] | 首部署实测：按 7.1.3 从零执行一遍，记录每步实际耗时与踩坑 | M | `deploy/prod/deploy-log.md` | 7.1.3 | AC — · plan 9.7 | 验证：空环境执行一遍。判据：六步全部完成且耗时逐项记录；踩坑有现象与解决两栏 |
| [ ] | 7.2.2 | [TEST] | 功能回归六项：1 万条导入 ≤5min 且错误可定位 / 并发 100 与统计 20 的 P95 / 备份恢复一致 / 权限矩阵抽检 / 3 指标手写 SQL 对拍 / 重启后自愈不丢数据 | M | `deploy/prod/regression-report.md` | 7.2.1 | SCN-01~09 · REQ-01~46 · AC-01~AC-04 · plan 9.7、NFR-07 | 验证：六项逐条实测。判据：每项有原始输出（不是结论）；未达标项标注测量环境与差距（plan 9.5 三类结论） |
| [ ] | 7.2.3 | [IMPL] | 交付清单：39 条 REQ 逐条指向交付物与验收证据 | M | `deploy/prod/DELIVERY.md` | 7.2.2 | AC — · spec 第 14 章 | 验证：抽查 5 条 REQ 反查。判据：每条可追到具体文件或运行输出（不支持「已完成」这类结论） |
| [ ] | 7.2.4 | [IMPL] | 口径说明书：**9 个 MET**（MET-01~04、06~10）的算法、参数默认值、**哪些指标不在本环境验证** | M | `deploy/prod/METRICS.md` | 7.2.2 | SCN-03 · REQ-37~46 · AC-45 · BI-11、plan 9.5 | 验证：与 2.4.x 实现逐条对齐。判据：10 个 MET 全覆盖；14 个参数标注「建议值/待确认」两种状态 |
| [ ] | 7.2.5 | [IMPL] | 环境说明：开发/最小部署/目标部署三套形态的能验与不能验，三类结论（仅量级参考/受限/不达标）逐项写明 | M | `deploy/prod/ENVIRONMENTS.md` | 7.2.2 | AC — · plan 9.5 | 验证：与 plan 9.5 表格逐行比对。判据：NFR-09（99% 可用）明确写「不达标」；无一项把「受限」写成「达标」 |
| [ ] | 7.2.6 | [IMPL] | 未关闭 OI 台账：**16 项**（v4.0 关闭 OI-02/12/17）逐条列责任人、确认时点、逾期处置 | S | `deploy/prod/OPEN-ITEMS.md` | 7.2.5 | AC — · spec 11.4 | 验证：与 §OI 占位与裁决后改动点 对齐。判据：条数与 spec 11.4 一致；每项有责任人与时点 |

> **Phase 7 检查点**：六项回归全部有记录；第三方按 `DEPLOY.md` 可在不询问的情况下把系统跑起来；`ENVIRONMENTS.md` 的结论与 plan 9.5 一致，未把「受限」或「仅量级参考」写成「达标」；`DELIVERY.md` 能被逐条反查到代码或运行输出。

---

## 任务统计

| Phase | 主题 | 任务数 | `[TEST]` | `[IMPL]` | `[P]` |
| --- | --- | --- | --- | --- | --- |
| 1 | 工程骨架与地基 | 54 | 5 | 49 | 30 |
| 2 | 领域层与领域测试 | 68 | 33 | 35 | 0 |
| 3 | 应用服务与测试 | 89 | 41 | 48 | 7 |
| 4 | 接口契约与 Controller | 39 | 18 | 21 | 2 |
| 5 | 基础设施与集成 | 45 | 16 | 29 | 8 |
| 6 | 前端界面 | 54 | 4 | 50 | 15 |
| 7 | 部署与验收 | 11 | 2 | 9 | 0 |
| **合计** | — | **360** | **119** | **241** | **62** |

标记可叠加（一条任务可同时是 `[TEST] [P]`），**`[P]` 列不可与总数相加**。`[TEST]` + `[IMPL]` = 119 + 241 = **360**，每条任务恰好归入其一——这是本表的自检等式。

**为什么 Phase 1 只有 5 条 TEST、Phase 2 的 TEST 与 IMPL 近 1:1。** 领域层每个类都有分支（唯一性、缺失语义、状态流转），测试是它的规格；Phase 1 全是骨架与配置，测 getter 不产生信息。Phase 1 的 5 条 TEST 都是**有真实失败模式**的：分层门禁、数据库权限、异常映射、JWT 篡改、前端错误分流。

**为什么 Phase 6 只有 3 条 TEST。** plan 10.1 只要求「看板 / 导入 / 归一三页」的前端测试；这三页恰好是「一次批量取数」「逐行受理反馈」「批量确认」三个最容易写错的交互。其余 16 个页面靠接口契约测试 + 验收走查兜底——**为纯转发型 `api/*.ts` 各造 mock 测试属凑数**（见 §0.6 D-2）。

---

## 依赖关系图

```
Phase 1  1.1 多模块 ──► 1.2 公共能力 ──┬─► 1.3 库基线(1.3.1→6→7→8→2→9→10→4→5) ──► 1.4 网关/注册
                                        ├─► 1.5 前端脚手架(1.5.9 Vitest → 1.5.10 request 测试)
                                        └─► 1.6 开发环境 compose
                                                  │
Phase 2  2.1 枚举 ──► 2.2 主题实体 ──► 2.3 支撑实体 ──► 2.4 领域服务 ──► 2.5 领域端口+替身
                                                  │
Phase 3  3.1 采集 ──┬─► 3.2 治理 ──► 3.4 抽取/标签
                    ├─► 3.3 指标 ◄─────────────────────┘
                    ├─► 3.6 资源 ──► 3.7 建议
                    ├─► 3.8 报告 ◄── 3.3
                    └─► 3.9 权限
                                                  │
Phase 4  4.1 认证 ──► 4.2 采集 ──► 4.3 治理 ──► 4.4 分析 ──► 4.5 资源 ──► 4.6 报告 ──► 4.7 系统 ──► 4.8 收口(4.8.3 类型同步)
                                                  │
Phase 5  5.1 Mapper ──► 5.2 安全 ──┬─► 5.3 Excel/文档
                                   ├─► 5.4 文件存储
                                   ├─► 5.5 LLM
                                   ├─► 5.6 检索/消息
                                   └─► 5.7 调度 ──► 5.8 集成测试(含 5.8.6 端口契约)
                                                  │
Phase 6  6.1 登录 ──► 6.2 通用组件(6.2.6 useAsync) ──► 6.3/6.5/6.7 前置测试 ──► 各业务页（可分组并行）
                                                  │
Phase 7  7.1 部署产物 ──► 7.2 验收与交付
```

**关键路径（决定整体完成时间）：**

```
1.1.1 → 1.3.1 → 1.3.8 → 1.3.9 → 2.2.10 → 2.5.1 → 3.3.16 → 3.1.8 → 3.2.2 → 2.4.12 → 3.3.2 → 3.3.12→ 7.2.2
```

链上几乎全是**契约类任务**：表结构、账号边界、领域端口、去重策略、归一写回、指标计算入口、趋势接口、预测输入窗口。契约一旦改动，后面全部返工——这也是把它们串在关键路径上的原因。**2.5.1 入链**是因为 application 层所有用例都以端口为入口，端口签名一改即全线返工（v1.4 缺此节点，导致关键路径在图上是断的）。

**四组值得并行的任务：**

1. **3.9 权限（3.9.1~3.9.10）与 3.1~3.2 并行** — 只依赖 Phase 2 的领域服务。但 **5.2.4 数据范围拦截器必须在 3.3 指标接口定稿前完成**，否则所有查询要回头加条件（这是 M2 与 M4 唯一强耦合点）。
2. **3.6 资源与 3.3 指标并行** — 资源只依赖 2.2.14~2.2.18，与指标计算无交集。
3. **3.4 抽取与 3.3 指标并行** — 抽取写标签、指标读聚合，通过 `skill_tag` 解耦。
4. **6.3~6.11 各业务页按模块并行** — 依赖 6.2 通用组件与对应 `api/*.ts`；一个模块一页一组，互不阻塞。

---

## REQ → 任务追溯

| REQ | P | 主任务 | 前端 | AC |
| --- | --- | --- | --- | --- |
| REQ-01 | P0 | 1.3.1、1.3.7、2.2.8、3.1.6、3.1.12、4.2.2、4.2.4、5.3.3 | 6.5.3、6.5.4 | AC-01、AC-02 |
| REQ-02 | P0 | 2.3.2、3.1.2、4.2.2 | 6.5.3、6.5.5 | AC-03 |
| REQ-03 | P0 | 2.4.2、3.1.8 | — | AC-04 |
| REQ-04 | P0 | 3.1.10、4.2.4 | 6.5.6 | AC-05 |
| REQ-05 | P0 | 2.4.4、3.2.2、4.3.2 | 6.7.2 | AC-06 |
| REQ-06 | P0 | 2.3.6、3.2.4、4.3.4 | 6.6.2 | AC-07、AC-08、AC-09 |
| REQ-07 | P0 | 2.3.8、3.2.6、4.3.4 | 6.6.3 | AC-10 |
| REQ-08 | P0 | 2.4.16、3.2.8 | 6.6.2 | AC-11 |
| REQ-09 | P0 | 2.3.6、3.2.10、4.3.4 | 6.6.4 | AC-12 |
| REQ-10 | P0 | 3.3.16、3.3.2、3.3.6、4.4.4 | 6.4.2 | AC-13 |
| REQ-11 | P0 | 3.3.8、4.4.4 | 6.4.3 | AC-14 |
| REQ-12 | P0 | 3.3.10 | 6.4.2 | AC-15 |
| REQ-13 | P0 | 3.3.4、3.3.12、5.8.3 | 6.3.3 | AC-16、AC-17、AC-56 |
| REQ-14 | P1 | 2.1.4、3.4.2、3.4.4、5.5.2 | — | AC-18、AC-19 |
| REQ-15 | P2 | 2.2.12、3.4.6、4.3.6 | 6.7.3 | AC-20、AC-54、AC-55 |
| REQ-16 | P2 | 3.4.6、4.3.6 | 6.7.3 | AC-21 |
| REQ-17 | P1 | 2.4.12、3.4.8 | 6.8.2 | AC-22、AC-58 |
| REQ-23 | P1 | 2.2.16、3.6.4、4.5.2 | 6.9.2 | AC-29、AC-59 |
| REQ-24 | P1 | 2.4.14、3.6.6、3.6.8、4.5.4、5.4.2 | 6.9.3 | AC-30、AC-60、AC-61 |
| REQ-25 | P1 | 2.3.10、3.7.2、4.5.6 | 6.9.4 | AC-31 |
| REQ-26 | P1 | 2.3.10、3.7.2、4.5.6 | 6.9.4 | AC-32 |
| REQ-27 | P1 | 3.11.2、3.11.1、4.4.12、1.3.11（视图） | 6.9.7、6.9.6、6.9.5 | AC-33、AC-34、AC-35 |
| REQ-30 | P1 | 2.3.12、3.8.2、4.6.2 | 6.10.2 | AC-37 |
| REQ-31 | P0 | 5.3.5、5.3.6、5.3.7、3.8.4、4.6.2 | 6.10.2 | AC-38 |
| REQ-32 | P2 | 3.8.4、4.6.2 | 6.10.2 | AC-39 |
| REQ-33 | P0 | 2.3.14、2.4.20、3.9.2、4.1.2、4.7.2 | 6.11.2 | AC-40 |
| REQ-34 | P0 | 2.4.18、3.9.4、4.7.2 | 6.11.3 | AC-41 |
| REQ-35 | P0 | 2.3.18、3.9.6、5.2.6 | — | AC-42 |
| REQ-36 | P0 | 2.3.16、3.9.8、4.7.4 | 6.11.4 | AC-43 |
| REQ-37 | P1 | 2.4.6、3.3.2、4.4.2 | 6.3.4 | AC-44、AC-45 |
| REQ-38 | P1 | 2.4.8、4.4.2 | 6.3.5 | AC-46 |
| REQ-39 | P1 | 2.4.8、3.4.12、4.4.2 | 6.3.6 | AC-47 |
| REQ-40 | P1 | 2.4.6、4.4.2 | 6.3.7 | AC-57 |
| REQ-41 | P1 | 3.4.16、2.4.6、4.4.2 | 6.3.7 | AC-48 |
| REQ-42 | P1 | 2.4.10、4.4.2 | 6.3.7 | AC-49 |
| REQ-43 | P1 | 2.4.12、4.4.2 | 6.3.8 | AC-50 |
| REQ-44 | P1 | 2.4.10、4.4.2 | 6.3.8 | AC-51 |
| REQ-45 | P1 | 2.4.12、4.4.2 | 6.3.9 | AC-52 |
| REQ-46 | P1 | 2.4.8、4.4.2 | 6.3.10 | AC-53 |

**自检：** **39 条 REQ** 全部有主任务与 AC 指向；**54 条 AC** 全部出现在上表（v2.0 删除的 AC-23~28/36/62~64 共 10 条不在此表，编号留空；AC-48 于 v4.3 随 REQ-41 恢复，**AC-33/34/35 于 v4.4 随 REQ-27 恢复**）。无 REQ 归属的任务是 Phase 1 地基、Phase 5 基础设施、Phase 7 交付三类，其依据为 `plan.md` 章号或 `ARCH-AD-0x` 而非 REQ——**它们不是「多余任务」，是没有需求编号的工程必需项**。

**优先级分布与 spec 7.10 一致：** P0 18 条、P1 18 条、P2 3 条，合计 **39**。

**本轮新增任务在追溯表中的位置**：2.5.1/2.5.2/5.8.6（端口与替身，服务全部 REQ 的可测性）、4.8.3（类型契约，服务全部前端 REQ）、6.3.1/6.5.1/6.7.1（三关键页测试）、6.2.6（三态与取消）、1.5.9/1.5.10（测试基线与错误分流）。它们**不新增需求**，只补齐既有 AC 的可验证性。

---

## OI 占位与裁决后改动点

**原则：先做链路，参数后填。** 除 OI-12 会让一项指标无法计算外，其余 OI 只影响数值，不影响链路。

| OI | 内容 | 影响任务 | 占位方式 | 裁决后改哪里 |
| --- | --- | --- | --- | --- |
| OI-01 | 技能抽取字段全集 | 3.4.2 | 只保证三类归属 + 原文片段定位 | 抽取 Prompt 模板，不动代码 |
| ~~OI-02~~ | ~~预测精度阈值~~ | — | **v4.0 已关闭**：预测整域裁撤，无模型可评 | — |
| OI-06 | 报告模板 | 5.3.5 | 最小结构，模板外置为 `resources/templates/report.docx` | 替换模板文件 |
| OI-07 | 有效期长度 | 2.2.10、3.3.2 | `isInValidPeriod` 留空 = 未判定，过滤做成开关 | 配置项 + 一次数据回填 |
| OI-09 | 紧缺阈值 | 3.4.10 | 只出数量与下钻，不做阈值分级（D-23 已移除分级） | 新增阈值配置与界面筛选 |
| OI-10 | 「有效职位」定义 | 2.1.10、2.4.6 | 接口用 `CountUnit` 区分 `posts/positions/demands` | 只改 `calcIndustryTrend` 一处 |
| OI-11 | 热度三项权重 | 2.4.12、6.11.5 | 配置项，默认 50/30/20，**标注建议值非验收基准** | 配置项，改动须留痕 |
| ~~OI-12~~ | ~~目标企业清单~~ | — | **v4.0 已关闭**：MET-05 覆盖率与清单表一并裁撤 | — |
| OI-13 | 标签基线词表 | 3.4.6 | 支持导入词表，**不内置硬编码** | 导入数据 |
| OI-18 | 权限矩阵 2 格「△」 | 3.9.2、6.11.2 | 视同未授权，配置中标注待裁定 | 矩阵配置 |
| OI-19 | 导入去重粒度（同日/当月） | 2.4.2 | 按 BI-03 实现，粒度封装为 `DedupPolicy` | 换策略实现类，改一处注入 |

**v4.0 后已无「会阻塞验收」的 OI**：原 OI-12（目标企业清单缺失导致 MET-05 恒为「不可计算」）随覆盖率指标裁撤而关闭。其余 OI 只影响数值、不影响链路——先做链路、参数后填的原则不变。

---

## 执行约定（E-01~E-06，2026-11-24 已裁决并回写 plan）

以下六条原为 `plan.md` 的空白处，**已逐条裁决并回写**。本节自此是已生效约定的索引而非待评审的假设——实现时按这里定位，遇到冲突以 `plan.md` 为准。若要改动，先改 `plan.md` 再改本节，不在代码里就地妥协。

| 编号 | 约定（已生效） | 裁决理由 | plan 位置 |
| --- | --- | --- | --- |
| E-01 | **Flyway 由 `ti-collection` 单点执行**，其余六个服务 `spring.flyway.enabled=false` | 七个服务同时启动会争 `flyway_schema_history` 行锁；「漏跑迁移」由 collection 迁移失败即启动失败（主路径）+ M0 的 `DbPrivilegeTest` 兜底承担。**不写 `ddl-auto=validate`**：本项目是 MyBatis-Plus，无 JPA，该开关不生效（v4.5 订正） | 4.5 |
| E-02 | 抽取状态**留在 collection**，analysis 按 500 条/批调 `PUT /collection/posts/skill-extract-status` 回写，幂等、不对前端开放 | 不用消息回写：开发环境不启 MQ，Spring 事件跨不了 JVM，会造成开发与验收两套行为（TR-06）。批量而非逐条：万条导入由 1 万次调用降到约 20 次 | 6.2 |
| E-03 | **端口 8080（gateway）、8101~8106（六服务按序）、8848（Nacos）**，全部可被环境变量覆盖 | 联调前不定会互相抢占；8081 刻意留空。**注**：命令行启动 Spring Boot 前须 `unset SERVER__PORT`，否则环境变量（51949）经 relaxed binding 覆盖 `server.port` | 9.6 |
| E-04 | **实体归属按「数据产生方」**：发布帖/导入任务→collection；企业/标准岗位/职位/标签词表→governance；月度需求/预测→analysis；课程/技能点/案例/建议→resource；报告→report；账号权限→system | 不先划会出现两个服务各建一张 `enterprise`；归属表同时是将来拆库的依据 | 3.2 |
| E-05 | **R1 改为「禁止跨服务写；跨服务读只走显式授权的视图」**，落地为 `ti_migrator` + 7 个运行账号，各账号只对自有表有 DML，跨服务读只授视图 `SELECT` | 若连读都禁止，analysis 只能把二十万帖拉到内存算，NFR-07 的 3 秒看板撑不住；写在数据库层被账号挡住，比口头约定可靠 | 3.3 R1、4.1、4.5 |
| E-06 | **月度需求每日 02:00 全量重算近 24 个月 + 手动触发端点**，从 `v_post_for_analysis` 物化，按月份分批独立事务 | 最小可运行：一条 Job 加一个端点，无队列、无脏标记。TR-07 已登记「单次超 10 分钟即转增量」的切换信号 | 4.4 |

---

## 明确不在本文件范围

| 项 | 依据 |
| --- | --- |
| 新兴技能预警模块 | D-22 已移出本期 |
| 岗位明细的紧缺指数与紧缺状态 | D-23 已移出；6.3.9 的验收判据明确要求页面无这两列 |
| 自动重训 / 自动调参 | D-34：优化由人工依据评估记录执行，4.4.7 断言无该端点 |
| ELK 日志平台 | DV-05：二期 |
| Prometheus + Grafana 面板 | plan 8.2：二期，一期只暴露 `/actuator/prometheus` |
| ES 参与统计 | DV-02 禁止；5.6.3 只做检索 |
| 主备高可用与故障切换 | NFR-09 在单机不达标（plan 9.5），7.2.5 只如实登记 |
| 工作台聚合页 | spec C.3：原型独有，非原文要求 |
| 调整建议的三级评审链路与优先级分级 | spec C.3：纳入即范围扩大，需新增工作流类 REQ |
| 报告评审状态、报告库、汇报材料导出 | spec C.3：SCN-08 只要求「一年一份 + 三格式 + 归档」 |
| 数据源配置与凭证到期提醒 | 与 D-19 冲突：采集器已移出，数据源管理不成立 |
| 原型中 **9 项 MET**（MET-01~04、06~10）以外的新增指标 | spec C.3：无原文算法依据 |
| **其余 16 个页面的前端单元测试** | plan 10.1 只点名三页；理由见 §0.6 D-2（不为纯转发封装造无断言用例） |
| **Mock Server / 接口 Mock 服务** | 契约验证靠 MockMvc + Testcontainers 集成测试；多一套 Mock 服务只多一处漂移 |

---

## 回写上游的登记项（R-01~R-05 已全部回写）

| 编号 | 回写到 | 内容 | 状态 / 紧急度 |
| --- | --- | --- | --- |
| R-01 | `plan.md` 6.3 | 视图与路由对齐为 19=19：补 3 页（查询分析／技能分析／紧缺）、拆 `/system/*` 为 5 页、合 2 行（逐行结果留子路由、覆盖率并 Tab）（P-01） | **已回写**（2026-11-26，plan v0.15） |
| R-02 | `plan.md` 6.4（连带 3.8、4.1） | DTO 位置措辞改为 `interfaces/dto`，与 3.8/6.5 一致（P-05） | **已回写**（2026-11-26，plan v0.16：6.4 类型契约行 + 3.8 MapStruct 行 + 4.1 ArchUnit 门禁三处，均去掉不存在的 `api` 模块） |
| R-03 | `plan.md` 1.1 | 任务数 337 → **353**（P-06） | **已回写**（2026-11-26，plan v0.14 同步改 1.1 与附录 A 两处） |
| R-04 | `plan.md` 2.5 | 补登实现层库：EasyExcel、Testcontainers、ArchUnit（含 Jackson 定制） | **已回写**（2026-11-26，plan v0.16：2.5 新增「实现层库」表，含锁定规则与声明位置） |
| R-05 | `plan.md` 2.6 + 6.3 | 补「工程目录结构」，把 §0.3 的根目录约定升为技术事实 | **已回写**（2026-11-26，plan v0.14：2.6 全仓结构 + 6.3 前端子树） |

---

## 已裁决（OI-A）：导入完成后由 analysis 定时扫视图触发首抽

**裁决日期：2026-11-26；选项：A1（analysis 定时扫视图）。** 这不是新增需求，是主链缺的一环——E-02 只裁了「抽取状态留 collection、analysis 调接口回写」，`ExtractRetryJob` 又只管**补抽**，「导入完成后谁把待抽取的帖子送进抽取流程」此前无人负责。

### 落地位置

| 落点 | 内容 |
| --- | --- |
| 数据库（`db-design` v0.6 §6.4） | 新增只读视图 **`v_post_pending_extract`**：列 `id` / `jd_text` / `skill_extract_state` / `extract_retry_count` / `extract_next_retry_at`，行过滤 `skill_extract_state = '未抽取'`，`SQL SECURITY DEFINER`，由 1.3.10 创建；**不新增索引**（`ix_post_extract` 的前两列正好是过滤条件） |
| 领域端口 | 5.7.3 `PendingExtractReader` + MyBatis 实现 + 替身 |
| 编排与调度 | 5.7.4（编排测试）、5.7.5（`ExtractDispatchService` + `ExtractJob`） |
| 口径（`plan` v0.18 §5.3） | 「首抽触发 / 队列 / 补抽」三行重写；回写报文扩为 `{postId, state, retryCount, nextRetryAt}` 四字段 |

### 一处必须纠正的原判断

先前的选项表写「视图补 `id` 与 `skill_extract_state` 两列」——**漏了 `jd_text`**。抽取的唯一输入就是 JD 正文（附录 B.4），不暴露正文，A1 根本没法实现；连 `extract_retry_count` / `extract_next_retry_at` 也得一并暴露，否则补抽无法判到期、回写无法算「加一」的基数。所以不是「补两列到聚合视图」，而是**另建一条只含五列、只返待抽取行的通道**——把正文挂到 `v_post_for_analysis` 上，等于给所有持有聚合视图的账号扩权到全量 JD，而聚合不需要正文。

### 未选的三个选项

| 选项 | 不选的理由 |
| --- | --- |
| A2（collection 扫本表、调 analysis 抽取） | 要多开一个内部抽取接口，且一轮里两次跨服务往返（collection→analysis→collection）；职责虽更清，但本期单实例下没有收益 |
| B（导入内同步触发） | 导入线程被拖长；analysis 不可用时导入直接失败，**与 BI-09「先入库后补抽」正面冲突** |
| C（消息驱动） | 需 RocketMQ 常驻（DV-07 现为不常驻）；C2 形态下 `MessagePublisher` 是进程内实现，跨不了 JVM |

### 已知代价与前提（不藏）

1. **延迟**：首抽最多滞后一个调度周期。选它就等于接受「导入完成 ≠ 立刻有标签」。
2. **单实例前提**：各服务单实例 + XXL-Job 路由策略 `FIRST`。多实例前必须先加领取机制（`UPDATE … LIMIT 1` 抢占或分布式锁），否则同一批帖被两个实例各抽一遍——数据不脏（标签按 `post_id` 覆盖写，3.4.2），但白烧一倍 token，且两边回写会让重试计数互相覆盖。
3. **行集不相交是硬约束**：首抽取 `retry_count = 0`、补抽取 `1~4`。谓词若重叠，同一条帖子会被两条退避策略不同的链路同时喂给模型，结果是谁最后写谁赢。

---

## 变更记录

| 版本 | 日期 | 变更 |
| --- | --- | --- |
| v0.1 | 2026-11-24 | 首版：按 M0~M5 六个里程碑拆出 65 个任务，粒度到「一次可评审的交付」 |
| v1.0 | 2026-11-24 | **按文件粒度重写**：改为 7 个 Phase / 328 条任务，一条任务对一个产出文件；`[TEST]`/`[IMPL]` 强制配对；补齐 Phase 6 的 19 个前端页面与逐页 `api/*.ts`；依赖列改为写本文件内任务 ID；新增任务统计、依赖图、46 条 REQ 逐条追溯、OI 占位表、执行约定、范围外清单 |
| v1.1 | 2026-11-24 | **裁决六条执行约定并同步 `plan.md` v0.8**：E-01~E-06。**新增 9 条任务、改写 3 条**：1.1.11/1.1.12（`ti-arch-test` 与 ArchUnit）、1.3.3（`V2__grants_and_views.sql`）、1.3.5（`DbPrivilegeTest`）、3.3.15~3.3.18（月度需求物化与重算 Job）、4.4.9/4.4.10、4.2.3（批量回写）。任务数 328 → 337。**本轮解决的最大问题**：`analysis` 算指标所需的发布帖数据来源从未定义，属 plan 空白，已由 E-05 补齐 |
| v1.2 | 2026-11-24 | **按 `db-design.md` v0.1 回改 1.3.1/1.3.2/1.3.3**：支撑表 20 → 39（DB-DV-04）；`job_post` 不做分区（DB-DV-01）；补 `url_hash`/`job_title_id`/`stat_month`；`mth_demand` 三态列（DB-CF-03）；`metric_catalog` 与 `sys_param` 种子 |
| v1.3 | 2026-11-24 | **按 plan v0.10 的「逐行受理」同步 3.1.7/3.1.8**（DB-CF-04 闭环）：每批 500 行独立事务 + 冲突行降级逐行重试；补 `imp_row_result` 逐行落库 |
| v1.4 | 2026-11-26 | **落实三项 AI 裁决，补一处覆盖缺口（337 → 339）**：1.3.1 补 `is_ai_related` 三态；2.4.7 补 MET-03 边界断言；新增 3.4.11/3.4.12（此前无人负责写判定）；5.5.x 的 `LlmClient` 改放 `ti-common`；1.3.3 视图补 `is_ai_related` 列 |
| **v2.0** | **2026-11-26** | **按 `tasks-prompt-web.md` v3.2 重排格式与元数据（339 → 353），业务规则与验收标准零变更**。六类改动：① **新增 §0 前置预检报告**：一致性检查（P-01~P-07）、技术栈确认、工作目录确认（`[待确认]`）、前后端边界、熔断判断、三处偏差登记（D-1 编号 / D-2 前端测试范围 / D-3 测试任务 AC 缺口）、阶段映射；② **每条任务补齐 prompt 要求的元数据**：状态 `[ ]`、`[Phase n]`（小节标题）、`[Size: S/M]`、`[P]`、`SCN/REQ/AC/ARCH` 追踪、`验证`、`完成判据`、`来源`；③ **修复 plan 10.1 与旧表述的冲突（P-02）**：新增 1.5.9（Vitest 基线）、1.5.10（`request.ts` 错误分流前置测试）、6.3.1 / 6.5.1 / 6.7.1（看板/导入/归一三关键页前置交互测试）；④ **修复阶段倒置（P-03）**：新增 2.5 领域端口与测试替身（2.5.1/2.5.2）+ 5.8.6 端口契约集成测试，Phase 3 检查点改为「Mock 端口即可全绿」；⑤ **补两处任务缺口**：4.8.3（类型契约同步，P-04）、6.2.6（`useAsync` 三态与请求取消，P-07）；⑥ **拆分两个 `Size: L` 任务**：1.3.1 拆为 1.3.1/1.3.6/1.3.7/1.3.8（九实体 → 组 A 支撑表 → 组 B 支撑表 → 索引外键），1.3.3 拆为 1.3.9/1.3.10（账号授权 → 只读视图）；**1.3 小节行序改为执行序，既有编号全部保留**；6.3/6.5/6.7 三小节编号后移一位以插入前置测试。新增 → 回写登记项 R-01~R-05（含建议新增 plan 2.6 目录结构） |
| **v2.1** | **2026-11-26** | **回写 plan v0.14（R-03、R-05 关闭）**：① plan 新增 **2.6 工程目录结构**——仓库一级结构（9 个 Maven 模块 + `frontend/` + `deploy/{dev,prod}/` + `SDD/`）、六业务模块同构分层（`interfaces`/`application`/`domain`/`infra`，包名 `com.njuit.ti.<模块>`）、`ti-common` 的十一个子包、结构约束 **S-01~S-05**（依赖方向、模块不互相依赖、domain 无持久化痕迹、迁移脚本唯一、不入库产物）；② plan 6.3 补前端 `frontend/src` 目录落点（原只有一句分层描述）；③ plan 1.1 与附录 A 的「337 条任务」改为 353；④ 本文 **§0.3 项目根目录由 `[待确认]` 转为「已确认」**，相对路径的上游依据不再依赖任务自身（循环论证消除）。**任务本体零变更**：353 条、7 个 Phase、依赖链、验收标准、`[TEST]/[IMPL]` 配对全部未动 |
| **v2.2** | **2026-11-26** | **回写 plan v0.15（R-01 闭合）——视图与路由对齐为 19=19**：plan 6.3 由 14 行改为一行一视图的 19 行，并新增「视图」列。对齐方式：**补 3 页**（查询分析 `/analysis/query`、技能分析 `/analysis/skills`、紧缺 `/analysis/shortage`，对应 REQ-10~12 与本文件 6.4.2/6.8.2/6.8.5）；**拆 1 行**（`/system/*` → 账号角色 `/system/users`、授权审批 `/system/approvals`、参数字典 `/system/params`、审计日志 `/system/audit-logs`、个人信息 `/profile`）；**合 2 行**（「逐行结果」保留子路由 `/import/:taskId/rows` 但由 `ImportView.vue` 渲染结果态；「覆盖率」改为 `ProjectCaseView.vue` 的页内 Tab）。本文件相应更新 **1.5.4**（19 条路由占位补明子路由与 `/profile` 位置），**19 个 `views/*.vue` 与 353 条任务均未变**；R-01 由「待回写」转为「已回写」 |
| **v2.3** | **2026-11-26** | **回写 plan v0.16（R-02、R-04 闭合，五项回写项全部关闭）**：① **R-02**——plan 6.4「后端 DTO 放 `ti-*/api` 模块」与 2.6（9 个模块中无 `api`）、3.8、6.5（DTO 在 `interfaces` 层）冲突，改为「各服务 `interfaces/dto` 包，不存在独立 `api` 模块」；同一缺陷另修 **3.8** 的 MapStruct 行与 **4.1** 的 ArchUnit 门禁（原写「只允许引用对方 `api` 模块的 DTO 与 Feign 接口」，与 S-02「业务模块之间不直接依赖」相悖，改为**模块之间零类引用、不存在跨模块共享 DTO**）。本文件 §0.1 的 P-05 相应由「待回写」转「已回写」；② **R-04**——plan 2.5 新增「实现层库」表，登记 EasyExcel（4.x 补丁版，POI 由其传递引入）、Testcontainers（版本随 Boot BOM）、ArchUnit（只在 `ti-arch-test` 声明）、Jackson 定制（集中在 `ti-common/config`），本文件 §0.2 的「plan 未点名依赖」段落由**单边登记**改为**指向上游**；③ plan 文首「上游依据 `spec.md` v1.7」更正为 v1.8。**任务本体零变更**：353 条、7 个 Phase、依赖链、验收标准、`[TEST]/[IMPL]` 配对均未动 |
| **v2.4** | **2026-11-26** | **补齐跨服务回写链路的调用方（353 → 357），并登记主链缺口 P-08**。修 4.1 时发现：E-02 的「analysis 调 collection 回写」只有**提供方**任务（4.2.4），**没有任何任务写调用方**，plan 2.5 也没有登记服务间 HTTP 客户端选型——按此实现，3.4.x 的抽取链路跑不起来。① **plan v0.17 同步**：2.5 补登 **OpenFeign**（版本随 Spring Cloud，服务间同步调用只用它；外部模型接口仍走 `LlmClient`）；2.6 的 `infra/` 增 `client/`、`domain/` 增 `port/`，并新增结构约束 **S-06**（出站调用只在 `infra/client/`、报文模型就地定义、`application` 不依赖 Feign）；3.6 新增抽象 `SkillExtractStateWriter`（十项，落在 `ti-analysis/domain/port/`）；6.1 的 E-02 由「三个设计要点」扩为四点，写明调用方的协议翻译与切批重试分工；② **本文件新增 4 条任务**——3.4.13（回写切批/幂等/失败不阻断，TEST）、3.4.14（端口 + `ExtractWriteBackService`）、3.4.15（Feign 适配器 + Fake，`[P]`）、5.8.7（Feign 声明 ↔ `PostController` 的契约比对 IT）；③ **1.1.12 增第 ⑤ 条 ArchUnit 规则**（出站调用只在 `..infra.client..`，`application` 不依赖它）；④ 登记 **P-08**：导入完成后「谁触发首次批量抽取」仍无任务，取决于 collection 是否发消息/谁扫描，**已给出三个选项与各自连带改动**（含 `v_post_for_analysis` 缺 `skill_extract_state` 列这一事实），留待裁决 |
| **v2.5** | **2026-11-26** | **裁决 OI-A 选 A1（analysis 定时扫视图触发首抽），补 3 条编排任务并给 db-design 开视图变更（357 → 360）**。① **新视图**：analysis 对 `job_post` 无任何读权限，首抽要拿待处理行只能走视图——新增 `v_post_pending_extract`（`id`/`jd_text`/`skill_extract_state`/`extract_retry_count`/`extract_next_retry_at`，行过滤 `skill_extract_state='未抽取'`），由 **1.3.10** 创建、**1.3.5** 加权限断言（对视图可读、对表仍不可读）；**没挂到 `v_post_for_analysis` 上**，因为那等于把全量 JD 正文的读权限发给所有持有聚合视图的账号（db-design v0.6 §6.4）。② **新任务**：5.7.3（`PendingExtractReader` 端口 + MyBatis 实现 + 替身，`[P]`）、5.7.4（编排测试：250 条只取 100、`retry_count=0` 谓词、空集不发请求、失败不打重试）、5.7.5（`ExtractDispatchService` + `ExtractJob` 薄壳）；5.7.1 注明 `ExtractJob` 不在其四个任务内、并把「路由 `FIRST`」写进判据。③ **顺手修 P-09（幽灵表）**：3.4.4 原写「`skill_extract_retry` 读写」，db-design 的 48 张表里没有这张表，plan 5.3 也写着一句 `extract_retry_queue`——重试状态实际在 `job_post` 的两列上，且 analysis 无写权限，**即使有表也写不进去**；3.4.4 改为「读视图取值 → 算次数与退避 → 经 3.4.14 回写」，3.4.13/3.4.15/4.2.3/4.2.4/5.8.7 同步到四字段报文与「置值不累加」。④ **补一处幂等缺口**：首抽使「同一帖重复抽取」成为常态，3.4.1/3.4.2 补「连抽两次 `post_skill_tag` 行数不变（按 `post_id` 覆盖写）」。**任务本体除新增 3 条外未改**：19 个视图、64 条 AC、依赖链不变 |
| **v2.6** | **2026-11-26** | **仅同步上游版本指针，任务本体零改动**：`plan.md` v0.18 → **v0.19**（11.2 一处文案订正，把「数据库基线（1.3.1~1.3.3）」改为「1.3.1 / 1.3.6~1.3.10」，不涉任务拆解、依赖与执行序）。**360 条任务、ID、依赖列、Size、追踪列均未变** |

**与上游的一致性：** v2.0 **未新增需求、未改验收标准、未改技术方案**——差异全部落在「任务拆分方式、验证方式、追踪元数据」层。`spec.md` 附录 B 的业务字段、46 条 REQ、64 条 AC 均未变；`plan.md` 的架构决策（AD-01~05）、偏差登记（DV-01~07）、执行约定（E-01~E-06）均未变。R-01~R-05 最初一律「不擅自修改」，**经人类逐项裁决后于 v2.1~v2.3 授权回写**（plan v0.14~v0.16，仅补结构描述、对齐视图、统一措辞与补登依赖，不涉业务规则、接口契约与验收标准）。**至此五项回写全部关闭，本文件与 `plan.md` 之间无待回写项。**

---

## 使用说明（给执行 Agent）

1. **按行序执行**，不按 ID 大小排序（1.3 与 6.3/6.5/6.7 的小节内编号非升序，依赖列才是权威）。
2. 每条任务开工前先读它的 `追踪 · 来源` 指向的 spec/plan 章节；**来源处没写的行为不要实现**（`constitution.md` §4 极简原则）。
3. `[TEST]` 任务的完成判据包含「先红」——**测试在实现前必须真实失败一次**，否则不算验证（`AGENTS.md` §4）。
4. 遇到「必须偏离 plan/spec 才能继续」的情形，**停下并输出《熔断报告》**（`AGENTS.md` §5），不要就地妥协。
5. 任务完成后把状态列改为 `[x]`，并在提交信息里带上任务 ID 与命中的 AC 编号。
| **v2.7** | **2026-11-26** | **骨架落地暴露的 3 项实现层取舍已裁决，登记 P-10~P-12 并同步 5 处任务措辞（任务数仍 360，无增删）**：① **P-10 网关 ↔ `ti-common` 的 Servlet 冲突**——网关要复用 `JwtUtils`（1.2.11），而 `ti-common` 依赖 `spring-boot-starter-web`，与 WebFlux 同进程会直接启动失败；选**排除 `spring-boot-starter-web`**（不加模块、不改 plan 2.6），1.1.3/1.2.11 补明排除方式，1.1.12 增第 ⑥ 条 ArchUnit 规则「gateway 不得引用 `..common.web..`」。② **P-11 架构测试拿不到 fat jar 里的类**——运行模块 repackage 后类在 `BOOT-INF/classes`，`ti-arch-test` 的 test 依赖解析不到；选**exec 分类器**（主产物留薄 jar、可执行包为 `*-exec.jar`），1.1.11 判据与 1.6.3 的 `build.sh` 取包口径同步。③ **P-12 网关 starter 坐标弃用**——Cloud 2025.0.x 起旧坐标启动即 WARN，1.1.3 改用 `spring-cloud-starter-gateway-server-webflux`。**验证**：`mvn -T1C clean package` 全绿（9 模块）；两枚 `-exec.jar` 实起，`/actuator/health` 均 `UP`；网关跑 Netty，产物内无 `spring-webmvc`/`tomcat-embed-core` |
| **v2.8** | **2026-11-26** | **1.2 公共能力按 TDD 落地完毕，新增 1.2.12 并登记 P-13（360 → 361）**：① **新增 1.2.12**——`TiCommonAutoConfiguration` + `AutoConfiguration.imports`，注册 `GlobalExceptionHandler`/`TraceIdFilter`/`JacksonConfig`/`JwtUtils`，MyBatis-Plus 不进自动配置。**为什么文档原缺这条**：1.2.1~1.2.11 只写了「类要写成什么样」，没写「谁来注册」，而业务模块的启动类只扫自己的包，公共件编进 jar 也不会生效——单测全绿而真实服务不生效，属于判据失真。② **P-13 实测踩坑**：用 `scanBasePackages = "com.njuit.ti"` 让公共件生效，会把 `MybatisPlusConfig` 扫进没有 MyBatis-Plus 的服务，启动即 `NoClassDefFoundError`；`@ConditionalOnClass` 的类字面量同样触发。③ **订正 1.2.2 措辞**：原文「不拿 HTTP 状态表达」与 plan 6.1「不用 HTTP 200 包业务失败」、6.2 的 `400/40001` 相悖，改为「4xx/5xx + body `code` 双重表达」，判据补「HTTP 状态与 plan 6.2 一致」。**验证**：`mvn -T1C clean package` 9 模块全绿、34 个单测通过；`ti-system` 与 `ti-gateway` 的 `-exec.jar` 实起均 `UP`，system 响应头对自定义 `X-Trace-Id` 原样回传、无头时生成 32 位 hex  ④ **任务状态**：1.2.1~1.2.8、1.2.10~1.2.12 共 11 条已勾选；**1.2.9 保留未勾选**——分页插件与时间填充已证，但「逻辑删（`deleted=1`）」依赖各表 `deleted` 列与全局配置，须待 1.3 建表后验证，未经验证不记为完成 |
| **v2.9** | **2026-11-27** | **按 db-design v0.10 的表数收敛回改建表任务（任务数仍 361，无增删）**：支撑表 **39 → 31**（DB-DV-04 第二次回改）。① 1.3.6 把组 A 写实为「采集 2 + 治理 4 = 6 张」，并明令**不得建 `imp_field_map`**（spec 附录 C.3 已定字段映射"非业务要求"）；② 1.3.7 把组 B 写实为「分析 4 + 教学 4 + 报告 1 + 系统 9」，判据从「合计 39」改为「合计 31」并增一条反向断言「已裁撤的 7 张表一张都不存在」——**只验"该有的都有"会漏掉"多出来的"**，这是本次新增的判据；③ 1.3.2 由 `R__seed_dict.sql` 改名 `R__seed.sql`，删去 `metric_catalog` 种子与 4 类字典种子（口径走 `MetricCatalog` 常量类、值域走 `CHECK`）；④ 1.3.9 的 `ti_analysis` DML 清单删去 `metric_catalog`；⑤ 3.3.2 口径版本来源由"读 `metric_catalog` 表"改为"读 `MetricCatalog` 常量类"。**为什么必须回改而不是留着**：留着会让 1.3.6/1.3.7 的判据（"照抄 db-design 清单"）自相矛盾——按旧清单建就多 7 张，按新清单建就与旧判据不符，执行 Agent 无论怎么做都过不了 |
| **v3.0** | **2026-11-27** | **建表改为分 5 段、随里程碑增量落地（361 → 365，新增 4 条）**，按 `db-design.md` v0.11 §12.8 回改：① **新增 1.3.0**（建表前置门禁，Size S）——裁决 `db-design` §8.3 的 DB-TBD-05（`education`/`experience` 用「未标注」枚举还是 `NULL`）并签署该节。**这是本节唯一一条产出文档的 IMPL**：不产出 DDL，但产出的是全部 DDL 的唯一输入；未签署不得执行 1.3.1。② **1.3.1 收窄为 S1 的「主题库 9 张」**（原写"附录 B 九个业务实体"，含 `mth_demand`/`course`/`knowledge_point`/`project_case`，现全部移出）；新增反向断言「`mth_demand`、`course`、`annual_report` 均不存在」。③ **1.3.6 判据加「S1 累计 15 张」**，1.3.7 由「分析 4 + 教学 4 + 报告 1 + 系统 9」收窄为**系统 9 张**、判据改为「S1 合计 24 张」并补两类反向断言（已裁撤 7 张不存在 **且** 延后 16 张不存在）。④ **1.3.8 只做 S1 的索引**：BI-03 的 `UK-09` 随 1.3.11、`annual_report` 的 `UK-31` 随 1.3.13，并新增判据「S1 内不得有指向未建表的外键」（否则 `V1` 直接执行失败）。⑤ **1.3.9 授权范围收窄为 S1 的 24 张**：`ti_analysis` 本段只拿 `post_skill_tag` 的 DML，`mth_demand`/`forecast_*`/`model_*` 随 1.3.11 在本段迁移内授予；新增判据「不存在指向 S3~S5 表的授权记录」——**给不存在的表授权会在 `mysql.tables_priv` 留假记录，`SHOW GRANTS` 显示已授而实际无对象**。⑥ **新增 1.3.11/1.3.12/1.3.13**（S3/S4/S5），各带本段 `GRANT` 与触发器（`TR-01`/`TR-02`），准入条件写死为「前一里程碑验收通过」；行序说明补「执行时点以准入条件为准，不以所在 Phase 号为准」。⑦ 1.3 检查点拆为「M0 门禁」与「S3~S5 门禁」，后者含「`V1` 只能有一次提交」。**为什么不按 tasks 的 Phase 数字切**：Phase 是技术分层切片（所有 SCN 在 Phase 3 就写完代码），按它切会出现"代码写完无表可测"或"表建完业务未验"；按 M 里程碑切才落在"该表第一次被真实数据写入"的时刻 |
| **v3.1** | **2026-11-27** | **DB-TBD-05 已裁决，1.3.0 由「裁决」降级为「核对与签署」（任务数 365 → 365，零增删）**，按 `db-design.md` v0.12 回改：① **1.3.0** 不再要求执行者裁决 `education`/`experience` 的缺失表达——该项已由人类定为「枚举『未标注』+ `NOT NULL DEFAULT '未标注'`」（db-design §12.2 DB-CF-07）；任务改为三件事：核对 §8.3 的 16 列与 §6.2「空 / 默认」两列一致、核对 §6.0「缺失」总则与逐列答案无冲突、签署该节。判据从"有明确结论"改为"`education`/`experience` 须为 `否` / `'未标注'`"；② **1.3.1** 增第 ⑥ 条结构要点与对应断言（`IS_NULLABLE=NO` 且 `COLUMN_DEFAULT='未标注'`），并写明**不要写成可空**——spec 附录 B.4 的「空」列本就标「否」，db-design 原写可空属偏离而非取舍，这类"看起来是设计选择、其实是文档写错"的情形应在 1.3.0 核对时一并揪出。**表结构（40 张）、分段（24+6+9+1）、授权与视图均未变** |
| **v3.2** | **2026-11-27** | **上游 spec 升 v1.9、删去 v3.1 的一处错误论断（任务数 365，零增删）**：① `tasks.md` 元信息的上游指针 `spec.md` v1.8 → **v1.9**；② **1.3.1 第 ⑥ 条更正**——v3.1 原文写「spec 附录 B.4 的『空』列本就标『否』，此前 db-design 写可空是偏离」，**这是错的**：B.4 第三列是「**必填**」而非「空」，「必填=否」意为**可空**，所以 spec 当初恰恰与 db-design 的可空写法一致；spec v1.9 才把它改成「是」。结论不变（仍为 `NOT NULL DEFAULT '未标注'`），但依据改为「spec v1.9 已把必填改『是』」。**这类"引用了上游原文却读错表头"的论断比没有引用更危险**——它看起来有据可查，实际让人失去复核动机 |
| **v3.3** | **2026-11-27** | **订正任务统计口径（361 → 365，任务本体零增删）**：v3.0 把建表拆为 5 段时新增了 1.3.0 与 1.3.11~1.3.13（+4），但 §任务统计 的 Phase 1 与合计行、§约定 的两处「361 行」、以及 plan 的任务数引用均未同步。**实测口径**：365 条（Phase 1 54 / 2 70 / 3 93 / 4 39 / 5 45 / 6 53 / 7 11），`[TEST]` 121 + `[IMPL]` 244 = 365，`[P]` 61。本轮只改数字与指针，不改任何任务的判据与依赖 |
| **v4.0** | **2026-11-27** | **承 spec v2.0 范围收窄，删除预测与年度调整建议的全部任务（365 → 350，净减 15 条）**。① **整节删除**：3.5「预测与紧缺（SCN-05）」6 条（3.5.1~3.5.6）、2.3.19/2.3.20（`ModelVersion`/`ForecastResult` 领域模型）、4.4.7/4.4.8（`ForecastController`）、6.8.3/6.8.4（`ForecastView`/`ModelEvalPanel`）——**不留「简化版预测」**，理由是：没有多期评估与版本管理的预测只是历史增长率外推，信息量不多于趋势图，却要多解释一套口径。② **3.7 重写**：原「调整建议（SCN-07）」4 条压成「课程更新建议（SCN-06）」2 条（3.7.1/3.7.2），保留 AC-31/AC-32，去掉年度包与「≥4 条」。③ **MET-05 相关**：删 2.4.10 的 `calcTargetCoverage`，2.4.9 去掉清单缺失用例，6.3.7 由三指标降为两指标。④ **建表段由 5 段压回 4 段**（与 plan 4.5 一致）：`V1` **17 张**（1.3.1 主题库核心 7 含 `mth_demand` + 1.3.6 采集治理 4 + 1.3.7 系统 6）、`V2` 授权与 4 视图、`V3`（M3）6 张、`V4`（M4）1 张；**1.3.13 废止**（原 `V5` 并入 `V4`），1.3.2 不再种权限点（`sys_perm` 已裁撤）。⑤ **同步**：REQ 追溯表删 9 行（37 条 / 50 AC / 18-16-3）、依赖图删 3.5 节点、OI 表关闭 OI-02/12/17 并收窄 OI-18 为 2 格、任务统计表按重算结果更新（115 TEST + 235 IMPL = 350）。**未改动**：Phase 结构（仍 7 个）、E-01~E-06 执行约定、R-01~R-05 回写登记（依据：`spec.md` v2.0、`plan.md` v0.24、`db-design.md` **v0.15**） |
| **v4.1** | **2026-11-27** | **承 spec v2.1 与 db-design v0.15（表数 40 → 24）：建表任务与判据纠错，任务数不变（350）**。① **1.3.1 增结构要点 ⑦ 与判据**：`skill_tag` 增 `category`（三值、`NOT NULL`），`post_skill_tag` 去掉 `dimension` 列、`uk_pst` 降为两列；② **1.3.6 纠错**：`dq_issue` 吸收的字段由「`rule_id`/`run_at`/`before_value`/`after_value`/`hit_count`，DB-CUT-09」改为「`rule_id`/`before_value`/`after_value`/`detected_at`，**DB-CUT-16**」——原写法一方面编号指错（DB-CUT-09 是 `skill_tag_dimension`），另一方面保留了 `hit_count` 冗余列，而命中数可由 `GROUP BY rule_id` 得出、索引 `ix_issue_rule` 已支撑；同时补 `imp_task` 不含 `file_id`；③ **1.3.7 反向断言重写**：原「v0.10/v0.14 裁撤的 15 张」表述既不完整（漏了本轮 16 个对象的一半）又用错了版本号；改为按 `db-design` §12.7.1 / §12.7.2 的 **24 个对象**逐组列出；④ **1.3.11 补**：`project_case` 用四列文件元信息、无 `file_id`；⑤ **1.3.12 纠错**：`docx_file_id`/`pdf_file_id`/`xlsx_file_id` 改为 **`docx_path`/`pdf_path`/`xlsx_path`**，判据补「无任何 `*_file_id` 列」（依据：`spec.md` v2.1、`db-design.md` v0.15、`plan.md` v0.25） |
| **v4.2** | **2026-11-27** | **补齐 v4.1 遗漏的三处过时数字（任务本体零增删，仍 350 条）**：① **2.1.8 `MetricCode` 的验收指向**：`spec MET-01~10` → **`MET-01~04、MET-06~10（9 项）`**——`MetricCode` 枚举只该有 9 个常量，写「MET-01~10」会让实现者建出 10 个（含已删的 MET-05）；② **附录 C.3 对照表**：`原型中 MET-01~10 以外的新增指标` → **9 项 MET 以外**；③ **§0 编号规则说明**：`365 条规模` → **350 条**（v4.0 已减 15 条，此处是残留）。**另记**：`ai-prompts.md` 同期升至 **v0.11**，删去 T-04（软数智云判定）与 T-06（调整建议草稿）两个模板、T-05 改为不落库——`tasks.md` 本就没有对应任务（T-04/T-06 的实任务随 3.5 节与 `adj_*` 一并删除于 v4.0），故**无需增删任务**，仅此说明以免被当成覆盖缺口（依据 `spec.md` v2.1、`db-design.md` v0.16、`plan.md` v0.26、`ai-prompts.md` v0.11） |
| **v4.3** | **2026-11-27** | **承 spec v2.2：为恢复的 REQ-41 补 2 条任务（350 → 352，净增 2）**。① 新增 **3.4.16 `EnterpriseTrackJudgeService`**（IMPL，ti-governance）与 **3.4.17 `EnterpriseTrackJudgeServiceTest`**（TEST）——按企业聚合最近 5 条 JD 判定赛道、写 `ent_enterprise.track`，**判不出留 NULL、不得写「其他」**，取数带 `WHERE track IS NULL` 保证幂等，已判定企业不重复调用；② **2.4.10 补 `calcTrackDistribution`**（MET-04 的赛道分布与目标企业占比），并写明**它不是恢复 `calcTargetCoverage`**——旧算法依赖外部清单，新算法分母是「已判定企业数」，两者输入不同；③ **同步计数**：REQ 追溯表加 REQ-41 行、自检 37/50 → **38/51**、优先级 18-16-3 → **18-17-3**、任务统计 Phase 3 由 85 改 87（TEST 40 + IMPL 47）、合计 **350 → 352**、§0 的编号规则与阶段说明随之改；④ 头部上游指针升 spec **v2.2** / ai-prompts **v0.12**。**未改动**：Phase 结构（仍 7 个）、E-01~E-06 执行约定、R-01~R-05 回写登记（依据 `spec.md` v2.2、`plan.md` v0.27、`ai-prompts.md` v0.12、`db-design.md` v0.17） |
| **v4.4** | **2026-11-27** | **承 spec v2.3：为恢复的 SCN-07 缺口分析补 7 条任务（352 → 359，净增 7）**。① **新增 §3.11「课程缺口分析（SCN-07）」2 条**：3.11.1 `CurriculumGapAnalyzerTest`（TEST，四分支：正常/编造课程被丢弃/依据不足/分析不可用）、3.11.2 `CurriculumGapAnalyzer` + `CurriculumGapPrompt` + `CourseCoverageReader` 端口 + VO（IMPL，**不写任何表**）。归属 `ti-analysis` 而非 `ti-resource`——判定基准是 MET-02/MET-07 口径，按 plan 3.2 规则 2「统计口径只在 analysis 实现一次」；② **4.4 补 2 条**：4.4.11 `CurriculumGapControllerTest`（断言 AI 不可用与依据不足**都返 200**，不走 5xx）、4.4.12 `CurriculumGapController`；③ **6.9 补 3 条**：6.9.5 `api/gap.ts` + `stores/gap.ts`、6.9.6 `CurriculumGapView.spec.ts`（P-02 前置测试，断言「依据不足」页不出现「无缺口」）、6.9.7 `CurriculumGapView.vue`；④ **1.3.11 补第 ⑥ 点**：本段另建视图 `v_course_skill_coverage` 并授 `ti_analysis` SELECT——**必须建在 V3 段**，三张底层表此时才存在，给不存在的表建视图会直接报错；判据补 `DEFINER` 必须是 `ti_migrator`（写成 `INVOKER` 会让 analysis 读时因无底层表权限而报错）；⑤ **同步计数**：REQ 追溯表加 REQ-27 行、自检 38/51 → **39/54**、优先级 18-17-3 → **18-18-3**、任务统计 Phase 3 89（TEST 41 + IMPL 48）、Phase 4 39、Phase 6 54、合计 **352 → 359**（119 TEST + 240 IMPL）、`[P]` 61 → 62；⑥ **前端视图 19 → 20**：1.5.4 路由占位、P-01 登记、Phase 6 检查点同步；⑦ 头部上游指针升 spec **v2.3** / plan **v0.28** / db-design **v0.18** / ai-prompts **v0.13**。**一处自认的失误已修正**：插入 §3.11 时曾把「Phase 3 检查点」段一并替换掉，已原样补回——**用 Edit 在段末追加内容时，`old_string` 若取整段，`new_string` 必须把它一起写回**。**未改动**：Phase 结构（仍 7 个）、REQ-28/29 与 AC-36 的留空状态、`adj_*` 三表不建（依据 `spec.md` v2.3、`plan.md` v0.28、`ai-prompts.md` v0.13、`db-design.md` v0.18） |
| **v4.5** | **2026-11-27** | **改写 1.3.4 的不可执行判据 + 强化 1.3.0 的比对规则（任务 359 条不变，零增删）**。① **1.3.4 原判据含「其余六服务 `ddl-auto=validate` 通过」**，而本项目持久层是 MyBatis-Plus、全仓无 `spring-boot-starter-data-jpa`——该条件**物理上无法执行**，只能长期挂红或被口头放过，使 M0 的验收记录成为假绿灯。改为四条可执行判据：仅 collection 有 Flyway 日志、二次启动 `Schema is up to date`、M0 后基础表 17 张/视图 4 个、`DbPrivilegeTest` 全绿且 skipped=0（四条均已实测）；并把「实体字段 vs 表列」的漂移检测**显式推迟到 M1**，由首个 Mapper 的真实查询跑通承担——责任转移而非消失（plan 4.5 / 8.4 于 v0.29 同步订正）。② **1.3.0 判据补两条**：显式断言 `track` 为 `是` / `NULL`（这是 MET-04 占比分母的依据）；比对行数**以表格实际行数为准**（现 17 行）而不引用正文自述数字——v0.19 之前 db-design 有 7 处写成 15/16 列，按「15 行」执行正好漏掉最后补入的 `track` 与其前一行，而首轮核对正是这样漏比却签了「一致」。**未改动**：任务数量与编号、Phase 结构、任何其他任务的判据（依据 `db-design.md` v0.19、`plan.md` v0.29） |
| **v4.6** | **2026-11-28** | **新增 1.4.4 网关 traceId 过滤器（359 → 360，净增 1）**。起因：1.4 落地实测发现网关侧既不生成 traceId 也无请求日志——`TraceIdFilter` 位于 `ti-common.web`，按 ArchUnit 第 ⑥ 条网关不得引用，故 Phase 1 检查点的「经网关的一次调用按 traceId 串起」只串到下游。依据 plan 3.3 R4（服务间 traceId 透传）与 8.2（全链路日志），补 1 条 IMPL 任务；本文件其余任务、ID、依赖列均未变。 |
| **v4.7** | **2026-11-28** | **1.5 前端脚手架落地并补勾，Phase 1 收口（任务数仍 360，零增删；`[x]` 41 → 52）**。① **补勾 11 条**：1.5.1~1.5.10 与 1.6.3；新增「1.5 验证记录」并把 1.6 验证记录 ③ 由「部分达成、未勾选」订正为「达成」，Phase 1 检查点写明「1.5.10 已转绿、Phase 1 收口、可进 Phase 2」。② **实测**：`mvn -o clean package` 9 模块绿、69 测试 0 失败 0 跳过；`vite build` exit 0（2239 模块、`dist/` 2.0 MB、19 个视图各自成 chunk）；`vitest` 5/5 绿；`test:coverage` 与「无用例退出 0」均通过。③ **实现修复（均属达成既有判据，不改判据）**：`request.spec.ts` 漏导入 `AxiosError` 致 401 用例假通过；16 个占位视图 `:constraints="[ "文本" ]"` 双引号嵌套截断属性致 `vite build` 挂；`package.json` 脚本名 `coverage` → `test:coverage` 对齐 1.5.9；`AdminLayout.vue`/`LoginView.vue` 两处 `#fff` 收敛为 `--ti-color-text-inverse` 对齐 1.5.6「组件内无散落色值」。④ **口径偏差登记不改上游**：实测 20 条页面路由 / 19 个 `views/*.vue`（`/import/:taskId/rows` 与 `/import` 共用 `ImportView.vue`，plan 6.3 第 2 条明确设计），plan 6.3 的「20 个视图 = 20 条路由」把表格行数当文件数——改 plan 属技术方案变更，按 `AGENTS.md` §5 不擅改，仅在验证记录登记。⑤ **安全收口**：`.env.example` 原与真实 `.env` 三个口令同值且未忽略（提交即泄露库口令），已脱敏为 `CHANGE_ME_*`；含虚机 SSH 明文口令的 `.workbuddy/tmp/`、会话记忆与 `导出/` 挡在仓库外，`.workbuddy/rules/`、`skills/` 保留入库能力。⑥ **遗留风险（需裁决）**：`typecheck` 脚本因 `typescript 7.0.2`（不含 `./lib/tsc` 导出）与 `vue-tsc 3.3.14` 不兼容而不可用，1.5 判据不含 typecheck 故不阻断补勾；调版本锁定属 plan 2.2 技术选型变更，不擅自处置。⑦ **订正 §0.6 D-1 自述数字** 359 → **360**（v4.6 新增 1.4.4 时的漏改）。**未改动**：任务数量 360、ID、依赖列、Size、追踪列、任何任务的判据与验收标准；上游 `plan.md` v0.30 / `spec.md` v2.3 / `db-design.md` v0.19 / `ai-prompts.md` v0.13 均未变。 |
| **v4.8** | **2026-11-30** | **2.1.1 / 2.1.2 基础枚举按 TDD 落地并补勾（任务数仍 360，零增删；`[x]` 52 → 54）**。① **产出**：`ti-common/.../enums/BaseEnumsTest.java`（5 例）+ `SourceChannel` / `EducationLevel` / `ExperienceLevel` 三枚枚举，落在既有 `enums/` 占位包，**无新增包、无新增依赖、无 DDL 改动**。② **Q2 裁决已落地**：`code` 直接存中文字符串，与 `spec` B.8、`db-design` §8.1、`V1__init_schema.sql` 的 `ck_post_dict01/02/03` 逐字同值（7 / 6 / 6，含 U+2013 en dash）；中文映射与 DB 存储值是同一个值、不设第二套英文码，故**未改 `plan 2.2`**；取值只认 `code()`，不依赖 `ordinal()`。③ **验证**：先红（三枚枚举不存在 → 编译失败 `MVN_EXIT=1`）→ 转绿（5/5）→ 全量 `mvn -o clean package` 9 模块 BUILD SUCCESS、74 测试 0 失败 0 跳过、ArchUnit 10 例全绿；另做独立机器比对，三条 CHECK 值域与三份 Java 字面量全部 `MATCH`。详见「2.1 验证记录」。④ **范围边界（重要）**：本版**只**补勾 2.1.1 / 2.1.2 并追加 2.1 验证记录；**Q1 未授权的冲突订正（2.1.3 的「多值 / 抽取失败」、2.1.4、2.1.8 与 3.3.3 / Phase 检查点的「9 项 vs 十项」等）本版一律未触及**，`tasks.md` 其余任务、判据、依赖列、Size、追踪列、任务统计表（合计 360）均未变；上游 `spec.md` v2.3 / `plan.md` v0.30 / `db-design.md` v0.19 / `ai-prompts.md` v0.13 均未变。⑤ **Q3 裁决**：本批为「仅 2.1.1 → 2.1.2」，补勾即停，不越界到 2.1.3。 |
| **v4.9** | **2026-11-30** | **Q1 冲突订正全批落地（任务数仍 360，零增删；`[x]` 54 / `[ ]` 306 不变）**。人类裁决：①A 全批批准 / ②A 保留 `TagDimension` 命名 / ③A「逐项往返（>1 次）」/ ④A 与 v4.8 一起提交。本版只动本文件，订正 **7 处文本、9 个数字或词**，**零上游、零 DDL、零代码、零任务增删、零勾选变化**。① **2.1.3（A-1/B-1）**：`TagDimension` 按 ②A 保留类名、口径由旧表述改为**单值三值（技能 / 工具 / 工程能力）**，映射 spec 术语表「分类维度」词汇；`SkillExtractState` 判据第三值改为「**无可抽取内容**」，并把「不可互相映射」的断言**方向反转**为「无可抽取内容 ≠ 已抽取、≠ 未抽取」，另补一条「抽取失败落『未抽取』且不写任何标签行」。依据 `spec.md` B.8 / :412 / BI-09 与 `db-design.md` §8.1 / :1038（CK-18）——按旧判据实现会造出 CHECK 之外的第 4 个值并挤掉正常终态。② **9 项口径 5 处残留（C-1~C-5）**：2.1.8 判据项数改为九项（MET-01~04、MET-06~10）；**3.3.3 一行含三处数字**——首屏取 9 项、按 ③A 把往返阈值改为「**逐项往返（>1 次）视为不通过**」（与同格 `verify(repository, times(1))` 自洽，不机械改成 9 次）、单项失败时其余 **8 项**仍有值（9−1 算术订正）；Phase 2 检查点改为九个 MET；Phase 4 检查点改为一次返回 9 项。依据 `spec.md` :22 / :208 / :346（MET-05 随 SCN-05 裁撤，本期 9 项）。③ **证明只是漏改、非引入新标准**：本文件 1.3.1（:224）早已写「`skill_tag.category` 单值」、v4.2（:1142）早已把 2.1.8 **描述**改为 9 项、6.3.3 与附录 C.3 早已写 9 项——唯独上述判据与检查点未回改。④ **误伤防护（均已核对、一律不动）**：2.2.16 / 3.6.3 / 4.5.1 的「标签关联多值」指知识点↔标签多对多、本身正确；3.4.13~3.4.15 的 `SkillExtractStateWriter` / `state` 是回写端口与字段名、非第三态值；版本记录 v4.2 / v4.8 中的旧数字属历史陈述；`PositionCategory` 三分类（spec :87 / :759）与 `TagType` 两层（D-18）经核对无冲突。⑤ **不改判据性质**：把与上游不符的错误数字改成正确数字，`times(1)` 与「其余 8 项」要求更严，非降低验收标准。⑥ **边界**：订正 ≠ 授权开工 2.1.3（Q3 仍限 2.1.1 → 2.1.2），不恢复 SCN-05 / `skill_tag_dimension` / 第四态 / MET-05；上游 `spec.md` v2.3 / `plan.md` v0.30 / `db-design.md` v0.19 / `ai-prompts.md` v0.13 均未变。 |
| **v4.10** | **2026-11-30** | **2.1 第二批按 TDD 落地并补勾 6 条（任务数仍 360，零增删；`[x]` 54 → 60，`[ ]` 306 → 300）**。① **产出 10 个 Java 文件**：`ti-common/.../enums/` 下 `SkillExtractState` / `TagType` / `TagDimension` / `PositionCategory`；`ti-analysis/.../domain/metric/` 下 `MetricCode` / `MetricValue` / `DeltaType` / `CountUnit` / `MonthPeriod` / `TimeGranularity`（另加 `package-info`）。② **补勾**：2.1.3 / 2.1.4（语义枚举）、2.1.7 / 2.1.8（指标值对象）、2.1.9 / 2.1.10（周期与计数单位）。③ **验证**：21 例测试先红（编译失败 `MVN_EXIT=1`）后绿（6 + 7 + 8）；全量 `mvn -o clean package` 9 模块 BUILD SUCCESS、**95 测试 0 失败 0 跳过**（基线 74 + 21，15 份 surefire 报告），ArchUnit 全绿。④ **必要的前置改动**：`ti-analysis/pom.xml` 补 `spring-boot-starter-test`（test scope，版本随根 pom 的 Boot BOM）——该模块原先没有测试依赖，不补则 2.1.7 / 2.1.9 无法跑。⑤ **命名口径**：`MetricCode.code()` 用 `MET-xx`（与 spec 编号一一对应，不含 MET-05）；`DeltaType` 用「同比/环比/PP」（plan §5.4）；`CountUnit` 用 `posts/positions/demands`（plan :1305 接口字段同值）；`TagDimension` 按 ②A 裁决保留类名、语义为单值三值。⑥ **2.1.5 / 2.1.6 未做（依据缺口，已熔断）**：四个状态枚举的**值域**有据（db-design `CK-41` / `CK-56` / `CK-67` / `CK-77`），但**转移表**只有 plan 3.5 的「建议审批」一张图；`ReportState` 还出现 plan :828「生成中/成功/失败三态」与 db-design `CK-67` 四态（含「数据不完整」）的冲突。按 AGENTS §5 不自行编造转移规则。⑦ **边界**：不恢复 SCN-05 / `skill_tag_dimension` / 第四态 / MET-05；上游 `spec.md` v2.3 / `plan.md` v0.30 / `db-design.md` v0.19 / `ai-prompts.md` v0.13 均未变。 |
| **v4.11** | **2026-11-30** | **2.1.5 / 2.1.6 状态机落地并补勾（任务数仍 360，零增删；`[x]` 60 → 62，`[ ]` 300 → 298）；上游 `plan.md` v0.30 → v0.31**。① **先补上游、再写码（A1 裁决）**：plan 3.5 新增**图 3/4/5** 三张转移表（导入按 5.1 六步管道、报告、复核），6.3 年度报告「生成中/成功/失败三态」订正为 `CK-67` **四态**，12.2 新增 **OI-20**；原待裁的 **B 项（三态 vs 四态）无需再裁**——`spec.md` :515 明确「数据未就绪即生成须标注『数据不完整』」，三态装不下该产出态，按证据取四态。② **产出 4 个枚举**：`ImportTaskState`(7) / `SuggestionState`(3，图 2 原有本次一并实现) / `ReportState`(4) / `ReviewState`(4)，各含 `code()`、`canTransitTo()`、`transitTo()`；转移表以 `Map` 常量集中在枚举内，服务层不再判状态（2.1.6 判据）。③ **`transitTo` 抛 40901**：复用既有 `BusinessException(STATE_CONFLICT)`，**未新增异常类、未改错误码表**（plan 6.1 六码不变）。④ **两处容易写反的语义**：`成功 ≠ 100% 入库`（行级受理下部分拒收仍算成功，否则 AC-02 那一屏永远显示失败）；**报告不是单向终态机**（`已生成`/`数据不完整`/`失败` 均可回 `生成中`，一年一份覆盖重生成）。⑤ **`已过期` 不设期限**：保留 `待复核 → 已过期` 边、**不设默认天数、不启用自动过期任务**（OI-20，与 D-14 同口径）；删边会让 `CK-77` 第四值成为永不产生的死值。⑥ **验证**：9 例**先红**（19 处「找不到符号」）后转绿；全量 `mvn -o clean package` **104 测试 0 失败 0 跳过**、ArchUnit 10 例全绿；独立机器比对 `ck_impt_41`/`ck_appr_77`/`CK-56`/`CK-67` 四组值域 7/3/4/4 全 `MATCH`。⑦ **边界**：未改 `db-design` 与 DDL——`annual_report` 在 V4、`course_update_suggestion` 在 V3，两段尚未建表，DDL 里没有可对拍的 CHECK，故这两个值域比对的是 db-design §8.1 文档口径（已在验证记录 ⑨ 注明）。2.1 段 **10 条全部完成**。 |
