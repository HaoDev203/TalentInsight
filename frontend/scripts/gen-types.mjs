#!/usr/bin/env node
/**
 * 类型契约同步（tasks 4.8.3 / P-04；plan 6.4「前端 types/ 与后端 DTO 完全一致」）。
 *
 * 用法：
 *   node frontend/scripts/gen-types.mjs           改写 frontend/src/types/api.generated.ts
 *   node frontend/scripts/gen-types.mjs --check   只比对，不一致即非零退出（CI 用）
 *
 * 为什么以**后端 record 源码**为事实来源，而不是解析 `/v3/api-docs` 的 JSON：
 * 导出 OpenAPI JSON 需要六个服务都在跑，而开发机没有 Nacos 与 MySQL（4.8.2 的实测结论）。
 * 两者字段是同源的——springdoc 的 schema 组件名与属性名直接取自 record 的组件名，
 * 这一层已由 `OpenApiDocsTest` 钉住（`CoverageVO` 的 schema 出现在文档里）。
 * 若将来 CI 能起服务，把 `DTO_GLOBS` 换成读取 `frontend/openapi/*.json` 即可，
 * 比对逻辑与 `--check` 语义不变。
 *
 * 三条与后端约定对齐的映射，写错了类型全废：
 *   1. `long` / `Long` → **string**：plan 6.1 的全局 `Long → String` 序列化（雪花 id 超出
 *      JS 安全整数范围，按 number 定型会在前端静默丢精度）；
 *   2. `int` / `Integer` → number，`Double` / `BigDecimal` → number；
 *   3. `Map<K,V>` → `Record<K,V>`，`List<T>` / `Set<T>` → `T[]`。
 */

