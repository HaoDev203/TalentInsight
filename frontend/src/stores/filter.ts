import { reactive, ref } from 'vue'
import { defineStore } from 'pinia'
import type { FilterState } from '@/types'

/**
 * 跨页筛选态（tasks 1.5.5，plan 6.3「四条统一策略」第 4 条）。
 *
 * <p><b>时间窗默认为空，且刻意不预填「全部时间」。</b>这两者在界面上看起来一样，
 * 语义却相反：空值表示「用户还没选」，页面应提示选择或按后端默认口径取数；
 * 「全部时间」是一个已生效的筛选条件，一旦预填，用户会以为看到的是默认视图，
 * 而实际是「全量数据」——紧缺结论、趋势图都会因此失真。
 *
 * <p>只有跨页共享的筛选项放这里；页面内临时状态留在组件里（plan 6.3），
 * 否则看板、导入、归一三页的筛选条件会互相串味。
 */
export const useFilterStore = defineStore('filter', () => {
  const state = reactive<FilterState>({
    startDate: null,
    endDate: null,
    regionCode: null,
    topN: 10,
  })

  /** 顶部筛选栏的「已选到哪一步」提示，供顶栏显示 */
  const summary = ref<string>('未选择时间范围')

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

  function reset(): void {
    state.startDate = null
    state.endDate = null
    state.regionCode = null
    state.topN = 10
    summary.value = '未选择时间范围'
  }

  return { state, summary, setTimeRange, setRegion, setTopN, reset }
})
