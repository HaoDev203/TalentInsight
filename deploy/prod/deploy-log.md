# 首部署实测记录（deploy-log）

> 对应：tasks 7.2.1。判据：「按 7.1.3 从零执行一遍，记录每步实际耗时与踩坑；
> 六步全部完成且耗时逐项记录；踩坑有现象与解决两栏。」
>
> **当前状态：未执行，受阻。** 本文件记录的是受阻原因与已完成的替代验证，
> 不是一份「执行过」的记录。把受阻写成完成，等于让下一轮从这里开始重犯同样的错。

---

## 1. 执行条件与探测（2026-12-02 17:30 ~ 17:50 实测）

| 项 | 探测方式 | 结果 |
| --- | --- | --- |
| 目标机（9.2 规格 8C/16G） | — | **不存在**。现有环境是 8 vCPU / 8 GiB 的开发虚机 |
| 开发虚机 `192.168.74.200` | `vmrun list` + 端口探测 | VMware 显示运行中但处于**挂起**；`vmrun start` 恢复后 22/3306/8848/8080/8101~8106 全部 OPEN（恢复耗时约 3 分钟） |
| 虚机内 MySQL | `pymysql` 连 3306 | MySQL **8.0.46**；`talent_insight` 有 **24 张业务表 + 1 张 flyway_schema_history + 6 个视图**；迁移记录含 `V1/V2/V3/V4/V5` 与多条 `R__` |
| 虚机内业务数据 | 逐表 `COUNT(*)` | `sys_role`=6、`sys_user`=6；**`job_post` / `ent_enterprise` / `job_title` / `std_position` / `skill_tag` / `imp_task` / `dq_issue` / `course` / `knowledge_point` 全部为 0 行** |
| 虚机内服务版本 | 直连 8106 `POST /api/v1/system/auth/login` | **404**；`GET /api/v1/system/users` 404；8103 `metrics/batch` 404 |
| 网关 | `GET :8080/actuator/health` | 200（UP） |
| 宿主机 Docker | `docker version` | **daemon 未运行**（`npipe://./pipe/dockerDesktopLinuxEngine` 不存在） |

### 两个必须记下来的发现

**发现 1：虚机上跑的 jar 不是当前代码。**
8106 直连与经网关都是 404，而 `AuthController` 在仓库里确实存在且 `@RequestMapping("/api/v1/system/auth")`。
唯一解释是：容器里挂的是 `deploy/dev/app/*-exec.jar`，
而这批产物的 mtime 是 **2026-11-28 13:39**，属 Phase 1/2 的骨架构建。
12-01 的运行验收是在宿主机上直接 `java -jar target/...` 跑的，不是这份容器产物。

> 后果：**「部署成功」不代表「部署的是新代码」**。当前没有任何机制校验
> 「产物版本 = 代码版本」（如构建号写入 `/actuator/info`）。
> 这是 7.1.3 手册里应当补的一步，也是本次实测最大的收获——
> 它不是环境问题，是交付流程缺口。

**发现 2：库是空的。**
24 张表结构齐备、6 个角色与 6 个账号在位，但**没有任何一条业务数据**。
因此所有看板、查询、缺口分析在界面上只会显示空态或「不可计算」。
这不构成缺陷（BI-12 要求的正是「空就说空」），但意味着：
**任何「功能已实现」的判断都无法通过界面自证**，只能靠接口与 SQL 对拍。

## 2. 六步执行状态

| 步 | 动作 | 状态 | 原因 |
| --- | --- | --- | --- |
| 1 | 建目录 `/opt/talentinsight/*` | **未执行** | 目标机不存在；宿主机为 Windows，无 `/opt` |
| 2 | 校验镜像与产物 | **部分执行**（产物侧） | `deploy/dev/app` 下 7 个 `*-exec.jar` 在位，但为 11-28 旧构建；镜像无法校验（daemon 未起） |
| 3 | 先起基础层 | **未执行** | 同上。虚机内的基础层是 11-28 那套，不是本手册描述的 prod 编排 |
| 4 | 再起应用层 | **未执行** | 同上 |
| 5 | 迁移与种子 | **间接观察到**（不是本次执行） | 虚机库的 `flyway_schema_history` 有 V1~V5 与 `R__` 记录，说明迁移曾成功；本次未重跑 |
| 6 | 采样基线 | **未执行** | 无容器可采样 |

