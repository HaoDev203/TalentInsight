/**
 * 前端 API 类型（**由脚本生成，勿手改**）。
 *
 * 生成：node frontend/scripts/gen-types.mjs
 * 核对：node frontend/scripts/gen-types.mjs --check（不一致即非零退出，CI 用）
 *
 * 覆盖 89 个后端 DTO（tasks 4.8.3 / P-04；plan 6.4）。字段名与顺序
 * 逐字取自后端 record 的组件定义——顺序也保留，是为了让 diff 能一眼看出
 * 「加了一个字段」还是「改了一个字段名」。
 *
 * `long` / `Long` 映射为 **string**（plan 6.1 的全局 Long→String 序列化）：
 * 雪花 id 超出 JS 安全整数范围，按 number 定型会在前端静默丢精度。
 */

// ===== collection =====

/** `ExtractStateWriteBackRequest.java` */
export interface ExtractStateWriteBackRequest {
  items: ExtractStateWriteBackRequest_Item[]
}

/** `ExtractStateWriteBackRequest.java` */
export interface ExtractStateWriteBackRequest_Item {
  postId: string
  state: string
  retryCount: number
  nextRetryAt: string
}

/** `FieldMappingRequest.java` */
export interface FieldMappingRequest {
  mappings: FieldMappingRequest_Mapping[]
  enterpriseProvince: string
}

/** `FieldMappingRequest.java` */
export interface FieldMappingRequest_Mapping {
  sourceColumn: string
  targetField: string
}

/** `FieldMappingSuggestionVO.java` */
export interface FieldMappingSuggestionVO {
  suggestions: FieldMappingSuggestionVO_Suggestion[]
  unrecognized: string[]
  modelReason: string
  cities: string[]
}

/** `FieldMappingSuggestionVO.java` */
export interface FieldMappingSuggestionVO_Suggestion {
  sourceColumn: string
  targetField: string
  matchType: string
  confidence: number
  reason: string
}

/** `ImportRowResultVO.java` */
export interface ImportRowResultVO {
  rowNo: number
  status: string
  errorField: string
  reason: string
  tagNames: string
  tagError: string
}

/** `ImportTaskCreateRequest.java` */
export interface ImportTaskCreateRequest {
  file: File
  sourceChannel: string
  collectedAt: string
}

/** `ImportTaskCreateResponse.java` */
export interface ImportTaskCreateResponse {
  taskId: string
  status: string
}

/** `ImportTaskVO.java` */
export interface ImportTaskVO {
  taskId: string
  status: string
  total: number
  success: number
  failed: number
  progress: number
  reason: string
}

/** `IngestRequest.java` */
export interface IngestRequest {
  taskId: string
  records: IngestRequest_Record[]
}

/** `IngestRequest.java` */
export interface IngestRequest_Record {
  rowNo: number
  jobTitleId: string
  values: Record<string, string>
}

/** `IngestResponse.java` */
export interface IngestResponse {
  success: number
  failed: number
}

/** `ManualPostRequest.java` */
export interface ManualPostRequest {
  sourceChannel: string
  collectedAt: string
  originUrl: string
  originalPublishTime: string
  jobTitleId: string
  enterpriseName: string
  title: string
  workCity: string
  jdText: string
}

/** `ManualPostResponse.java` */
export interface ManualPostResponse {
  postId: string
  snapshotVersion: number
}

// ===== governance =====

/** `CleaningExecuteRequest.java` */
export interface CleaningExecuteRequest {
  rows: Record<string, string>[]
}

/** `CleaningExecuteResponse.java` */
export interface CleaningExecuteResponse {
  ruleId: string
  hitCount: number
  changedCount: number
  diffs: CleaningExecuteResponse_Diff[]
}

/** `CleaningExecuteResponse.java` */
export interface CleaningExecuteResponse_Diff {
  rowIndex: number
  field: string
  before: string
  after: string
  changed: boolean
}

