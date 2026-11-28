<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PagePlaceholder from '@/components/PagePlaceholder.vue'

/**
 * 数据导入（tasks 1.5.4 / plan 6.3 第 2 行）。
 *
 * <p><b>同一个视图承载两条路由</b>：`/import` 是上传与映射确认，
 * `/import/:taskId/rows` 是四步流程的第 4 步（逐行结果）。
 * 独立成两个文件会让「同一个导入任务」的状态被拆到两处，
 * 返回上一步再前进时就对不上；而结果页又必须有可分享的独立 URL（AC-01/AC-02）。
 *
 * <p>按状态筛选、导出 CSV、错误字段与原因分列，都在 Phase 6 的 6.5.x 实现。
 */
const route = useRoute()
const router = useRouter()

const taskId = computed(() => (typeof route.params.taskId === 'string' ? route.params.taskId : null))
const isRowsState = computed(() => taskId.value !== null)

function backToImport(): void {
  void router.push('/import')
}
</script>

<template>
  <section v-if="isRowsState" class="page">
    <header class="head">
      <h2 class="title">导入逐行结果</h2>
      <el-button link type="primary" @click="backToImport">返回导入</el-button>
    </header>
    <p class="subtitle">
      任务 <code>{{ taskId }}</code> 的逐行明细。此屏是 AC-01/AC-02 的验收对象：
      按状态筛选、失败清单可导出，错误字段与原因分列。
    </p>
    <div class="hint">
      骨架期仅验证「按路由参数渲染结果态」与「URL 可分享」。表格在 Phase 6 的
      <code>ImportErrorTable.vue</code>（6.5.5）实现。
    </div>
  </section>

  <PagePlaceholder
    v-else
    title="数据导入"
    purpose="上传 → 字段映射确认 → 进度轮询（3s，可取消）→ 逐行结果。"
    task-ref="plan 6.3"
    :constraints="[
      '进度轮询间隔 3 秒，且必须可取消——用户不会为一个跑满 5 分钟的导入干等',
      '映射确认是人工环节：表头自动识别后仍需用户确认，不能默认直接入库',
      '完成后必须给出「查看失败清单」入口，失败行不得静默丢弃（AC-02）',
    ]"
  />
</template>

<style scoped>
.head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-2);
}

.title {
  font-size: var(--ti-font-xl);
}

.subtitle {
  color: var(--ti-color-text-secondary);
  max-width: 68ch;
}

.hint {
  border: 1px dashed var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-disabled);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
