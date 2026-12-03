# 部署手册（DEPLOY）

> 对应：tasks 7.1.3、plan 9.2（最小部署，单机 8C/16G）、plan 9.7（首次部署六步）。
>
> **执行者须知**：这份手册按顺序执行即可，不需要询问作者。但六步的**顺序不可交换**，
> 每一步末尾都写了「为什么不能后做」——跳过任何一步，后面会以「超时／连接被拒／权限不足」
> 的形式失败，而错误信息不会指向真正的原因。
>
> 目标机前提：Ubuntu 22.04（或同级 Linux）、已装 Docker 与 Docker Compose v2、
> 8 vCPU / 16 GiB / 可用磁盘 ≥100 GB、校内网可达、443 端口可用。

---

## 0. 部署前需要准备好的四样东西

| 项 | 说明 | 缺失后果 |
| --- | --- | --- |
| `app/` 下 7 个 `*-exec.jar` | 由**宿主机**执行 `deploy/dev/build.sh` 产出后拷入 | 容器启动即 `Invalid or corrupt jarfile` |
| `dist/` 前端产物 | `frontend` 下 `npm run build` 产出 | 页面 404 |
| `certs/server.crt`、`server.key` | 校内 CA 签发或自签 | Nginx 启动失败（`cannot load certificate`） |
| `.env` | 由 `.env.example` 复制并逐项改真实值 | 口令为空，MySQL 初始化失败 |

**不要在生产机上跑 `mvn` 与 `npm`**（plan 9.1 决定 1）：构建会额外占 1.5~2 GB 内存
与数 GB 磁盘，而目标机的内存全部分配给了容器。产物在开发机或 CI 产出后拷入。

---

## 1. 第 1 步：建目录

```bash
sudo mkdir -p /opt/talentinsight/{app,dist,certs,logs,import,files,reports,backup/db,backup/files,rocketmq}
sudo chown -R "$USER":"$USER" /opt/talentinsight
cd /opt/talentinsight

# 部署文件（本目录内容）
sudo cp deploy/prod/{docker-compose.prod.yml,nginx.conf,backup.sh,restore-drill.sh} /opt/talentinsight/
sudo cp deploy/prod/rocketmq/broker.conf /opt/talentinsight/rocketmq/
sudo cp deploy/prod/.env.example /opt/talentinsight/.env
chmod 750 backup.sh restore-drill.sh
```

**为什么先建目录**：Compose 对「不存在的绑定挂载源」的处理是**创建一个空目录**，
不是报错。于是 `./app/ti-gateway-exec.jar:/app/app.jar` 在 jar 缺失时会挂成一个目录，
容器报 `Invalid or corrupt jarfile /app/app.jar`——看起来像 jar 坏了，实际是路径没建。
先建目录、再放产物，能让「缺文件」在启动前就暴露。

## 2. 第 2 步：校验镜像与产物

```bash
# 镜像五项（plan 9.1 基线；生产另加 es 与 rocketmq）
for i in mysql:8.0 redis:7-alpine nacos/nacos-server:v2.2.3 \
         eclipse-temurin:17-jre nginx:1.25 \
         docker.elastic.co/elasticsearch/elasticsearch:8.11.4 apache/rocketmq:5.3.0; do
  docker image inspect "$i" >/dev/null 2>&1 && echo "OK   $i" || echo "MISS $i"
done

# 产物：必须是 *-exec.jar，薄 jar 没有 Main-Class
ls -l app/*-exec.jar
for f in app/*-exec.jar; do
  unzip -p "$f" META-INF/MANIFEST.MF | grep -q '^Start-Class:' \
    && echo "OK   $f" || echo "BAD  $f（这是薄 jar，不可部署）"
done

# 前端产物
ls -l dist/index.html dist/assets | head
```

**MISS 的镜像**：`docker pull`。**BAD 的 jar**：回宿主机重跑 `build.sh`——
薄 jar 与 exec jar 只差一个后缀，取错的代价是一次完整部署失败与半小时排查。

## 3. 第 3 步：先起基础层

```bash
cd /opt/talentinsight
# 先生成证书（自签示例；正式环境用校内 CA 签发后替换）
sudo openssl req -x509 -nodes -days 825 -newkey rsa:2048 \
  -keyout certs/server.key -out certs/server.crt \
  -subj "/CN=ti.talentinsight.local" \
  -addext "subjectAltName=DNS:ti.talentinsight.local,DNS:admin.talentinsight.local"

# 起基础层（mysql / redis / nacos / es / rocketmq）
docker compose -f docker-compose.prod.yml up -d mysql redis nacos elasticsearch rocketmq-namesrv rocketmq-broker
docker compose -f docker-compose.prod.yml ps
```

