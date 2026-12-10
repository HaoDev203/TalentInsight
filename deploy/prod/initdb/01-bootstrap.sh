#!/bin/bash
# =============================================================================
# 01-bootstrap.sh — MySQL 首次初始化：建库 + 建 Flyway 迁移账号 ti_migrator
#
# 存在的理由：V2__grants_and_views.sql:17-18 明确写着
#   「ti_migrator 不在此创建：Flyway 本身要用它连库，迁移脚本不能创建『正在
#     执行自己的账号』。它由部署引导脚本在首次迁移前创建（1.6.x）」
# 而全仓长期没有这个脚本 —— 没有人建库、没有人建 ti_migrator，V2 就会在
# 6 条 CREATE USER 处报权限错，Flyway 停在 V2，ti-collection 无限重启。
#
# 为什么是 .sh 而不是 .sql：
#   .sql 拿不到环境变量，口令只能硬编码进版本库。这里要读
#   TI_DB_NAME / TI_MIGRATOR_PASSWORD，所以必须是 shell。
#   mysql 官方镜像的 /docker-entrypoint.sh 会对 initdb 目录里每个文件按扩展名
#   分派：*.sh 用 sh 执行、*.sql 走 mysql 客户端、*.sql.gz 先解压。
#
# ★ 只在「数据目录为空」时执行一次（/var/lib/mysql 里已有文件就整段跳过）。
#   所以「已经跑过 up 的机器」加这个文件等于没加：
#     · 演示/重装：docker compose down -v（会删卷，生产别用）
#     · 生产已有数据：手工 docker exec 灌一次，见文件末尾。
#
# 执行环境：mysql 容器的 entrypoint 在初始化阶段用
#   mysqld --skip-networking --socket=/var/run/mysqld/mysqld.sock
# 所以这里必须走 socket（默认 localhost 即 socket），不能写 -h 127.0.0.1。
# =============================================================================

set -euo pipefail

# ---- 变量校验：缺失就明确失败，不往下猜 --------------------------------
# 这三个都能从 compose 的 environment 传进来（见 docker-compose.deliver.yml）。
# 缺任何一个都不该继续：建出一个空口令账号比不建更糟。
: "${MYSQL_ROOT_PASSWORD:?[bootstrap] MYSQL_ROOT_PASSWORD 未设置}"
: "${TI_DB_NAME:?[bootstrap] TI_DB_NAME 未设置}"
: "${TI_MIGRATOR_PASSWORD:?[bootstrap] TI_MIGRATOR_PASSWORD 未设置 —— V2 迁移要用它建 6 个运行账号}"

# ---- 单引号检查 -------------------------------------------------------
# 下面的 SQL 用单引号包口令，口令里若含 ' 会把语句拆断（表现为语法错，
# 而真正的错因是口令格式）。在这里挡住，比在 Flyway 里看 V2 报错好排查。
case "${TI_DB_NAME}" in *\'*) echo "[bootstrap] TI_DB_NAME 含单引号，拒绝继续" >&2; exit 1 ;; esac
case "${TI_MIGRATOR_PASSWORD}" in *\'*) echo "[bootstrap] TI_MIGRATOR_PASSWORD 含单引号，拒绝继续" >&2; exit 1 ;; esac

echo "[bootstrap] 建库 ${TI_DB_NAME} 与迁移账号 ti_migrator"

mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" --protocol=socket <<SQL
-- 库：字符集与 V1 全表一致。utf8mb4_0900_ai_ci 是 MySQL 8 的默认排序规则，
-- 若这里写成 utf8mb4_general_ci，后续 CREATE TABLE 不带 COLLATE 时会跟
-- 既有表产生「不可比较」的报错（Illegal mix of collations）。
CREATE DATABASE IF NOT EXISTS \`${TI_DB_NAME}\`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;

-- 迁移账号：全库 DDL + DML，并带 GRANT OPTION
CREATE USER IF NOT EXISTS 'ti_migrator'@'%' IDENTIFIED BY '${TI_MIGRATOR_PASSWORD}';
-- 已存在时同步口令，避免「改了 .env 但库里还是旧口令」这种静默不一致
ALTER USER 'ti_migrator'@'%' IDENTIFIED BY '${TI_MIGRATOR_PASSWORD}';

GRANT ALL PRIVILEGES ON \`${TI_DB_NAME}\`.* TO 'ti_migrator'@'%' WITH GRANT OPTION;

-- ★★ 这一行不能省，也不能用「ALL PRIVILEGES ON db.* WITH GRANT OPTION」替代。
--   库里级的 WITH GRANT OPTION 只允许把「本库内的权限」转授给别人；
--   而 V2 里 6 条 CREATE USER 是**全局**权限（mysql.user 表），不在库的范围内。
--   少了它，V2 每条 CREATE USER 都报：
--     ERROR 1227 (42000): Access denied; you need (at least one of) the
--     CREATE USER privilege(s) for this operation
--   表现是 Flyway 停在 V2、ti-collection 反复重启，而日志里只有权限错、
--   不会指向「少了一条全局 GRANT」。这是本脚本最容易抄漏的一行。
GRANT CREATE USER ON *.* TO 'ti_migrator'@'%';

FLUSH PRIVILEGES;
SQL

echo "[bootstrap] 完成。当前账号："
mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" --protocol=socket -N -e \
  "SELECT CONCAT(user, '@', host) FROM mysql.user WHERE user LIKE 'ti_%' ORDER BY user;"

# =============================================================================
# 生产环境已有数据、初始化阶段已过（容器里 /var/lib/mysql 非空）时怎么补：
#
#   docker exec -i ti-prod-mysql \
#     env TI_DB_NAME="$TI_DB_NAME" TI_MIGRATOR_PASSWORD="$TI_MIGRATOR_PASSWORD" \
#         MYSQL_ROOT_PASSWORD="$MYSQL_ROOT_PASSWORD" \
#     bash -s < deploy/prod/initdb/01-bootstrap.sh
#
#   （注意：这条命令要能读到那三个变量，先 source .env）
#   补完之后确认：
#     docker exec -i ti-prod-mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" \
#       -e "SHOW GRANTS FOR 'ti_migrator'@'%';"
#   应看到 GRANT CREATE USER ON *.* TO ...，缺了就是漏了上面那条全局授权。
# =============================================================================
