import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.11.8 AI 模型配置（可写 + 用量）（spec v3.0、plan 6.3、D-42、D-43）。
 *
 * <p><b>这批断言防的是「看起来做了」</b>。配置页最容易退化成五件事：
 * 多出一个「测试连接」（把 D-38 消灭的同步长耗时调用引回来）、漏掉「最长 30 秒生效」
 * （用户以为立刻生效）、密钥留空被当成清空（改个超时顺手删掉密钥）、环境变量锁定的字段
 * 仍可编辑（反复保存一个改不动的值）、用量为 0 条却显示「0 次」（0 被读成「跑过但没消耗」）。
 * 这五种都不会报错，只会让结论悄悄变错。
 */

vi.mock('@/api/ai', () => ({
  getAiConfig: vi.fn(),
  getAiUsage: vi.fn(),
}))

vi.mock('@/api/system', () => ({
  putAiConfig: vi.fn(),
}))

import { getAiConfig, getAiUsage } from '@/api/ai'
import { putAiConfig } from '@/api/system'
import AiConfigView from '@/views/AiConfigView.vue'

const CONNECTED = {
  model: 'deepseek-chat',
  baseUrl: 'http://llm.local/v1/chat/completions',
  apiKeyMasked: '****3456',
  configured: true,
  usable: true,
  clientKind: 'HttpLlmClient',
  timeoutMs: '3000',
  maxRetries: 2,
  circuitThreshold: 5,
  circuitCooldownMs: '30000',
  enabled: true,
  sources: { model: '数据库', baseUrl: '数据库', apiKey: '数据库', timeoutMs: '默认', enabled: '数据库' },
  keyWritable: true,
  secretKeyConfigured: true,
  effectiveAfterSeconds: 30,
  usageNote: '按每次调用一行记录（成功与降级都记），保留 180 天',
}

const UNCONFIGURED = {
  ...CONNECTED,
  model: '',
  baseUrl: '',
  apiKeyMasked: '',
  configured: false,
  usable: false,
  sources: { model: '未配置', baseUrl: '未配置', apiKey: '未配置', timeoutMs: '默认', enabled: '默认' },
}

const EMPTY_USAGE = {
  hasData: false,
  from: '2026-11-29',
  to: '2026-12-05',
  totalCalls: '0',
  totalTokens: '0',
  promptTokens: '0',
  completionTokens: '0',
  failedCalls: '0',
  callsWithoutTokens: '0',
  byScene: [],
  byDay: [],
}

const USAGE = {
  hasData: true,
  from: '2026-11-29',
  to: '2026-12-05',
  totalCalls: '12',
  totalTokens: '3400',
  promptTokens: '2000',
  completionTokens: '1400',
  failedCalls: '2',
  callsWithoutTokens: '1',
  byScene: [{ scene: 'T-06', calls: '9', tokens: '3000', failed: '2' }],
  byDay: [{ day: '2026-12-05', calls: '12', tokens: '3400' }],
}

const mockedConfig = vi.mocked(getAiConfig)
const mockedUsage = vi.mocked(getAiUsage)
const mockedSave = vi.mocked(putAiConfig)

async function mountView(): Promise<ReturnType<typeof mount>> {
  const wrapper = mount(AiConfigView)
  await flushPromises()
  return wrapper
}

function fieldByLabel(wrapper: ReturnType<typeof mount>, label: string) {
  return wrapper.findAll('.field').find((f) => f.text().includes(label))
}

