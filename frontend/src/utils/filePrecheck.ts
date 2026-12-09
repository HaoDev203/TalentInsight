import { FIELD_LABELS, REQUIRED_FIELDS, resolveColumns } from '@/constants/importColumns'

/**
 * 导入文件上传前预校验（tasks 6.5.13 裁决；用户需求 2/4）。
 *
 * <p><b>只做客户端能诚实判定的事</b>：文件能不能解析出表头、必填列是否齐备、
 * 逐行值是否命中后端已明文的拒收规则（DC-01 原始链接/外部编号至少一项、
 * jdText 不能为空、headcount 正整数、薪资成对且下限 ≤ 上限）、原始链接是否重复
 * （BI-02 判重覆盖提示）。后端没有明文的规则（学历/经验取值枚举、发布时间晚于采集时间）
 * 前端**不猜**——猜错一条就是误导，漏提醒一条由后端逐行拒收兜底。
 *
 * <p><b>大文件不阻塞主线程</b>（用户需求 4）：CSV 按 1MB 切片读取，每片之间有真实的
 * `await`（Blob.arrayBuffer 是异步 I/O），解析循环在片间让出事件循环；
 * xlsx 走动态 `import('xlsx')` 单独分包，不进主 bundle。xlsx 库只有同步解析 API，
 * 超大 xlsx 在解析瞬间仍可能短暂阻塞——这是已登记的缺口（tasks 6.5.13），
 * 上限 20MB（FileUploader）下可接受。
 *
 * <p><b>分片上传的登记说明</b>：后端 `POST /import-tasks` 只有一个 multipart 端点，
 * 无分片受理能力；前端不得编造接口。上传仍是单请求流式传输（axios onUploadProgress
 * 给真实进度），「分片」只发生在客户端解析侧。若未来需要真正的断点续传，须先在后端
 * 增加分片端点并更新 spec，再改前端。
 */

export type PrecheckSeverity = 'error' | 'warning'

export interface PrecheckIssue {
  severity: PrecheckSeverity
  /** 数据行号（1 起，不含表头行）；文件级问题为 null */
  rowNo: number | null
  /** 涉及的表头列名；文件级问题为 null */
  column: string | null
  message: string
}

export interface DuplicateUrlGroup {
  url: string
  rowNos: number[]
}

export interface PrecheckResult {
  /** 解析出的表头（原样，未命中别名的也在里面） */
  headers: string[]
  /** 数据行数（不含表头） */
  totalRows: number
  issues: PrecheckIssue[]
  /** issues 超过上限被截断（只保留前 N 条，避免千行错误刷爆面板） */
  issuesTruncated: boolean
  /**
   * 阻断上传：存在整批必失败的问题（表头不可解析、必填列缺失、
   * 没有任何列能提供原始链接或外部编号）。行级问题不阻断——后端逐行拒收，
   * 用户可以接受部分失败继续上传。
   */
  blocking: boolean
  /** 重复的原始链接分组（≤5 组，每组带全部重复行号）；BI-02 判重覆盖，不是错误 */
  duplicateUrls: DuplicateUrlGroup[]
}

/** issues 面板最多展示的条数；超过则截断并置 issuesTruncated。 */
const MAX_ISSUES = 50
const MAX_DUPLICATE_GROUPS = 5
/** CSV 每次读取的切片大小；切片间让出事件循环。 */
const CSV_CHUNK_BYTES = 1024 * 1024

function blockingResult(
  headers: string[],
  message: string,
  extra: Partial<PrecheckResult> = {},
): PrecheckResult {
  return {
    headers,
    totalRows: extra.totalRows ?? 0,
    issues: [{ severity: 'error', rowNo: null, column: null, message }, ...(extra.issues ?? [])],
    issuesTruncated: false,
    blocking: true,
    duplicateUrls: extra.duplicateUrls ?? [],
  }
}

/**
 * 校验表头行与列解析结果。返回阻断性错误（有则整批必失败），无阻断时返回列解析表。
 */
function checkHeaders(
  headers: string[],
): { blocking: PrecheckResult; resolved: Record<string, number> } | {
  blocking: null
  resolved: Record<string, number>
} {
  if (headers.length === 0 || headers.every((header) => !header.trim())) {
    return {
      blocking: blockingResult(headers, '文件未解析出表头行：请检查首行是否为列名（或选择了错误的文件）'),
      resolved: {},
    }
  }
  const resolved = resolveColumns(headers)
  const missingRequired = REQUIRED_FIELDS.filter((field) => resolved[field] === undefined)
  if (missingRequired.length > 0) {
    const labels = missingRequired.map((field) => FIELD_LABELS[field]).join('、')
    return {
      blocking: blockingResult(
        headers,
        `缺少必填列：${labels}。缺任一必填列整批都会在校验级失败，请先修正表头（或用「手动登记表头」确认写法）再上传`,
      ),
      resolved: {},
    }
  }
  // DC-01：原始链接与外部编号至少一项。两列都没有 = 每一行都会被拒收，按整批失败处理
  if (resolved.sourceUrl === undefined && resolved.externalNo === undefined) {
    return {
      blocking: blockingResult(
        headers,
        '文件中没有任何一列能提供「原始链接」或「外部编号」（二者至少需要一个，DC-01），上传后每一行都会被拒收',
      ),
      resolved: {},
    }
  }
  return { blocking: null, resolved }
}

