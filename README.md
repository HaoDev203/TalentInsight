# TalentInsight

**南京工业职业技术大学产业数据库与人才需求预测系统**

以真实招聘数据驱动专业与课程动态调整的教学科研支撑平台：贯通「产业数据采集 → 岗位技能分析与看板 → 课程与项目资源建设 → 数据质量治理与审计」的业务闭环，用 AI 从岗位文本中抽取技能标签，并据此分析技能紧缺与课程覆盖缺口。

> 需求规格处于 **v3.22 草案（待评审）** 状态；规范性文档在 [`SDD/`](SDD/)，本文件只做上手指引。带删除线的场景表示本期已裁撤，不是漏做。

---

## 1. 功能范围

| 场景 | 内容 | 状态 |
|---|---|---|
| SCN-01 | 招聘数据导入、字段映射、发布帖判重与采集溯源 | 已实现 |
| SCN-02 | 数据质量治理、未映射标签与来源追溯 | 已实现 |
| SCN-03 | 多维查询与趋势看板（9 项指标；原 MET-05 已删） | 已实现 |
| SCN-04 | AI 技能抽取、标签归一与热度分析 | 已实现（模型不可用时显式降级，不伪造结果） |
| SCN-05 | 人才需求预测 | 已裁撤（v2.0） |
| SCN-06 | 课程 / 知识点 / 项目案例与课程更新审批 | 已实现 |
| SCN-07 | 课程体系缺口分析 | 已实现 |
| SCN-08 | 年度报告输出 | 已裁撤（v2.8） |
| SCN-09 | 角色权限与审计日志 | 已实现（含 4 个业务角色；安全管理员已撤销） |

完整条款、验收标准与追溯矩阵见 [`SDD/spec.md`](SDD/spec.md)。

## 2. 技术栈

- **后端**：Java 17 · Spring Boot 3.5 · Spring Cloud 2025.0.3 · MyBatis-Plus · Flyway
- **前端**：Vue 3.5 · TypeScript · Vite 8 · Element Plus · Pinia · ECharts
- **中间件**：MySQL 8 · Redis 7 · Nacos 2.2.3；ES / RocketMQ 为可选 profile，默认交付形态不启用
- **测试**：Vitest（前端）· JUnit / ArchUnit（后端）

## 3. 仓库结构

```
├── Dockerfile                 后端 6 服务的多阶段构建（ARG SERVICE 复用缓存）
├── .dockerignore
├── frontend/
│   ├── Dockerfile             前端静态产物 + nginx 镜像
│   └── .dockerignore
├── ti-common/                 公共枚举、LLM 客户端、安全与工具
├── ti-gateway/                网关（8080，全部 lb:// 路由）
├── ti-collection/             采集、导入、AI 打标；唯一执行 Flyway 迁移
├── ti-governance/             课程 / 知识点 / 案例 / 审批（8102）
├── ti-analysis/               指标与查询（8103）
├── ti-resource/               文件与资源（8104）
├── ti-system/                 账号 / 角色 / 审计 / 参数（8106）
├── ti-arch-test/              架构约束测试（不进运行镜像）
├── deploy/
│   ├── dev/                   本地开发 compose 与构建脚本
│   └── prod/                  镜像构建、交付包、部署手册与未关闭项台账
├── SDD/                       需求 / 方案 / 任务 / 数据库设计（规范性文档）
├── docs/                      会话记录与模块联调清单（过程文档）
└── export/                    功能演示视频
```

---

## 4. 快速开始

三种路径按「你想做什么」选：

| 路径 | 适用 | 前置条件 | 入口 |
|---|---|---|---|
| **A. 拿交付包直接跑** | 只想看效果 / 演示 | Docker + Compose ≥ 2.24，`linux/amd64`，≥ 10 GB 内存给 Docker，80 端口空闲 | [`deploy/prod/README-DELIVER.md`](deploy/prod/README-DELIVER.md) |
| **B. 本地开发** | 改代码、跑测试 | JDK 17 + Maven + Node 22.22+ | 见下方 §5 |
| **C. 自己构建镜像** | 改了源码要重新出包 | 构建机有 Docker + BuildKit | 见下方 §6 |

### A. 交付包（最短路径）

交付包内**不含源码**，10 个镜像已打包，目标机不需要 JDK / Maven / Node：

