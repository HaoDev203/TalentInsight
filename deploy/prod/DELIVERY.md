# 交付清单（DELIVERY）

> 对应：tasks 7.2.3、spec 第 14 章。
>
> **判据**：39 条 REQ 逐条能追到具体文件或运行输出；不支持「已完成」这类结论。
>
> 所以这份清单里没有「已完成」三个字，只有**证据等级**。等级 C 的条目就是交付缺口，
> 它们不会被措辞掩盖——验收时打开对应页面即可复现。

---

## 0. 证据等级定义

| 等级 | 含义 | 判定方式 |
| --- | --- | --- |
| **A** | 有真实运行输出 + 自动化测试 | 能拿出 HTTP 响应或库内数据，且对应测试类存在 |
| **B** | 有自动化测试，无端到端运行证据 | 单测/集成测通过，但没有「页面 → 接口 → 库」的完整记录 |
| **C** | 接口或数据源缺失，功能不可用 | 前端调用点存在但后端无端点，或服务层有实现但取数通道的方法体是 `throw` |

**本清单的 A 级全部来自 2026-12-01 的运行验收记录（tasks 5.1 落地记录）。**
12-02 复核时已把挂起的开发虚机拉起，但**只起了 `ti-system` 与 `ti-analysis` 两个服务**，
Docker 与 prod 编排仍未部署，因此 A 级条目没有复验，**A 级不等于「今天验过」**。

12-02 新增的运行证据全部是**否定性的**（500 / 404 / 400），它们不提升任何条目的等级，
只是把原本判高了的两条（REQ-10、REQ-11）降为 C，并补上一条整条漏登的（REQ-17）。
见 §2 末尾的更正说明。
这也是本轮复核最值得记的一点：**跑起来之后得到的第一个结论是「有三条不该是 B」**。

---

## 1. 39 条 REQ

### SCN-01 产业数据采集与导入

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-01 数据接入 | `ImportTaskController`（POST `/collection/import-tasks`）、`IngestController`（POST `/collection/posts:ingest`，服务令牌） | `ImportView` | `ImportFlowIT`、`ApiIngestServiceTest`、`ImportTemplateParserTest` | B |
| REQ-02 导入成败可判 | `ImportTaskController`（GET `/{id}/rows`）、`imp_row_result` | `ImportView`（逐行结果） | `ImportFlowIT`、`RowValidatorTest` | B |
| REQ-03 去重 | `job_post.url_hash` + UK-06/07、`JobPostMapper` | —（无独立页面，入口在导入） | `DuplicateJudgeTest` | B |
| REQ-04 手工补录 | `PostController`（POST `/collection/posts`）、`ManualEntryService` | `ImportView`（`ManualEntryDialog`） | `ManualEntryServiceTest`、`PostControllerTest` | B |

### SCN-02 数据质量治理与溯源

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-05 岗位归一 | `NormalizeController`（pending / `{id}/normalize`）、`NormalizeMatcher` | `NormalizeView` | `NormalizeServiceTest`、`NormalizeMatcherTest` | B |
| REQ-06 三类检测 | `CleaningRuleController`（`{id}/execute`）、`QualityDetectService`、`dq_rule` 5 行基线 | `GovernanceView` | `QualityDetectServiceTest`、`CleaningRuleServiceTest` | B |
| REQ-07 清洗规则 | 同上 + `ConditionExpr` | `GovernanceView`（`CleaningRulePanel`） | `CleaningRuleTest`、`ConditionExprTest` | B |
| REQ-08 质量评分 | `QualityScoreService`、`QualityScorer`（**服务层有**），**无 HTTP 端点** | `GovernanceView` 调 `/governance/score` → **404** | `QualityScoreServiceTest`、`QualityScorerTest` | **C** |
| REQ-09 台账与溯源 | `QualityController`（`dq-issues`、`{id}/handle`、`posts/{id}/trace`） | `GovernanceView`（`TraceDrawer`） | `DqTraceServiceTest`、`QualityControllerTest` | B |

