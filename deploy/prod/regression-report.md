# 功能回归报告（regression-report）

> 对应：tasks 7.2.2、plan 9.7「验收前回归」六项。判据：
> 「六项逐条实测，每项有原始输出（不是结论）；未达标项标注测量环境与差距」。
>
> **执行环境**：2026-12-02，9.1 开发虚机（8 vCPU / 8 GiB）+ 宿主机直连启动的
> `ti-system`(:18086) 与 `ti-analysis`(:18083)。**不是 9.2 规格环境。**
> 因此本报告里所有涉及时间与并发的数字都只能作为「仅量级参考」，
> 而涉及功能正确性的项（第 4、5 项）与环境规格无关，其结论可用。

---

## 1. 执行条件（实测，不是假设）

| 项 | 值 |
| --- | --- |
| 数据库 | 虚机 `192.168.74.200:3306`，MySQL **8.0.46** |
| 库结构 | 24 张业务表 + 6 个视图；Flyway `V1~V5` + 多条 `R__`，全部 `success=1` |
| 库数据 | `sys_role`=6、`sys_user`=6；**业务表全部 0 行**（`job_post`/`ent_enterprise`/`job_title`/`std_position`/`skill_tag`/`imp_task`/`dq_issue`/`course`/`knowledge_point`） |
| 服务 | `ti-system` 18086、`ti-analysis` 18083，均 `NACOS_DISCOVERY_ENABLED=false` 直连库；`/actuator/health` = 200 |
| 身份传递 | 服务侧不解析 `Authorization`（plan 7.1：验签归网关），直连测试需手工注入 `X-User-Id` / `X-User-Roles` / `X-User-Data-Scope` |

**关于「库是空的」这一点必须写在最前面**：它决定了下文所有指标的期望值。
空库不是缺陷——BI-12 要求的正是「空就说空」——但它意味着**任何功能都无法通过「看到数字」自证**，
只能靠状态码、错误码与 SQL 对拍。

---

## 2. 六项回归

### 第 1 项：1 万条导入 ≤5 分钟，失败可定位到行号

**未执行。** 原因：无导入模板样本，且当前库为空白，需要先构造 1 万行 xlsx。
接口在位（`POST /api/v1/collection/import-tasks`，`ti-collection`），但本轮未起该服务。

测法（环境就绪后）：按 `ImportView` 的模板造 1 万行，其中 300 行缺 `source` 字段，
观察耗时与 `imp_row_result` 的失败行号是否可定位。

### 第 2 项：并发 100 / 统计并发 20 的 P95

**未执行。** 原因：无压测工具与规格环境。开发虚机的 8 vCPU 是宿主机 16 线程的共享调度，
数字不能作为 NFR-07 依据（`ENVIRONMENTS.md` §3.1）。

### 第 3 项：备份恢复演练一致

**未执行。** 原因：`backup.sh` 依赖 `docker exec`，宿主机 Docker daemon 未运行；
prod 编排未部署，无容器可备份。脚本已产出并通过语法检查，演练需在目标机执行。

### 第 4 项：权限矩阵抽检（6 角色 × 抽样功能）

**已执行（11 组，全部符合预期）。** 这是本轮唯一完整的回归项。

| # | 身份 | 请求 | 期望 | 实际 | 结论 |
| --- | --- | --- | --- | --- | --- |
| 1 | 无身份头 | `GET /system/users` | 401 | **401** | 通过 |
| 2 | admin（SYS_ADMIN） | `GET /system/users` | 200 | **200**（返回 6 个账号） | 通过 |
| 3 | teacher | `GET /system/users` | 403 | **403** `需要其中之一：[SYS_ADMIN]` | 通过 |
| 4 | auditor | `GET /system/users` | 403 | **403** | 通过 |
| 5 | analyst | `GET /system/users` | 403 | **403** | 通过 |
| 6 | admin | `GET /system/op-logs` | 403 | **403** `需要其中之一：[AUDITOR]` | 通过（**三员分立生效：管理员不能看审计日志**） |
| 7 | auditor | `GET /system/op-logs` | 200 | **200** | 通过 |
| 8 | teacher | `GET /system/op-logs` | 403 | **403** | 通过 |
| 9 | admin | `GET /analysis/metrics/batch` | 403 | **403** `需要其中之一：[MAJOR_LEADER, TEACHER, DATA_ANALYST]` | 通过 |
| 10 | analyst | `GET /analysis/metrics/batch` | 200 | **200** | 通过 |
| 11 | teacher | `GET /analysis/metrics/batch` | 200 | **200** | 通过 |

