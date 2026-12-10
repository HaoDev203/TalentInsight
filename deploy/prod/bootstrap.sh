#!/usr/bin/env bash
# =============================================================================
# bootstrap.sh — 交付形态的一次性准备（交付四步里的第 3 步）
#
#   tar xf talentinsight-bundle.tar && cd bundle
#   docker load -i images/base.tar.gz          ← 必须在下一步之前：第 4 步要用镜像探测写入权限
#   ./bootstrap.sh                                        ← 本脚本
#   docker compose -f docker-compose.prod.yml -f docker-compose.deliver.yml up -d
#
# 用法：
#   ./bootstrap.sh                # 默认：tag=0.1.0-SNAPSHOT
#   ./bootstrap.sh --tag 0.2.0    # 指定镜像 tag（须与 docker load 出来的逐字一致）
#   ./bootstrap.sh --force        # 已有 .env 也重新生成口令（★ 必须同时清数据卷）
#   ./bootstrap.sh --skip-chown   # 跳过写入权限准备（★ 日志会全丢，仅演示机用）
#   ./bootstrap.sh --with-cert    # 额外自签 443 证书（只有 prod.yml 的 443 形态会读）
#   ./bootstrap.sh --help
#
# 它做五件事，顺序是敏感的：.env 没生成就跑 compose config，报错会是「变量为空」
# 而不是「你还没准备 .env」；镜像没确认就做写入探测，探测会因「镜像不存在」失败，
# 看起来像权限问题。
#   0. 前置检查（docker / compose >= 2.24 / 守护进程 / openssl）
#   1. 生成 .env（11 条口令令牌随机）
#   2. 建 4 个挂载目录
#   3. 校验 compose 叠加可解析、且重型中间件确实没被启用
#   4. 校验 7 个项目镜像已 load（tag 与 .env 一致）
#   5. 准备写入权限（logs/import/files 要能被容器内 UID 10001 写入）
#
# ★ 为什么要有这个脚本（而不是把值写进 compose）：
#   plan 9.1 决定 1 —— 口令不出现在版本库里。11 条口令/令牌必须**在部署机上**生成，
#   模板（.env.example）里只能有 CHANGE_ME 占位符。问题是「复制模板、逐行改 20 行」
#   这件事，真实交付里 100% 会被跳过或被改成一套重复口令 —— 前者 up 起不来，
#   后者把「账号隔离」退化成「同一个秘密的 11 个别名」。
#
# ★ 本脚本不做的三件事（避免承诺半成品）：
#   · 不 docker load 镜像 —— 那一步在本脚本**之前**（第 4 步要用镜像探测写入权限），
#     本脚本只校验它已就绪、且 tag 与 .env 一致
#   · 不 up —— 起服务后首屏 502（Nacos 注册未完成）是正常过程，不该由脚本替你判断
#   · 不灌演示数据 —— mock-data/seed_*.py 要 docker exec 进容器跑，属可选的演示增强
# =============================================================================

set -euo pipefail

# ---------------------------------------------------------------------------
# 位置与参数
# ---------------------------------------------------------------------------
# 所有相对路径（./logs、./initdb、.env）都以**本脚本所在目录**为基准，
# 而不是调用者的当前目录：compose 的 .env 与相对挂载路径都按 compose 文件所在目录
# 解析，从别处 `bash deploy/prod/bootstrap.sh` 会让两者错位。
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

COMPOSE_PROD="docker-compose.prod.yml"
COMPOSE_DELIVER="docker-compose.deliver.yml"
ENV_FILE=".env"
ENV_EXAMPLE=".env.example"
INITDB_DIR="./initdb"
LOG_DIR="./logs"
BACKUP_DIR="./backup"
IMPORT_DIR="./import"
FILE_DIR="./files"
CERT_DIR="./certs"

IMAGE_TAG="0.1.0-SNAPSHOT"
FORCE=0
SKIP_CHOWN=0
WITH_CERT=0
OWNER_METHOD=""

