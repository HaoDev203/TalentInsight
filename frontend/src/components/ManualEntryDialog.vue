<script setup lang="ts">
import { ref, watch } from 'vue'
import { manualEntry } from '@/api/import'
import type { ManualPostRequest } from '@/types/api.generated'

/**
 * 单条人工补录（tasks 6.5.6 / REQ-04 / AC-05）。
 *
 * <p><b>出处在前端即拦截</b>：不填出处时只显示提示、不发请求，不等后端 40001。
 * 后端那次拒绝会把请求、幂等键、错误提示都走一遍，用户还以为提交过一次。
 *
 * <p>渠道由服务端强制为「手工补录」（见 api/import.ts 注释），这里只带值不提供编辑。
 * 弹层不新增编辑 / 删除既有记录的入口，只补录一条。
 */
const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'submitted'): void
}>()

function emptyForm() {
  return {
    originUrl: '',
    collectedAt: '',
    originalPublishTime: '',
    jobTitleId: '',
    enterpriseName: '',
    title: '',
    workCity: '',
    jdText: '',
  }
}

const form = ref(emptyForm())
const error = ref('')
const submitting = ref(false)

watch(
  () => props.modelValue,
  (open) => {
    if (open) error.value = ''
  },
)

function close(): void {
  emit('update:modelValue', false)
}

async function submit(): Promise<void> {
  error.value = ''
  // 前端拦截：出处为空直接返回，不调用 manualEntry、不依赖后端 400
  if (!form.value.originUrl.trim()) {
    error.value = '出处（原文链接）为必填项，请填写后再提交'
    return
  }
  if (submitting.value) return
  submitting.value = true

  const payload: ManualPostRequest = {
    sourceChannel: '手工补录',
    collectedAt: form.value.collectedAt,
    originUrl: form.value.originUrl.trim(),
    originalPublishTime: form.value.originalPublishTime,
    jobTitleId: form.value.jobTitleId,
    enterpriseName: form.value.enterpriseName,
    title: form.value.title,
    workCity: form.value.workCity,
    jdText: form.value.jdText,
  }

  try {
    await manualEntry(payload)
    form.value = emptyForm()
    emit('submitted')
    emit('update:modelValue', false)
  } catch (err) {
    error.value = err instanceof Error ? err.message : '补录失败'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div v-if="modelValue" class="mask" @click.self="close">
    <div class="dialog" role="dialog" aria-modal="true" aria-label="人工补录单条记录">
      <header class="dialog-head">
        <h3 class="dialog-title">人工补录单条记录</h3>
        <button type="button" class="btn-close" @click="close">关闭</button>
      </header>

      <p class="note">渠道固定为「手工补录」；出处（原文链接）必填，未填写时不会提交。</p>

      <div class="form">
        <label class="field">
          <span class="label">出处（原文链接）<em class="required">必填</em></span>
          <input v-model="form.originUrl" class="input" type="text" placeholder="https://…" />
        </label>
        <label class="field">
          <span class="label">采集日期</span>
          <input v-model="form.collectedAt" class="input" type="date" />
        </label>
        <label class="field">
          <span class="label">原文发布时间</span>
          <input v-model="form.originalPublishTime" class="input" type="text" />
        </label>
        <label class="field">
          <span class="label">岗位 ID</span>
          <input v-model="form.jobTitleId" class="input" type="text" />
        </label>
        <label class="field">
          <span class="label">企业名称</span>
          <input v-model="form.enterpriseName" class="input" type="text" />
        </label>
        <label class="field">
          <span class="label">岗位标题</span>
          <input v-model="form.title" class="input" type="text" />
        </label>
        <label class="field">
          <span class="label">工作城市</span>
          <input v-model="form.workCity" class="input" type="text" />
        </label>
        <label class="field field--wide">
          <span class="label">岗位描述</span>
          <textarea v-model="form.jdText" class="input" rows="3" />
        </label>
      </div>

      <p v-if="error" class="form-error" role="alert">{{ error }}</p>

      <footer class="dialog-foot">
        <button type="button" class="btn-cancel" @click="close">取消</button>
        <button type="button" class="btn-submit" :disabled="submitting" @click="submit">
          {{ submitting ? '正在提交…' : '提交补录' }}
        </button>
      </footer>
    </div>
  </div>
</template>

<style scoped>
.mask {
  position: fixed;
  inset: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--ti-space-4);
  background: rgba(9, 30, 66, 0.55);
}

.dialog {
  width: 100%;
  max-width: 620px;
  max-height: 90vh;
  overflow-y: auto;
  background: var(--ti-color-bg-elevated);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-md);
  padding: var(--ti-space-5);
}

.dialog-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
}

.dialog-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

/* 弹窗×是图标类特例，保留自身尺寸；确认/取消的尺寸由 content-pages.css 统一规格接管 */
.btn-close {
  font: inherit;
  font-size: var(--ti-font-md);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-4);
  cursor: pointer;
}

.btn-cancel,
.btn-submit {
  font: inherit;
  border-radius: var(--ti-radius-sm);
  cursor: pointer;
}

.btn-close {
  color: var(--ti-color-text-secondary);
  background: transparent;
  border: 0;
}

.note {
  margin: var(--ti-space-2) 0 var(--ti-space-4);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--ti-space-3);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  min-width: 0;
}

.field--wide {
  grid-column: 1 / -1;
}

.label {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.required {
  margin-left: var(--ti-space-2);
  font-style: normal;
  color: var(--ti-color-danger-text);
}

.input {
  width: 100%;
  box-sizing: border-box;
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.input:focus-visible,
.btn-close:focus-visible,
.btn-cancel:focus-visible,
.btn-submit:focus-visible {
  outline: var(--ti-focus-ring-width) solid var(--ti-focus-ring-color);
  outline-offset: var(--ti-focus-ring-offset);
}

.form-error {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
  font-size: var(--ti-font-sm);
}

.dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-4);
}

.btn-cancel {
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
}

.btn-submit {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
}

.btn-submit:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
</style>
