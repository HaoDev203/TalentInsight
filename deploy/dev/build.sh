#!/usr/bin/env bash
# =============================================================================
# build.sh — 在宿主机产出可部署产物（tasks 1.6.3，plan 9.1 决定 1）
#
# 核心约束：**不在虚机内跑 mvn / npm**。
#   虚机只有 8 vCPU / 8 GiB，且磁盘可用 18 GB。在虚机里构建的代价是：
#   构建时与 7 个 JVM 抢内存（表现为随机 OOM 或极慢）、Maven 仓库再占 1~2 GB、
#   以及「构建缓存」这一类本该为 0 的磁盘增量。故构建与运行彻底分离。
#
# 产物去向：deploy/dev/app/*-exec.jar，由 docker-compose.yml 以只读方式挂进容器。
#
# ⚠ 必须取 *-exec.jar，不能取薄 jar。
#   Spring Boot 插件 repackage 前的那枚 jar 没有 Main-Class / Start-Class 清单，
#   `java -jar` 会报 "no main manifest attribute"。两者文件名只差一个后缀，
#   在部署脚本里取错的代价是一次完整的部署失败与半小时排查。
# =============================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
APP_DIR="$ROOT/deploy/dev/app"
MODULES=(ti-gateway ti-collection ti-governance ti-analysis ti-resource ti-report ti-system)

echo "==> 构建根目录：$ROOT"

# 清掉旧产物：残留的 jar 会让「这次构建到底产出了什么」变得不可判断
mkdir -p "$APP_DIR"
rm -f "$APP_DIR"/*.jar

echo "==> mvn clean package（跳过测试：测试由 verify 阶段单独负责）"
cd "$ROOT"
mvn -T1C clean package -DskipTests

echo "==> 收集 7 个可执行 jar"
for m in "${MODULES[@]}"; do
  src="$ROOT/$m/target/$m-0.1.0-SNAPSHOT-exec.jar"
  if [[ ! -f "$src" ]]; then
    echo "!! 缺少 $src" >&2
    echo "   薄 jar 不可部署；若只有薄 jar，说明 spring-boot-maven-plugin 没执行 repackage" >&2
    exit 1
  fi
  # 拷贝时去掉版本号：compose 挂的是固定名 ./app/<模块>-exec.jar。
  # 保留版本号会让两边契约不一致，而 Docker 对「不存在的绑定挂载源」的处理是
  # **创建一个空目录**，于是容器里 /app/app.jar 是个目录，
  # 报错是 `Error: Invalid or corrupt jarfile /app/app.jar`——看着像 jar 坏了，
  # 实际是文件名对不上。固定名让「换版本」不用改 compose。
  cp "$src" "$APP_DIR/$m-exec.jar"
  echo "    $m-exec.jar  $(du -h "$src" | cut -f1)"
done

# 前端：1.5 完成后才有 package.json，此处不因它缺失而失败
if [[ -f "$ROOT/frontend/package.json" ]]; then
  echo "==> 构建前端"
  cd "$ROOT/frontend"
  npm ci
  npm run build
  echo "    dist/ $(du -sh dist | cut -f1)"
else
  echo "==> 跳过前端：frontend/package.json 不存在（1.5 尚未落地）"
fi

echo
echo "==> 产物就绪：$APP_DIR"
ls -1 "$APP_DIR"
echo
echo "下一步（把产物送到虚机，构建不在虚机内进行）："
echo "  scp -r $APP_DIR deploy/dev/docker-compose*.yml deploy/dev/.env zh@192.168.74.200:/opt/talentinsight/"
echo "  ssh zh@192.168.74.200 'cd /opt/talentinsight && docker compose up -d'"