/** `CleaningRuleRequest.java` */
export interface CleaningRuleRequest {
  ruleName: string
  ruleType: string
  targetTable: string
  targetField: string
  conditionExpr: string
  action: string
  enabled: boolean
}

/** `CourseTagCreateRequest.java` */
export interface CourseTagCreateRequest {
  name: string
  category: string
}

/** `CourseTagVO.java` */
export interface CourseTagVO {
  id: string
  name: string
  category: string
}

/** `DqHandleRequest.java` */
export interface DqHandleRequest {
  action: string
  remark: string
}

/** `DqIssueVO.java` */
export interface DqIssueVO {
  id: string
  issueType: string
  fieldName: string
  beforeValue: string
  afterValue: string
  ruleId: string
  status: string
  handleRemark: string
  foundAt: string
}

/** `NormalizeRequest.java` */
export interface NormalizeRequest {
  stdPositionId: string
  note: string
}

/** `NormalizeResponse.java` */
export interface NormalizeResponse {
  normalizedAt: string
}

/** `PendingTitleVO.java` */
export interface PendingTitleVO {
  id: string
  rawName: string
  suggestions: PendingTitleVO_Suggestion[]
  suggestionReason: string
}

/** `PendingTitleVO.java` */
export interface PendingTitleVO_Suggestion {
  stdPositionId: string
  positionName: string
  score: number
  reason: string
}

/** `StandardPositionVO.java` */
export interface StandardPositionVO {
  id: string
  name: string
  category: string
}

/** `TagMappingRequest.java` */
export interface TagMappingRequest {
  targetTagId: string
}

/** `TagSuggestionBatchVO.java` */
export interface TagSuggestionBatchVO {
  suggestions: TagSuggestionVO[]
  reason: string
}

/** `TagSuggestionVO.java` */
export interface TagSuggestionVO {
  tagId: string
  targetTagId: string
  confidence: number
  decision: string
  reason: string
  lowConfidence: boolean
}

/** `TraceVO.java` */
export interface TraceVO {
  source: Record<string, unknown>
  snapshots: Record<string, unknown>[]
  fixes: Record<string, unknown>[]
}

/** `UnmappedTagVO.java` */
export interface UnmappedTagVO {
  id: string
  name: string
  category: string
  postCount: number
  suggestedId: string
  suggestedScore: number
}

// ===== analysis =====

/** `AiConfigVO.java` */
export interface AiConfigVO {
  model: string
  baseUrl: string
  apiKeyMasked: string
  configured: boolean
  usable: boolean
  clientKind: string
  timeoutMs: string
  maxRetries: number
  circuitThreshold: number
  circuitCooldownMs: string
  enabled: boolean
  sources: Record<string, string>
  keyWritable: boolean
  secretKeyConfigured: boolean
  effectiveAfterSeconds: number
  usageNote: string
}

/** `AiTaskSubmitRequest.java` */
export interface AiTaskSubmitRequest {
  kind: string
  region: string
  from: string
  to: string
  topN: number
}

/** `AiTaskVO.java` */
export interface AiTaskVO {
  taskId: string
  status: string
  total: number
  success: number
  failed: number
  progress: number
  reason: string
}

/** `AiUsageVO.java` */
export interface AiUsageVO {
  hasData: boolean
  from: string
  to: string
  totalCalls: string
  totalTokens: string
  promptTokens: string
  completionTokens: string
  failedCalls: string
  callsWithoutTokens: string
  byScene: AiUsageVO_SceneUsage[]
  byDay: AiUsageVO_DayUsage[]
}

/** `AiUsageVO.java` */
export interface AiUsageVO_DayUsage {
  day: string
  calls: string
  tokens: string
}

/** `AiUsageVO.java` */
export interface AiUsageVO_SceneUsage {
  scene: string
  calls: string
  tokens: string
  failed: string
}

/** `BatchMetricVO.java` */
export interface BatchMetricVO {
  metrics: Record<string, MetricVO>
}

/** `CooccurrenceVO.java` */
export interface CooccurrenceVO {
  tagId: string
  items: CooccurrenceVO_Item[]
}

