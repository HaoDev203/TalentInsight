#!/usr/bin/env bash
# =============================================================================
# deliver.sh — 在**构建机**上打出交付包（交付三步里的第 1 步的另一半）
#
# 这个脚本不部署任何东西。它在你的构建机上把「别人要跑的物」装进一个 tar：
#
#   ./deliver.sh --tag 0.1.0-SNAPSHOT
#   → dist/talentinsight-bundle/                    ← 目录树，可直接检查
#   → dist/talentinsight-bundle-0.1.0-SNAPSHOT.tar  ← 交给别人的那一个文件
#
# 包内结构（对方解压后就是这棵树）：
#   talentinsight-bundle/
#     images/base.tar.gz         10 个镜像（7 项目 + 3 中间件），docker load 即用
#     docker-compose.prod.yml    编排（运维自用形态，仍保留 443/全组件定义）
#     docker-compose.deliver.yml 交付叠加层（关 ES/RMQ、切镜像、80 直连）
#     .env.example               变量模板，bootstrap.sh 拿它生成 .env
#     bootstrap.sh               对方的第一条命令
#     initdb/01-bootstrap.sh     建库 + 建 ti_migrator（V2 那 6 条 CREATE USER 靠它）
#     MANIFEST.txt               清单与校验和（对方可核对「拿到的就是这批」）
#     README-DELIVER.md          对方看的四步
#
# ★ 镜像清单**不在这里写死**，而是问 compose 要（config --images）。
#   写死一份就是第二个权威：改了 tag、加了服务、砍了组件，清单必然漏一处，
#   而漏掉的那个在对方机器上表现为「up 时去 pull → pull access denied」。
#   实测：即使没有 .env，config --images 也能给出清单（只是 stderr 有未设置变量告警），
#   所以本脚本不需要 .env，也不需要自己维护那 12 个变量名。
#
# 用法：
#   ./deliver.sh                  # tag 取 .env 的 TI_IMAGE_TAG，没有则 0.1.0-SNAPSHOT
#   ./deliver.sh --tag 0.2.0
#   ./deliver.sh --no-images      # 只重组配置与脚本（秒级），沿用已有镜像包；无则产物改名 -files-only
#   ./deliver.sh --out /data/out  # 换个输出目录
#
# ★ 为什么不打 .tar.gz 外层：
#   images/base.tar.gz 已经在里面，外面再 gzip 一遍只多花几分钟 CPU、几乎不减小体积。
#   外层是纯 tar，对方用 `tar xf`（不是 xzf）。
# =============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

COMPOSE_PROD="docker-compose.prod.yml"
COMPOSE_DELIVER="docker-compose.deliver.yml"
ENV_EXAMPLE=".env.example"
BOOTSTRAP="bootstrap.sh"
INITDB="initdb"
BUNDLE_NAME="talentinsight-bundle"

IMAGE_TAG=""
OUT_ROOT="dist"
BUILD_IMAGES=1

die()  { printf '[deliver] 失败：%s\n' "$*" >&2; exit 1; }
warn() { printf '[deliver] 注意：%s\n' "$*" >&2; }
info() { printf '[deliver] %s\n' "$*"; }

while [ $# -gt 0 ]; do
  case "$1" in
    --tag)       [ $# -ge 2 ] || die "--tag 需要一个值"; IMAGE_TAG="$2"; shift 2 ;;
    --tag=*)     IMAGE_TAG="${1#--tag=}"; shift ;;
    --out)       [ $# -ge 2 ] || die "--out 需要一个值"; OUT_ROOT="$2"; shift 2 ;;
    --out=*)     OUT_ROOT="${1#--out=}"; shift ;;
    --no-images) BUILD_IMAGES=0; shift ;;
    -h|--help)   sed -n '3,40p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *)           die "未知参数：$1（--help 看用法）" ;;
  esac
done

# ---------------------------------------------------------------------------
# 第 0 步：前置
# ---------------------------------------------------------------------------
command -v docker >/dev/null 2>&1 || die "没有 docker 命令"
docker info >/dev/null 2>&1 || die "Docker 守护进程未运行"