# 应用容器在镜像里以 UID/GID 10001 运行（见 Dockerfile 的 groupadd/useradd）。
# 写死在这里而不是查镜像：属主修正发生在「镜像可能还没 load」的时刻，
# 而且它是一个**部署契约**（镜像换 UID 就必须同步改这里与 compose）。
APP_UID=10001

die()  { printf '[bootstrap] 失败：%s\n' "$*" >&2; exit 1; }
warn() { printf '[bootstrap] 注意：%s\n' "$*" >&2; }
info() { printf '[bootstrap] %s\n' "$*"; }

while [ $# -gt 0 ]; do
  case "$1" in
    --tag)        [ $# -ge 2 ] || die "--tag 需要一个值"; IMAGE_TAG="$2"; shift 2 ;;
    --tag=*)      IMAGE_TAG="${1#--tag=}"; shift ;;
    --force)      FORCE=1; shift ;;
    --skip-chown) SKIP_CHOWN=1; shift ;;
    --with-cert)  WITH_CERT=1; shift ;;
    -h|--help)    sed -n '3,32p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *)            die "未知参数：$1（--help 看用法）" ;;
  esac
done

# ---------------------------------------------------------------------------
# 第 0 步：前置检查 —— 宁可在这里直说，也不要让 up 报一个指向别处的错
# ---------------------------------------------------------------------------
command -v docker >/dev/null 2>&1 || die "没有 docker 命令"

# Compose 插件版本：deliver.yml 用了 !override（volumes / command / ports 整个替换），
# 它要求 Compose >= 2.24。低版本不认这个标签，会**当普通覆盖处理**——
# 表现不是报错，而是 jar 挂载没被删掉 → 容器报 Invalid or corrupt jarfile。
COMPOSE_VER="$(docker compose version --short 2>/dev/null | tr -d 'v\n' || true)"
[ -n "$COMPOSE_VER" ] || die "docker compose 不可用（Docker Desktop / docker-compose-plugin 未安装）"

# 版本比较必须逐段按数值比，不能用 sort -V 取最小值再比字符串：
# 那样只对「2.20 < 2.24」成立，碰到 3.x / 5.x（Compose 已发到 v5）会把新版判成过低。
ver_ge() {
  awk -v a="$1" -v b="$2" 'BEGIN{
    n=split(a,x,"."); m=split(b,y,".")
    for (i=1; i<=(n>m?n:m); i++) {
      p=(i<=n?x[i]+0:0); q=(i<=m?y[i]+0:0)
      if (p>q) exit 0
      if (p<q) exit 1
    }
    exit 0
  }'
}
ver_ge "$COMPOSE_VER" "2.24.0" || die "Compose 版本过低：$COMPOSE_VER（!override 需要 >= 2.24）"
info "Compose 版本 $COMPOSE_VER"

# 守护进程必须真的在跑：docker CLI 存在不代表引擎起来（Docker Desktop 未启动时，
# compose config 能过、compose up 会在连 socket 时失败）
docker info >/dev/null 2>&1 || die "Docker 守护进程未运行（先启动 Docker，再重跑本脚本）"

for f in "$COMPOSE_PROD" "$COMPOSE_DELIVER" "$ENV_EXAMPLE"; do
  [ -f "$f" ] || die "缺少 $f —— 本脚本必须与 compose 文件在同一目录"
done

command -v openssl >/dev/null 2>&1 || die "没有 openssl（用于生成口令）；Debian/Ubuntu: apt install openssl"

# ---------------------------------------------------------------------------
# 第 1 步：生成 .env
# ---------------------------------------------------------------------------
# 生成规则（两条都是踩过的坑）：
#   ① 口令只用 [A-Za-z0-9] 32 位，**不含** + / = " ' $ # 空格。
#      base64 原样当口令会撞三类问题：SQL 单引号截断（initdb 脚本里是 '${...}'）、
#      shell 引用、.env 里 `#` 之后被当注释（口令末尾加个 # 就静默丢半截）。
#   ② Nacos 的 token 反过来**必须**是 base64：它的长度校验按「原文 >= 32 字节」算，
#      直接塞 32 位明文会被判定太短、启动报 token 解析失败。
gen_pwd() {
  local s
  s="$(openssl rand -base64 96 | tr -dc 'A-Za-z0-9' | cut -c1-32)"
  [ "${#s}" -eq 32 ] || die "随机口令生成失败（openssl 输出异常）"
  printf '%s' "$s"
}

