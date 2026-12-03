#!/usr/bin/env bash
# =============================================================================
# backup.sh — 数据库每日全备 + binlog 保留 + 业务文件同步（tasks 7.1.4）
#
# 依据：
#   · spec NFR-05：数据库定时备份，本地保留 ≥30 天，每学期至少 1 次恢复演练
#   · plan 9.4 备份策略表：全备每日 02:00 / 保留 30 天 / binlog 7 天 / 文件同步
#
# 三条设计约束：
#   1. **用 --single-transaction，不用 --lock-tables。**
#      前者靠 InnoDB 的一致性快照，备份期间不阻塞写入；后者会 LOCK TABLES，
#      在生产上表现为「凌晨 2 点开始，导入接口全部挂起」。判据里写的就是这一项。
#   2. **口令走 MYSQL_PWD 环境变量，不写在命令行。**
#      `mysqldump -pXXX` 的密码会出现在 `ps` 输出里，任何同机用户可见。
#   3. **失败即非零退出，且不留半份文件。**
#      半份 .sql.gz 的名字和完整文件一样，恢复时才会发现截断——
#      那比「没有备份」更危险，因为它看起来是有的。
#
# 安装（在目标机执行一次）：
#   sudo cp backup.sh /opt/talentinsight/backup.sh && sudo chmod 750 /opt/talentinsight/backup.sh
#   # 02:00 每日执行；日志单独留存，便于「备份到底跑没跑」取证
#   ( crontab -l 2>/dev/null; \
#     echo "0 2 * * * cd /opt/talentinsight && ./backup.sh >> ./backup/backup.log 2>&1" ) | crontab -
# =============================================================================
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$HERE"

# shellcheck disable=SC1091
set -a; . ./.env; set +a

STAMP="$(date +%Y%m%d-%H%M%S)"
DAY="$(date +%Y%m%d)"

DB_CONTAINER="${DB_CONTAINER:-ti-prod-mysql}"
BACKUP_ROOT="${BACKUP_ROOT:-./backup}"
KEEP_DAYS="${KEEP_DAYS:-30}"

# 宿主机侧目录（compose 里挂到各容器，文件由应用写入）
IMPORT_ROOT="${IMPORT_ROOT:-./import}"
RESOURCE_FILE_ROOT="${RESOURCE_FILE_ROOT:-./files}"
REPORT_ROOT="${REPORT_ROOT:-./reports}"

DB_DIR="$BACKUP_ROOT/db"
FILE_DIR="$BACKUP_ROOT/files"
mkdir -p "$DB_DIR" "$FILE_DIR"

log() { printf '[%s] %s\n' "$(date '+%F %T')" "$*"; }

# -----------------------------------------------------------------------------
# 0. 前置检查：容器在跑、口令已配
#    不做这一步的话，失败会发生在 mysqldump 内部，报错是
#    "Can't connect to local MySQL server"，看不出是容器没起还是口令错。
# -----------------------------------------------------------------------------
if ! docker inspect -f '{{.State.Running}}' "$DB_CONTAINER" 2>/dev/null | grep -q true; then
  log "FATAL 容器 $DB_CONTAINER 未运行，备份中止"
  exit 1
fi
if [[ -z "${MYSQL_ROOT_PASSWORD:-}" ]]; then
  log "FATAL .env 缺少 MYSQL_ROOT_PASSWORD"
  exit 1
fi

# -----------------------------------------------------------------------------
# 1. 全备（--single-transaction 不锁表）
#    --source-data=2 把 binlog 位点写进注释，恢复时可对齐增量
#    --set-gtid-purged=OFF：本项目未用 GTID，带上它会在恢复时要求 SUPER 权限
# -----------------------------------------------------------------------------
TMP="$DB_DIR/.${DAY}.sql.gz.part"
OUT="$DB_DIR/${DAY}.sql.gz"

log "开始全备 -> $OUT"
if ! docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" "$DB_CONTAINER" \
      mysqldump -uroot \
        --single-transaction \
        --quick \
        --source-data=2 \
        --set-gtid-purged=OFF \
        --routines --triggers --events \
        --default-character-set=utf8mb4 \
        --databases "${TI_DB_NAME:-talent_insight}" \
    | gzip -6 > "$TMP"; then
  rm -f "$TMP"
  log "FATAL mysqldump 失败，未产出文件"
  exit 1