第 6 行是 BI-07 的核心证据：**系统管理员访问审计日志被拒**。
如果这一条是 200，三员分立就只是文档上的一句话。

> **一处界面与接口的不一致（登记，未修）**：`admin` 在接口层被分析接口拒绝（403），
> 但前端菜单是否对 `admin` 隐藏了「查询分析」，本轮未验证。
> `docs/模块联调清单.md` 已把它列为「待修复的菜单/权限不一致」。

### 第 5 项：口径核对（3 个指标，手写 SQL 对拍）

**部分执行。** 库内业务表全为 0 行，接口值与 SQL 都能算，但只能验证「0 与 0 一致」，
无法验证「非零值一致」。这一项要真正成立，必须先造数。

| MET | 接口返回 | 手写 SQL | 结论 |
| --- | --- | --- | --- |
| MET-01 岗位数 | `value=0.0`，`reason="基数为0"` | `SELECT COUNT(*) FROM job_post WHERE is_deleted=0` → 0 | 一致 |
| MET-02 技能标签数 | `value=0.0` | `SELECT COUNT(*) FROM skill_tag WHERE is_deleted=0` → 0 | 一致 |
| MET-03 AI 占比 | `value=null`，`reason="无已判定样本"` | 分母 `SUM(is_ai_related IS NOT NULL)` = 0 | 一致（**分母为 0 时返回 null 而不是 0，符合 BI-12**） |

九项指标的完整返回（该请求为 `metrics/batch?from=2026-01&to=2026-03`；MET-05 已于 spec v2.0 删除，故编号不连续）：

| MET | value | reason（截断） | 判定 |
| --- | --- | --- | --- |
| MET-01 | 0.0 | 基数为0 | 可算 |
| MET-02 | 0.0 | — | 可算 |
| MET-03 | null | 无已判定样本 | 可算（分母为 0） |
| MET-04 | null | 企业主体数取数尚未接入（需要 `ent_enterprise`，未授 analysis） | **未接入** |
| MET-06 | null | 产业趋势取数尚未接入（标题视图无月份列） | **未接入** |
| MET-07 | null | 列表类指标：走明细接口取（MET-07 见 /skills 热度、MET-09 见明细排行） | **提示指向的路由不存在**（见 §2.5.2） |
| MET-08 | null | 区域岗位对比取数尚未接入 | **未接入** |
| MET-09 | null | 同上一条 `reason` | **提示指向的路由不存在**（见 §2.5.2） |
| MET-10 | null | 数据覆盖与质量取数尚未接入 | **未接入** |

**这一张表就是 METRICS.md §2 的运行证据**：6 项不可算不是文档里的说法，是接口逐项返回的——
其中 4 项（MET-04/06/08/10）写着「取数尚未接入」，另外 2 项（MET-07/09）写的是一个
**指向不存在路由的提示**（见 §2.5.2）。两者都是 `value=null`，但性质不同，不能合并成一句话。

#### 2.5.1 同域另外两条路径是 500 而不是 `null + reason`（已实测，登记为已知现象）

`/analysis/metrics/batch` 会**逐项降级**，但 `/analysis/query/*` 不会——同一份空库、同一个进程，
表现完全不同，验收时极易被误判为「环境没起来」。

原始输出（2026-12-02 17:58，`ti-analysis` 18083，身份头 `DATA_ANALYST / ALL`）：

```
GET /api/v1/analysis/metrics/batch?from=2026-01&to=2026-03   → HTTP 200（9 项，见上表）
GET /api/v1/analysis/query/summary?from=2026-01&to=2026-12   → HTTP 500
     {"code":50000,"message":"系统错误","data":null,"traceId":"43aadc4ca7414581a15013164adf5ad9"}
GET /api/v1/analysis/query/regions/drilldown?...&region=江苏  → HTTP 500
     {"code":50000,"message":"系统错误","data":null,"traceId":"4e76c4387c0f44c39c83ea60641adf3b"}
```

原因链（读码确认，非推测）：

```
DimensionQueryService.java:80    repository.loadPositionDetails(filter, topN);      // 无条件调用
RegionDrilldownService.java:78   repository.countByCity(filter);                   // 无条件调用
MetricQueryRepositoryImpl        9 个方法抛 UnsupportedOperationException，仅 4 个有实现
                                 （countPositions / countPositionsOnDay / countAiRatios / countSkillTags）
```

异常被 `GlobalExceptionHandler` 归为 `50000`，**前端拿不到任何可读原因**，只看到「服务器错误」。
与 `.workbuddy/memory/2026-12-02.md` 17:19 的记录一致。

