import { describe, expect, it } from 'vitest'
import { FALLBACK_HOME, homePath } from './home'

/**
 * 落地页选择（6.1.3）。
 *
 * <p>这组用例守的是一条**看起来能跑、实际会死循环**的路径：`/` 的 redirect 写死 `/dashboard`，
 * 而审计员在 spec 4.4 矩阵里没有看板权限。若落地页不按角色算，
 * 他登录后会被守卫判越权 → `/403` → 点「返回」→ 又跳看板 → 再被拒，
 * 界面上表现为「一直在无权限页出不去」。
 *
 * <p><b>v3.22 起安全管理员角色已删</b>（spec 4.1 用户裁决）：原来那条 `SEC_ADMIN → /profile`
 * 的用例随之删除——不是「改成断言它仍回落」，而是这个角色码已不存在于 `RoleCode`；
 * 留着它会让「已删角色还能拿到落点」这件事在测试里被默认合法。
 */
describe('homePath：按角色决定落地页', () => {
  it('有看板权限的角色落看板', () => {
    expect(homePath(['SYS_ADMIN'])).toBe('/dashboard')
    expect(homePath(['MAJOR_LEADER'])).toBe('/dashboard')
    expect(homePath(['TEACHER'])).toBe('/dashboard')
    expect(homePath(['DATA_ANALYST'])).toBe('/dashboard')
  })

  it('无看板权限的角色各有不会再次被拒的落点', () => {
    // 审计员矩阵里唯一 ● 是「审计日志查询」（system/audit-logs）
    expect(homePath(['AUDITOR'])).toBe('/system/audit-logs')
  })

  it('多角色取第一个命中（会话里权限更强的在前）', () => {
    // 第一个角色码不认识时继续看下一个，而不是直接回落
    expect(homePath(['UNKNOWN_ROLE', 'DATA_ANALYST'])).toBe('/dashboard')
    expect(homePath(['AUDITOR', 'SYS_ADMIN'])).toBe('/system/audit-logs')
    expect(homePath(['DATA_ANALYST', 'AUDITOR'])).toBe('/dashboard')
  })

  it('空角色或未知角色回落到人人可进的个人信息', () => {
    expect(homePath([])).toBe(FALLBACK_HOME)
    expect(homePath(['UNKNOWN_ROLE'])).toBe(FALLBACK_HOME)
  })

  it('兜底页本身不能再有 meta.roles 限制（否则兜底也会被拒）', () => {
    expect(FALLBACK_HOME).toBe('/profile')
  })
})
