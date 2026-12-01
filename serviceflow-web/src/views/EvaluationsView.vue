<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { errorMessage, formatDateTime, request, statusLabel, tone } from '../api'
import type { EvalCaseResult, EvalDataset, EvalDatasetDetail, EvalRun, PageResponse } from '../types'

const datasets = ref<EvalDataset[]>([])
const selectedKey = ref('')
const detail = ref<EvalDatasetDetail | null>(null)
const activeRun = ref<EvalRun | null>(null)
const runs = ref<EvalRun[]>([])
const selectedCase = ref<EvalCaseResult | null>(null)
const loading = ref(false)
const running = ref(false)
const error = ref('')

const metricEntries = computed(() => {
  if (!activeRun.value) return []
  return Object.entries(activeRun.value.metrics ?? {})
    .filter(([, value]) => typeof value === 'number')
    .map(([key, value]) => ({ key, value: value as number }))
})

async function loadDatasets(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    datasets.value = await request<EvalDataset[]>('/api/v1/evaluations/datasets')
    if (datasets.value.length) {
      await selectDataset(datasets.value[0].datasetKey)
    }
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

async function selectDataset(key: string): Promise<void> {
  selectedKey.value = key
  activeRun.value = null
  selectedCase.value = null
  error.value = ''
  try {
    detail.value = await request<EvalDatasetDetail>(`/api/v1/evaluations/datasets/${key}`)
    const history = await request<PageResponse<EvalRun>>(`/api/v1/evaluations/runs?datasetKey=${key}&page=1&size=10`)
    runs.value = history.items
  } catch (cause) {
    error.value = errorMessage(cause)
  }
}

async function runDataset(): Promise<void> {
  if (!selectedKey.value) return
  running.value = true
  error.value = ''
  selectedCase.value = null
  try {
    activeRun.value = await request<EvalRun>('/api/v1/evaluations/runs', {
      method: 'POST',
      body: { datasetKey: selectedKey.value }
    })
    const history = await request<PageResponse<EvalRun>>(`/api/v1/evaluations/runs?datasetKey=${selectedKey.value}&page=1&size=10`)
    runs.value = history.items
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    running.value = false
  }
}

async function openRun(runNo: string): Promise<void> {
  error.value = ''
  selectedCase.value = null
  try {
    activeRun.value = await request<EvalRun>(`/api/v1/evaluations/runs/${runNo}`)
  } catch (cause) {
    error.value = errorMessage(cause)
  }
}

function percent(value: number): string {
  return `${Math.round(value * 1000) / 10}%`
}

function metricLabel(key: string): string {
  const labels: Record<string, string> = {
    cases: '用例',
    passed: '通过',
    failed: '失败',
    errors: '错误',
    passRate: '通过率',
    avgLatencyMs: '平均耗时',
    categoryAccuracy: '类别准确率',
    priorityAccuracy: '优先级准确率',
    riskFlagRecall: '风险召回',
    missingFieldRecall: '缺失字段召回',
    avgConfidence: '平均置信度',
    recallAtK: 'Recall@K',
    mrr: 'MRR',
    citationPrecision: '引用精确率',
    refusalAccuracy: '拒答准确率',
    statusAccuracy: '状态准确率',
    toolCoverage: '工具覆盖',
    actionRecall: '动作召回',
    riskAccuracy: '风险准确率'
  }
  return labels[key] ?? key
}

function displayMetric(key: string, value: number): string {
  if (key === 'cases' || key === 'passed' || key === 'failed' || key === 'errors') return String(value)
  if (key === 'avgLatencyMs') return `${Math.round(value)}ms`
  return percent(value)
}

onMounted(loadDatasets)
</script>

<template>
  <section class="view-stack">
    <div class="view-heading">
      <div>
        <p class="eyebrow">Evaluation center</p>
        <h2>AI 质量评测</h2>
        <p class="muted">黄金集、指标与逐用例报告。评测只读业务事实；失败样本不会被隐藏。</p>
      </div>
      <button class="primary-button" type="button" :disabled="running || !selectedKey" @click="runDataset">
        {{ running ? '评测中…' : '运行当前评测集' }}
      </button>
    </div>

    <p v-if="error" class="notice notice-error">{{ error }}</p>
    <div v-if="loading" class="empty-inline">正在加载评测集…</div>

    <template v-if="datasets.length">
      <div class="dataset-grid">
        <button
          v-for="dataset in datasets"
          :key="dataset.datasetKey"
          type="button"
          class="dataset-card"
          :class="{ active: selectedKey === dataset.datasetKey }"
          @click="selectDataset(dataset.datasetKey)"
        >
          <span class="dataset-suite">{{ dataset.suiteType }}</span>
          <strong>{{ dataset.name }}</strong>
          <small>{{ dataset.datasetKey }} · {{ dataset.caseCount }} 条 · {{ dataset.version }}</small>
          <p>{{ dataset.description }}</p>
        </button>
      </div>

      <div v-if="detail" class="split-grid evaluation-grid">
        <article class="panel">
          <div class="panel-head">
            <div><h3>{{ detail.name }}</h3><p>{{ detail.cases.length }} 条启用用例</p></div>
            <span class="pill tone-info">{{ detail.suiteType }}</span>
          </div>
          <div class="case-list">
            <div v-for="item in detail.cases" :key="item.id" class="case-row">
              <div>
                <strong>{{ item.caseNo }} · {{ item.name }}</strong>
                <small>{{ item.tags }}</small>
              </div>
              <span class="pill" :class="item.enabled ? 'tone-good' : 'tone-neutral'">{{ item.enabled ? '启用' : '停用' }}</span>
            </div>
          </div>
          <div class="detail-block">
            <h4>评测运行历史</h4>
            <div v-if="runs.length" class="run-list">
              <button v-for="run in runs" :key="run.runNo" type="button" class="run-row" :class="{ selected: activeRun?.runNo === run.runNo }" @click="openRun(run.runNo)">
                <span>
                  <strong>{{ run.runNo }}</strong>
                  <small>{{ formatDateTime(run.completedAt || run.startedAt) }} · {{ run.latencyMs }}ms</small>
                </span>
                <span class="pill" :class="tone(run.status)">{{ run.passedCases }}/{{ run.totalCases }}</span>
              </button>
            </div>
            <p v-else class="empty-inline">尚未运行。</p>
          </div>
        </article>

        <article class="panel">
          <div class="panel-head"><div><h3>运行报告</h3><p>选择历史或运行当前评测集</p></div></div>
          <div v-if="activeRun" class="run-report">
            <div class="result-hero">
              <div>
                <p class="eyebrow">{{ activeRun.runNo }}</p>
                <h3>{{ activeRun.passedCases }}/{{ activeRun.totalCases }} 通过</h3>
                <p>{{ statusLabel(activeRun.status) }} · {{ activeRun.latencyMs }}ms</p>
              </div>
              <span class="pill" :class="tone(activeRun.status)">{{ statusLabel(activeRun.status) }}</span>
            </div>

            <div class="metric-grid compact">
              <article v-for="metric in metricEntries" :key="metric.key" class="metric-card">
                <span class="metric-kicker">{{ metricLabel(metric.key) }}</span>
                <strong>{{ displayMetric(metric.key, metric.value) }}</strong>
              </article>
            </div>

            <table v-if="activeRun.results?.length" class="data-table result-table">
              <thead><tr><th>用例</th><th>状态</th><th>分数</th><th>详情</th></tr></thead>
              <tbody>
                <tr v-for="result in activeRun.results" :key="result.caseNo" @click="selectedCase = result">
                  <td><strong>{{ result.caseNo }}</strong><small class="cell-sub">{{ result.caseName }}</small></td>
                  <td><span class="pill" :class="tone(result.status)">{{ statusLabel(result.status) }}</span></td>
                  <td>{{ Number(result.score).toFixed(2) }}</td>
                  <td class="detail-cell">{{ result.detail }}</td>
                </tr>
              </tbody>
            </table>

            <div v-if="selectedCase" class="json-compare">
              <div>
                <h4>期望</h4>
                <pre class="json-block">{{ JSON.stringify(selectedCase.expected, null, 2) }}</pre>
              </div>
              <div>
                <h4>实际</h4>
                <pre class="json-block">{{ JSON.stringify(selectedCase.actual, null, 2) }}</pre>
              </div>
            </div>
          </div>
          <div v-else class="empty-state compact"><h3>暂无报告</h3><p>点击「运行当前评测集」或选择历史运行。</p></div>
        </article>
      </div>
    </template>
  </section>
</template>