期望：`mysql`、`redis`、`nacos`、`elasticsearch` 四个 `healthy`；
`rocketmq-namesrv`、`rocketmq-broker` 为 `running`——**这两个容器没有 healthcheck**，
RocketMQ 镜像内没有可用的端口探测工具，硬写一个只会得到长期假红。
它们的存活要按第 7 节用 `mqadmin` 验，不要看状态列。

**为什么必须先把这一层起齐**：Spring Cloud 服务启动即注册。Nacos 没就绪时，
服务会进入重试风暴——日志被刷满，且注册可能「幻影成功」（Nacos 当时不在，心跳却报成功）。
`depends_on: condition: service_healthy` 能挡住启动顺序，但挡不住「应用连上了却报错」，
所以还要看上面这一步的 `healthy`。

### 3.1 Nacos 首次口令

```bash
# 2.2.x 首次启动会生成随机口令或使用默认 nacos/nacos，必须立即改
docker exec -it ti-prod-nacos bash -lc \
  'curl -s -X POST "http://127.0.0.1:8848/nacos/v1/auth/users/login" \
   -d "username=nacos&password=nacos"'
```

返回 `accessToken` 说明默认口令仍在生效 → **立刻改**：

```bash
TOKEN=<上一步的 accessToken>
curl -s -X PUT "http://127.0.0.1:8848/nacos/v1/auth/users?username=nacos&newPassword=<新口令>" \
  -H "accessToken: $TOKEN"
```

改完把新口令写进运维密码库，**不要写回 .env**（.env 里只有服务端与客户端的
`NACOS_AUTH_IDENTITY_*` 与 `NACOS_AUTH_TOKEN`，不含控制台登录口令）。

## 4. 第 4 步：再起应用层

```bash
docker compose -f docker-compose.prod.yml up -d ti-gateway ti-collection ti-governance ti-analysis ti-resource ti-report ti-system
docker compose -f docker-compose.prod.yml ps
docker compose -f docker-compose.prod.yml logs -f ti-collection | head -100
```

判定：

```bash
# 网关健康（从容器网络内部探，8080 未对外发布）
docker exec ti-prod-gateway sh -c 'wget -qO- http://127.0.0.1:8080/actuator/health'
# 期望 {"status":"UP"}

# 经 nginx 探全链路
curl -k https://127.0.0.1/healthz        # ok
curl -k https://127.0.0.1/api/v1/system/auth/me   # 401（无令牌，属正确）
```

**为什么不能把应用层和基础层一起 `up -d`**：Compose 的 `depends_on` 管启动顺序，
不管「应用是否真的连上」。一起起时，最先启动的服务会在 Nacos 未就绪的窗口里
反复重试，而 `restart: unless-stopped` 会让它带着半初始化状态活下来。

## 5. 第 5 步：迁移与种子

**不需要手动执行**：`ti-collection` 启动时 Flyway 自动跑（plan 4.5 硬约束 4，
迁移执行者唯一）。要验的是「它真的跑了」：

```bash
docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" ti-prod-mysql mysql -uroot -N -e \
 "SELECT version, description, success FROM talent_insight.flyway_schema_history ORDER BY installed_rank"

docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" ti-prod-mysql mysql -uroot -N -e \
 "SELECT COUNT(*) FROM information_schema.TABLES
  WHERE TABLE_SCHEMA='talent_insight' AND TABLE_TYPE='BASE TABLE'"
# 期望 24（V1 17 + V3 6 + V4 1）；视图另计 6 个
```

**幂等验证**（判据要求）：

```bash
docker compose -f docker-compose.prod.yml restart ti-collection
docker compose -f docker-compose.prod.yml logs --tail=50 ti-collection | grep -i "up to date"
# 期望出现 "Schema ... is up to date"，且 flyway_schema_history 行数不变
```

种子（`R__seed.sql`）是 repeatable migration，每次校验和变化才重跑；
`sys_role` 应恰 6 行：

```bash
docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" ti-prod-mysql mysql -uroot -N -e \
 "SELECT COUNT(*) FROM talent_insight.sys_role"
```

## 6. 第 6 步：采样基线

```bash
docker stats --no-stream --format "table {{.Name}}\t{{.MemUsage}}\t{{.CPUPerc}}"
free -h
df -h /opt
```

预算对照（plan 9.2 与本文档 compose 的 mem_limit 一致）：

| 容器 | 限额 | 说明 |
| --- | --- | --- |
| mysql | 2 GiB | buffer pool 1 GiB |
| elasticsearch | 2 GiB | 堆 1 GiB |
| nacos | 768 MiB | 堆 512 MiB |
| redis | 512 MiB | maxmemory 384 MiB |
| rocketmq-namesrv / broker | 320 / 768 MiB | |
| 网关 | 640 MiB | 堆 384 MiB |
| 6 个业务服务 | 768 MiB ×5 + 896 MiB | 堆 512 / 640 MiB |
| nginx | 128 MiB | |
| **合计** | **≈11.7 GiB** | 16 GiB 机器留 ~4 GiB 给 OS 与页缓存 |

