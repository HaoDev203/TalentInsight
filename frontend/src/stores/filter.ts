import { reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import type { FilterState } from '@/types'

/** 默认时间窗的文案口径，页面副标题与空态提示共用，避免同一件事写两种说法。 */
export const DEFAULT_RANGE_LABEL = '近 12 个自然月'

function isoDate(date: Date): string {
  const y = date.getFullYear()
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

/**
 * 默认时间窗：**近 12 个自然月（含本月）**，首月取 1 日、末月取当天。
 *
 * <p>口径与 spec AC-13 的示例一致（「时间=近 12 个月」），不是随手取的「一年」：
 * 看板、查询、紧缺三页的空态都源于时间窗为空，若默认给空值，用户进来只会看到
 * 一条「请先选择时间范围」，需要自己先想一个区间才有数——而大多数人并不知道
 * 库里覆盖了哪几个月。
 *
 * <p>末月取当天而不是月末，是为了不把尚未发生的日期写进筛选条件；
 * 接口按 `YYYY-MM` 取数，`to=本月` 仍会覆盖本月已采集的部分。
 */
export function defaultTimeRange(today: Date = new Date()): {
  startDate: string
  endDate: string
} {
  const start = new Date(today.getFullYear(), today.getMonth() - 11, 1)
  return { startDate: isoDate(start), endDate: isoDate(today) }
}

/**
 * 跨页筛选态（tasks 1.5.5，plan 6.3「四条统一策略」第 4 条）。
 *
 * <p><b>时间窗默认为「近 12 个自然月」，且永远不是「全部时间」。</b>这三者在界面上
 * 容易混为一谈，语义却相反：空值表示「用户还没选」——各页只能停在提示态，进来什么都没有；
 * 「全部时间」是一个已生效的条件，会触发全量扫描（NFR-07 / AC-13 明确要求限定时间窗，
 * 后端对缺省 `from/to` 直接 40001）；而「近 12 个自然月」是**明确写出的区间**，
 * 用户看得见、改得动，首屏也有数可看。
 *
 * <p>因此这里的默认值只做一件事：让用户进入分析页时**不必先自己想一个区间**。
 * 它不隐藏「当前看的是哪段时间」——顶栏与筛选栏都会回显起止日期，
 * 页面副标题也写明默认口径。
 *
 * <p>只有跨页共享的筛选项放这里；页面内临时状态留在组件里（plan 6.3），
 * 否则看板、导入、归一三页的筛选条件会互相串味。
 */
export const useFilterStore = defineStore('filter', () => {
  const initial = defaultTimeRange()

  const state = reactive<FilterState>({
    startDate: initial.startDate,
    endDate: initial.endDate,
    regionCode: null,
    topN: 10,
  })

  /** 顶部筛选栏的「已选到哪一步」提示，供顶栏显示 */
  const summary = ref<string>(`${initial.startDate} ~ ${initial.endDate}`)

  function setTimeRange(startDate: string | null, endDate: string | null): void {
    state.startDate = startDate
    state.endDate = endDate
    summary.value =
      startDate && endDate ? `${startDate} ~ ${endDate}` : '未选择时间范围'
  }

  function setRegion(regionCode: string | null): void {
    state.regionCode = regionCode
  }

  function setTopN(topN: number): void {
    state.topN = topN
  }

  /** 重置 = 回到「默认视图」（近 12 个自然月 + 不限区域），不是清成空值。 */
  function reset(): void {
    const next = defaultTimeRange()
    state.startDate = next.startDate
    state.endDate = next.endDate
    state.regionCode = null
    state.topN = 10
    summary.value = `${next.startDate} ~ ${next.endDate}`
  }

  return { state, summary, setTimeRange, setRegion, setTopN, reset }
})