### SCN-03 多维查询与看板

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-10 五维组合查询 | `QueryController`（`query/summary`）、`AnalysisFilters`；`DimensionQueryService:80` **无条件调 `loadPositionDetails`** | `AnalysisView` | `DimensionQueryServiceTest`、`QueryControllerTest`（单测用 Fake 端口，绕过了真实实现） | **C**（实测 500，见下） |
| REQ-11 省市下钻 | `QueryController`（`query/regions/drilldown`）；`RegionDrilldownService:78` **无条件调 `countByCity`** | `AnalysisView`（`RegionDrilldown`） | `RegionDrilldownServiceTest`（同上，Fake 端口） | **C**（实测 500，见下） |
| REQ-12 汇总（含薪资/学历/经验分布） | `loadDistribution` **抛 `UnsupportedOperationException`**（视图无这些列） | `AnalysisView` | `DistributionSummaryServiceTest`（算得对，取不到数） | **C** |
| REQ-13 趋势与同口径 | `TrendController`（`trends`）、`MetricBatchService` 单一口径 | `AnalysisView` | `TrendSeriesServiceTest`、`MetricConsistencyIT` | B |
| REQ-37 MET-01 岗位数 | `MetricQueryRepositoryImpl.countPositions` | `DashboardView` | `MetricCalculatorCountTest`、12-01 运行记录（`metrics/batch` 有真实值） | **A** |
| REQ-38 MET-02 技能标签数 | `countSkillTags` + `countUnmappedTags` | `DashboardView`（`SkillTagChart`） | `MetricBatchServiceTest` | **A** |
| REQ-39 MET-03 AI 占比 | `countAiRatios`（含三态：已判定/未判定） | `DashboardView`（`AiRatioCard`） | `MetricCalculatorRatioTest` | **A** |
| REQ-40 MET-04 企业数 | `countEnterprises` **抛异常**（`ent_enterprise` 未授 analysis） | `DashboardView`（`EnterpriseTrendChart`） | `MetricCalculatorTrackTest`（计算层绿，取数层缺） | **C** |
| REQ-41 企业赛道判定 | `EnterpriseTrackJudgeService`（判定有），`countTracks` **抛异常** | `DashboardView` | `EnterpriseTrackJudgeServiceTest` | **C** |
| REQ-42 MET-06 产业趋势 | `countIndustryMonth` **抛异常**（标题视图无月份） | `DashboardView`（`PositionCountChart`） | — | **C** |
| REQ-43 MET-07 技能热度 | `loadSkillMetrics` **抛异常**（无薪资列）+ 权重参数未确认 | `DashboardView`（`SkillHeatRank`） | `SkillHeatTest`（公式绿，取数缺） | **C** |
| REQ-44 MET-08 区域对比 | `countByCity` **抛异常** | `DashboardView`（`RegionCompareChart`） | — | **C** |
| REQ-45 MET-09 岗位明细 | `loadPositionDetails` **抛异常** | `DashboardView`（`PositionDetailTable`） | — | **C** |
| REQ-46 MET-10 数据质量 | `countDataQuality` **抛异常**（V5 已补授权，方法未接入） | `DashboardView`（`DataQualityCard`） | `MetricCalculatorQualityTest` | **C** |

