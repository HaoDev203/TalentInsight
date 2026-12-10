# TalentInsight 交付包 · 上手说明

这是一个 **Docker Compose 单机栈**：7 个业务服务 + 3 个中间件（MySQL / Redis / Nacos）。
你不需要 JDK、Maven、Node，也不需要改 hosts、不需要证书。四条命令起来。

> 包里**没有源码**。这是有意的：你不需要构建，只需要运行。

---

## 1. 你需要什么

| 项 | 要求 | 不满足会怎样 |
|---|---|---|
| Docker Engine / Docker Desktop | 可用，且 Compose **≥ 2.24** | 低版本把 `!override` 当普通覆盖，jar 挂载删不掉 → 启动即 `Invalid or corrupt jarfile` |
| CPU 架构 | `linux/amd64`（x86_64） | Apple Silicon / ARM 机器上会报 `exec format error`，见 §6 |
| 内存 | **给 Docker 至少 10 GB** | 栈的 `mem_limit` 合计 **7.9 GiB**。16 GB 机器可行；8 GB 机器上 Docker Desktop 默认只分一半，必然 OOM（容器 `Exited 137`） |
| 磁盘 | ≥ 5 GB 空闲 | 镜像约 1.1 GB + 数据卷 + 日志 |
| 端口 | **80** 空闲 | 被占用时 `up` 报 `port is already allocated` |
| shell | bash + tar + gzip | Windows 请用 **WSL2**，并在 `/home/...` 下解压（在 `/mnt/c` 上 ACL 与可执行位都不生效，见 §6） |

检查一遍：

```bash
docker --version
docker compose version        # 必须 >= 2.24
docker info | grep -E 'Server Version|Architecture|Total Memory'
```

---

## 2. 包里有什么

```
talentinsight-bundle/
├── images/base.tar.gz            10 个镜像（下面这张表），docker load 即用
├── docker-compose.prod.yml       编排（运维自用形态：443 + 全组件定义，本包默认不启用后者）
├── docker-compose.deliver.yml    交付叠加层（关 ES/RMQ、切镜像、80 直连）
├── .env.example                  变量模板（21 项），bootstrap.sh 拿它生成 .env
├── bootstrap.sh                  一次性准备：生成口令、建目录、校验
├── initdb/01-bootstrap.sh        首次建库 + 建迁移账号（只在空数据目录时执行）
├── MANIFEST.txt                  文件清单 + 每个文件的 sha256 + 10 个镜像 ID
└── README-DELIVER.md             本文件
```

包内镜像（`docker load` 后应有 10 个）：

| 镜像 | 用途 |
|---|---|
| `talentinsight/frontend:0.1.0-SNAPSHOT` | 入口 nginx（前端产物已打在镜像里） |
| `talentinsight/ti-gateway` | 网关 8080，唯一对外接口入口 |
| `talentinsight/ti-collection` | 8101，采集与导入，**唯一执行 Flyway 迁移的服务** |
| `talentinsight/ti-governance` | 8102，治理（课程/知识点/项目案例/审批） |
| `talentinsight/ti-analysis` | 8103，指标与查询（本包降级为 MySQL 检索） |
| `talentinsight/ti-resource` | 8104，文件与资源 |
| `talentinsight/ti-system` | 8106，账号/角色/审计/参数 |
| `mysql:8.0` | 库（initdb 在这里跑） |
| `redis:7-alpine` | 缓存与会话 |
| `nacos/nacos-server:v2.2.3` | 服务发现（网关 6 条 `lb://` 路由靠它解析） |

**不含** Elasticsearch 与 RocketMQ —— 见 §7 第 4 条。

---

## 3. 四条命令

### ① 解压

```bash
tar xf talentinsight-bundle-0.1.0-SNAPSHOT.tar
cd talentinsight-bundle
```

外层是**纯 tar**（不是 `.tar.gz`），所以是 `xf` 不是 `xzf` —— 里面的 `images/base.tar.gz` 本身就是压缩态，外层再压一遍只多花几分钟、几乎不减小。

### ② 导入镜像

```bash
docker load -i images/base.tar.gz
```

期望输出 **10 行 `Loaded image: ...`**。少一行就是包不完整，核对 `MANIFEST.txt`。

> 这一步必须在 `bootstrap.sh` **之前**：脚本会检查 7 个项目镜像是否已就位（缺失就退出，
> 因为后面要用真实镜像验证日志目录能不能被容器内的 UID 10001 写入）。
> 顺序反了会看到 `先执行：docker load -i images/base.tar` 然后退出，照它做即可。

### ③ 一次性准备

```bash
./bootstrap.sh
```

它做五件事，都会打印结果：