# 只改 key=value 里的 value，保持 .env.example 的行序与注释不动。
# 用 index() 而不是正则：key 里含下划线不会误伤；判定条件是「key 后紧跟 =」，
# 所以 TI_DB_PASSWORD 不会误改 TI_DB_PASSWORD_COLLECTION。
# ★ 临时文件在 umask 077 的子 shell 里创建：否则 `mv` 换回来的文件按 umask 002
#   落地成 664，前面那句 chmod 600 被静默冲掉 —— 一个存着 11 条口令的文件
#   变成同机其他用户可读，而脚本输出仍然写着「权限 600」。
env_set() {
  local k="$1" v="$2"
  ( umask 077
    awk -v k="$k" -v v="$v" '
      index($0, k"=") == 1 { print k"="v; done=1; next }
      { print }
      END { if (!done) print k"="v }
    ' "$ENV_FILE" > "$ENV_FILE.tmp"
  )
  mv "$ENV_FILE.tmp" "$ENV_FILE"
  chmod 600 "$ENV_FILE"
}

if [ -f "$ENV_FILE" ] && [ "$FORCE" -eq 0 ]; then
  # 已有 .env 就**不覆盖**：口令变了但数据卷还在，等于把「ti_collection 的账号口令」
  # 换成另一串 → collection 连库 Access denied、反复重启，而 MySQL 本身健康。
  # 这种「看起来是密码错、实际是没清卷」最难归因，所以默认沿用以外的做法都要显式要求。
  info "已存在 $ENV_FILE —— 沿用它，不重新生成口令"
  info "（要用 --force 重生成：那必须同时 docker compose ... down -v 清空数据卷，"
  info "  否则新口令与卷里的旧账号不一致 → ti-collection 连库 Access denied、无限重启）"
else
  if [ -f "$ENV_FILE" ]; then
    warn "--force：覆盖已有 $ENV_FILE，全部口令将变更（旧数据卷会连不上，须 down -v）"
  fi
  cp "$ENV_EXAMPLE" "$ENV_FILE"
  chmod 600 "$ENV_FILE"   # 口令文件对同机其他用户不可读

  env_set MYSQL_ROOT_PASSWORD         "$(gen_pwd)"
  env_set TI_MIGRATOR_PASSWORD        "$(gen_pwd)"
  # 6 个运行账号各一条：账号隔离的实质是秘密隔离（见 .env.example 顶部）
  env_set TI_DB_PASSWORD_COLLECTION   "$(gen_pwd)"
  env_set TI_DB_PASSWORD_GOVERNANCE   "$(gen_pwd)"
  env_set TI_DB_PASSWORD_ANALYSIS     "$(gen_pwd)"
  env_set TI_DB_PASSWORD_RESOURCE     "$(gen_pwd)"
  env_set TI_DB_PASSWORD_REPORT       "$(gen_pwd)"
  env_set TI_DB_PASSWORD_SYSTEM       "$(gen_pwd)"
  env_set NACOS_AUTH_IDENTITY_KEY     "$(gen_pwd)"
  env_set NACOS_AUTH_IDENTITY_VALUE   "$(gen_pwd)"
  env_set NACOS_AUTH_TOKEN            "$(openssl rand -base64 48 | tr -d '\n')"
  env_set TI_IMAGE_TAG                "$IMAGE_TAG"
  info "已生成 $ENV_FILE（11 条口令/令牌随机，权限 600）"
fi

# 占位符残留检查：少填一项，up 时表现为「用 CHANGE_ME 当口令」——
# mysql 能起来、应用连不上，报 Access denied，看不出是漏填。
if grep -q 'CHANGE_ME' "$ENV_FILE"; then
  grep -n 'CHANGE_ME' "$ENV_FILE" >&2
  die "上面这些变量还是占位符，请填真实值（或用 --force 重新生成）"
fi