/** `CooccurrenceVO.java` */
export interface CooccurrenceVO_Item {
  tagId: string
  name: string
  count: number
  support: number
}

/** `CurriculumGapVO.java` */
export interface CurriculumGapVO {
  status: string
  reason: string
  gaps: GapDirectionVO[]
  basis: CurriculumGapVO_BasisVO
}

/** `CurriculumGapVO.java` */
export interface CurriculumGapVO_BasisVO {
  hotTagCount: number
  shortageTagCount: number
  coveredTagCount: number
}

/** `DimensionSummaryVO.java` */
export interface DimensionSummaryVO {
  positionCount: MetricVO
  ranking: DimensionSummaryVO_PositionVO[]
  activeDimensions: string[]
}

/** `DimensionSummaryVO.java` */
export interface DimensionSummaryVO_PositionVO {
  positionName: string
  demandCount: string
  yoy: number
  yoyReason: string
  coreSkills: string[]
  cities: string[]
}

/** `ExtractRetryRequest.java` */
export interface ExtractRetryRequest {
  limit: number
}

/** `ExtractRetryVO.java` */
export interface ExtractRetryVO {
  readCount: number
  acceptedCount: number
  batches: number
  failedBatches: number[]
}

/** `FilterOptionsVO.java` */
export interface FilterOptionsVO {
  positions: FilterOptionsVO_PositionOption[]
  tags: FilterOptionsVO_TagOption[]
  enterprises: FilterOptionsVO_EnterpriseOption[]
  enterpriseReason: string
}

/** `FilterOptionsVO.java` */
export interface FilterOptionsVO_EnterpriseOption {
  enterpriseId: string
  enterpriseName: string
}

/** `FilterOptionsVO.java` */
export interface FilterOptionsVO_PositionOption {
  id: string
  name: string
  category: string
}

/** `FilterOptionsVO.java` */
export interface FilterOptionsVO_TagOption {
  id: string
  name: string
  category: string
}

/** `GapDirectionVO.java` */
export interface GapDirectionVO {
  title: string
  tagIds: string[]
  postCount: string
  enterpriseCount: string
  partiallyCoveredCourses: string[]
  reason: string
}

/** `MetricCatalogVO.java` */
export interface MetricCatalogVO {
  metricCode: string
  name: string
  version: string
  params: Record<string, string>
  isConfirmed: boolean
}

/** `MetricQuery.java` */
export interface MetricQuery {
  metricCodes: string
  region: string
  enterpriseId: string
  positionId: string
  tagId: string
  from: string
  to: string
}

/** `MetricVO.java` */
export interface MetricVO {
  value: number
  delta: number
  deltaType: string
  reason: string
  calculatorVersion: string
  trackBreakdown: unknown
  targetRate: number
}

/** `RebuildRequest.java` */
export interface RebuildRequest {
  from: string
  to: string
}

/** `RebuildVO.java` */
export interface RebuildVO {
  months: RebuildVO_MonthVO[]
  allSucceeded: boolean
}

/** `RebuildVO.java` */
export interface RebuildVO_MonthVO {
  month: string
  success: boolean
  reason: string
  skipped: number
}

/** `RegionDrilldownVO.java` */
export interface RegionDrilldownVO {
  province: string
  provinceTotal: string
  cities: RegionDrilldownVO_CityVO[]
  warnings: string[]
  singleNode: boolean
}

/** `RegionDrilldownVO.java` */
export interface RegionDrilldownVO_CityVO {
  city: string
  count: string
}

/** `TrendVO.java` */
export interface TrendVO {
  metricCode: string
  granularity: string
  points: TrendVO_Point[]
  message: string
}

/** `TrendVO.java` */
export interface TrendVO_Point {
  period: string
  value: number
  reason: string
}

// ===== resource =====

/** `CoursePageVO.java` */
export interface CoursePageVO {
  list: CourseVO[]
  total: string
}

/** `CourseRequest.java` */
export interface CourseRequest {
  code: string
  name: string
  major: string
  credit: number
  hours: number
  status: string
}

