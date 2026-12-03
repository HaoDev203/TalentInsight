#!/usr/bin/env bash
# =============================================================================
# restore-drill.sh — 恢复演练（tasks 7.1.5）
#
# 依据：
#   · spec NFR-05：每学期至少 1 次恢复演练并留存记录
#   · plan 9.4：恢复到临时库并校验行数与关键指标，输出演练记录
#   · spec NFR-09：RPO ≤24h、RTO ≤4h（本脚本记录实际耗时，供 RTO 取证）
#
# 为什么必须恢复到一个**临时库**而不是覆盖生产库：
#   覆盖式演练只能做一次——做错的代价是数据没了，于是没人敢做第二次，
#   「每学期一次」就变成一句写在文档里的话。临时库可以天天做。
#
# 校验三项（判据要求）：
#   ① 表数一致            —— 少了说明 dump 不完整或迁移版本不同
#   ② 核心表精确行数一致  —— DDL 相同不代表数据相同，行数是唯一硬证据
#   ③ 3 个关键指标一致    —— 行数对但指标不同，说明恢复的是另一个时点的数据
#
# 用法：
#   ./restore-drill.sh                    # 用最新一份备份
#   ./restore-drill.sh 20261202.sql.gz    # 指定文件名（在 backup/db 下）
#
# 退出码：
#   0  演练通过，临时库已清理
#   1  前置条件不满足（无备份 / 容器未起 / 口令缺失）
#   2  恢复或校验不一致 —— **临时库保留**，供人工排查
# =============================================================================
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$HERE"

# shellcheck disable=SC1091
set -a; . ./.env; set +a

DB_CONTAINER="${DB_CONTAINER:-ti-prod-mysql}"
BACKUP_ROOT="${BACKUP_ROOT:-./backup}"
DB_DIR="$BACKUP_ROOT/db"
SOURCE_DB="${TI_DB_NAME:-talent_insight}"