这不是空库导致的：`loadPositionDetails` / `countByCity` 无论库里有几行都会抛，因为方法体未实现。

**为什么 `batch` 没被带崩**：`MetricBatchService:98~115` 把每项包在 try 里，单值指标降级成
`MetricValue.uncomputable(...)`，列表类指标（MET-07/09）直接 `continue`。两种都不一样，
但都不会 500。

**为什么单测没抓到**：`DimensionQueryServiceTest`、`RegionDrilldownServiceTest` 注入的是
Fake 端口。绿的是「组装逻辑」，不是「真实实现可调用」。这是本期测试设计的系统性弱点
（`DELIVERY.md` §1 已据此把 REQ-10、REQ-11 由 B 降为 C）。

> **修复方向（未做，属代码变更）**：让这两个方法返回空集合，由上层按 BI-12 输出
> `value=null + reason`，与 `metrics/batch` 口径对齐。未实现的方法抛异常，会让「还没做」
> 伪装成「系统崩了」——「失败显式」应当是**可读的显式**，不是一段 50000。

#### 2.5.2 `metrics/batch` 的 `reason` 指向两个不存在路由（本轮新发现）

MET-07 / MET-09 的 `reason` 原文是：

```
列表类指标：走明细接口取（MET-07 见 /skills 热度、MET-09 见明细排行）
```

按这句话去请求，实测：

```
GET /api/v1/analysis/skills/heat?from=2026-01&to=2026-12      → HTTP 404 {"code":40401}
GET /api/v1/analysis/positions/ranking?from=2026-01&to=2026-12 → HTTP 404 {"code":40401}
```

两个路由在后端**都不存在**：`MetricQueryService.skillHeat` 与 `positionRanking` 两个 public 方法
全仓无任何控制器调用（`grep` 只命中它们自己的 javadoc）。而它们连参数校验都写好了
（`requireFilter`、`topN>0`），等于写完了没挂上去。

这个 404 尤其危险：它长得像「标签/岗位不存在」，会把排查方向引到数据上。
`DELIVERY.md` §4 已把这两行登记为契约缺口，并建议优先「把方法挂上控制器」而非改提示文案。

**对照组：同一模块里做对了的样子**——`GET /skills/{tagId}/cooccurrence` 是完整实现的，
空库下返回 `404 {"code":40401,"message":"技能标签不存在：1"}`，是**语义正确的 404**
（先说标签不存在，再谈共现），而不是 500。同一个 `SkillAnalysisService` 里，
`cooccurrence()` 好、`heat()` 差，差别只在「取数端口实现了没有」。


### 第 6 项：重启后自愈不丢数据

**未执行。** 原因：需要重启虚机（`unless-stopped` 容器自恢复）或重启容器，
而虚机当前的容器里跑的是 **2026-11-28 的旧构建**（`/api/v1/system/auth/login` 直连 8106 返回 404），
重启它既不能验证当前代码，也会污染环境状态。

---

## 3. 额外验证（不在六项内，但本轮做到了）

| 项 | 方法 | 结果 |
| --- | --- | --- |
| 六账号登录 | `POST /system/auth/login` × 6 | **6/6 = 200**，JWT 正常签发（`roles`、`dataScope` 与库值一致） |
| 不可计算显式（BI-12） | 见第 5 项 | 6 项返回 `value=null + reason`，**无一项用 0 冒充** |
| 错误码语义 | 403 响应体 | `code=40301` + 中文可读原因 + `traceId`，符合 plan 8.3 |
| 空态与 0 的边界（观察） | MET-01 在空库返回 0 | 技术正确（算得出且为 0），但业务上应联动 MET-10 的「数据覆盖为 0」提示，否则用户会读成「本季度无岗位需求」。**登记为体验问题，不是缺陷** |
| 课程缺口的三态（REQ-27 设计） | `GET /curriculum-gap?from&to` | **200** + `status="依据不足"` + `reason="课程技能标签基线为空…"` + `basis{hotTagCount:0,…}`。**空库走的是「依据不足」而不是「0 个缺口」**，符合 REQ-27 的三态设计 |
| 参数校验的边界 | `trends` 不带 `granularity` | **400** `{"code":40001,"message":"粒度必填：季度（按天）或年度（按月）"}` —— 宁可拒绝也不猜一个默认粒度 |
| 死指针（新发现） | `skills/heat`、`positions/ranking` | 均 **404**，而 `batch` 的 `reason` 让调用方去这两个地址（§2.5.2） |
| 省名带「省」字 | `region=江苏省` | **400**「必须指定省份」——`Province` 枚举只匹配不带后缀的名称。前端若传「江苏省」会被拒；本轮未验证前端实际传什么，登记为待核对 |

