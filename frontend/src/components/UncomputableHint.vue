<script setup lang="ts">
import { computed } from 'vue'

/**
 * 不可计算提示（tasks 6.2.4，AC-17 / AC-45 / BI-12）。
 *
 * <p>后端在口径不成立时返回 `value=null` + `reason`，`reason` 是**中文原因码**而非完整文案。
 * 这里把常见码翻成可核对的说明；未登记的码必须连同原始码一起显示并标注「未映射原因」，
 * 不能静默留白——留白会被读成「这个指标没有变化」，与显示 0 是同一类错误。
 *
 * <p>本组件任何路径都不把 0 当作数值渲染；状态靠「不可计算」文字 + 符号说明，
 * 浅底深字只是辅助，不靠颜色单独传递状态。
 */
const props = withDefaults(
  defineProps<{
    reason?: string | null
  }>(),
  { reason: null },
)

/** 精确码 → 中文说明。文案里用「零」而不是数字 0，避免与指标数值混淆。 */
const REASON_TEXT: Record<string, string> = {
  '基数为0': '基期或分母为零，比率与同比、环比无法计算，请核对对比期数据。',
  '无数据': '当前筛选范围内没有可用于计算的数据，请调整时间范围或区域。',
  NO_DATA: '当前筛选范围内没有可用于计算的数据，请调整时间范围或区域。',
  '无已判定样本': '当期没有已判定样本，占比缺少分母，请先完成样本判定。',
  '赛道无已判定企业': '企业赛道判定尚未产出已判定企业，占比缺少分母。',
  '最小值为0': '参与比较的最小值为零，倍数类指标不可计算。',
  '权重未配置': '评分权重尚未配置，综合分无法合成；已算出的分项仍可查看。',
  '无薪资样本（全部缺失或未填写）': '薪资样本全部缺失或未填写，该项无法计算。',
  '依据不足': '依据不足：现有标签或课程基线不足以支撑结论，未输出空清单。',
  '分析不可用': '分析服务暂不可用，本次未得出结论，可稍后重试。',
}

/** 带附加说明的原因码（后端会写成「列表类指标：走明细接口取（…）」这类整句）。 */
const REASON_PATTERNS: [string, string][] = [
  ['列表类指标', '该指标是列表或排行类，单值接口不返回数值，请到对应明细接口查看。'],
  ['权重未配置', '评分权重尚未配置，综合分无法合成；已算出的分项仍可查看。'],
  ['基数为0', '基期或分母为零，比率与同比、环比无法计算，请核对对比期数据。'],
  ['最小值为0', '参与比较的最小值为零，倍数类指标不可计算。'],
  ['赛道无已判定企业', '企业赛道判定尚未产出已判定企业，占比缺少分母。'],
  ['依据不足', '依据不足：现有标签或课程基线不足以支撑结论，未输出空清单。'],
  ['分析不可用', '分析服务暂不可用，本次未得出结论，可稍后重试。'],
]

const detail = computed(() => {
  const raw = props.reason?.trim()
  if (!raw) {
    return '未提供原因码（未映射原因）'
  }
  // 后端同一码有时写作「基数为 0」，先去掉空白再查表，不在界面上改原始码
  const key = raw.replace(/\s+/g, '')
  const exact = REASON_TEXT[key]
  if (exact) {
    return exact
  }
  const pattern = REASON_PATTERNS.find(([needle]) => key.includes(needle))
  if (pattern) {
    return pattern[1]
  }
  return `${raw}（未映射原因）`
})
</script>

<template>
  <div class="uncomputable" role="status">
    <span class="mark" aria-hidden="true">!</span>
    <div class="content">
      <p class="label">不可计算</p>
      <p class="detail">{{ detail }}</p>
    </div>
  </div>
</template>

<style scoped>
.uncomputable {
  display: flex;
  align-items: flex-start;
  gap: var(--ti-space-3);
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
}

.mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 20px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--ti-color-bg-elevated);
  font-weight: 700;
  font-size: var(--ti-font-sm);
  line-height: 1;
}

.content {
  min-width: 0;
}

.label {
  margin: 0 0 var(--ti-space-1);
  font-size: var(--ti-font-sm);
  font-weight: 600;
}

.detail {
  margin: 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
}
</style>