> **SCN-03 有一条容易看错的分界：`metrics/batch` 会降级，`query/*` 会 500。**
> `MetricBatchService:104/132/135/137/150` 把每个取数包在 `load(...)` 里，异常被折成
> `value=null + reason`；而 `query/summary`、`query/regions/drilldown` 是直连调用，
> 异常一路冒到 `GlobalExceptionHandler` 变 `50000`。同一份空库上两者表现完全不同。
> 因此 **REQ-10/11 的失败不是「没数据」，是「方法体是 `throw`」**——验收时若看到 500，
> 不要当环境问题排查。实测记录见 `regression-report.md` §2.5.1。
>
> 另外：这两个 REQ 的单测全绿，是因为 `DimensionQueryServiceTest` 注入的是 Fake 端口。
> **单测绿 + 实现是 `throw`** 这个组合说明测试边界选错了层——它测了「服务层组装逻辑」，
> 却没有一条断言要求「真实实现必须可调用」。这不是 REQ-10/11 的专利（REQ-12/17/40~46 同因），
> 是本期测试设计的一个系统性弱点，已登记在 `tasks.md` Phase 7 验证记录。

### SCN-04 技能抽取与标签化

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-14 技能抽取 | `SkillExtractService`、`ExtractDispatchService`、`HttpLlmClient`；**全仓无 `ti.llm` 配置** → 每次调用降级 `unavailable` | `SkillAnalysisView` | `SkillExtractServiceTest`、`ExtractDispatchServiceTest`（均用 Fake 替身） | **C**（真实链路不产出） |
| REQ-15 映射建议 | `TagController`（`tags/unmapped`、`{id}/map`）、`TagMappingService` | `TagMappingView` | `TagMappingServiceTest`、`TagControllerTest` | B |
| REQ-16 人工校正 | 同上（单条确认） | `TagMappingView` | 同上 | B |
| REQ-17 热度/趋势/关联分析 | 三项拆开看：趋势 → `TrendController`（可用，但 `granularity` 必填）；关联 → `SkillController:85`（`/skills/{id}/cooccurrence`，**实现完整**，实测 `tagId=1` 返 40401 而非 500）；热度 → `MetricQueryService.skillHeat` **无任何控制器调用**，且 `loadSkillMetrics` 抛异常 | `SkillAnalysisView`（`SkillHeatRank`、`CooccurrencePanel`） | `SkillAnalysisServiceTest`、`SkillHeatTest`、`TrendSeriesServiceTest`、12-02 实测（共现 40401 / 趋势 40001 / 缺口 200） | **C**（热度榜不可出数，趋势与关联可用） |

### SCN-06 课程与项目资源

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-23 课程与知识点 | `CourseController`（GET/PUT）、`KnowledgePointController` | `CourseView` | `CourseServiceTest`、`KnowledgePointServiceTest` | B |
| REQ-24 项目案例 | `ProjectCaseController`（含 `{id}/download`） | `ProjectCaseView` | `ProjectCaseServiceTest`、`ReportExporterTest`（同 POI 栈） | B |
| REQ-25 提交更新建议 | `CourseUpdateSuggestionController`（POST） | `SuggestionView` | `CourseUpdateSuggestionServiceTest` | B |
| REQ-26 审批建议 | 同上（`{id}/review`），教师不可自批（CK-57） | `SuggestionView` | `CourseUpdateSuggestionControllerTest` | B |

### SCN-07 课程缺口

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-27 缺口分析 | `CurriculumGapController`（`analysis/curriculum-gap`）、`CurriculumGapAnalyzer` | `CurriculumGapView`（三态：正常/依据不足/不可用） | `CurriculumGapAnalyzerTest`、`CurriculumGapControllerTest` | B（依赖 MET-02 与课程标签映射，映射未确认时返回「依据不足」，属设计内） |

### SCN-08 年度报告

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-30 年度报告生成 | `ReportController`（POST `/report/generate`、GET `{year}`） | `ReportView` | `ReportGenerateServiceTest`、`ReportFlowIT`、12-01 运行记录（`status="数据不完整"`） | **A**（但内容是「不完整」） |
| REQ-31 三格式导出 | `DocxReportExporter` / `PdfReportExporter` / `XlsxReportExporter`（POI 真实生成） | `ReportView` | `ReportExporterTest` | B |
| REQ-32 报告归档 | **无端点**（前端调 `/report/{year}/archive`） | `ReportView` → **404** | — | **C** |