**六步中完成 0 步、部分 1 步（产物侧）**。判据要求「六步全部完成」，故本任务**不能勾选**。

## 3. 已完成的替代验证（能做的部分）

| 验证项 | 方法 | 结果 |
| --- | --- | --- |
| `docker-compose.prod.yml` 结构 | PyYAML 解析 | 通过：14 个服务、`mem_limit` 合计 11968 MiB（11.7 GiB）、全部有 `restart`、**仅 nginx 发布 443** |
| 编排继承（锚点） | 解析后检查 `ti-gateway` / `ti-system` | `command`、`logging`、`depends_on` 均正确继承 |
| `backup.sh` 语法 | `bash -n` | 通过（rc=0） |
| `restore-drill.sh` 语法 | `bash -n` | 通过（rc=0） |
| `nginx.conf` 语法 | `nginx -t` | **未验证**——本机无 nginx 二进制；容器亦不可用。执行前必须在目标机跑 `docker run --rm -v ...:/etc/nginx/nginx.conf:ro nginx:1.25 nginx -t` |
| 产物可用性（对照） | 用 `target/` 下的 exec jar 在宿主机直连虚机库启动 `ti-system`(:18086) / `ti-analysis`(:18083) | **两个服务 9 秒内起来，`/actuator/health` = 200，六账号登录 6/6 成功**。这反证了「发现 1」：同一份代码、同一套库，`target/` 的 jar 有 `/auth/login`，而虚机容器挂的 11-28 旧包返回 404 |

`docker compose config` **未执行**：Compose 在 Windows 上经 WSL 调用，本机 `wsl.exe`
被安全策略列入程序黑名单（`PROGRAM BLOCKED BY SECURITY POLICY`），无法绕过。
因此编排的「变量插值、depends_on 解析」只经过 YAML 层校验，未经过 Compose 引擎。

## 4. 环境就绪后的复现清单

按此顺序执行，预计 40~60 分钟（含镜像拉取）：

1. 准备 8C/16G 机器，装 Docker 与 Compose v2；
2. 在宿主机 `mvn -T1C clean package -DskipTests` + `npm ci && npm run build`，把
   `*-exec.jar` 与 `dist/` 拷入目标机 `app/` 与 `dist/`；
3. 按 `DEPLOY.md` 六步执行，**每一步把实际耗时记到第 5 节的表里**；
4. 首次部署后立刻做两件事：改 6 个引导账号口令（见 DEPLOY.md 第 7 节）、
   跑 `restore-drill.sh` 验证备份链路；
5. 把第 5 节填满，本任务才能勾选。

## 5. 耗时与踩坑表（待填）

| 步 | 计划动作 | 实际耗时 | 现象 | 踩坑与解决 |
| --- | --- | --- | --- | --- |
| 1 | 建目录 | | | |
| 2 | 校验镜像与产物 | | | |
| 3 | 起基础层 | | | |
| 4 | 起应用层 | | | |
| 5 | 迁移与种子 | | | |
| 6 | 采样基线 | | | |

## 6. 结论

- **7.2.1 未达成**：六步一步未走，无可记录的耗时。
- 本次实测仍产出了两条对交付有价值的事实：部署产物与代码不同步、库内无业务数据。
  前者需要补一个「构建号可核对」的机制，后者决定了演示与验收都必须先造数。
- 这两条都不属于「环境不好」，属于交付内容本身，应在下一轮排期时处理。
- **同一轮联调还测出三条接口缺陷**（不属 7.2.1，记在 `regression-report.md` §2.5.1 / §2.5.2）：
  `query/summary` 与 `query/regions/drilldown` 返回 500（取数方法体是 `throw`）、
  `batch` 的 MET-07/09 提示指向两个 404 路由。**它们换台机器、装满数据照样出现**，
  排期时不要和「机器不够」混在一起。