## 4. 结论

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 1 万条导入 | **未执行** | 无样本数据 |
| 并发 P95 | **未执行** | 无规格环境与压测工具 |
| 备份恢复 | **未执行** | 无 Docker，prod 未部署 |
| 权限矩阵 | **通过（11 组全部符合预期）** | 三员分立与数据边界均生效 |
| 口径核对 | **部分通过** | 3 项可对拍（值一致）；4 项「取数未接入」、2 项列表类（`reason` 指向的路由实测 404，§2.5.2）；另有 1 条同域路径返回 500（§2.5.1），不是数据问题 |
| 重启自愈 | **未执行** | 虚机跑的是旧构建 |

**六项中通过 1 项、部分通过 1 项、未执行 4 项。**
因此 7.2.2 **不能勾选**——判据要求「六项逐条实测」，而四项连测都没测。

不过第 4 项的结果有独立价值：它是 BI-07（三员分立）与 plan 7.1（服务侧不重复验签）
的**运行证据**，比任何单测都强——单测里 `X-User-Roles` 是构造出来的，
这里是真库里的角色 + 真 HTTP 往返。

**本轮回归对交付清单的两个直接后果**（已同步进 `DELIVERY.md` §2）：

1. **REQ-10、REQ-11 由 B 降为 C。** 它们原被判 B 的理由是「单测绿、只缺端到端证据」；
   本轮测到的端到端结果是 500，且原因不是缺数据而是方法体未实现。P0 因此从
   「18 条都活着」变成「16 条活着」——这个数字比任何措辞都重要。
2. **REQ-17 上一版整条漏登**（39 条只列了 38 条），本轮补入，判 C。
   等级计数由 A5/B22/C12 修正为 **A4/B20/C15**。

两项新增发现（§2.5.1、§2.5.2）都不是「环境问题」，复现方式见末节——**换一台机器、装满数据，
它们照样出现**。这一点必须在验收会上讲清楚，否则容易被归到「机器不够好」。

## 5. 复现方式

```bash
# 1) 起两个服务（直连虚机库，不注册 Nacos）
cd /d/demo/TalentInsight
SERVER_PORT=18086 NACOS_DISCOVERY_ENABLED=false \
  java -jar ti-system/target/ti-system-0.1.0-SNAPSHOT-exec.jar &
SERVER_PORT=18083 NACOS_DISCOVERY_ENABLED=false \
  java -jar ti-analysis/target/ti-analysis-0.1.0-SNAPSHOT-exec.jar &

# 2) 登录拿 token（6 个账号，口令见 R__seed.sql 注释）
curl -s -X POST http://127.0.0.1:18086/api/v1/system/auth/login \
  -H 'Content-Type: application/json' -d '{"username":"admin","password":"admin123"}'

# 3) 直连服务必须手工注入身份头（服务侧不解析 Authorization）
curl -s http://127.0.0.1:18086/api/v1/system/users \
  -H 'X-User-Id: 1' -H 'X-User-Roles: SYS_ADMIN' -H 'X-User-Data-Scope: ALL'

# 4) 本轮实测的四条（前两条应 500，后两条应 404——这个组合就是 §2.5.1 / §2.5.2 的证据）
A=http://127.0.0.1:18083/api/v1/analysis
ID='-H X-User-Id:2 -H X-User-Roles:DATA_ANALYST -H X-User-Data-Scope:ALL'
curl -s -o /dev/null -w '%{http_code}\n' $ID "$A/query/summary?from=2026-01&to=2026-12"          # 500
curl -s -o /dev/null -w '%{http_code}\n' $ID "$A/query/regions/drilldown?from=2026-01&to=2026-12&region=%E6%B1%9F%E8%8B%8F"  # 500
curl -s -o /dev/null -w '%{http_code}\n' $ID "$A/skills/heat?from=2026-01&to=2026-12"             # 404
curl -s -o /dev/null -w '%{http_code}\n' $ID "$A/positions/ranking?from=2026-01&to=2026-12"       # 404
```

`region` 必须用 URL 编码；**直接写中文会得到 Tomcat 的 HTML 400**，不是业务 400，
两者容易混淆（本轮踩过一次）。另外 `region` 只认不带「省」字的名字（`region=江苏` 对，
`region=江苏省` 报 40001）。

第 3 步是复现的关键：**漏掉身份头会得到 401，而 401 看起来像「鉴权坏了」，
其实只是少了网关注入的那三个头。** 这一条值得写进交接说明。