### SCN-09 角色权限与审计

| REQ | 交付物（代码） | 页面 | 证据 | 等级 |
| --- | --- | --- | --- | --- |
| REQ-33 权限模型 | 6 × `SecurityConfig`、`AuthContext`、`@PreAuthorize` | 全站 | `SecurityConfigTest` ×6、`PermissionMatrixIT` | B |
| REQ-34 三员分立 | `RoleCode`、`SeparationOfDutyValidator`、`DataScopeResolver` | `UserRoleView` | `SeparationOfDutyValidatorTest`、`DataScopeServiceTest` | B |
| REQ-35 双人复核 | `ReviewService`、`ReviewTask`、`ReviewRequiredInterceptor`（**服务层与拦截器有**），**无申请/审批端点** | `ApprovalView` 调 `/system/perm-requests` → **404** | `ReviewServiceTest`、`ReviewRequiredInterceptorTest`、`PermissionApprovalServiceTest` | **C**（无入口） |
| REQ-36 审计日志 | `AuditController`（`op-logs`、`export`）、`SysOpLogMapper`（仅 INSERT/SELECT） | `AuditLogView` | `AuditControllerTest`、`OpLogServiceTest` | B |

---

## 2. 汇总

| 等级 | 条数 | 占比 | 含义 |
| --- | --- | --- | --- |
| A | 4 | 10% | 有运行证据（REQ-37/38/39/30） |
| B | 20 | 51% | 代码与单测齐备，缺端到端证据 |
| C | 15 | 38% | **不可用**：缺端点或缺数据源，或取数方法体是 `throw` |

C 级 15 条：REQ-08、10、11、12、14、17、32、35、40、41、42、43、44、45、46。

> **这 15 条不是「没写代码」**：其中 11 条（REQ-10/11/12/17/40~46）的**计算逻辑有测试且通过**，
> 缺的是「授权视图给 analysis 的那几列」或「方法体还没写」；REQ-08/32/35 缺的是 Controller；
> REQ-14 缺的是 LLM 配置。三类缺口的修法完全不同，混成一句「未完成」会让后续排期失去信息。
>
> **与上一版清单的两处更正（12-02 复核）**：REQ-10、REQ-11 原判 B，实测均返回 500——
> 它们的单测注入 Fake 端口，绿的是组装逻辑，不是真实取数；REQ-17 上一版**整条漏登**
> （39 条只列了 38 条），本轮补入。P0 中因此有 **REQ-10 和 REQ-11 两条不可用**，
> 这是本次复核最重要的发现：P0 不是「18 条都活着」。

## 3. 交付前必须处理的六项（P0）

| # | 项 | 现象 | 影响 | 修法 | 属代码变更？ |
| --- | --- | --- | --- | --- | --- |
| 1 | **初始口令无法修改** | `R__seed.sql` 的 6 个账号口令写在注释里（admin123 等）；`AuthController` 只有 login/me | 生产环境口令公开可猜，三员分立形同虚设 | 补 `PUT /system/auth/password`；在此之前只能 SQL 改（见 DEPLOY.md） | 是 |
| 2 | **授权申请/审批无入口** | `ApprovalView` 调 `/system/perm-requests`，后端无 Controller | REQ-35 双人复核无法在界面上走通 | 补 `ApprovalController`（服务层已就绪） | 是 |
| 3 | **质量评分无入口** | 前端 `/governance/score` 无后端端点 | REQ-08（P0）在界面上不可用 | 补 `POST /governance/score`（`QualityScoreService` 已就绪） | 是 |
| 4 | **9 个取数方法体是 `throw`** | `MetricQueryRepositoryImpl` 9 个方法抛 `UnsupportedOperationException`，仅 4 个有实现 | REQ-40~46（7 条）返回「不可计算」；**REQ-10/11 直接 500**；REQ-17 热度榜无入口 | 二选一：补授权视图 / 改走内部接口（需裁决）。**另需把 `skillHeat` / `positionRanking` 挂上控制器**——否则 `batch` 的 `reason` 指向两个 404 路由（§4 第 5、6 行） | 是 + 需 DDL |
| 5 | **技能抽取全降级** | 无 `ti.llm.base-url` 配置 → 每次 `unavailable` | REQ-14 真实链路不产出，标题永远「未抽取」 | 配 LLM 端点密钥；或明确本期不启用并写入验收豁免 | 否（配置） |
| 6 | **月度需求物化不能落库** | `replaceMonth` 需物理 DELETE，运行账号无该权限（P-79） | `mth_demand` 无法重建，依赖月度基数的口径只能用视图现算 | 授 DELETE / 加逻辑删除列 / 改幂等设计（需裁决） | 是 + 需 DDL |

