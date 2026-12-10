import { describe, expect, it } from 'vitest'
import router from '@/router'

/**
 * 侧栏可见角色必须与后端鉴权边界一致（plan 7.1、tasks 2.3.14）。
 *
 * <p>`meta.roles` 只控制菜单可见性，不是安全边界；但它**不得多于**后端
 * `AuthContext.requireAnyRole(...)` 的角色集——多一个就是「入口能看见、点进去 40301」。
 * 跨语言没法自动比对，所以把实测踩过的口径在这里钉死：改后端常量或改路由都要来改这里，
 * 改不动就是有人在放宽可见性。
 *
 * <p>2026-12-10 用户实测截图暴露的两处：教师能看到「紧缺分析」、数据分析员能看到
 * 「课程缺口分析」，点进去都是一条红条。
 */
function rolesOf(path: string): string[] {
  const record = router.getRoutes().find((r) => r.path === path)
  expect(record, `路由 ${path} 不存在`).toBeTruthy()
  return ((record!.meta as { roles?: string[] }).roles ?? []).slice().sort()
}

describe('侧栏 meta.roles 与后端鉴权边界一致', () => {
  it('紧缺分析不发教师：首屏数据源 TagController.unmapped 只放 DATA_ANALYST + MAJOR_LEADER', () => {
    const roles = rolesOf('/analysis/shortage')
    // spec 4.4「紧缺结果查看」教师格是 △（依据不足、默认拒绝，OI-18 待裁定）
    expect(roles).not.toContain('TEACHER')
    expect(roles).toEqual(['DATA_ANALYST', 'MAJOR_LEADER', 'SYS_ADMIN'])
  })

  it('课程缺口分析保留数据分析员：spec 4.4 该格是 ○（仅聚合，可看结论）', () => {
    const roles = rolesOf('/resource/curriculum-gap')
    // 该页任务端点 AiTaskController.VIEWERS = 三角色；页面已按角色降级，不再为
    // 无提交权的角色拉课程列表（见 CurriculumGapView 的 onMounted）
    expect(roles).toEqual(['DATA_ANALYST', 'MAJOR_LEADER', 'SYS_ADMIN', 'TEACHER'])
    expect(roles).not.toContain('AUDITOR')
  })

  it('治理三页只发数据分析员（超管按 D-37 短路放行）', () => {
    for (const path of [
      '/import',
      '/governance/normalize',
      '/governance/tags',
      '/governance/issues',
    ]) {
      expect(rolesOf(path), path).toEqual(['DATA_ANALYST', 'SYS_ADMIN'])
    }
  })

  it('课程四页只发专业负责人与教师（超管按 D-37 短路放行）', () => {
    for (const path of [
      '/resource/courses',
      '/resource/cases',
      '/resource/course-suggestions',
      '/resource/curriculum-gap',
    ]) {
      const roles = rolesOf(path)
      expect(roles, path).toContain('MAJOR_LEADER')
      expect(roles, path).toContain('TEACHER')
      expect(roles, path).not.toContain('AUDITOR')
    }
  })

  it('审计日志只发审计员；账号与 AI 配置只发系统管理员', () => {
    expect(rolesOf('/system/audit-logs')).toEqual(['AUDITOR', 'SYS_ADMIN'])
    expect(rolesOf('/system/users')).toEqual(['SYS_ADMIN'])
    expect(rolesOf('/system/ai-config')).toEqual(['SYS_ADMIN'])
  })
})
