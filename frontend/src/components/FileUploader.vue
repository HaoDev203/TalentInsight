<script setup lang="ts">
import { computed, ref, watch } from 'vue'

/**
 * 文件上传控件（tasks 6.2.5，SCN-01 / REQ-01 / AC-01）。
 *
 * <p><b>先校验后上传。</b>类型与大小在浏览器里就地判定，超限立刻 `reject`，
 * 不发 `upload`、不碰 axios——先传上去再被服务端拒掉，用户白等一轮还不知道为什么。
 * 校验通过才 `update:modelValue` + `upload`，失败不改变已选的有效文件。
 *
 * <p><b>失败可重试同一文件。</b>组件自己留住选中的 `File` 对象，`retry` 原样交回，
 * 由页面决定重发；组件不直接调 `api/import.ts`，进度/成功/错误态也全部由父组件传入。
 */
interface RejectPayload {
  file: File
  reason: string
}

const props = withDefaults(
  defineProps<{
    modelValue?: File | null
    accept?: string
    maxSizeMb?: number
    progress?: number
    status?: 'idle' | 'uploading' | 'success' | 'error'
    errorText?: string
  }>(),
  {
    modelValue: null,
    accept: '.xlsx,.xls,.csv',
    maxSizeMb: 20,
    progress: 0,
    status: 'idle',
    errorText: '',
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: File | null): void
  (e: 'upload', file: File): void
  (e: 'retry', file: File): void
  (e: 'reject', payload: RejectPayload): void
}>()

const input = ref<HTMLInputElement | null>(null)
/** 本地留一份，父组件没绑 v-model 时重试也能拿回同一个 File */
const heldFile = ref<File | null>(props.modelValue)

watch(
  () => props.modelValue,
  (value) => {
    heldFile.value = value ?? null
  },
)

const progressPercent = computed(() => Math.min(100, Math.max(0, Math.round(props.progress))))

const statusMark = computed(() => {
  switch (props.status) {
    case 'uploading':
      return '…'
    case 'success':
      return '✓'
    case 'error':
      return '!'
    default:
      return '·'
  }
})

const statusText = computed(() => {
  switch (props.status) {
    case 'uploading':
      return '正在上传'
    case 'success':
      return '上传成功'
    case 'error':
      return `上传失败${props.errorText ? `：${props.errorText}` : ''}`
    default:
      return heldFile.value ? '已选择文件，等待上传' : '尚未选择文件'
  }
})

function isAccepted(file: File): boolean {
  const name = file.name.toLowerCase()
  const rules = props.accept
    .split(',')
    .map((rule) => rule.trim().toLowerCase())
    .filter(Boolean)
  return rules.some((rule) => {
    if (rule.startsWith('.')) return name.endsWith(rule)
    if (rule.endsWith('/*')) return file.type.startsWith(rule.slice(0, -1))
    if (rule.includes('/')) return file.type === rule
    return name.endsWith(`.${rule}`)
  })
}

function formatSize(bytes: number): string {
  return bytes >= 1024 * 1024
    ? `${(bytes / 1024 / 1024).toFixed(2)} MB`
    : `${Math.max(1, Math.round(bytes / 1024))} KB`
}

function validate(file: File): string | null {
  if (!isAccepted(file)) {
    return `文件类型不在允许范围（${props.accept}）`
  }
  if (file.size > props.maxSizeMb * 1024 * 1024) {
    return `文件超过 ${props.maxSizeMb} MB 上限（当前 ${formatSize(file.size)}）`
  }
  return null
}

function onSelect(event: Event): void {
  const target = event.target as HTMLInputElement
  const file = target.files?.[0] ?? null
  // 清空 value：连续选同一个文件（含失败后重试）才会再次触发 change
  target.value = ''
  if (!file) {
    return
  }
  const reason = validate(file)
  if (reason) {
    emit('reject', { file, reason })
    return
  }
  heldFile.value = file
  emit('update:modelValue', file)
  emit('upload', file)
}

function pick(): void {
  input.value?.click()
}

function retry(): void {
  if (heldFile.value) {
    emit('retry', heldFile.value)
  }
}
</script>

<template>
  <div class="uploader">
    <input
      ref="input"
      class="file-input"
      type="file"
      :accept="accept"
      tabindex="-1"
      aria-hidden="true"
      @change="onSelect"
    />

    <div class="pick-row">
      <button type="button" class="btn-pick" @click="pick">选择文件</button>
      <span class="constraint">支持 {{ accept }}，单文件不超过 {{ maxSizeMb }} MB</span>
    </div>

    <p v-if="heldFile" class="file-name">
      已选文件：{{ heldFile?.name }}（{{ formatSize(heldFile?.size ?? 0) }}）
    </p>

    <p class="status" :class="`status--${status}`" role="status">
      <span class="status-mark" aria-hidden="true">{{ statusMark }}</span>{{ statusText }}
    </p>

    <template v-if="status === 'uploading'">
      <div
        class="progress"
        role="progressbar"
        :aria-valuenow="progressPercent"
        aria-valuemin="0"
        aria-valuemax="100"
      >
        <div class="progress-fill" :style="{ width: `${progressPercent}%` }" />
      </div>
      <p class="progress-text">{{ progressPercent }}%</p>
    </template>

    <button v-if="status === 'error' && heldFile" type="button" class="btn-retry" @click="retry">
      重试该文件
    </button>
  </div>
</template>

<style scoped>
.uploader {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
}

/* 视觉隐藏但保留 .click() 可用性；键盘入口是上面的按钮 */
.file-input {
  position: absolute;
  width: 1px;
  height: 1px;
  opacity: 0;
  overflow: hidden;
}

.pick-row {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.btn-pick,
.btn-retry {
  font: inherit;
  font-size: var(--ti-font-md);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-4);
  cursor: pointer;
}

/* 选择文件是主操作，重试是次级线框，不做成两个等高饱和实心按钮 */
.btn-pick {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
}

.btn-pick:hover {
  background: var(--ti-color-primary-hover);
  border-color: var(--ti-color-primary-hover);
}

.btn-retry {
  margin-top: var(--ti-space-3);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
}

.btn-retry:hover {
  background: var(--ti-color-bg-hover);
}

.constraint,
.file-name,
.progress-text {
  margin: 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.file-name {
  margin-top: var(--ti-space-3);
  color: var(--ti-color-text);
}

.status {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-1) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  font-size: var(--ti-font-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
}

.status--success {
  background: var(--ti-color-success-bg);
  color: var(--ti-color-success-text);
}

.status--error {
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
}

.status--uploading {
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
}

.status-mark {
  font-weight: 700;
}

.progress {
  margin-top: var(--ti-space-3);
  height: 6px;
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
  overflow: hidden;
}

.progress-fill {
  height: 100%;
  background: var(--ti-color-primary);
  transition: width var(--ti-motion-fast) linear;
}

.progress-text {
  margin-top: var(--ti-space-1);
  font-variant-numeric: tabular-nums;
}
</style>
