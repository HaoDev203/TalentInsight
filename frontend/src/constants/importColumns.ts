/**
 * 导入模板列定义的前端镜像（tasks 6.5.13 裁决）。
 *
 * <p><b>单一事实来源在后端</b>：`ti-collection/.../infra/excel/ImportTemplateColumns.java`
 * 的 `HEADER_ALIASES` / `REQUIRED_FIELDS`。前端无法直接引用 Java 常量，这里按值镜像，
 * 仅供**上传前的客户端预校验**使用；真正的解析与拒收仍以后端为准——
 * 前端这里判过不等于后端放行，两端口径漂移时后端兜底，前端只会「多提醒」而不会「放错行」。
 *
 * <p>若后端别名表变更（有 `ImportTemplateParserTest` 钉住后端侧），必须同步本文件；
 * `filePrecheck.spec.ts` 用例钉住前端侧。
 */

/** 系统列 → 可能出现的表头写法（首个为标准表头）。与后端 `HEADER_ALIASES` 逐值一致。 */
export const HEADER_ALIASES: Record<string, string[]> = {
  titleNameRaw: ['职位名称', '岗位名称', '招聘职位'],
  enterpriseNameRaw: ['企业名称', '公司名称', '单位名称'],
  workCity: ['工作城市', '城市', '工作地点'],
  sourceUrl: ['原始链接', '链接', '来源链接'],
  externalNo: ['外部编号', '岗位编号'],
  headcount: ['招聘人数', '人数'],
  salaryMin: ['薪资下限', '最低薪资'],
  salaryMax: ['薪资上限', '最高薪资'],
  education: ['学历要求', '学历'],
  experience: ['经验要求', '工作经验', '经验'],
  jdText: ['职位描述', '岗位职责', 'JD'],
  originalPublishTime: ['发布时间', '发布日期'],
}

/** 系统列 → 中文显示名（仅预校验提示用）。 */
export const FIELD_LABELS: Record<string, string> = {
  titleNameRaw: '职位名称',
  enterpriseNameRaw: '企业名称',
  workCity: '工作城市',
  sourceUrl: '原始链接',
  externalNo: '外部编号',
  headcount: '招聘人数',
  salaryMin: '薪资下限',
  salaryMax: '薪资上限',
  education: '学历要求',
  experience: '经验要求',
  jdText: '职位描述',
  originalPublishTime: '发布时间',
}

/** 模板必填列：缺任何一列，整批在格式级就失败（后端 `REQUIRED_FIELDS` 口径）。 */
export const REQUIRED_FIELDS: string[] = ['titleNameRaw', 'enterpriseNameRaw', 'workCity']

/** 表头 → 系统列（首个别名命中的列胜出；未命中的表头不出现在结果里）。 */
export function resolveColumns(headers: string[]): Record<string, number> {
  const resolved: Record<string, number> = {}
  headers.forEach((header, index) => {
    const normalized = header.trim()
    for (const [field, aliases] of Object.entries(HEADER_ALIASES)) {
      if (aliases.includes(normalized) && resolved[field] === undefined) {
        resolved[field] = index
        return
      }
    }
  })
  return resolved
}