/** 逐行值校验；返回该行的问题（可能为空）。rowNo 是 1 起的数据行号。 */
function checkRow(
  cells: string[],
  resolved: Record<string, number>,
  rowNo: number,
  headerByIndex: string[],
): PrecheckIssue[] {
  const issues: PrecheckIssue[] = []
  const valueOf = (field: string): string | undefined => {
    const index = resolved[field]
    return index === undefined ? undefined : (cells[index] ?? '').trim()
  }

  for (const field of REQUIRED_FIELDS) {
    if (resolved[field] !== undefined && !valueOf(field)) {
      issues.push({
        severity: 'error',
        rowNo,
        column: headerByIndex[resolved[field]],
        message: `${FIELD_LABELS[field]}为空（该行会被逐行拒收）`,
      })
    }
  }

  const sourceUrl = valueOf('sourceUrl')
  const externalNo = valueOf('externalNo')
  if (resolved.sourceUrl !== undefined && !sourceUrl && !externalNo) {
    issues.push({
      severity: 'error',
      rowNo,
      column: headerByIndex[resolved.sourceUrl],
      message: '原始链接与外部编号均为空（DC-01：至少填一个），该行会被拒收',
    })
  }
  if (sourceUrl && !/^https?:\/\//i.test(sourceUrl)) {
    issues.push({
      severity: 'error',
      rowNo,
      column: headerByIndex[resolved.sourceUrl],
      message: '原始链接不是 http(s):// 开头的 URL',
    })
  }

  const jdText = valueOf('jdText')
  if (resolved.jdText !== undefined && !jdText) {
    issues.push({
      severity: 'error',
      rowNo,
      column: headerByIndex[resolved.jdText],
      message: '职位描述为空（入库必需，该行会被拒收）',
    })
  }

  const headcount = valueOf('headcount')
  if (resolved.headcount !== undefined && headcount && !/^\d+$/.test(headcount)) {
    issues.push({
      severity: 'error',
      rowNo,
      column: headerByIndex[resolved.headcount],
      message: `招聘人数「${headcount}」不是整数（后端要求整数且 ≥ 1）`,
    })
  }

  const salaryMin = valueOf('salaryMin')
  const salaryMax = valueOf('salaryMax')
  if (resolved.salaryMin !== undefined || resolved.salaryMax !== undefined) {
    if (Boolean(salaryMin) !== Boolean(salaryMax)) {
      issues.push({
        severity: 'error',
        rowNo,
        column: headerByIndex[resolved.salaryMin !== undefined ? resolved.salaryMin : resolved.salaryMax],
        message: '薪资下限与上限必须成对填写（只填了一端）',
      })
    } else if (salaryMin && salaryMax) {
      const min = Number(salaryMin)
      const max = Number(salaryMax)
      if (!Number.isInteger(min) || !Number.isInteger(max)) {
        issues.push({
          severity: 'error',
          rowNo,
          column: headerByIndex[resolved.salaryMin],
          message: `薪资「${salaryMin} / ${salaryMax}」必须是整数`,
        })
      } else if (min > max) {
        issues.push({
          severity: 'error',
          rowNo,
          column: headerByIndex[resolved.salaryMin],
          message: `薪资下限 ${min} 大于上限 ${max}`,
        })
      }
    }
  }

  return issues
}

function analyzeRows(
  headers: string[],
  rows: string[][],
): Pick<PrecheckResult, 'totalRows' | 'issues' | 'issuesTruncated' | 'duplicateUrls'> {
  const resolved = resolveColumns(headers)
  const issues: PrecheckIssue[] = []
  const urlIndex = resolved.sourceUrl
  const urlRows = new Map<string, number[]>()

  rows.forEach((cells, index) => {
    const rowNo = index + 1
    if (urlIndex !== undefined) {
      const url = (cells[urlIndex] ?? '').trim()
      if (url) {
        const seen = urlRows.get(url)
        if (seen) seen.push(rowNo)
        else urlRows.set(url, [rowNo])
      }
    }
    issues.push(...checkRow(cells, resolved, rowNo, headers))
  })

  // 重复链接是 BI-02 的「判重覆盖」提示，不是错误：上传后同链接的行只保留一条最新记录
  const duplicateUrls: DuplicateUrlGroup[] = []
  for (const [url, rowNos] of urlRows) {
    if (rowNos.length > 1) {
      duplicateUrls.push({ url, rowNos })
      if (duplicateUrls.length >= MAX_DUPLICATE_GROUPS) break
    }
  }

  return {
    totalRows: rows.length,
    issues: issues.slice(0, MAX_ISSUES),
    issuesTruncated: issues.length > MAX_ISSUES,
    duplicateUrls,
  }
}