1. 前置检查（docker / compose 版本 / 守护进程 / openssl）
2. **生成 `.env`**：11 条口令与令牌随机生成（32 位，`NACOS_AUTH_TOKEN` 是 64 位 base64）
3. 建 4 个目录：`logs/ import/ files/ backup/`
4. 校验 compose 叠加可解析、且 ES/RocketMQ 确实没被启用
5. 校验 7 个项目镜像已就位；准备日志目录写入权限

最后会打印你的**访问地址**和下一步命令。 `.env` 权限是 `600`（只有你能读）。

> ⚠️ `.env` 里是 11 条真实口令。**不要提交到 git、不要外发、不要贴进问题截图。**

`bootstrap.sh --help` 看全部选项。常用的：`--tag 0.2.0`（换了镜像 tag 时）、`--force`（重生成口令，**必须同时 `down -v`**，见 §9）。

### ④ 启动

```bash
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml up -d
```

**两个 `-f` 都要带。** 只跑 `prod.yml` 会去挂宿主机上的 jar 文件（包里没有），镜像里的 `/app/app.jar` 被遮成空目录，报 `Invalid or corrupt jarfile`。

首次启动需要 **2~4 分钟**（MySQL 初始化 + Flyway 跑 V1→V19 + 6 个服务注册到 Nacos）。看进度：

```bash
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml ps
```

---

## 4. 打开并登录

浏览器访问 bootstrap 打印的地址：**`http://<这台机器IP>/`**

不需要改 hosts、不需要点证书警告（本形态只监听 80，没有 HTTPS）。

| 账号 | 口令 | 角色 | 登录后落地页 |
|---|---|---|---|
| `admin` | `admin123` | 系统管理员 | 看板（全部菜单可见） |
| `analyst` | `analyst123` | 数据分析员 | 看板 |
| `leader` | `leader123` | 专业负责人 | 看板；课程/知识点/项目案例有写权限，**只有这个角色能看到审批按钮** |
| `teacher` | `teacher123` | 教师 | 看板；课程/知识点/项目案例有写权限 |
| `auditor` | `audit123` | 审计员 | **审计日志**（没有业务数据权限，看不到看板，这是设计） |

> 这 5 个口令是**公开基线**（写在迁移脚本注释里），且**当前没有改密接口**。详见 §7 第 1 条。

> 注：早期文档里的 `sec / sec123` 账号已随「安全管理员」角色撤除（迁移 `V19`），登录会失败，不是包的问题。

---

## 5. 自检

```bash
# 静态层（nginx）
curl -sI  http://127.0.0.1/          | head -1      # 200
curl -s   http://127.0.0.1/healthz                 # ok

# 网关（不带令牌必须被拒）
curl -s   http://127.0.0.1/api/v1/system/auth/me   # 401，body 里 code=40301

# 登录拿令牌
curl -s -X POST http://127.0.0.1/api/v1/system/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}'   # 200 + token

# 只应看到 80（外加你的 ssh 22）；3306/6379/8848 都不该对外
ss -lntp | grep -v ':22'

# 服务状态：应为 10 个
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml ps
```

`ps` 里只有 `mysql` / `redis` / `nacos` 会显示 **(healthy)** —— 只有这三个配了
healthcheck。6 个业务服务会显示 **Up**，它们没有健康检查，判断「真起来了」要看日志：

```bash
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml logs ti-collection | grep -c 'Started '
```

---

## 6. 出问题先看这张表

| 现象 | 原因 | 处置 |
|---|---|---|
| `./bootstrap.sh: Permission denied` | 可执行位丢失（常见于 Windows 拷贝、NTFS 挂载） | `chmod +x bootstrap.sh initdb/*.sh`，并在 Linux 文件系统下运行 |
| `bootstrap.sh` 报「Compose 版本过低」 | Compose < 2.24 | 升级 Docker Desktop / `docker-compose-plugin` |
| `exec format error` | 机器是 ARM（Apple Silicon 等），包是 amd64 | 换 x86_64 机器，或用 `docker buildx build --platform linux/amd64` 重建镜像 |
| 首屏 **502**，持续不恢复 | 网关还没发现服务实例 | `docker compose ... logs ti-gateway nacos`；确认 nacos 是 `Up` |
| `ti-collection` 反复重启 | Flyway 迁移失败 | 见下面两行 |
| ↳ 日志含 `Access denied for user 'ti_collection'` | `.env` 口令与数据卷里的旧账号不一致（通常是 `--force` 后没清卷） | `down -v` 后重来（会删数据） |
| ↳ 日志含 `CREATE USER` / `ERROR 1227` @ **V2** | 数据目录非空，initdb 没执行 | initdb **只在空数据目录时跑一次**。要么 `down -v`，要么按 `initdb/01-bootstrap.sh` 末尾的手工步骤补做 |
| `Exited 137` | 被 OOM kill | 给 Docker 更多内存（Docker Desktop → Settings → Resources ≥ 10 GB），或调小 `mem_limit` 与 `-Xmx` |
| 页面能开，接口全 502 | 网关没起 / 没注册 | `docker compose ... logs ti-gateway` |
| 能登录但进去空白 / 403 | 该角色没有那个页面的权限 | 用 `admin` 先验证；菜单权限是按角色算的，属设计 |
| `logs/` 目录一直是空的 | 容器以 UID 10001 写，宿主目录没权限；`bootstrap.sh` 若用了 `--skip-chown` 或跑在 `/mnt/c` 上就会这样 | 在 Linux 文件系统重跑 `bootstrap.sh`（不带 `--skip-chown`），它会用 `chmod`/`sudo`/`setfacl` 三级方案处理 |
| `port is already allocated` | 80 被占用 | 停掉占用者，或改 `docker-compose.deliver.yml` 里 nginx 的 `ports` |