# tag 一致性：--tag 只写进 .env；已有 .env 时沿用旧值，所以要显式说明以谁为准。
EFFECTIVE_TAG="$(awk -F= '/^TI_IMAGE_TAG=/{print $2}' "$ENV_FILE" | tr -d ' \r')"
[ -n "$EFFECTIVE_TAG" ] || die "$ENV_FILE 里没有 TI_IMAGE_TAG"
if [ "$EFFECTIVE_TAG" != "$IMAGE_TAG" ]; then
  warn ".env 里的 TI_IMAGE_TAG=$EFFECTIVE_TAG，与 --tag $IMAGE_TAG 不同 —— 以 .env 为准"
  warn "要换 tag：--force 重写 .env，或手工改 .env 那一行"
fi

# ---------------------------------------------------------------------------
# 第 2 步：建挂载目录
# ---------------------------------------------------------------------------
# 必须在 up **之前**建。原因不是「docker 不会建目录」——它会，但以 root 建，
# 属主 0:0、权限 755。容器里的 10001 写不进去，而 10001 不是 root，
# 于是「目录存在、但一个字节都写不了」，比目录不存在更难查。
for d in "$LOG_DIR" "$BACKUP_DIR" "$IMPORT_DIR" "$FILE_DIR"; do
  mkdir -p "$d"
done
[ -d "$INITDB_DIR" ] || die "缺少 $INITDB_DIR —— 少了它 V2 的 6 条 CREATE USER 报 1227，Flyway 卡在 V2"

# ---------------------------------------------------------------------------
# 第 3 步：compose 叠加可解析性
# ---------------------------------------------------------------------------
# config 不启动任何容器，只做「读 .env → 叠加 → 输出最终配置」。
# 放在 up 之前，是为了把「变量没填 / yaml 缩进错 / !override 未被支持」
# 这三类错误按它们**本来**的样子报出来，而不是变成 up 时的某个服务启动失败。
if ! docker compose -f "$COMPOSE_PROD" -f "$COMPOSE_DELIVER" config -q 2>/tmp/ti-bootstrap-compose.err; then
  cat /tmp/ti-bootstrap-compose.err >&2
  rm -f /tmp/ti-bootstrap-compose.err
  die "compose 叠加解析失败（上面的报错已指向具体行）"
fi
rm -f /tmp/ti-bootstrap-compose.err
info "compose 叠加解析通过"

# 服务清单自检：ES 与 RocketMQ 必须**不在**默认清单里。
# 它们还在，说明 deliver.yml 的 profiles 没生效 —— 内存会从 8 GiB 涨到 11.7 GiB，
# 16G 机器上被 OOM kill（容器 Exited 137），而看起来像「应用崩了」。
SERVICES="$(docker compose -f "$COMPOSE_PROD" -f "$COMPOSE_DELIVER" config --services | tr '\n' ' ')"
for heavy in elasticsearch rocketmq-namesrv rocketmq-broker; do
  case " $SERVICES " in
    *" $heavy "*) die "$heavy 仍在默认清单里（deliver.yml 的 profiles 未生效）" ;;
  esac
done
info "默认启动服务：$(echo "$SERVICES" | sed 's/ *$//')"