/** 引号感知的 CSV 单行拆分（RFC 4180 常见子集：双引号包裹、"" 转义）。 */
function splitCsvLine(line: string): string[] {
  const cells: string[] = []
  let current = ''
  let inQuotes = false
  for (let i = 0; i < line.length; i += 1) {
    const char = line[i]
    if (inQuotes) {
      if (char === '"') {
        if (line[i + 1] === '"') {
          current += '"'
          i += 1
        } else {
          inQuotes = false
        }
      } else {
        current += char
      }
    } else if (char === '"') {
      inQuotes = true
    } else if (char === ',') {
      cells.push(current)
      current = ''
    } else {
      current += char
    }
  }
  cells.push(current)
  return cells
}

interface LineSplitter {
  /** 喂入一段文本，产出其中完整的行（跨片边界的行为攒到下一片） */
  push(chunk: string): string[]
  /** 流结束时冲出残余的最后一段（无换行结尾的行） */
  flush(): string[]
}

function createLineSplitter(): LineSplitter {
  let carry = ''
  return {
    push(chunk: string) {
      const text = carry + chunk
      const lines = text.split(/\r\n|\n|\r/)
      carry = lines.pop() ?? ''
      return lines
    },
    flush() {
      const last = carry
      carry = ''
      return last.trim() ? [last] : []
    },
  }
}

/**
 * CSV 预校验：按切片异步读取（每片间让出事件循环），跨片边界正确拼行。
 */
async function precheckCsv(file: File): Promise<PrecheckResult> {
  const decoder = new TextDecoder('utf-8')
  const splitter = createLineSplitter()
  let headers: string[] | null = null
  const pendingRows: string[][] = []
  let offset = 0

  while (offset < file.size) {
    const end = Math.min(offset + CSV_CHUNK_BYTES, file.size)
    const buffer = await file.slice(offset, end).arrayBuffer()
    offset = end
    for (const line of splitter.push(decoder.decode(buffer, { stream: true }))) {
      if (!line.trim()) continue
      if (headers === null) headers = splitCsvLine(line)
      else pendingRows.push(splitCsvLine(line))
    }
  }
  for (const line of splitter.flush()) {
    if (!line.trim()) continue
    if (headers === null) headers = splitCsvLine(line)
    else pendingRows.push(splitCsvLine(line))
  }

  if (headers === null) {
    return blockingResult([], '文件为空或没有任何文本内容，未解析出表头行：请检查是否选错文件')
  }
  const headerCheck = checkHeaders(headers)
  if (headerCheck.blocking) return headerCheck.blocking
  return {
    headers,
    blocking: false,
    ...analyzeRows(headers, pendingRows),
  }
}

/**
 * xlsx/xls 预校验：动态 import 单独分包；同步解析，超大文件可能短暂阻塞（已登记缺口）。
 */
async function precheckExcel(file: File): Promise<PrecheckResult> {
  const XLSX = await import('xlsx')
  let sheetRows: unknown[][]
  try {
    const buffer = await file.arrayBuffer()
    const workbook = XLSX.read(buffer, { type: 'array' })
    const sheet = workbook.Sheets[workbook.SheetNames[0]]
    if (!sheet) {
      return blockingResult([], '文件里没有任何工作表，无法解析出表头行')
    }
    sheetRows = XLSX.utils.sheet_to_json(sheet, { header: 1, raw: false, defval: '' })
  } catch (err) {
    return blockingResult(
      [],
      `文件无法按 xlsx/xls 解析：${err instanceof Error ? err.message : '格式损坏或加密'}`,
    )
  }

  const nonEmpty = sheetRows.filter((row) => row.some((cell) => String(cell).trim() !== ''))
  if (nonEmpty.length === 0) {
    return blockingResult([], '文件没有任何数据行，无法解析出表头行')
  }
  const headers = nonEmpty[0].map((cell) => String(cell))
  const headerCheck = checkHeaders(headers)
  if (headerCheck.blocking) return headerCheck.blocking
  const rows = nonEmpty.slice(1).map((row) => row.map((cell) => String(cell)))
  return {
    headers,
    blocking: false,
    ...analyzeRows(headers, rows),
  }
}

/** 不支持的类型按整批失败处理（FileUploader 已拦一道，这里是双保险）。 */
function precheckUnsupported(file: File): PrecheckResult {
  return blockingResult(
    [],
    `文件类型 ${file.name.split('.').pop() ?? '未知'} 不在预校验支持范围（.csv/.xlsx/.xls）`,
  )
}

/** 上传前预校验入口：按扩展名分流。 */
export async function precheckFile(file: File): Promise<PrecheckResult> {
  const name = file.name.toLowerCase()
  if (name.endsWith('.csv')) return precheckCsv(file)
  if (name.endsWith('.xlsx') || name.endsWith('.xls')) return precheckExcel(file)
  return precheckUnsupported(file)
}