```bash
tar xf talentinsight-bundle-0.1.0-SNAPSHOT.tar
cd talentinsight-bundle
docker load -i images/base.tar.gz     # 期望 10 行 Loaded image
./bootstrap.sh                        # 生成随机口令的 .env、建目录、校验
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml up -d
```

浏览器打开 `http://<这台机器IP>/`。首次启动 2~4 分钟（MySQL 初始化 + Flyway V1→V19 + 服务注册 Nacos）。两个 `-f` 必须都带：只跑 `prod.yml` 会去挂宿主机 jar / dist，而包里没有它们。

### 基线账号

| 账号 | 口令 | 角色 | 落地页 |
|---|---|---|---|
| `admin` | `admin123` | 系统管理员 | 看板（全部菜单可见） |
| `analyst` | `analyst123` | 数据分析员 | 看板 |
| `leader` | `leader123` | 专业负责人 | 看板；课程类有写权限、可见审批按钮 |
| `teacher` | `teacher123` | 教师 | 看板；课程类有写权限 |
| `auditor` | `audit123` | 审计员 | 审计日志（无业务数据权限，这是设计） |

这是写在迁移脚本里的**公开基线口令**，无改密接口，仅用于本地 / 演示环境；对外部署前必须走 [`deploy/prod/DEPLOY.md`](deploy/prod/DEPLOY.md) §7 的改密步骤。早期文档里的 `sec / sec123` 已随安全管理员角色撤销（`V19`），登录失败属预期。

---

## 5. 本地开发

后端三个服务组由 compose 管理，前端 Vite 单独跑：

```bash
# 后端：开发 compose（MySQL / Redis / Nacos + 6 个服务）
cd deploy/dev && docker compose up -d
./build.sh                       # mvn package + 收集 6 个 *-exec.jar

# 前端
cd frontend
npm ci
node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5173
```

前端 `.env.development.local` 把 `/api` 代理到开发网关（默认 `192.168.74.200:8080`，按你的环境改）。

测试：

```bash
cd frontend && npm test                       # Vitest
mvn test                                      # 后端单元测试
```

> 本机 `vue-tsc` 因 TypeScript 7 / vue-tsc 版本冲突跑不起来，类型检查以 `vite build` + Vitest 兜底，属已知环境限制。

---

## 6. 容器化交付（镜像化）

镜像化遵循一条核心原则：**构建与运行分离**（`plan 9.1` 决定 1）。构建机有源码、Maven、Node；目标机只有镜像，不装 JDK / Maven / Node，也不显式带 build overlay。

### 6.1 镜像清单

| 镜像 | 说明 |
|---|---|
| `talentinsight/ti-gateway` | 网关 8080，唯一对外接口入口 |
| `talentinsight/ti-collection` | 8101，导入与打标；唯一跑 Flyway 的服务 |
| `talentinsight/ti-governance` | 8102，课程 / 知识点 / 案例 / 审批 |
| `talentinsight/ti-analysis` | 8103，指标与查询 |
| `talentinsight/ti-resource` | 8104，文件与资源 |
| `talentinsight/ti-system` | 8106，账号 / 角色 / 审计 / 参数 |
| `talentinsight/frontend` | nginx + 已构建的 `dist`，反代 `/api` 到网关 |
| `mysql:8.0` / `redis:7-alpine` / `nacos/nacos-server:v2.2.3` | 依赖的中间件（交付包内含） |

tag 默认 `0.1.0-SNAPSHOT`，与 `pom.xml` 的版本一致；发布时 `TI_IMAGE_TAG=0.2.0` 覆盖。

### 6.2 构建

后端 6 个服务共用**一份**根 `Dockerfile`，靠 `ARG SERVICE` 区分模块：ARG 只声明在 runtime 阶段，所以 builder 层的 Maven 依赖缓存被 6 次构建复用（第 1 次下载全套 Spring Cloud 依赖，后几次只重打 runtime 层）。前端 `frontend/Dockerfile` 独立上下文，`node:22.22-alpine` 构建、`nginx:1.25` 运行。

```bash
# 一次性构建 7 个应用镜像
cd deploy/prod
docker compose -f docker-compose.prod.yml -f docker-compose.build.yml build

# 导出为一个 tar 交给目标机（含中间件）
docker save -o talentinsight-images.tar \
  talentinsight/ti-gateway talentinsight/ti-collection \
  talentinsight/ti-governance talentinsight/ti-analysis \
  talentinsight/ti-resource talentinsight/ti-system \
  talentinsight/frontend mysql:8.0 redis:7-alpine nacos/nacos-server:v2.2.3
```