fi

# 空文件同样视为失败：gzip 头只有 20 字节，几百字节的 .gz 里没有表
if [[ ! -s "$TMP" ]] || [[ "$(stat -c '%s' "$TMP")" -lt 1024 ]]; then
  rm -f "$TMP"
  log "FATAL 备份文件过小（<1KB），视为失败"
  exit 1
fi
mv "$TMP" "$OUT"
log "全备完成：$OUT ($(du -h "$OUT" | cut -f1))"

# -----------------------------------------------------------------------------
# 2. binlog 位点快照
#    真正的 7 天保留由 MySQL 侧 --binlog-expire-logs-seconds=604800 执行
#    （见 docker-compose.prod.yml），这里只记录当前位点，供恢复时对齐。
#    不在这里 `PURGE BINARY LOGS`：purge 会立即删除仍在备用的日志，
#    而 expire 是按时间自动淘汰，两者语义不同，混用会删掉还没备份的窗口。
# -----------------------------------------------------------------------------
docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" "$DB_CONTAINER" \
  mysql -uroot -N -e "SHOW BINARY LOG STATUS" > "$DB_DIR/${DAY}.binlog-pos.txt" 2>/dev/null \
  || docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" "$DB_CONTAINER" \
       mysql -uroot -N -e "SHOW MASTER STATUS" > "$DB_DIR/${DAY}.binlog-pos.txt"
log "binlog 位点已记录"

# -----------------------------------------------------------------------------
# 3. 业务文件同步（NFR-05「文件同步至备份目录」）
#    用 tar 而不是 rsync：目标机不一定装 rsync，而 tar 一定在。
#    增量不做——文件总量按 plan 9.1 预算 ≤3 GB，全量 tar 每天一次可接受。
# -----------------------------------------------------------------------------
TARFILE="$FILE_DIR/${DAY}.files.tar.gz"
log "同步业务文件 -> $TARFILE"
tar -czf "$TARFILE.tmp" \
  $( [[ -d "$IMPORT_ROOT" ]] && echo "$IMPORT_ROOT" ) \
  $( [[ -d "$RESOURCE_FILE_ROOT" ]] && echo "$RESOURCE_FILE_ROOT" ) \
  $( [[ -d "$REPORT_ROOT" ]] && echo "$REPORT_ROOT" ) \
  2>/dev/null || true
if [[ -s "$TARFILE.tmp" ]]; then
  mv "$TARFILE.tmp" "$TARFILE"
  log "文件同步完成：$(du -h "$TARFILE" | cut -f1)"
else
  rm -f "$TARFILE.tmp"
  # 三个目录都是空的（全新部署尚未导入数据）不是故障，但要留痕
  log "WARN 未发现可同步的业务文件（全新部署属正常）"
fi

# -----------------------------------------------------------------------------
# 4. 保留策略：只删自己产出的、且超过 KEEP_DAYS 的文件
#    -mtime +30 是「最后修改时间早于 30 天前」，比按文件名日期算更稳：
#    手工改过名字的文件不会被误删。
# -----------------------------------------------------------------------------
log "清理 ${KEEP_DAYS} 天前的备份"
DELETED=$(find "$DB_DIR" -maxdepth 1 -type f -name '*.sql.gz'     -mtime +"$KEEP_DAYS" -print -delete | wc -l)
DELETED=$((DELETED + $(find "$FILE_DIR" -maxdepth 1 -type f -name '*.files.tar.gz' -mtime +"$KEEP_DAYS" -print -delete | wc -l)))
DELETED=$((DELETED + $(find "$DB_DIR" -maxdepth 1 -type f -name '*.binlog-pos.txt' -mtime +"$KEEP_DAYS" -print -delete | wc -l)))
log "已清理 $DELETED 个过期文件"

# -----------------------------------------------------------------------------
# 5. 收尾自检：数一遍当前留存的份数，写进日志
#    没有这一行，30 天后没人能回答「现在到底有几份备份」
# -----------------------------------------------------------------------------
COUNT=$(find "$DB_DIR" -maxdepth 1 -type f -name '*.sql.gz' | wc -l)
log "当前留存全备 ${COUNT} 份（上限 ${KEEP_DAYS} 份）；完成于 $STAMP"
