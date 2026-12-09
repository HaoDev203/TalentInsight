import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.11.9 个人信息页的改密表单（REQ-51、AC-76/77；plan 7.4）。
 *
 * <p><b>要钉住的是五件事</b>，都不是「页面上出现了某句话」：
 * ① 改密表单收进弹窗（2026-12-09 用户裁决：表单不裸露在页面上）——入口在「安全设置」，
 *    弹窗未打开时页面上不得出现密码输入框；
 * ② 三项输入齐备、旧的「修改密码不可用」必须消失（曾经它就是一个 disabled 按钮 + 一段说明）；
 * ③ 两次新密码不一致时**不发请求**——发出去也只能换回一个参数错误；
 * ④ 失败时显示服务端原话且**不清会话**（清了会让人以为改成功却登不进去）；
 * ⑤ 成功时**先清会话再跳登录**（后端不返回新令牌、也不吊销旧令牌，P-99）。
 *
 * <p><b>为什么不断言 Toast 文案</b>：`ElMessage` 挂在 body 上，是全局副作用；
 * 断言它需要等动画与定时器，脆而且与「用户看到什么」不严格对应。页面内的错误行
 * 与 `router.push` 才是本页真正的产出。
 */

const { pushSpy, routeQuery } = vi.hoisted(() => ({
  pushSpy: vi.fn(),
  routeQuery: { value: {} as Record<string, string> },
}))

vi.mock('@/api/auth', () => ({
  me: vi.fn(),
  changePassword: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: pushSpy }),
  useRoute: () => ({ query: routeQuery.value }),
}))

/** `stores/user` 与 `api/request` 都会牵到真实路由表，打桩避免整棵路由被加载。 */
vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

import { changePassword, me } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import ProfileView from '@/views/ProfileView.vue'

const OLD_PASSWORD = 'Passw0rd!'
const NEW_PASSWORD = 'NewPassw0rd!'

function login(): void {
  useUserStore().setSession(
    { token: 'token-1', roles: ['TEACHER'], dataScope: '校内明细+校外聚合', userId: '9' },
    'teacher01',
  )
}

async function mountView(): Promise<ReturnType<typeof mount>> {
  const wrapper = mount(ProfileView)
  await flushPromises()
  return wrapper
}

/** 改密入口收在「安全设置」区；点开后表单在弹窗里。 */
async function openPwdDialog(wrapper: ReturnType<typeof mount>): Promise<void> {
  const entry = wrapper.findAll('button').find((b) => b.text() === '修改密码')
  expect(entry).toBeTruthy()
  await entry!.trigger('click')
  await flushPromises()
  expect(wrapper.find('[role="dialog"]').exists()).toBe(true)
}

async function fill(
  wrapper: ReturnType<typeof mount>,
  oldPassword: string,
  newPassword: string,
  confirmPassword: string,
): Promise<void> {
  const inputs = wrapper.findAll('input[type="password"]')
  await inputs[0].setValue(oldPassword)
  await inputs[1].setValue(newPassword)
  await inputs[2].setValue(confirmPassword)
}

async function submit(wrapper: ReturnType<typeof mount>): Promise<void> {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('6.11.9 个人信息 · 修改密码（REQ-51）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    sessionStorage.clear()
    pushSpy.mockReset()
    routeQuery.value = {}
    vi.mocked(changePassword).mockReset()
    vi.mocked(me).mockResolvedValue({
      userId: '9',
      roles: ['TEACHER'],
      dataScope: '校内明细+校外聚合',
    })
  })

  it('顶栏带 ?action=password 进入：改密弹窗直接打开（免找入口）', async () => {
    login()
    routeQuery.value = { action: 'password' }
    const wrapper = await mountView()

    expect(wrapper.find('[role="dialog"]').exists()).toBe(true)
    expect(wrapper.findAll('input[type="password"]')).toHaveLength(3)
    wrapper.unmount()
  })

  it('表单收进弹窗：未打开时页面没有密码输入框，打开后三项齐备', async () => {
    login()
    const wrapper = await mountView()

    // 弹窗未打开：页面上不该有裸露的密码输入框
    expect(wrapper.findAll('input[type="password"]')).toHaveLength(0)
    await openPwdDialog(wrapper)

    expect(wrapper.findAll('input[type="password"]')).toHaveLength(3)
    // 这三句是 v4.59~v5.09 期间的「显式降级」文案：接口补上后必须一起删掉，
    // 否则页面一边能改密、一边说「后端未提供端点」
    expect(wrapper.text()).not.toContain('修改密码不可用')
    expect(wrapper.text()).not.toContain('后端未提供改密端点')
    expect(wrapper.text()).not.toContain('保存成功')
    const submitButton = wrapper.findAll('button').find((b) => b.text().includes('保存新密码'))
    expect(submitButton).toBeTruthy()
    expect(submitButton?.attributes('disabled')).toBeUndefined()
  })

  it('两次新密码不一致：不发请求，就地提示（AC-77 的前置校验）', async () => {
    login()
    const wrapper = await mountView()
    await openPwdDialog(wrapper)

    await fill(wrapper, OLD_PASSWORD, NEW_PASSWORD, 'NewPassw0rd?')
    await submit(wrapper)

    expect(changePassword).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('两次输入的新密码不一致')
  })

  it('原密码为空：不发请求（把空串发上去只会换回一个参数错误）', async () => {
    login()
    const wrapper = await mountView()
    await openPwdDialog(wrapper)

    await fill(wrapper, '', NEW_PASSWORD, NEW_PASSWORD)
    await submit(wrapper)

    expect(changePassword).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('请填写原密码')
  })

  it('服务端拒绝（原密码错）：显示原话，且不清会话、不跳登录', async () => {
    login()
    vi.mocked(changePassword).mockRejectedValue(new Error('原密码错误'))
    const wrapper = await mountView()
    await openPwdDialog(wrapper)

    await fill(wrapper, OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD)
    await submit(wrapper)

    expect(wrapper.text()).toContain('原密码错误')
    // 清会话会让人以为「改成功了却登不进去」，而真实原因是原密码打错
    expect(useUserStore().token).toBe('token-1')
    expect(pushSpy).not.toHaveBeenCalled()
  })

  it('成功：先清本地会话再跳登录（后端不返回新令牌，P-99）', async () => {
    login()
    vi.mocked(changePassword).mockResolvedValue(undefined)
    const wrapper = await mountView()
    await openPwdDialog(wrapper)

    await fill(wrapper, OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD)
    await submit(wrapper)

    // 报文只带两个字段：userId 不在请求体里（身份靠网关注入头）
    expect(changePassword).toHaveBeenCalledWith({
      oldPassword: OLD_PASSWORD,
      newPassword: NEW_PASSWORD,
    })
    expect(useUserStore().token).toBe('')
    expect(pushSpy).toHaveBeenCalledWith('/login')
    // 成功路径不得残留错误行
    expect(wrapper.text()).not.toContain('原密码错误')
  })

  it('账号信息：本地会话与 /me 一致时显示核验通过，不一致时不静默', async () => {
    login()
    const wrapper = await mountView()
    expect(wrapper.text()).toContain('已通过服务端核验')

    // 服务端返回了另一个 userId：对账必须露出来，不能把不一致折叠成「正常」
    vi.mocked(me).mockResolvedValue({
      userId: '42',
      roles: ['TEACHER'],
      dataScope: '校内明细+校外聚合',
    })
    await wrapper.findAll('button').find((b) => b.text() === '刷新')!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('本地登录信息与服务端返回不一致')
  })
})
