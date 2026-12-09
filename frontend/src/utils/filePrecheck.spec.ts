import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * filePrecheck 单测（tasks 6.5.13；用户需求 2：上传前的格式/字段/合法性预校验）。
 *
 * <p>规则口径全部来自后端 `ImportTemplateColumns`（必填三列、DC-01、jdText、
 * headcount、薪资成对）与 BI-02（重复链接判重覆盖提示）。断言既钉住「该报什么」，
 * 也钉住「不该报什么」——后端没有明文的规则（学历枚举、发布时间晚于采集时间）
 * 前端不得自行发明，否则每换一次后端口径前端就误报一批。
 *
 * <p>xlsx 路径用 `vi.mock('xlsx')` 顶掉解析库：单测不关心 xlsx 二进制格式，
 * 只关心「从二维表到校验结果」的编排与动态 import 分包路径真实可达。
 */

import { precheckFile, type PrecheckResult } from '@/utils/filePrecheck'

vi.mock('xlsx', () => ({
  read: vi.fn(() => ({
    SheetNames: ['Sheet1'],
    Sheets: { Sheet1: {} },
  })),
  utils: {
    sheet_to_json: vi.fn(() => [] as unknown[][]),
  },
}))

import * as XLSX from 'xlsx'

function csvFile(content: string, name = 'posts.csv'): File {
  return new File([content], name, { type: 'text/csv' })
}

const CLEAN_CSV = [
  '职位名称,企业名称,工作城市,原始链接,职位描述',
  'Java 开发,某科技,南京,https://example.com/jobs/1,负责后端开发',
  '前端开发,另一家科技,苏州,https://example.com/jobs/2,负责前端开发',
].join('\n')

describe('filePrecheck：文件级（整批）校验', () => {
  it('干净文件：表头、行数齐全，不阻断、无问题', async () => {
    const result = await precheckFile(csvFile(CLEAN_CSV))
    expect(result.blocking).toBe(false)
    expect(result.headers).toEqual(['职位名称', '企业名称', '工作城市', '原始链接', '职位描述'])
    expect(result.totalRows).toBe(2)
    expect(result.issues).toEqual([])
    expect(result.duplicateUrls).toEqual([])
  })

  it('没有任何表头（空文件）：阻断并说明原因', async () => {
    const result = await precheckFile(csvFile(''))
    expect(result.blocking).toBe(true)
    expect(result.issues[0].message).toContain('未解析出表头行')
  })

  it('缺必填列：阻断并逐个列出缺失的列名', async () => {
    const result = await precheckFile(csvFile('职位名称,原始链接,职位描述\nJava,https://a.com/x,开发'))
    expect(result.blocking).toBe(true)
    expect(result.issues[0].message).toContain('企业名称')
    expect(result.issues[0].message).toContain('工作城市')
    // 不阻断的行级校验不再继续跑（列都没了，行号定位没有意义）
    expect(result.issues.length).toBe(1)
  })

  it('必填列齐全但没有原始链接/外部编号列（DC-01）：阻断', async () => {
    const result = await precheckFile(csvFile('职位名称,企业名称,工作城市\nJava,某科技,南京'))
    expect(result.blocking).toBe(true)
    expect(result.issues[0].message).toContain('DC-01')
  })

  it('表头用别名（岗位名称/公司名称/工作地点/来源链接）同样命中，不误报', async () => {
    const result = await precheckFile(
      csvFile('岗位名称,公司名称,工作地点,来源链接,岗位职责\nJava,某科技,南京,https://a.com/1,开发'),
    )
    expect(result.blocking).toBe(false)
    expect(result.issues).toEqual([])
  })
})