---

## 7. 已知限制（是「没做」，不是「做错了」）

1. **5 个账号口令是公开基线**（`admin123` 等），**且没有改密接口**。只适合演示环境。要改只能走 SQL：
   ```bash
   docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml exec mysql \
     mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e \
     "UPDATE talent_insight.sys_user SET password_hash='<60位BCrypt>' WHERE username='admin'"
   ```
   （`password_hash` 必须 60 字符、`$2a$10$` 开头。五个账号都要改，别只改 admin。）

2. **数据是空的**。种子只播了账号、角色、系统参数与字典；课程/企业/岗位/指标都没有业务数据，所以看板上多数指标显示「不可计算」——**这是空库的正确表现，不是算错**。
   包里**不含**演示数据脚本。需要演示数据时从代码仓库取 `deploy/prod/mock-data/{seed_demo.py, seed_teaching.py}`，并想办法连到库（本形态不发布 3306）：临时 `ports: ["3306:3306"]` 或起一个临时 python 容器接入同一 compose 网络。**这一路径未在交付形态实测过**，仅作方向。

3. **AI 功能不可用**。没有配置大模型密钥，所有 AI 相关能力按「不可用」降级：导入打标退化为表头别名匹配，「AI 建议」恒为不可用。界面上会明确显示该状态，**不是故障**。

4. **Elasticsearch 与 RocketMQ 未启用**（包里也没有）。语义变化：
   - 检索：Elasticsearch → MySQL 检索
   - 消息：RocketMQ → 进程内事件
   这是**降级**，不是等价替代：单机演示够用，多实例/高吞吐场景不成立。

5. **只监听 80，无 HTTPS**。生产形态是 443 + 自签证书 + hosts（`ti.talentinsight.local` / `admin.talentinsight.local`），本包故意不用那套——为了你打开就能看。

6. **没有定时备份**。`backup.sh` 刻意没打包（需要 cron + 目录属主处理），带上会让人误以为已经配了。

7. **单机单副本**，无高可用、无横向扩展。

---

## 8. 想在包里切换到「生产形态」

| 想要 | 怎么做 | 代价 |
|---|---|---|
| ES + RocketMQ | `--profile full up -d`，并把 `docker-compose.deliver.yml` 里 `ti-analysis` 的 `SPRING_PROFILES_INCLUDE` 改回 `db,es,mq` | 这两个镜像**不在包里**，需自行 pull；内存 7.9 → 11.7 GiB |
| HTTPS（443） | `bootstrap.sh --with-cert` 自签证书，改回 `prod.yml` 的 nginx 配置 | 还需要 `dist/` 与 `nginx.conf`，包里没有；且要改 hosts |
| 挂 jar 而非镜像 | 用 `prod.yml` 单文件 | 需要 `*-exec.jar`，且 `command` 不能清空（见 `deliver.yml` 文件头第 5 条） |

---

## 9. 停止、清空、重来

```bash
# 停止，保留数据
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml down

# 停止并清空数据（会删数据卷，不可恢复）
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml down -v
```

### ⚠️ 重新生成口令的唯一正确顺序

`bootstrap.sh --force` 换掉 11 条口令，但数据卷里还是旧账号。顺序错了会得到「MySQL 健康、collection 无限重启、报 Access denied」——看起来像密码写错，实际是没清卷。

```bash
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml down -v
./bootstrap.sh --force
docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml up -d
```

只想换 tag、不换口令：`./bootstrap.sh --tag 0.2.0`（已有 `.env` 时默认沿用它，不重生成）。

---

## 10. 核对「拿到的就是这批」

```bash
# 文件完整性：MANIFEST 的列序是「路径  大小  sha256」，不是 sha256sum 的默认列序
awk '/^\.\//{print $3"  "$1}' MANIFEST.txt | sha256sum -c -

# 10 个镜像及其构建时的真实 ID
grep -A12 '== 镜像' MANIFEST.txt
```

`MANIFEST.txt` 里镜像那一段的第三列是**构建时的镜像 ID**（`sha256:...`）。把它和 `docker images --no-trunc` 的输出对一遍：对得上，说明这个包就是那批构建产物，没被替换过。
