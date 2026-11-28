#!/usr/bin/env bash
# =============================================================================
# check-budget.sh — 对照 plan 9.1 的资源预算逐容器校验（tasks 1.6.4）
#
# 为什么逐容器比而不是只看总和：
#   总和对「某个容器悄悄翻倍」不敏感。6 个业务服务各从 384M 涨到 700M，
#   总量只多 1.9G，同时另一个容器少用一点就可能被平均掉；
#   但真实的危险恰恰是单个容器失控（内存泄漏、堆没设上限、缓存无界），
#   所以判据要求「单容器超限即判定失败」。
#
# 在虚机上执行（需要 docker 权限）。正常态退出 0，任一容器超出预算即退出非零。
# =============================================================================
set -uo pipefail

# 逐容器预算（MiB），数值取自 plan 9.1 的 C2 组合表
declare -A BUDGET=(
  [ti-mysql]=1024
  [ti-redis]=128
  [ti-nacos]=512
  [ti-gateway]=384
  [ti-collection]=384
  [ti-governance]=384
  [ti-analysis]=384
  [ti-resource]=384
  [ti-report]=384
  [ti-system]=384
)

# 「MiB」转成数值：docker stats 输出形如 "250.3MiB / 1GiB"
to_mib() {
  local v="${1%[A-Za-z]*}" unit="${1#"${1%[A-Za-z]*}"}"
  v="${v//[^0-9.]/}"
  case "$unit" in
    GiB) awk -v x="$v" 'BEGIN{printf "%d", x*1024}' ;;
    KiB) awk -v x="$v" 'BEGIN{printf "%d", x/1024}' ;;
    MiB) awk -v x="$v" 'BEGIN{printf "%d", x}' ;;
    *)   awk -v x="$v" 'BEGIN{printf "%d", x}' ;;
  esac
}

fail=0
echo "容器                  实测(MiB)  预算(MiB)  余量     判定"
echo "----------------------------------------------------------------------"

# --no-stream 取一次快照：轮询模式会一直占着终端，且数据是平均值，掩盖瞬时峰值
while IFS=$'\t' read -r name memusage; do
  [[ -z "${name:-}" ]] && continue
  [[ -z "${BUDGET[$name]:-}" ]] && continue
  used_raw="${memusage%%/*}"
  used=$(to_mib "$used_raw")
  limit=${BUDGET[$name]}
  margin=$((limit - used))
  if (( margin < 0 )); then
    verdict="超限"
    fail=1
  elif (( margin < limit / 10 )); then
    verdict="临界"
  else
    verdict="OK"
  fi
  printf "%-22s %8s %10s %8s   %s\n" "$name" "$used" "$limit" "$margin" "$verdict"
done < <(docker stats --no-stream --format '{{.Name}}\t{{.MemUsage}}' 2>/dev/null)

echo
echo "宿主机内存："
free -h | awk 'NR==1 || /^Mem:/'
echo

# 总量对照：C2 合计约 4.3 GiB，可用约 6.4 GiB（plan 9.1 实测值）
#
# 求和必须写成 ${BUDGET[$k]}（先展开）而不是算术上下文里的 BUDGET[k]：
# bash 5.1 下后者对关联数组取不到值，求和恒为 0，
# 于是「合计超预算」这条判定永远不会触发——一个静默失效的检查比没有检查更危险。
total_budget=0
for k in "${!BUDGET[@]}"; do
  total_budget=$(( total_budget + ${BUDGET[$k]} ))
done
avail_kb=$(awk '/^MemAvailable:/ {print $2}' /proc/meminfo)
avail_mib=$((avail_kb / 1024))
mem_total_mib=$(( $(awk '/^MemTotal:/ {print $2}' /proc/meminfo) / 1024 ))
# 分母用 MemTotal 而不是 MemAvailable：本脚本是「栈已经跑起来之后」的自检，
# 此时可用内存已被被检查的这 10 个容器占去一部分，
# 拿 MemAvailable 当分母等于把「已用」算两遍——栈越健康反而越容易判失败。
#
# 阈值 85%：留 15% 给 OS、图形界面与瞬时峰值。plan 9.1 的「可用 6.4 GiB」
# 正是「7.7 GiB 物理内存 − 约 1.3 GiB 系统占用」的结果，与此比例等价。
pct=$(( total_budget * 100 / mem_total_mib ))
echo "预算合计 ${total_budget} MiB / 物理内存 ${mem_total_mib} MiB（占比 ${pct}%，阈值 85%）"
echo "（参考）当前可用 ${avail_mib} MiB"

if (( pct > 85 )); then
  echo "!! 预算合计已达物理内存 ${pct}%：要么降配置，要么先停掉别的项目容器" >&2
  fail=1
fi

if (( fail != 0 )); then
  echo "结论：存在超限，退出非零" >&2
  exit 1
fi
echo "结论：全部在预算内"