log() { printf '[%s] %s\n' "$(date '+%F %T')" "$*"; }
mysql_exec() { docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" "$DB_CONTAINER" mysql -uroot -N -B "$@"; }

# -----------------------------------------------------------------------------
# 0. 前置检查
# -----------------------------------------------------------------------------
docker inspect -f '{{.State.Running}}' "$DB_CONTAINER" 2>/dev/null | grep -q true || {
  log "FATAL 容器 $DB_CONTAINER 未运行"; exit 1; }
[[ -n "${MYSQL_ROOT_PASSWORD:-}" ]] || { log "FATAL .env 缺少 MYSQL_ROOT_PASSWORD"; exit 1; }

if [[ $# -ge 1 ]]; then
  DUMP="$DB_DIR/$1"
else
  DUMP="$(find "$DB_DIR" -maxdepth 1 -type f -name '*.sql.gz' | sort | tail -1)"
fi
[[ -s "$DUMP" ]] || { log "FATAL 未找到备份文件：${DUMP:-$DB_DIR/*.sql.gz}"; exit 1; }

DRILL_DB="talent_insight_drill_$(date +%Y%m%d%H%M%S)"
START_TS=$(date +%s)
log "演练开始：源备份 $(basename "$DUMP") -> 临时库 $DRILL_DB"

# -----------------------------------------------------------------------------
# 1. 建临时库并导入
#    dump 里带 `CREATE DATABASE`/`USE`，因此用反引号库名做替换，
#    让整份 dump 落到临时库。替换只针对 `` `talent_insight` `` 这一形式——
#    INSERT 里的字段值若恰好包含库名（如日志文本），不会被误改。
# -----------------------------------------------------------------------------
mysql_exec -e "CREATE DATABASE \`$DRILL_DB\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"
log "临时库已建，开始导入（大库请耐心）"

if ! gunzip -c "$DUMP" \
      | sed -e "s/\`$SOURCE_DB\`/\`$DRILL_DB\`/g" -e "/^CREATE DATABASE/d" \
      | docker exec -i -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" "$DB_CONTAINER" mysql -uroot; then
  log "FAIL 导入失败，临时库 $DRILL_DB 保留供排查"
  exit 2
fi
IMPORT_SEC=$(( $(date +%s) - START_TS ))
log "导入完成，耗时 ${IMPORT_SEC}s"

FAIL=0

# -----------------------------------------------------------------------------
# 2. 校验①：表数一致（排除视图，视图不承载数据）
# -----------------------------------------------------------------------------
T_SRC=$(mysql_exec -e "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA='$SOURCE_DB' AND TABLE_TYPE='BASE TABLE'")
T_DRILL=$(mysql_exec -e "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA='$DRILL_DB' AND TABLE_TYPE='BASE TABLE'")
if [[ "$T_SRC" == "$T_DRILL" ]]; then
  log "PASS ① 表数一致：$T_SRC"
else
  log "FAIL ① 表数不一致：源=$T_SRC 演练=$T_DRILL"; FAIL=1
fi

# -----------------------------------------------------------------------------
# 3. 校验②：核心表精确行数
#    不使用 information_schema.TABLE_ROWS —— 它对 InnoDB 是采样估算值，
#    在几十万行的表上会给出「看起来差不多」的错答案，正是演练最不能接受的。
# -----------------------------------------------------------------------------
CORE_TABLES=(job_post ent_enterprise job_title std_position skill_tag post_skill_tag)
ROW_REPORT=""
for t in "${CORE_TABLES[@]}"; do
  S=$(mysql_exec -e "SELECT COUNT(*) FROM \`$SOURCE_DB\`.\`$t\`" 2>/dev/null || echo "N/A")
  D=$(mysql_exec -e "SELECT COUNT(*) FROM \`$DRILL_DB\`.\`$t\`" 2>/dev/null || echo "N/A")
  if [[ "$S" == "$D" ]]; then
    ROW_REPORT+="| \`$t\` | $S | $D | 一致 |\n"
  else
    ROW_REPORT+="| \`$t\` | $S | $D | **不一致** |\n"; FAIL=1
  fi
done
log "PASS/FAIL ② 核心表行数已比对（见记录表）"

# -----------------------------------------------------------------------------
# 4. 校验③：3 个关键指标
#    MET-01 去重后岗位数量、MET-03 AI 协同岗位占比（分子/分母）、MET-04 企业主体数。
#    口径与 spec B.4 / B.2 一致：排除逻辑删除行。
#    这里刻意不复用应用的聚合 SQL —— 演练要独立于被测系统，否则
#    「同一段 SQL 跑两遍结果相同」不构成证据。
# -----------------------------------------------------------------------------
metric() {  # $1=db  $2=kind
  case "$2" in
    met01) mysql_exec -e "SELECT COUNT(*) FROM \`$1\`.\`job_post\` WHERE is_deleted=0" ;;
    met03) mysql_exec -e "SELECT CONCAT(IFNULL(SUM(p.is_ai_related=1),0),'/',IFNULL(SUM(p.is_ai_related IS NOT NULL),0))
                          FROM \`$1\`.\`job_post\` j JOIN \`$1\`.\`std_position\` p ON p.id=j.std_position_id
                          WHERE j.is_deleted=0 AND p.is_deleted=0" ;;
    met04) mysql_exec -e "SELECT COUNT(*) FROM \`$1\`.\`ent_enterprise\` WHERE is_deleted=0" ;;
  esac
}
MET_REPORT=""
for m in met01 met03 met04; do
  S=$(metric "$SOURCE_DB" "$m" 2>/dev/null || echo "N/A")
  D=$(metric "$DRILL_DB" "$m" 2>/dev/null || echo "N/A")
  if [[ "$S" == "$D" ]]; then
    MET_REPORT+="| $m | $S | $D | 一致 |\n"
  else
    MET_REPORT+="| $m | $S | $D | **不一致** |\n"; FAIL=1
  fi
done
log "PASS/FAIL ③ 3 个关键指标已比对"

TOTAL_SEC=$(( $(date +%s) - START_TS ))

# -----------------------------------------------------------------------------
# 5. 收尾：通过则清理临时库；不通过则保留
#    「保留」是判据的一部分——演练失败时不留下现场，等于下次从零猜。
# -----------------------------------------------------------------------------
if [[ $FAIL -eq 0 ]]; then
  mysql_exec -e "DROP DATABASE \`$DRILL_DB\`"
  log "演练通过，临时库已删除，总耗时 ${TOTAL_SEC}s"
else
  log "演练未通过，临时库 $DRILL_DB 保留，请按 RESTORE-DRILL.md 排查"
fi

# -----------------------------------------------------------------------------
# 6. 产出可直接粘进 RESTORE-DRILL.md 的记录块
#    让「记录」成为脚本的输出而不是人的回忆：手写的演练记录里，
#    失败项往往会消失。
# -----------------------------------------------------------------------------
cat <<EOF

--- 复制到 RESTORE-DRILL.md 的记录块 ---
| 项 | 值 |
| --- | --- |
| 演练时间 | $(date '+%F %T') |
| 备份文件 | $(basename "$DUMP") |
| 源库 → 临时库 | $SOURCE_DB → $DRILL_DB |
| 导入耗时 | ${IMPORT_SEC}s |
| 总耗时（RTO 参考） | ${TOTAL_SEC}s |
| 表数（源/演练） | $T_SRC / $T_DRILL |
| 结论 | $([[ $FAIL -eq 0 ]] && echo 通过 || echo "**未通过**") |

核心表行数：
| 表 | 源库 | 演练库 | 结论 |
| --- | --- | --- | --- |
$(printf "$ROW_REPORT")

关键指标：
| 指标 | 源库 | 演练库 | 结论 |
| --- | --- | --- | --- |
$(printf "$MET_REPORT")
--- 记录块结束 ---
EOF

exit $([[ $FAIL -eq 0 ]] && echo 0 || echo 2)