/** `CourseVO.java` */
export interface CourseVO {
  id: string
  name: string
  major: string
  credit: number
  hours: number
  status: string
}

/** `CoverageVO.java` */
export interface CoverageVO {
  covered: number
  total: number
  rate: number
  unlinkedCount: number
  uncovered: CoverageVO_Uncovered[]
  reason: string
}

/** `CoverageVO.java` */
export interface CoverageVO_Uncovered {
  kpCode: string
  kpName: string
}

/** `DownloadTicketVO.java` */
export interface DownloadTicketVO {
  token: string
  location: string
  expiresAtEpochSecond: string
}

/** `KnowledgePointRequest.java` */
export interface KnowledgePointRequest {
  courseId: string
  code: string
  name: string
  tagIds: string[]
}

/** `KnowledgePointVO.java` */
export interface KnowledgePointVO {
  id: string
  courseId: string
  code: string
  name: string
  tagCount: number
  tagState: string
  tagIds: string[]
}

/** `ProjectCaseRequest.java` */
export interface ProjectCaseRequest {
  name: string
  kpIds: string[]
  resources: Record<string, unknown>[]
}

/** `ProjectCaseVO.java` */
export interface ProjectCaseVO {
  id: string
  name: string
  resourceType: string
  fileName: string
  contentType: string
  sizeBytes: string
  industryScene: string
  uploadedBy: string
  uploadedAt: string
  downloadable: boolean
  knowledgePointIds: string[]
}

/** `SuggestionRequest.java` */
export interface SuggestionRequest {
  courseId: string
  content: string
  basis: string
  relatedSkillTagId: string
  relatedMetricCode: string
  decision: string
  reason: string
}

/** `SuggestionVO.java` */
export interface SuggestionVO {
  id: string
  courseId: string
  proposerId: string
  content: string
  basis: string
  relatedSkillTagId: string
  relatedMetricCode: string
  status: string
  approverId: string
  approvedAt: string
  rejectReason: string
}

// ===== system =====

/** `AiConfigUpdateRequest.java` */
export interface AiConfigUpdateRequest {
  baseUrl: string
  model: string
  apiKey: string
  clearApiKey: boolean
  enabled: boolean
  timeoutMs: string
}

/** `ChangePasswordRequest.java` */
export interface ChangePasswordRequest {
  oldPassword: string
  newPassword: string
}

/** `LoginRequest.java` */
export interface LoginRequest {
  username: string
  password: string
}

/** `LoginResponse.java` */
export interface LoginResponse {
  token: string
  roles: string[]
  dataScope: string
  userId: string
}

/** `MeResponse.java` */
export interface MeResponse {
  userId: string
  roles: string[]
  dataScope: string
}

/** `OpLogVO.java` */
export interface OpLogVO {
  id: string
  eventType: string
  userId: string
  username: string
  action: string
  module: string
  bizType: string
  bizId: string
  occurredAt: string
  result: string
  traceId: string
}

/** `ReviewRequest.java` */
export interface ReviewRequest {
  decision: string
  reason: string
}

/** `RoleAssignRequest.java` */
export interface RoleAssignRequest {
  roles: string[]
}

/** `RoleGrantRequest.java` */
export interface RoleGrantRequest {
  userId: string
  roles: string[]
  reason: string
}

/** `RoleVO.java` */
export interface RoleVO {
  code: string
  name: string
  roleClass: string
  dataScope: string
}

/** `UserPageVO.java` */
export interface UserPageVO {
  list: UserVO[]
  total: string
}

/** `UserRequest.java` */
export interface UserRequest {
  username: string
  displayName: string
  password: string
  dept: string
  city: string
  roles: string[]
}

/** `UserStatusRequest.java` */
export interface UserStatusRequest {
  enabled: boolean
}

/** `UserVO.java` */
export interface UserVO {
  id: string
  username: string
  displayName: string
  dept: string
  city: string
  status: string
  roles: string[]
}