import { readFileSync, readdirSync, writeFileSync, mkdirSync } from 'node:fs'
import { dirname, join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const ROOT = join(HERE, '..', '..')
const OUT = join(HERE, '..', 'src', 'types', 'api.generated.ts')

/** 后端 DTO 目录（六个业务服务的 interfaces/dto）。 */
// ti-report 已于 spec v2.8 裁撤（模块整体删除），保留它会让脚本在第一步就抛「找不到 DTO 目录」
const MODULES = ['collection', 'governance', 'analysis', 'resource', 'system']

// ---------------------------------------------------------------- 读源码

/** 去掉注释。注释里出现的 `record` 字面量会把解析器带偏，必须先清。 */
function stripComments(src) {
  return src
    .replace(/\/\*[\s\S]*?\*\//g, ' ')
    .replace(/(^|[^:])\/\/[^\n]*/g, '$1 ')
}

/** 从 `start` 起找配对的右括号，返回其下标（`open` 处的字符已计入）。 */
function matchParen(src, start) {
  let depth = 0
  for (let i = start; i < src.length; i += 1) {
    const c = src[i]
    if (c === '"') {
      i += 1
      while (i < src.length && src[i] !== '"') i += src[i] === '\\' ? 2 : 1
      continue
    }
    if (c === '(') depth += 1
    else if (c === ')') {
      depth -= 1
      if (depth === 0) return i
    }
  }
  throw new Error('括号不配对')
}

/** 从 `start`（`{` 的下标）找配对的右花括号。 */
function matchBrace(src, start) {
  let depth = 0
  for (let i = start; i < src.length; i += 1) {
    const c = src[i]
    if (c === '"') {
      i += 1
      while (i < src.length && src[i] !== '"') i += src[i] === '\\' ? 2 : 1
      continue
    }
    if (c === '{') depth += 1
    else if (c === '}') {
      depth -= 1
      if (depth === 0) return i
    }
  }
  throw new Error('花括号不配对')
}

/** 去掉形如 `@Schema(description = "...")` 的注解（含括号内的嵌套括号与字符串）。 */
function stripAnnotations(text) {
  let out = ''
  let i = 0
  while (i < text.length) {
    if (text[i] === '@' && /[A-Za-z]/.test(text[i + 1] ?? '')) {
      i += 1
      while (i < text.length && /[A-Za-z0-9_.]/.test(text[i])) i += 1
      while (i < text.length && /\s/.test(text[i])) i += 1
      if (text[i] === '(') i = matchParen(text, i) + 1
      out += ' '
    } else {
      out += text[i]
      i += 1
    }
  }
  return out
}

/** 按顶层逗号切分（`Map<String, List<Foo>>` 里的逗号不算）。 */
function splitTopLevel(text) {
  const parts = []
  let depth = 0
  let cur = ''
  for (const c of text) {
    if (c === '<' || c === '(' || c === '[') depth += 1
    if (c === '>' || c === ')' || c === ']') depth -= 1
    if (c === ',' && depth === 0) {
      parts.push(cur)
      cur = ''
    } else {
      cur += c
    }
  }
  if (cur.trim()) parts.push(cur)
  return parts.map((p) => p.trim()).filter(Boolean)
}

/**
 * 解析一个 Java 文件里出现的全部 record（含嵌套 record）。
 *
 * 除组件外还记下三处下标，用来判定嵌套关系：嵌套 record 必须能与同名的
 * 其他文件里的 record 区分开（`Item` 在四个 DTO 文件里各有一个），
 * 否则生成出来的 interface 会撞名，而 TS 的撞名报错位置在生成物里、看不出源头。
 */
function parseRecords(src) {
  const text = stripComments(src)
  const found = []
  const re = /\brecord\s+([A-Za-z_$][\w$]*)\s*\(/g
  let m
  while ((m = re.exec(text)) !== null) {
    const open = m.index + m[0].length - 1
    const paramsClose = matchParen(text, open)
    const braceOpen = text.indexOf('{', paramsClose)
    const bodyEnd = braceOpen < 0 ? paramsClose : matchBrace(text, braceOpen)
    const params = stripAnnotations(text.slice(open + 1, paramsClose))
    const components = splitTopLevel(params).map((raw) => {
      const cleaned = raw.replace(/\s+/g, ' ').trim()
      const cut = cleaned.lastIndexOf(' ')
      if (cut < 0) throw new Error(`无法解析 record 组件：${cleaned}`)
      return { name: cleaned.slice(cut + 1), javaType: cleaned.slice(0, cut).trim() }
    })
    found.push({ name: m[1], components, open, bodyEnd })
  }
  return found
}

/**
 * 给嵌套 record 加外层前缀（`CoverageVO` 里的 `Uncovered` → `CoverageVO_Uncovered`）。
 *
 * 前缀式命名而不是 `namespace`：生成物要能直接 `import type { CoverageVO_Uncovered }`，
 * 而 namespace 会让「字段类型引用」多一层限定，前端每次用都要多敲一段。
 */
function qualify(recordsInFile) {
  const byOpen = [...recordsInFile].sort((a, b) => a.open - b.open)
  for (const rec of byOpen) {
    const outer = byOpen.find(
      (o) => o !== rec && o.open < rec.open && rec.open < o.bodyEnd,
    )
    rec.emitted = outer ? `${outer.emitted}_${rec.name}` : rec.name
  }
  return byOpen
}

// ---------------------------------------------------------------- 类型映射

const PRIMITIVE = {
  String: 'string',
  char: 'string',
  Character: 'string',
  // long/Long 一律 string：plan 6.1 的全局序列化约定
  long: 'string',
  Long: 'string',
  int: 'number',
  Integer: 'number',
  short: 'number',
  Short: 'number',
  byte: 'number',
  Byte: 'number',
  double: 'number',
  Double: 'number',
  float: 'number',
  Float: 'number',
  BigDecimal: 'number',
  boolean: 'boolean',
  Boolean: 'boolean',
  Object: 'unknown',
  void: 'void',
  // 时间一律 string：ti-common 的 JacksonConfig 全局配 ISO-8601（Asia/Shanghai），
  // 前端拿到的是字符串而不是 Date —— 按 Date 定型会让 axios 的返回值对不上
  LocalDateTime: 'string',
  LocalDate: 'string',
  LocalTime: 'string',
  Instant: 'string',
  OffsetDateTime: 'string',
  ZonedDateTime: 'string',
  // 上传入参：前端用 FormData 装 File，不参与 JSON 序列化
  MultipartFile: 'File',
}

/** 未登记的类型引用。为空的才允许生成，否则说明映射表漏了一项。 */
const unresolved = new Set()

function toTs(javaType, known, fileMap) {
  const t = javaType.trim()
  const generic = /^(List|Set|Collection|Iterable)\s*<(.+)>$/.exec(t)
  if (generic) return `${toTs(generic[2], known, fileMap)}[]`
  const mapLike = /^(Map|HashMap|LinkedHashMap)\s*<(.+)>$/.exec(t)
  if (mapLike) {
    const args = splitTopLevel(mapLike[2])
    return `Record<${toTs(args[0], known, fileMap)}, ${toTs(args[1], known, fileMap)}>`
  }
  if (PRIMITIVE[t]) return PRIMITIVE[t]
  // 先查本文件的局部名（嵌套 record 已加外层前缀），再查全局
  if (fileMap?.has(t)) return fileMap.get(t)
  if (known.has(t)) return t
  // 未登记：记下来统一报错。**不静默退回 any/string** —— 一个漏映射的枚举
  // 若被当成 string，前端到运行期才发现取不到值，而这里能当场拦住
  unresolved.add(t)
  return t
}

// ---------------------------------------------------------------- 主流程

const records = []
const seen = new Map()

for (const mod of MODULES) {
  const dir = join(ROOT, `ti-${mod}`, 'src', 'main', 'java', 'com', 'njuit', 'ti', mod, 'interfaces', 'dto')
  let files
  try {
    files = readdirSync(dir).filter((f) => f.endsWith('.java') && f !== 'package-info.java')
  } catch {
    throw new Error(`找不到 DTO 目录：${relative(ROOT, dir)}（模块名改了吗？）`)
  }
  for (const f of files.sort()) {
    const path = join(dir, f)
    const recs = qualify(parseRecords(readFileSync(path, 'utf8')))
    const fileMap = new Map(recs.map((r) => [r.name, r.emitted]))
    for (const rec of recs) {
      const rel = relative(ROOT, path).replaceAll('\\', '/')
      if (seen.has(rec.emitted)) {
        throw new Error(
          `record 重名：${rec.emitted} 同时出现在 ${seen.get(rec.emitted)} 与 ${rel}；` +
            '生成的名字会撞车，需先在 Java 侧改名（或在本脚本里加限定前缀）',
        )
      }
      seen.set(rec.emitted, rel)
      records.push({ ...rec, module: mod, file: rel, fileMap })
    }
  }
}

const known = new Set(records.map((r) => r.emitted))
// 先按模块（沿用 MODULES 的顺序），再按类型名：模块内聚的生成物才方便按域 review；
// 全局按名字排会让 /===== 域 =====/ 的分节头反复出现十几次。
records.sort(
  (a, b) => MODULES.indexOf(a.module) - MODULES.indexOf(b.module) || a.emitted.localeCompare(b.emitted),
)

const lines = []
lines.push('/**')
lines.push(' * 前端 API 类型（**由脚本生成，勿手改**）。')
lines.push(' *')
lines.push(' * 生成：node frontend/scripts/gen-types.mjs')
lines.push(' * 核对：node frontend/scripts/gen-types.mjs --check（不一致即非零退出，CI 用）')
lines.push(' *')
lines.push(` * 覆盖 ${records.length} 个后端 DTO（tasks 4.8.3 / P-04；plan 6.4）。字段名与顺序`)
lines.push(' * 逐字取自后端 record 的组件定义——顺序也保留，是为了让 diff 能一眼看出')
lines.push(' * 「加了一个字段」还是「改了一个字段名」。')
lines.push(' *')
lines.push(' * `long` / `Long` 映射为 **string**（plan 6.1 的全局 Long→String 序列化）：')
lines.push(' * 雪花 id 超出 JS 安全整数范围，按 number 定型会在前端静默丢精度。')
lines.push(' */')
lines.push('')

let currentModule = null
for (const rec of records) {
  if (rec.module !== currentModule) {
    currentModule = rec.module
    lines.push(`// ===== ${currentModule} =====`)
    lines.push('')
  }
  lines.push(`/** \`${rec.file.split('/').slice(-1)[0]}\` */`)
  if (rec.components.length === 0) {
    lines.push(`export type ${rec.emitted} = Record<string, never>`)
  } else {
    lines.push(`export interface ${rec.emitted} {`)
    for (const c of rec.components) {
      lines.push(`  ${c.name}: ${toTs(c.javaType, known, rec.fileMap)}`)
    }
    lines.push('}')
  }
  lines.push('')
}

if (unresolved.size > 0) {
  throw new Error(
    `有 ${unresolved.size} 个 Java 类型没有映射规则：${[...unresolved].sort().join(', ')}；` +
      '在 PRIMITIVE 里补一行（枚举可映射为 string，枚举序列化后就是它的 code）',
  )
}

const generated = lines.join('\n')

if (process.argv.includes('--check')) {
  let onDisk = ''
  try {
    onDisk = readFileSync(OUT, 'utf8')
  } catch {
    console.error(`[check-types] 缺 ${relative(ROOT, OUT)}；先跑 node frontend/scripts/gen-types.mjs`)
    process.exit(1)
  }
  if (onDisk === generated) {
    console.log(`[check-types] OK：${records.length} 个 DTO 与后端完全一致`)
    process.exit(0)
  }
  const a = onDisk.split('\n')
  const b = generated.split('\n')
  const diffs = []
  for (let i = 0; i < Math.max(a.length, b.length); i += 1) {
    if ((a[i] ?? '') !== (b[i] ?? '')) diffs.push({ line: i + 1, old: a[i] ?? '', next: b[i] ?? '' })
  }
  console.error(`[check-types] 不一致：${diffs.length} 行（后端改了 DTO 但没重新生成？）`)
  for (const d of diffs.slice(0, 20)) {
    console.error(`  第 ${d.line} 行`)
    console.error(`    - ${d.old}`)
    console.error(`    + ${d.next}`)
  }
  console.error(' 修复：node frontend/scripts/gen-types.mjs 后提交生成物')
  process.exit(1)
}

mkdirSync(dirname(OUT), { recursive: true })
writeFileSync(OUT, generated, 'utf8')
console.log(`[gen-types] 已写入 ${relative(ROOT, OUT)}（${records.length} 个 DTO）`)