for f in "$COMPOSE_PROD" "$COMPOSE_DELIVER" "$ENV_EXAMPLE" "$BOOTSTRAP"; do
  [ -e "$f" ] || die "缺少 $f —— 本脚本必须与 compose 文件在同一目录"
done
[ -d "$INITDB" ] || die "缺少 $INITDB/ —— 少了它对方建不出库（V2 报 1227）"

# tag 的优先级：--tag > .env 的 TI_IMAGE_TAG > 默认
if [ -z "$IMAGE_TAG" ]; then
  if [ -f ".env" ]; then
    IMAGE_TAG="$(awk -F= '/^TI_IMAGE_TAG=/{print $2}' .env | tr -d ' \r')"
  fi
fi
[ -n "$IMAGE_TAG" ] || IMAGE_TAG="0.1.0-SNAPSHOT"
info "打包 tag：$IMAGE_TAG"

# ---------------------------------------------------------------------------
# 第 1 步：从 compose 取镜像清单（不给它 .env 也能取，见文件头）
# ---------------------------------------------------------------------------
# stderr 会有「变量未设置」告警：我们只要 --images，空白值不影响结果。
# 但告警数要报出来 —— 22 条是「没 .env」的正常量，多出来的说明有人加了新变量而
# .env.example 没跟着加（那会让对方 bootstrap 生成的 .env 缺一项）。
IMAGES_TO_SHIP="$(
  TI_IMAGE_TAG="$IMAGE_TAG" \
  docker compose -f "$COMPOSE_PROD" -f "$COMPOSE_DELIVER" config --images 2>/tmp/deliver-compose.err \
  | sort
)" || { cat /tmp/deliver-compose.err >&2; die "compose config --images 失败"; }

WARN_COUNT="$(grep -c 'not set' /tmp/deliver-compose.err 2>/dev/null || echo 0)"
rm -f /tmp/deliver-compose.err
[ -n "$IMAGES_TO_SHIP" ] || die "镜像清单为空（compose 叠加解析异常）"

info "镜像数：$(printf '%s\n' "$IMAGES_TO_SHIP" | wc -l)（$WARN_COUNT 条变量未设置告警属正常）"

# ---------------------------------------------------------------------------
# 第 2 步：逐个核对存在性 + 架构
# ---------------------------------------------------------------------------
# 不做存在性检查就 save，docker 会报 "No such image"，而那是在打包 3 GB 的中途
# 才出现 —— 前面已经写了几百 MB 临时文件。先查，代价是 10 次 inspect。
MISSING=""
ARCH_LIST=""
while IFS= read -r img; do
  [ -n "$img" ] || continue
  if ! docker image inspect "$img" >/dev/null 2>&1; then
    MISSING="$MISSING $img"
    continue
  fi
  arch="$(docker image inspect --format '{{.Architecture}}/{{.Os}}' "$img")"
  case " $ARCH_LIST " in
    *" $arch "*) ;;
    *) ARCH_LIST="$ARCH_LIST $arch" ;;
  esac
done <<< "$IMAGES_TO_SHIP"

if [ -n "$MISSING" ]; then
  warn "以下镜像本地不存在：$MISSING"
  die "先构建出来再打包（见 Dockerfile / docker-compose.build.yml）"
fi
[ "$(printf '%s' "$ARCH_LIST" | wc -w)" -eq 1 ] || die "镜像架构不一致：$ARCH_LIST（对方机器只能跑其中一半）"
info "架构：$(echo "$ARCH_LIST" | tr -d ' ')"
case "$ARCH_LIST" in
  *arm64*|*aarch64*) warn "镜像是 arm64 —— 对方若是 x86_64 机器会报 exec format error，必须重新构建" ;;
  *amd64*)           info "amd64：对方若是 M 系 Mac，需对方自行 buildx --platform linux/amd64 重建" ;;
esac