`docker-compose.build.yml` 里每个服务**显式**写了 `image:` ——不能删，否则构建结果会被 tag 成 `eclipse-temurin:17-jre` 并覆盖官方基础镜像的本地标签。构建依赖 BuildKit 的 `--mount=type=cache`（Docker 23+ 默认开启）。

### 6.3 非 root 运行与目录权限

后端镜像以 UID/GID `10001` 运行，不是为了合规口号：日志目录如果还归部署用户（通常 UID 1000）所有，容器会**照常启动、接口照常响应，但日志全丢**，只在 stderr 闪一条 permission denied。部署前必须：

```bash
sudo chown -R 10001:10001 ./logs
```

`./nginx.conf` 作为生产配置仍由外部挂载（覆盖镜像内的 fallback），`dist` 与 jar 的挂载则必须删掉，否则会遮住镜像里的产物、报 `Invalid or corrupt jarfile /app/app.jar`。`docker-compose.deliver.yml` 用 `!override` 把这些挂载清掉了；Compose 必须 ≥ 2.24 才支持 `!override`。

### 6.4 交付包生成

`deploy/prod/deliver.sh` 把镜像、编排、`.env.example`、建库脚本、清单打成一个 tar：

```bash
cd deploy/prod && ./deliver.sh
```

产物在 `dist/`：目录树 `talentinsight-bundle/` 与外层纯 tar `talentinsight-bundle-0.1.0-SNAPSHOT.tar`。`MANIFEST.txt` 记录每个文件的 sha256 与镜像 ID，对方可据此核对拿到的就是这批。`bootstrap.sh --help` 查看准备阶段的全部选项。

> 首次启动前由 `initdb/01-bootstrap.sh` 建库并创建 `ti_migrator`：仓库里**没有**独立的初始化 SQL 文件，这一步是空数据目录上启动成功的硬前提。`DEPLOY.md` 是「运维自用形态」（443 + 全组件），`README-DELIVER.md` 是「交付形态」（80、不含 ES/RMQ），两者不要混用。

### 6.5 已知边界

- `linux/amd64` 单平台镜像；Apple Silicon / ARM 会报 `exec format error`，需构建机用 `buildx --platform` 出多架构包。
- 交付形态只监听 80、无 HTTPS；443 形态需要证书挂载。非 root 与 443 不能同时裸跑，需 `CAP_NET_BIND_SERVICE` 或宿主侧端口映射。
- 镜像里不含 ES / RocketMQ；`ti-analysis` 的 `db,es,mq` profile 是 fail-fast，目标机不能只配一半。
- 未关闭的开放项、卡验收的口径缺口见 [`deploy/prod/OPEN-ITEMS.md`](deploy/prod/OPEN-ITEMS.md)；交付承诺边界见 [`deploy/prod/DELIVERY.md`](deploy/prod/DELIVERY.md)。

---

## 7. 文档索引

| 文档 | 用途 |
|---|---|
| [`SDD/spec.md`](SDD/spec.md) / [`plan.md`](SDD/plan.md) / [`tasks.md`](SDD/tasks.md) | 需求、方案、任务拆解（规范性，优先级最高） |
| [`SDD/db-design.md`](SDD/db-design.md) | 数据库表 / 迁移设计 |
| [`SDD/governance/constitution.md`](SDD/governance/constitution.md) | 开发宪法与工程红线 |
| [`deploy/prod/README-DELIVER.md`](deploy/prod/README-DELIVER.md) | 交付包上手（最短路径） |
| [`deploy/prod/DEPLOY.md`](deploy/prod/DEPLOY.md) | 生产部署手册与故障对照 |
| [`deploy/prod/ENVIRONMENTS.md`](deploy/prod/ENVIRONMENTS.md) / [`METRICS.md`](deploy/prod/METRICS.md) | 环境变量、指标口径 |
| [`deploy/prod/DELIVERY.md`](deploy/prod/DELIVERY.md) / [`OPEN-ITEMS.md`](deploy/prod/OPEN-ITEMS.md) | 交付清单与未关闭项 |
| [`docs/模块联调清单.md`](docs/模块联调清单.md) | 前后端联调记录 |

功能演示：[`export/TalentInsight-功能演示-admin.mp4`](export/TalentInsight-功能演示-admin.mp4)