describe('AiConfigView（可写配置 + 用量）', () => {
  beforeEach(() => {
    mockedConfig.mockReset()
    mockedUsage.mockReset()
    mockedSave.mockReset()
    mockedUsage.mockResolvedValue(EMPTY_USAGE)
  })

  it('已接入时显示模型名、掩码密钥、来源标注与「已接入」', async () => {
    mockedConfig.mockResolvedValue(CONNECTED)
    const text = (await mountView()).text()

    expect(text).toContain('deepseek-chat')
    expect(text).toContain('****3456')
    expect(text).toContain('已接入')
    expect(text).toContain('数据库')
    // 掩码之外不允许出现更长的密钥片段
    expect(text).not.toContain('abcdef')
  })

  it('未接入时显式标「未接入」并把空值写成「未配置」，不编造默认模型名', async () => {
    mockedConfig.mockResolvedValue(UNCONFIGURED)
    const text = (await mountView()).text()

    expect(text).toContain('未接入 · 所有 AI 调用按「不可用」降级')
    expect(text).toContain('未配置')
    expect(text).not.toContain('deepseek-chat')
  })

  it('保存按钮可用（不再是只读页），且仍然没有「测试连接」', async () => {
    mockedConfig.mockResolvedValue(CONNECTED)
    const wrapper = await mountView()

    const saveButton = wrapper.findAll('button').find((b) => b.text().includes('保存配置'))
    expect(saveButton?.exists()).toBe(true)
    expect(saveButton?.attributes('disabled')).toBeUndefined()

    // D-38：试调会把 10 秒网关超时下的同步调用引回来
    expect(wrapper.findAll('button').some((b) => b.text().includes('测试连接'))).toBe(false)
  })

  it('未配 TI_SECRET_KEY：密钥输入框禁用，并说明原因（地址与模型名仍可保存）', async () => {
    mockedConfig.mockResolvedValue({
      ...CONNECTED,
      apiKeyMasked: '',
      keyWritable: false,
      secretKeyConfigured: false,
      sources: { ...CONNECTED.sources, apiKey: '密钥不可用' },
    })
    const wrapper = await mountView()

    const keyField = fieldByLabel(wrapper, '访问密钥')
    const input = keyField?.find('input[type="password"]')
    expect(input?.attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('TI_SECRET_KEY')
    // 「不可用」必须给具体原因，而不是笼统的「暂不可用」
    expect(wrapper.text()).toContain('地址与模型名仍可保存')
  })

  it('环境变量锁定的字段禁用并标注，不让人反复保存一个改不动的值', async () => {
    mockedConfig.mockResolvedValue({
      ...CONNECTED,
      sources: { ...CONNECTED.sources, baseUrl: '环境变量' },
    })
    const wrapper = await mountView()

    const baseUrlField = fieldByLabel(wrapper, '接口地址')
    expect(baseUrlField?.find('input[type="text"]').attributes('disabled')).toBeDefined()
    expect(baseUrlField?.text()).toContain('已被环境变量覆盖')
  })

  it('保存：apiKey 留空即保持不变（不被当成清空），成功后提示「最长 30 秒生效」', async () => {
    mockedConfig.mockResolvedValue(CONNECTED)
    mockedSave.mockResolvedValue({ saved: true, keys: ['ai.llm.model'], effectiveAfterSeconds: 30 })
    const wrapper = await mountView()

    await wrapper.findAll('button').find((b) => b.text().includes('保存配置'))!.trigger('click')
    await flushPromises()

    expect(mockedSave).toHaveBeenCalledTimes(1)
    const payload = mockedSave.mock.calls[0][0]
    expect(payload.apiKey).toBe('')
    expect(payload.clearApiKey).toBe(false)
    expect(wrapper.text()).toContain('最长 30 秒后对运行中的分析服务生效')
  })

  it('保存失败：把服务端原因原文透出，不折成「保存失败」四个字', async () => {
    mockedConfig.mockResolvedValue(CONNECTED)
    mockedSave.mockRejectedValue(
      new Error('密钥加密密钥未配置：请先为服务设置环境变量 TI_SECRET_KEY 再保存访问密钥'),
    )
    const wrapper = await mountView()

    await wrapper.findAll('button').find((b) => b.text().includes('保存配置'))!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('保存失败')
    expect(wrapper.text()).toContain('TI_SECRET_KEY')
  })

  it('用量无记录：显示「暂无调用记录」，不出现 0 次 / 0 token', async () => {
    mockedConfig.mockResolvedValue(CONNECTED)
    mockedUsage.mockResolvedValue(EMPTY_USAGE)
    const text = (await mountView()).text()

    expect(text).toContain('暂无调用记录')
    expect(text).not.toContain('0 次')
    expect(text).not.toContain('token 合计')
  })

  it('用量有数据：显示次数、token 合计与按场景分组，并说明 token 缺明细的次数', async () => {
    mockedConfig.mockResolvedValue(CONNECTED)
    mockedUsage.mockResolvedValue(USAGE)
    const text = (await mountView()).text()

    expect(text).toContain('12')
    expect(text).toContain('3,400')
    expect(text).toContain('T-06')
    expect(text).toContain('1 次调用未返回 token 明细')
  })

  it('拉取失败时给出原因与重试入口，而不是渲染成空配置', async () => {
    mockedConfig.mockRejectedValue(new Error('网关 502'))
    const wrapper = await mountView()

    expect(wrapper.text()).toContain('配置加载失败')
    expect(wrapper.text()).toContain('网关 502')
    expect(wrapper.findAll('button').some((b) => b.text().includes('重试'))).toBe(true)
  })
})