# ---------------------------------------------------------------------------
# 第 4 步：镜像是否已经 load
# ---------------------------------------------------------------------------
# 镜像清单**不在这里抄一遍**，而是问 compose 要（config --images）：
# 抄一份清单就是第二个权威，改 tag 或改名时必然漏一处。
IMAGES="$(docker compose -f "$COMPOSE_PROD" -f "$COMPOSE_DELIVER" config --images)"
MISSING_LOCAL=""
MISSING_PULL=""
for img in $IMAGES; do
  docker image inspect "$img" >/dev/null 2>&1 && continue
  case "$img" in
    # 项目镜像只存在于交付包里，registry 上没有 → 拉不到就是硬失败
    talentinsight/*) MISSING_LOCAL="$MISSING_LOCAL $img" ;;
    # 公共镜像可以现拉（校园网可能很慢，但那是「慢」不是「不可能」）
    *)               MISSING_PULL="$MISSING_PULL $img" ;;
  esac
done
if [ -n "$MISSING_LOCAL" ]; then
  warn "以下项目镜像本地不存在：$MISSING_LOCAL"
  die "先执行：docker load -i images/base.tar（tag 必须是 $EFFECTIVE_TAG，否则 up 会去 pull）"
fi
# 只用 if，不用 `[ ... ] && warn`：后者在 set -e 下「条件不成立」时整条 AND 列表
# 返回 1，行为依赖 bash 对「非最后一个命令不触发 set -e」的实现细节，不应依赖。
if [ -n "$MISSING_PULL" ]; then
  warn "以下公共镜像将在线拉取：$MISSING_PULL"
fi
info "7 个项目镜像已就绪（tag $EFFECTIVE_TAG）"

# ---------------------------------------------------------------------------
# 第 5 步：写入权限准备（本脚本最容易「看起来做了、其实没做」的一步）
# ---------------------------------------------------------------------------
# compose 挂的是 ${LOG_ROOT}:/app/logs，宿主机目录属主是部署用户（通常 1000），
# 容器内是 10001（Dockerfile 里 useradd）。不处理的后果**不是启动失败**：
#   应用照常启动、接口照常响应、健康检查全绿，只是**日志一条都没有**，
#   只在容器 stderr 里闪一条 permission denied —— 演示现场根本发现不了。
# import/files 同理：导入的原始文件、课程资源都由 10001 写入。
#
# ★ 三级方案，而不是「一句 sudo chown」：
#   第 1/2 级  chown -R 10001:10001（需要 root 或免密 sudo）——最干净
#   第 3 级    setfacl 给 10001 加 ACL —— **不需要 root**，因为目录属主就是部署用户
#   为什么第 3 级成立：容器与宿主机共用同一个内核，POSIX ACL 照样生效（已在 ext4
#   上实测：setfacl 后以 -u 10001 起容器，写入成功）。必须同时设 **default ACL**：
#   只给目录本身写权限的话，容器内新建的子目录不继承 ACL，第二轮写入又被拒。
#   三级全失败才退出 —— 因为「静默没有日志」比「明确失败」糟得多。
LOCK_DIRS="$LOG_DIR $IMPORT_DIR $FILE_DIR"

# 真实写入探测：比看属主 / 看 getfacl 可信。getfacl 显示 ACL 但挂载带 noacl、
# 或文件系统不支持 ACL 时照样不生效；只有真的以 10001 写一次才知道。
probe_write() {
  local dir_abs
  dir_abs="$(cd "$1" && pwd)"
  docker run --rm --user "$APP_UID" \
    -v "$dir_abs:/probe" \
    --entrypoint sh "talentinsight/ti-gateway:$EFFECTIVE_TAG" \
    -c 'touch /probe/.ti-write-probe && rm -f /probe/.ti-write-probe' >/dev/null 2>&1
}

owner_uid() {
  stat -c '%u' "$1" 2>/dev/null || stat -f '%u' "$1" 2>/dev/null || echo unknown
}

prepare_write_access() {
  local dir="$1"
  probe_write "$dir" && { OWNER_METHOD="${OWNER_METHOD}chown-already "; return 0; }

  if [ "$(id -u)" -eq 0 ]; then
    chown -R "$APP_UID:$APP_UID" "$dir"
  elif sudo -n true 2>/dev/null; then
    sudo -n chown -R "$APP_UID:$APP_UID" "$dir"
  fi
  if probe_write "$dir"; then
    OWNER_METHOD="${OWNER_METHOD}chown($(owner_uid "$dir")) "
    return 0
  fi

  if command -v setfacl >/dev/null 2>&1; then
    setfacl -m "u:$APP_UID:rwx" -m "d:u:$APP_UID:rwx" "$dir" 2>/dev/null || true
    if probe_write "$dir"; then
      OWNER_METHOD="${OWNER_METHOD}acl "
      return 0
    fi
  fi
  return 1
}

if [ "$SKIP_CHOWN" -eq 1 ]; then
  warn "--skip-chown：写入权限未准备，容器以 $APP_UID 写入 —— **日志会全丢**"
else
  for d in $LOCK_DIRS; do
    if ! prepare_write_access "$d"; then
      warn "无法让容器内 UID $APP_UID 写入 $d（当前 UID $(id -u)，无 root、ACL 也不可用）"
      warn "请手工二选一后重跑本脚本："
      warn "  sudo chown -R $APP_UID:$APP_UID $d"
      warn "  sudo setfacl -m u:$APP_UID:rwx -m d:u:$APP_UID:rwx $d   # 或 apt install acl"
      warn "仅演示、不看日志时可加 --skip-chown（会自动跳过这个检查）"
      die "写入权限未就绪，拒绝继续（否则得到一套「能跑但没有日志」的部署）"
    fi
  done
  info "写入权限就绪：$(echo "$OWNER_METHOD" | sed 's/ *$//')"
  # chown 与 acl 的差别对运维有实际影响（ls -l 看到的是 1000 还是 10001），要说清
  case "$OWNER_METHOD" in
    *acl*) info "说明：无 root 权限，改用 ACL 授权；目录属主仍是 $(id -un)，日志文件属主会是 $APP_UID" ;;
  esac
fi

# ---------------------------------------------------------------------------
# 第 6 步（可选）：自签证书
# ---------------------------------------------------------------------------
# 交付形态的 nginx 只 listen 80（frontend 镜像内置的 fallback 站点），
# **不读证书** —— 所以默认不生成。只有想用 prod.yml 的 443 形态时才需要。
if [ "$WITH_CERT" -eq 1 ]; then
  mkdir -p "$CERT_DIR"
  if openssl req -x509 -nodes -newkey rsa:2048 -days 825 \
      -keyout "$CERT_DIR/server.key" -out "$CERT_DIR/server.crt" \
      -subj "/CN=ti.talentinsight.local" \
      -addext "subjectAltName=DNS:ti.talentinsight.local,DNS:admin.talentinsight.local" >/dev/null 2>&1; then
    chmod 600 "$CERT_DIR/server.key"
    info "已自签证书：$CERT_DIR/server.crt（浏览器会提示不受信任，点继续即可）"
    warn "443 形态还要 dist/ 与 app/*.jar，本脚本不准备这两项（那是 prod.yml 的形态）"
  else
    warn "自签证书失败（openssl 版本过旧？-addext 需 1.1.1+），跳过"
  fi
fi

# ---------------------------------------------------------------------------
# 完成：打印下一步与访问地址
# ---------------------------------------------------------------------------
IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
[ -n "${IP:-}" ] || IP="<本机IP>"

cat <<TXT

[bootstrap] 准备完成。

  访问地址   http://$IP/
  镜像 tag   $EFFECTIVE_TAG
  日志目录   $LOG_DIR（容器内即 /app/logs，写入身份 $APP_UID）

  下一步：
    docker compose -f $COMPOSE_PROD -f $COMPOSE_DELIVER up -d
    docker compose -f $COMPOSE_PROD -f $COMPOSE_DELIVER ps   # 等 mysql/redis/nacos 变 healthy，首次 2~4 分钟

  首次启动的两条正常现象（不是故障）：
    · 首屏 502 —— Nacos 注册未完成，网关暂无实例；等 30~60 秒刷新即可
    · ti-collection 先重启一两次 —— Flyway 正在跑 V1→V19，最后一条 Started 才算稳

  停止（保留数据）：docker compose -f $COMPOSE_PROD -f $COMPOSE_DELIVER down
  连数据一起清空：  docker compose -f $COMPOSE_PROD -f $COMPOSE_DELIVER down -v   ← 会删卷

TXT

# backup 目录的属主是另一回事：备份由 mysql 容器（uid 999）写入，
# 宿主机目录属主若为 1000，backup.sh 会写失败。默认交付不启用定时备份，
# 所以这里只提示、不改（改成 999 会让「部署用户手工拷贝备份文件」变麻烦）。
info "提示：启用 backup.sh 时需 sudo chown 999 $BACKUP_DIR（mysql 容器以 uid 999 写入）"
