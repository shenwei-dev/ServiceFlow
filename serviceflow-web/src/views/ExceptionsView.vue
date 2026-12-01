<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { errorMessage, formatDateTime, hasPermission, request, statusLabel, tone } from '../api'
import type { Dict, PageResponse } from '../types'

const rows = ref<Dict[]>([])
const total = ref(0)
const totalPages = ref(0)
const page = ref(1)
const loading = ref(false)
const error = ref('')
const filters = reactive({ status: '', exceptionType: '' })

const selected = ref<Dict | null>(null)
const runs = ref<Dict[]>([])
const detailLoading = ref(false)
const actionError = ref('')
const actionLoading = ref(false)
const closeNote = ref('')
const showClose = ref(false)

const canRun = computed(() => hasPermission('agent:run'))
const canManage = computed(() => hasPermission('exception:manage'))
const activeRun = computed(() => selected.value?.latestRun ?? runs.value[0] ?? null)
const canAcknowledge = computed(() => selected.value?.status === 'OPEN' && canManage.value)
const canClose = computed(() => selected.value?.status === 'ACKNOWLEDGED' && canManage.value)

const types = ['NO_AVAILABLE_ENGINEER', 'PART_SHORTAGE', 'SLA_BREACH', 'QUOTE_REJECTED', 'ACCEPTANCE_REJECTED']

async function load(target = 1): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const params = new URLSearchParams({ page: String(target), size: '10' })
    if (filters.status) params.set('status', filters.status)
    if (filters.exceptionType) params.set('exceptionType', filters.exceptionType)
    const data = await request<PageResponse<Dict>>(`/api/v1/exceptions?${params}`)
    rows.value = data.items
    total.value = data.total
    totalPages.value = data.totalPages
    page.value = data.page
    selected.value = null
    runs.value = []
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

async function open(row: Dict): Promise<void> {
  detailLoading.value = true
  actionError.value = ''
  showClose.value = false
  closeNote.value = ''
  try {
    const [detail, history] = await Promise.all([
      request<Dict>(`/api/v1/exceptions/${row.id}`),
      request<Dict[]>(`/api/v1/exceptions/${row.id}/agent-runs`)
    ])
    selected.value = detail
    runs.value = history
  } catch (cause) {
    actionError.value = errorMessage(cause)
  } finally {
    detailLoading.value = false
  }
}

async function runAgent(): Promise<void> {
  if (!selected.value) return
  actionLoading.value = true
  actionError.value = ''
  try {
    const run = await request<Dict>(`/api/v1/exceptions/${selected.value.id}/agent-runs`, { method: 'POST' })
    runs.value = [run, ...runs.value]
    selected.value = await request<Dict>(`/api/v1/exceptions/${selected.value.id}`)
  } catch (cause) {
    actionError.value = errorMessage(cause)
  } finally {
    actionLoading.value = false
  }
}

async function acknowledge(): Promise<void> {
  if (!selected.value) return
  actionLoading.value = true
  actionError.value = ''
  try {
    selected.value = await request<Dict>(`/api/v1/exceptions/${selected.value.id}/acknowledge`, { method: 'POST' })
    await reloadRows()
  } catch (cause) {
    actionError.value = errorMessage(cause)
  } finally {
    actionLoading.value = false
  }
}

async function closeCase(): Promise<void> {
  if (!selected.value) return
  if (!closeNote.value.trim()) {
    actionError.value = '关闭前必须填写人工结论'
    return
  }
  actionLoading.value = true
  actionError.value = ''
  try {
    selected.value = await request<Dict>(`/api/v1/exceptions/${selected.value.id}/close`, {
      method: 'POST',
      body: { conclusion: closeNote.value.trim(), closeReason: closeNote.value.trim() }
    })
    showClose.value = false
    await reloadRows()
  } catch (cause) {
    actionError.value = errorMessage(cause)
  } finally {
    actionLoading.value = false
  }
}

async function reloadRows(): Promise<void> {
  const params = new URLSearchParams({ page: String(page.value), size: '10' })
  if (filters.status) params.set('status', filters.status)
  if (filters.exceptionType) params.set('exceptionType', filters.exceptionType)
  const data = await request<PageResponse<Dict>>(`/api/v1/exceptions?${params}`)
  rows.value = data.items
  total.value = data.total
  totalPages.value = data.totalPages
}

onMounted(() => load(1))
</script>

