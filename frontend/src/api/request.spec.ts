import { AxiosError } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

/**
 * 1.5.10 `request.ts` 错误分流。
 *
 * <p>五条断言对应五条必须成立的约定（plan 6.4 第 3 条、tasks 1.5.3）：
 * 参数错误走 Toast、无权限提示无权限、系统错误弹窗且带 traceId、401 清态跳登录、
 * **失败必须 reject**。最后一条最容易被写成「提示完就 return」，
 * 那样页面会拿着 undefined 继续往下渲染，把错误页当成空数据页。
 *
 * <p>用真实拦截器 + 假 adapter，而不是直接调内部函数：分流逻辑写在拦截器里，
 * 只测函数等于没测「请求真的走了这条路」。
 */
vi.mock('element-plus', () => ({
  ElMessage: { error: vi.fn(), warning: vi.fn(), success: vi.fn(), info: vi.fn() },
  ElMessageBox: { alert: vi.fn() },
}))

vi.mock('@/router', () => ({
  default: {
    push: vi.fn(),
    currentRoute: { value: { fullPath: '/dashboard' } },
  },
}))

import { ElMessage, ElMessageBox } from 'element-plus'
import router from '@/router'
import service, { CODE } from '@/api/request'
import { useUserStore } from '@/stores/user'

type Adapter = (config: unknown) => Promise<unknown>

/**
 * 让下一次请求返回指定的业务信封。
 *
 * <p>非 2xx 必须**自己抛 `AxiosError`**：自定义 adapter 直接 resolve 会绕过 axios 的
 * `validateStatus`，`status: 401` 会被当成成功响应走到业务码分支——
 * 那样测出来的是「假通过」，真实网络下 401 根本不会进业务码分支。
 */
function replyWith(body: unknown, status = 200): void {
  const adapter: Adapter = async (config) => {
    const response = {
      data: body,
      status,
      statusText: status === 200 ? 'OK' : 'ERR',
      headers: {},
      config,
    }
    if (status >= 200 && status < 300) {
      return response
    }
    throw new AxiosError(
      `Request failed with status code ${status}`,
      AxiosError.ERR_BAD_REQUEST,
      config as never,
      null,
      response as never,
    )
  }
  service.defaults.adapter = adapter as never
}

describe('1.5.10 request.ts 错误分流', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('40001 参数不合法：走 Toast，不弹窗', async () => {
    replyWith({ code: CODE.PARAM_INVALID, message: '参数不合法', data: null, traceId: 't-1' })

    await expect(service.get('/probe')).rejects.toBeTruthy()

    expect(ElMessage.error).toHaveBeenCalledWith('参数不合法')
    expect(ElMessageBox.alert).not.toHaveBeenCalled()
  })

  it('40301 无权限：提示里必须出现「无权限」', async () => {
    replyWith({ code: CODE.NO_PERMISSION, message: '无权访问该数据范围', data: null, traceId: 't-2' })

    await expect(service.get('/probe')).rejects.toBeTruthy()

    expect(ElMessage.error).toHaveBeenCalledWith(expect.stringContaining('无权限'))
  })

  it('50000 系统错误：弹窗，且文案带 traceId', async () => {
    replyWith({ code: CODE.SYSTEM_ERROR, message: '系统错误', data: null, traceId: 'trace-abc-123' })

    await expect(service.get('/probe')).rejects.toBeTruthy()

    expect(ElMessageBox.alert).toHaveBeenCalledTimes(1)
    const [content] = vi.mocked(ElMessageBox.alert).mock.calls[0]
    expect(String(content)).toContain('trace-abc-123')
    expect(ElMessage.error).not.toHaveBeenCalled()
  })

  it('HTTP 401：清空会话并跳登录', async () => {
    const user = useUserStore()
    user.setSession({
      token: 'stale-token',
      roles: ['TEACHER'],
      dataScope: 'SCHOOL_DETAIL',
      displayName: '教师',
    })
    replyWith({ code: 401, message: '未登录', data: null, traceId: 't-4' }, 401)

    await expect(service.get('/probe')).rejects.toBeTruthy()

    expect(user.token).toBe('')
    expect(router.push).toHaveBeenCalledWith(
      expect.objectContaining({ path: '/login' }),
    )
  })

  it('失败必须 reject，不得吞掉错误', async () => {
    replyWith({ code: CODE.STATE_CONFLICT, message: '状态冲突', data: null, traceId: 't-5' })

    // 关键断言：不只是「提示过」，而是调用链确实被中断
    await expect(service.get('/probe')).rejects.toThrow('状态冲突')
  })
})