# ---------------------------------------------------------------------------
# 第 3 步：组装目录树
# ---------------------------------------------------------------------------
STAGE="$OUT_ROOT/$BUNDLE_NAME"
mkdir -p "$OUT_ROOT"
# ★ --no-images 时先把上一版镜像包**挪出去**再清树。
#   否则 rm -rf 会把它一起删掉，然后打出一个不含镜像的 tar 覆盖掉原来完整那个 ——
#   文件名还是「交付包」，内容却不可用。这个坑本轮真踩过（1.1 GB → 80 K）。
PREV_IMG=""
if [ "$BUILD_IMAGES" -eq 0 ] && [ -f "$STAGE/images/base.tar.gz" ]; then
  PREV_IMG="$OUT_ROOT/.prev-base.tar.gz"
  mv "$STAGE/images/base.tar.gz" "$PREV_IMG"
fi
# 只清本脚本自己产出的那棵树，不碰 dist/ 下的其它东西
rm -rf "$STAGE"
mkdir -p "$STAGE/images"

if [ -n "$PREV_IMG" ]; then
  mv "$PREV_IMG" "$STAGE/images/base.tar.gz"
  info "沿用已有镜像包：$(du -m "$STAGE/images/base.tar.gz" | cut -f1) MB"
fi

cp "$COMPOSE_PROD" "$COMPOSE_DELIVER" "$ENV_EXAMPLE" "$STAGE/"
cp -R "$INITDB" "$STAGE/"
cp "$BOOTSTRAP" "$STAGE/"
# backup.sh / restore-drill.sh 刻意不打包：交付形态默认不启用定时备份（需 cron + uid 999
# 目录属主），带上只会让人以为「已经配了备份」。README 里写明这一点。
if [ -f "README-DELIVER.md" ]; then
  cp "README-DELIVER.md" "$STAGE/"
else
  warn "没有 README-DELIVER.md（对方不知道该按什么顺序做，记得补）"
fi

