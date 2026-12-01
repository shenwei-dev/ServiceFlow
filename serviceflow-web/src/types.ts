export type Dict = Record<string, any>

export interface UserProfile {
  userId: number
  username: string
  displayName: string
  roles: string[]
  permissions: string[]
  regions: string[]
  allRegions: boolean
}

export interface LoginResponse {
  accessToken: string
  tokenType: string
  expiresIn: number
  user: UserProfile
}

export interface PageResponse<T> {
  items: T[]
  page: number
  size: number
  total: number
  totalPages: number
  truncated: boolean
}

export interface NameCount {
  name: string
  count: number
}

export interface TrendPoint {
  date: string
  count: number
}

export interface DashboardResponse {
  generatedAt: string
  days: number
  totalWorkOrders: number
  openWorkOrders: number
  closedWorkOrders: number
  openExceptions: number
  slaBreached: number
  inventoryWarnings: number
  workOrdersByStatus: NameCount[]
  workOrdersByPriority: NameCount[]
  workOrdersByRegion: NameCount[]
  exceptionsByType: NameCount[]
  exceptionsByStatus: NameCount[]
  slaResponseByStatus: NameCount[]
  slaResolutionByStatus: NameCount[]
  dailyCreated: TrendPoint[]
}

export interface AiQualityResponse {
  generatedAt: string
  analyses: Array<{
    analysisType: string
    total: number
    success: number
    fallback: number
    error: number
  }>
  knowledgeDocuments: number
  indexedDocuments: number
  knowledgeQueries: number
  refusedQueries: number
  latestEvaluations: Array<{
    runNo: string
    datasetKey: string
    suiteType: string
    status: string
    passedCases: number
    totalCases: number
    passRate: number
    metrics: Dict
    completedAt: string | null
  }>
}

export interface EvalDataset {
  id: number
  datasetKey: string
  name: string
  suiteType: string
  version: string
  description: string
  caseCount: number
  status: string
  createdBy: string
  createdAt: string
}

export interface EvalCase {
  id: number
  caseNo: string
  name: string
  input: Dict
  expected: Dict
  tags: string
  enabled: boolean
}

export interface EvalDatasetDetail extends EvalDataset {
  cases: EvalCase[]
}

export interface EvalRun {
  runNo: string
  datasetKey: string
  suiteType: string
  status: string
  totalCases: number
  passedCases: number
  failedCases: number
  errorCases: number
  metrics: Dict
  startedBy: string
  startedAt: string
  completedAt: string | null
  latencyMs: number
  errorMessage: string | null
  results?: EvalCaseResult[]
}

export interface EvalCaseResult {
  caseNo: string
  caseName: string
  status: string
  score: number
  expected: Dict
  actual: Dict
  detail: string
  latencyMs: number
}