<template>
  <section class="view-stack">
    <div class="view-heading">
      <div>
        <p class="eyebrow">Exception collaboration</p>
        <h2>异常协同</h2>
        <p class="muted">Agent 只读调查工单、SLA、候选、库存与知识；任何处置都必须由服务主管人工确认。</p>
      </div>
      <span class="panel-tag">{{ total }} 个案例</span>
    </div>

    <form class="filter-bar" @submit.prevent="load(1)">
      <select v-model="filters.status" class="select">
        <option value="">全部状态</option>
        <option value="OPEN">待处理</option>
        <option value="ACKNOWLEDGED">已确认</option>
        <option value="CLOSED">已关闭</option>
      </select>
      <select v-model="filters.exceptionType" class="select">
        <option value="">全部类型</option>
        <option v-for="item in types" :key="item" :value="item">{{ item }}</option>
      </select>
      <button class="primary-button" type="submit">筛选</button>
      <button class="ghost-button" type="button" @click="filters.status = ''; filters.exceptionType = ''; load(1)">重置</button>
    </form>

    <p v-if="error" class="notice notice-error">{{ error }}</p>

    <div class="workbench-grid">
      <article class="panel table-panel">
        <div v-if="loading" class="empty-inline">正在加载异常案例…</div>
        <table v-else-if="rows.length" class="data-table">
          <thead><tr><th>案例</th><th>类型</th><th>状态</th><th>严重度</th><th>最新 Agent</th></tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id" :class="{ selected: selected?.id === row.id }" @click="open(row)">
              <td><strong class="link-like">{{ row.exceptionNo }}</strong><small class="cell-sub">工单 #{{ row.workOrderId }}</small></td>
              <td>{{ row.exceptionType }}</td>
              <td><span class="pill" :class="tone(row.status)">{{ statusLabel(row.status) }}</span></td>
              <td>{{ statusLabel(row.severity) }}</td>
              <td><span v-if="row.latestRunStatus" class="pill" :class="tone(row.latestRunStatus)">{{ statusLabel(row.latestRunStatus) }}</span><span v-else class="muted">未运行</span></td>
            </tr>
          </tbody>
        </table>
        <p v-else class="empty-inline">没有匹配的异常案例。</p>
        <div class="pager">
          <button class="ghost-button" type="button" :disabled="page <= 1 || loading" @click="load(page - 1)">上一页</button>
          <span>第 {{ page }} / {{ Math.max(totalPages, 1) }} 页</span>
          <button class="ghost-button" type="button" :disabled="page >= totalPages || loading" @click="load(page + 1)">下一页</button>
        </div>
      </article>

      <aside class="panel detail-panel">
        <template v-if="selected">
          <div class="panel-head">
            <div><p class="eyebrow">Case</p><h3>{{ selected.exceptionNo }}</h3><p>工单 #{{ selected.workOrderId }} · {{ selected.exceptionType }}</p></div>
            <span class="pill" :class="tone(selected.status)">{{ statusLabel(selected.status) }}</span>
          </div>

          <div class="action-row">
            <button v-if="canRun" class="primary-button" type="button" :disabled="actionLoading || selected.status === 'CLOSED'" @click="runAgent">
              {{ actionLoading ? '处理中…' : '启动 Agent 调查' }}
            </button>
            <button v-if="canAcknowledge" class="ghost-button" type="button" :disabled="actionLoading" @click="acknowledge">人工确认</button>
            <button v-if="canClose" class="primary-button" type="button" :disabled="actionLoading" @click="showClose = !showClose">关闭案例</button>
          </div>
          <p v-if="actionError" class="notice notice-error">{{ actionError }}</p>

          <div v-if="showClose" class="inline-form">
            <textarea v-model="closeNote" rows="3" placeholder="填写人工结论，例如：已与客户改约，服务主管确认关闭" />
            <button class="primary-button" type="button" :disabled="actionLoading" @click="closeCase">提交关闭</button>
          </div>

          <div class="detail-grid">
            <div><span>触发原因</span><strong>{{ selected.triggerReason }}</strong></div>
            <div><span>严重度</span><strong>{{ statusLabel(selected.severity) }}</strong></div>
            <div><span>确认人</span><strong>{{ selected.acknowledgedBy || '—' }}</strong></div>
            <div><span>关闭人</span><strong>{{ selected.closedBy || '—' }}</strong></div>
          </div>

          <div class="detail-block">
            <h4>案件上下文</h4>
            <pre class="json-block">{{ JSON.stringify(selected.context, null, 2) }}</pre>
          </div>

          <div v-if="activeRun" class="detail-block">
            <div class="panel-head">
              <div><h4>Agent 结论</h4><p>{{ activeRun.runNo }} · {{ activeRun.model }}</p></div>
              <span class="pill" :class="tone(activeRun.status)">{{ statusLabel(activeRun.status) }}</span>
            </div>
            <p class="run-summary">{{ activeRun.conclusion }}</p>
            <p class="run-recommendation">{{ activeRun.recommendation }}</p>
            <div class="chip-list">
              <span v-for="action in activeRun.recommendedActions" :key="action" class="stat-chip">{{ action }}</span>
              <span class="stat-chip">置信度 {{ Number(activeRun.confidence ?? 0).toFixed(2) }}</span>
              <span class="stat-chip">风险 {{ statusLabel(activeRun.riskLevel) }}</span>
            </div>
            <div v-if="activeRun.missingInformation?.length" class="detail-block">
              <h4>缺失信息</h4>
              <ul class="plain-list"><li v-for="item in activeRun.missingInformation" :key="item">{{ item }}</li></ul>
            </div>
            <div class="step-list">
              <div v-for="step in activeRun.steps" :key="step.stepNo" class="step-row">
                <span class="step-no">{{ step.stepNo }}</span>
                <div><strong>{{ step.toolName }}</strong><small>{{ step.status }} · {{ step.latencyMs }}ms</small><p>{{ step.summary }}</p></div>
              </div>
            </div>
          </div>
          <div v-else class="empty-state compact"><h3>尚未调查</h3><p>有权限的服务主管可启动只读 Agent。</p></div>
        </template>
        <div v-else class="empty-state compact"><h3>选择异常案例</h3><p>查看上下文、运行记录与人工处置状态。</p></div>
      </aside>
    </div>
  </section>
</template>