# ★ scp / Windows 过来的文件经常丢掉可执行位（本机 Windows 上看不出这点）。
#   对方拿到包后第一件事就是 ./bootstrap.sh，没 +x 会得到 Permission denied。
chmod +x "$STAGE/$BOOTSTRAP" "$STAGE/$INITDB"/*.sh 2>/dev/null || true
[ -x "$STAGE/$BOOTSTRAP" ] || die "staging 里 $BOOTSTRAP 仍不可执行"

info "目录树已组装：$STAGE"

# ---------------------------------------------------------------------------
# 第 4 步：docker save + gzip（流式，不落地中间 tar）
# ---------------------------------------------------------------------------
# 先 save 成 tar 再 gzip，需要约 2 倍磁盘；直接管道只占压缩后的体积。
# 写到 *.tmp 再改名：中途失败（磁盘满、镜像层缺失）不会留下一个看起来正常的文件。
if [ "$BUILD_IMAGES" -eq 1 ]; then
  NEED_MB=4096
  AVAIL_MB="$(df -Pm "$OUT_ROOT" | awk 'NR==2{print $4}')"
  [ "$AVAIL_MB" -ge "$NEED_MB" ] || die "输出目录只剩 ${AVAIL_MB} MB，至少需要 ${NEED_MB} MB"
  info "磁盘剩余 ${AVAIL_MB} MB，开始 save（约 3 GB，几分钟）"

  # pigz 有就用：gzip 单线程约 50 MB/s，pigz 能吃满核心
  if command -v pigz >/dev/null 2>&1; then
    GZ="pigz -6"
  else
    GZ="gzip -6"
  fi
  info "压缩方式：$GZ"

  TMP_IMG="$STAGE/images/base.tar.gz.tmp"
  # shellcheck disable=SC2086  # $IMAGES_TO_SHIP 必须按行拆成多个参数
  printf '%s\n' "$IMAGES_TO_SHIP" | tr '\n' ' ' | xargs docker save \
    | $GZ > "$TMP_IMG"
  # pipeline 失败时 set -o pipefail 会拦在上一步；这里再验一次完整性
  gzip -t "$TMP_IMG" || die "压缩包校验失败（gzip -t）"
  mv "$TMP_IMG" "$STAGE/images/base.tar.gz"
  info "镜像包完成：$(du -m "$STAGE/images/base.tar.gz" | cut -f1) MB"
fi

# ---------------------------------------------------------------------------
# 第 5 步：MANIFEST.txt（对方核对用，也是「这批镜像到底是什么」的唯一记录）
# ---------------------------------------------------------------------------
MANIFEST="$STAGE/MANIFEST.txt"
{
  echo "# TalentInsight 交付包清单"
  echo "# 生成时间：$(date -Is)"
  echo "# 构建机：$(hostname) / $(uname -m) / $(docker info --format '{{.Driver}}' 2>/dev/null)"
  echo "# 镜像 tag：$IMAGE_TAG"
  # 源码树常不是 git 仓库（构建机只放了解压后的源码），那就明确写 unknown，不猜
  echo "# 源码提交：$(git rev-parse --short HEAD 2>/dev/null || echo 'unknown（构建机不是 git 仓库）')"
  echo
  echo "== 镜像（docker load -i images/base.tar.gz 之后应全部存在）=="
  # ★ 不要在这里写 awk 的字面格式串嵌套在 $() 里：`awk '{printf \"%6.0f\"}'` 在
  #   单引号内是「反斜杠+引号」，awk 当语法错处理并静默输出空串 —— 表现是清单里
  #   大小那一列整列空白，而脚本一路显示成功。先取值、再格式化。
  while IFS= read -r img; do
    [ -n "$img" ] || continue
    sz="$(docker image inspect --format '{{.Size}}' "$img" 2>/dev/null)"
    sz="$(printf '%s' "$sz" | awk '{printf "%6.0f MB", $1/1024/1024}')"
    # 用 .Id 而不是 RepoDigests：本地 build 出来的镜像 RepoDigests 不可靠
    # （containerd 存储下可能返回「名字@镜像ID」这种非真实 digest）
    id="$(docker image inspect --format '{{.Id}}' "$img" 2>/dev/null || echo '-')"
    printf '%-46s %-12s %s\n' "$img" "$sz" "$id"
  done <<< "$IMAGES_TO_SHIP"
  echo
  echo "== 文件 =="
  ( cd "$STAGE" && find . -type f ! -name MANIFEST.txt | sort | while read -r f; do
      printf '%-34s %s  %s\n' "$f" "$(du -h "$f" | cut -f1)" "$(sha256sum "$f" | cut -d' ' -f1)"
    done )
} > "$MANIFEST"
info "清单：$MANIFEST"

# ---------------------------------------------------------------------------
# 第 6 步：外层 tar
# ---------------------------------------------------------------------------
# 纯 tar，不 gzip：里面已经是 base.tar.gz，外层再压一遍只费 CPU。
TARBALL="$OUT_ROOT/${BUNDLE_NAME}-${IMAGE_TAG}.tar"
# ★ 缺镜像包时**绝不**用交付包的文件名：那会得到一个「看起来是交付包、
#   对方 load 时才发现里面没有镜像」的文件。--no-images 只用于检查目录树，
#   所以给它一个自解释的名字。
if [ ! -f "$STAGE/images/base.tar.gz" ]; then
  TARBALL="$OUT_ROOT/${BUNDLE_NAME}-${IMAGE_TAG}-files-only.tar"
  warn "本次不含镜像（--no-images 且无既有 images/base.tar.gz）"
  warn "产物改名为 $(basename "$TARBALL") —— 它**不能**当交付包发出去"
fi
rm -f "$TARBALL"
tar -cf "$TARBALL" -C "$OUT_ROOT" "$BUNDLE_NAME"
info "交付包：$TARBALL（$(du -m "$TARBALL" | cut -f1) MB）"
echo
echo "  sha256  $(sha256sum "$TARBALL" | cut -d' ' -f1)"
echo
cat <<TXT
[deliver] 完成。对方那边：

  tar xf $(basename "$TARBALL") && cd $BUNDLE_NAME
  docker load -i images/base.tar.gz   # 载入 $(printf '%s\n' "$IMAGES_TO_SHIP" | wc -l) 个镜像
  ./bootstrap.sh                      # 生成 .env、建目录、改写入权限、校验镜像
  docker compose -f $COMPOSE_PROD -f $COMPOSE_DELIVER up -d

（顺序不能反：bootstrap.sh 的第 4 步要用真实应用镜像探测日志目录写入权限，
 镜像没 load 它会直接退出并提示先 docker load）
TXT