**第 1、2、3 项的共同点**：服务层都已实现、单测都绿，只差一个 Controller。
它们是「最便宜的修复」与「最贵的不修」——一条 30 行的 Controller 决定一个 P0 需求能不能验收。

## 4. 前端与后端的契约缺口

| 前端调用 | 后端实际 | 结果 |
| --- | --- | --- |
| `POST /governance/score` | 无 | 404 |
| `GET/POST /system/perm-requests` | 无 | 404 |
| `POST /report/{year}/archive` | 无 | 404 |
| `PUT /system/auth`（改密） | 只有 `login` / `me` | 404/405 |
| `GET /analysis/skills/heat`（前端按 MET-07 的 `reason` 提示走这里） | **无**——`MetricQueryService.skillHeat` 全仓无控制器调用 | 404 `{"code":40401}` |
| `GET /analysis/positions/ranking`（同上，MET-09 提示） | **无**——`positionRanking` 同样无调用点 | 404 `{"code":40401}` |
| `GET /analysis/tags/unmapped`（`api/skills.ts`） | 实际在 `/governance/tags/unmapped` | 404（路径写错，不是缺功能） |

**第 5、6 行是本轮新发现，性质与其余不同**：`metrics/batch` 对 MET-07/MET-09 返回的
`reason` 是「列表类指标：走明细接口取（MET-07 见 /skills 热度、MET-09 见明细排行）」，
而这两个路由**在后端根本不存在**。也就是说，接口在**主动引导调用方走一条死路**——
这比「不告诉你」更糟：前端照做会拿到 404，而这个 404 长得像「标签不存在」，
排查方向会直接偏到数据上去。

修法有两种，二者都只需几行：① 把 `skillHeat` / `positionRanking` 挂到控制器上（服务层已就绪）；
② 让 `batch` 只在真有独立入口时才给这条提示，否则改回「取数未接入」。
**建议 ①**，因为这两个方法连参数校验都写好了（`requireFilter`、`topN>0`），不挂上去等于白写。

最后一行（`tags/unmapped`）是**唯一一处可以立刻改对、且不需要任何裁决的**：改前端路径即可。

## 5. 这份清单不承诺的事

1. **不承诺 39 条 REQ 全部可验收**。C 级 15 条当前不可验收，原因已逐条写明；
   其中 REQ-10、REQ-11 属 **P0**，且是「接口 500」而不是「没数据」。
2. **不承诺 A 级条目今天仍可用**。它们来自 12-01 的运行记录，而系统当前起不来。
3. **不承诺性能与容量**。见 `ENVIRONMENTS.md`：NFR-07 仅量级参考、NFR-08 受限、NFR-09 不达标。
4. **不承诺文档与代码完全一致**。已知的四处偏差（MET 计数、OI 计数、参数计数、任务数）已
   分别登记在 `METRICS.md` §3.2、`OPEN-ITEMS.md` §1、`tasks.md` 的 Phase 7 验证记录里。
   它们不影响功能，但会让「按文档点数」与「按代码点数」得到不同结果。