**超出即调**：调 `mem_limit` 与对应的 `JAVA_TOOL_OPTIONS -Xmx` 要成对改。
只改一个的后果是 JVM 认为自己有更多内存、被 cgroup OOM kill，
`dmesg` 里能看到 `Out of memory: Killed process ... (java)`，
而 `docker ps` 显示 `Exited (137)`——137 = 128+9，是被 SIGKILL，不是应用崩溃。

---

## 7. 首次部署后的验收动作

| 动作 | 命令 | 期望 |
| --- | --- | --- |
| 静态层 | `curl -k https://127.0.0.1/healthz` | `ok` |
| 网关 | `curl -k https://127.0.0.1/api/v1/system/auth/me` | 401 + body `code=40301` |
| 登录 | `curl -k -X POST https://127.0.0.1/api/v1/system/auth/login -H 'Content-Type: application/json' -d '{"username":"admin","password":"..."}'` | 200 + token |
| 管理端网段限制 | 从校外访问 `https://admin.<域名>/` | 403 |
| RocketMQ 存活 | `docker exec ti-prod-rmq-broker sh mqadmin clusterList -n rocketmq-namesrv:9876` | 输出含 `DefaultCluster`，`#Cluster Name` 表头下有 broker-a 行 |
| ES 存活 | `docker exec ti-prod-es curl -s http://127.0.0.1:9200/_cluster/health` | `status` 为 `green` 或 `yellow`（单节点 yellow 属正常） |
| 端口暴露 | `ss -lntp \| grep -v ':443'` | 除 22 外无监听 |
| 表数与视图 | 见第 5 步 | 24 表 / 6 视图 |

**⚠ 引导账号与口令（交付前必须处理）**

`R__seed.sql` 建了 6 个引导账号（admin / sec / auditor / leader / teacher / analyst），
口令是**写在迁移脚本注释里的公开基线**：`admin123` / `sec123` / `audit123` / `leader123` /
`teacher123` / `analyst123`。任何拿到本仓库的人都知道这六个口令。

**当前没有「修改密码」的后端接口**（前端 `api/auth.ts` 里有调用点，
`AuthController` 只有 `login` 与 `me` 两个端点），所以只能用 SQL 改：

```bash
# 生成新口令的 BCrypt 哈希（强度 10，与 CK-69 的长度 60 一致）
# 在开发机执行：java -cp <bcrypt jar> ... 或用项目内 JwtUtilsTest 同款工具
NEW_HASH='$2a$10$........'   # 60 字符

docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" ti-prod-mysql mysql -uroot -e \
 "UPDATE talent_insight.sys_user SET password_hash='$NEW_HASH' WHERE username='admin'"
```

六个账号全部改，**不要只改 admin**：审计员与安全管理员的口令同样可被猜中，
而这两个角色正是三员分立的支点。

> 这是交付阻塞项，已登记在 `DELIVERY.md` 的「已知缺陷」与 `OPEN-ITEMS.md` 的 P0 清单。
> 补上改密接口属于代码变更，不在 Phase 7 范围内。

---

## 8. 常见故障对照

| 现象 | 原因 | 处置 |
| --- | --- | --- |
| `Invalid or corrupt jarfile /app/app.jar` | 挂载源缺失（Docker 建了空目录）或取了薄 jar | 检查第 1、2 步 |
| 容器 `Restarting (0)` 且 `logs` 为空 | 用的是 `jshell` 默认 CMD，java 没执行 | compose 里 `command` 必须显式写 |
| `Exited (137)` | 被 cgroup OOM kill | 见第 6 步，成对调 `mem_limit` 与 `-Xmx` |
| 服务启动后没注册进 Nacos | `NACOS_DISCOVERY_ENABLED` 未置 true 或 `NACOS_AUTH_*` 不匹配 | 看 `bootstrap.yml` 与 .env |
| `Access denied for user 'ti_xxx'@'%'` | V2 建账号时口令与 .env 不一致 | 用 `ti_migrator` 重跑 V2 的授权段（**不改 V1**） |
| `ERROR 1419` 建触发器失败 | binlog 开着且未授 `log_bin_trust_function_creators` | compose 已带该参数，勿删 |
| 页面白屏、控制台 404 chunk | 发版后 index.html 被缓存 | 已配 `no-store`；若仍出现，清 CDN/代理缓存 |
| 刷新深链 404 | history 回退未生效 | 检查 `try_files ... /index.html` |

---

## 9. 这份手册的边界

- 它描述的是 **9.2 最小部署（单机）**。双机主备（9.3）需要 MySQL 主从与应用双活，
  不在本文范围。
- 它**不承诺** NFR-09 的 99% 可用性——单点部署做不到，见 `ENVIRONMENTS.md`。
- 六步执行完只能说明「部署成功」，**不等于「验收通过」**。
  验收见 `regression-report.md` 的六项回归。