describe('filePrecheck：行级校验（带行号定位，不阻断）', () => {
  it('行内必填值缺失、DC-01 双空、URL 格式错，各定位到具体行号与列', async () => {
    const content = [
      '职位名称,企业名称,工作城市,原始链接,职位描述',
      'Java 开发,某科技,,https://example.com/1,开发',
      ',某科技,南京,,开发', // 职位名空 + 链接空（无外部编号列 → DC-01 命中）
      '前端开发,另一家,苏州,ftp://bad.example/x,开发', // URL 格式错
    ].join('\n')
    const result = await precheckFile(csvFile(content))

    expect(result.blocking).toBe(false)
    expect(result.totalRows).toBe(3)
    const byRow = (rowNo: number) => result.issues.filter((issue) => issue.rowNo === rowNo)

    const row1 = byRow(1)
    expect(row1.map((issue) => issue.message)).toContainEqual('工作城市为空（该行会被逐行拒收）')
    expect(row1[0].column).toBe('工作城市')

    const row2 = byRow(2)
    expect(row2.some((issue) => issue.message.includes('职位名称为空'))).toBe(true)
    expect(row2.some((issue) => issue.message.includes('DC-01'))).toBe(true)

    expect(byRow(3).some((issue) => issue.message.includes('http(s)'))).toBe(true)
  })

  it('招聘人数非整数、薪资不成对、下限大于上限：分别报错', async () => {
    const content = [
      '职位名称,企业名称,工作城市,原始链接,职位描述,招聘人数,薪资下限,薪资上限',
      'A,B,南京,https://a.com/1,开发,三,12000,',
      'C,D,南京,https://a.com/2,开发,2,,18000',
      'E,F,南京,https://a.com/3,开发,2,18000,12000',
    ].join('\n')
    const result = await precheckFile(csvFile(content))

    expect(result.blocking).toBe(false)
    const messages = result.issues.map((issue) => issue.message)
    expect(messages).toContainEqual('招聘人数「三」不是整数（后端要求整数且 ≥ 1）')
    expect(messages).toContainEqual('薪资下限与上限必须成对填写（只填了一端）')
    expect(messages).toContainEqual('薪资下限 18000 大于上限 12000')
    // 行 1 招聘人数「三」非法 + 薪资不成对：同一条行号下两条
    expect(result.issues.filter((issue) => issue.rowNo === 1).length).toBe(2)
  })

  it('有外部编号列时原始链接可缺（DC-01 二选一），但整行都空仍报错', async () => {
    const content = [
      '职位名称,企业名称,工作城市,原始链接,外部编号,职位描述',
      'A,B,南京,,EXT-001,开发',
      'C,D,南京,,,开发',
    ].join('\n')
    const result = await precheckFile(csvFile(content))

    expect(result.blocking).toBe(false)
    expect(result.issues.map((issue) => issue.rowNo)).toEqual([2])
    expect(result.issues[0].message).toContain('原始链接与外部编号均为空')
  })

  it('职位描述列存在且某行为空：报「该行会被拒收」（后端逐行口径）', async () => {
    const content = [
      '职位名称,企业名称,工作城市,原始链接,职位描述',
      'A,B,南京,https://a.com/1,',
    ].join('\n')
    const result = await precheckFile(csvFile(content))
    expect(result.issues.map((issue) => issue.message)).toContainEqual(
      '职位描述为空（入库必需，该行会被拒收）',
    )
  })

  it('重复原始链接：warning 级提示（BI-02 判重覆盖），不是错误、不阻断', async () => {
    const content = [
      '职位名称,企业名称,工作城市,原始链接,职位描述',
      'A,B,南京,https://a.com/1,开发',
      'C,D,苏州,https://a.com/1,开发',
      'E,F,南京,https://a.com/2,开发',
    ].join('\n')
    const result = await precheckFile(csvFile(content))

    expect(result.blocking).toBe(false)
    expect(result.duplicateUrls).toEqual([{ url: 'https://a.com/1', rowNos: [1, 2] }])
    expect(result.issues).toEqual([])
  })

  it('问题超过 50 条：截断并置 issuesTruncated（不刷爆面板）', async () => {
    const lines = ['职位名称,企业名称,工作城市,原始链接,职位描述']
    for (let i = 1; i <= 60; i += 1) {
      // 每行都缺工作城市 → 60 条行级错误
      lines.push(`岗位${i},企业${i},,https://a.com/${i},开发`)
    }
    const result = await precheckFile(csvFile(lines.join('\n')))
    expect(result.issues.length).toBe(50)
    expect(result.issuesTruncated).toBe(true)
  })
})

describe('filePrecheck：大文件切片读取（跨片边界正确拼行）', () => {
  it('内容超过 1MB 单片大小时行数与内容仍然正确', async () => {
    // 每行约 1KB（JD 用长文本撑开），2200 行 ≈ 2.2MB > 1MB 切片
    const jd = '负责后端服务开发与维护。'.repeat(80)
    const lines = ['职位名称,企业名称,工作城市,原始链接,职位描述']
    for (let i = 1; i <= 2200; i += 1) {
      lines.push(`岗位${i},企业${i},南京,https://a.com/${i},${jd}`)
    }
    const result = await precheckFile(csvFile(lines.join('\n')))
    expect(result.totalRows).toBe(2200)
    expect(result.blocking).toBe(false)
    expect(result.issues).toEqual([])
  })
})

describe('filePrecheck：xlsx/xls 路径（动态 import 分包）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  function mockSheetRows(rows: unknown[][]): void {
    vi.mocked(XLSX.utils.sheet_to_json).mockReturnValue(rows as never)
  }

  it('xlsx 干净表：解析后走同一套校验', async () => {
    mockSheetRows([
      ['职位名称', '企业名称', '工作城市', '原始链接', '职位描述'],
      ['Java', '某科技', '南京', 'https://a.com/1', '开发'],
    ])
    const result = await precheckFile(new File([new Uint8Array([1])], 'posts.xlsx'))
    expect(XLSX.read).toHaveBeenCalled()
    expect(result.blocking).toBe(false)
    expect(result.totalRows).toBe(1)
    expect(result.issues).toEqual([])
  })

  it('xlsx 缺必填列：同样阻断', async () => {
    mockSheetRows([['职位名称', '原始链接'], ['Java', 'https://a.com/1']])
    const result = await precheckFile(new File([new Uint8Array([1])], 'posts.xlsx'))
    expect(result.blocking).toBe(true)
    expect(result.issues[0].message).toContain('企业名称')
  })

  it('xlsx 解析抛错（损坏/加密）：阻断并如实说明，不吞错', async () => {
    vi.mocked(XLSX.read).mockImplementation(() => {
      throw new Error('文件损坏')
    })
    const result = await precheckFile(new File([new Uint8Array([1])], 'posts.xlsx'))
    expect(result.blocking).toBe(true)
    expect(result.issues[0].message).toContain('文件损坏')
  })

  it('不支持的扩展名：阻断说明', async () => {
    const result: PrecheckResult = await precheckFile(
      new File(['x'], 'posts.docx', { type: 'application/msword' }),
    )
    expect(result.blocking).toBe(true)
    expect(result.issues[0].message).toContain('不在预校验支持范围')
  })
})
