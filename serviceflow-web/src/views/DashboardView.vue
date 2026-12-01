<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { errorMessage, formatDateTime, hasPermission, request, statusLabel, tone } from '../api'
import type { AiQualityResponse, DashboardResponse, NameCount, TrendPoint } from '../types'

const data = ref<DashboardResponse | null>(null)
const quality = ref<AiQualityResponse | null>(null)
const loading = ref(true)
const error = ref('')
const days = ref(7)

const canViewQuality = computed(() => hasPermission('evaluation:run'))
const trendMax = computed(() => Math.max(1, ...(data.value?.dailyCreated.map((point) => point.count) ?? [0])))
const qualityMax = computed(() => Math.max(1, ...(quality.value?.analyses.map((item) => item.total) ?? [0])))

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    data.value = await request<DashboardResponse>(`/api/v1/reports/dashboard?days=${days.value}`)
    quality.value = canViewQuality.value
      ? await request<AiQualityResponse>('/api/v1/reports/ai-quality')
      : null
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

function maxOf(items: NameCount[]): number {
  return Math.max(1, ...items.map((item) => item.count))
}

function width(item: NameCount, items: NameCount[]): string {
  return `${Math.max(4, Math.round((item.count / maxOf(items)) * 100))}%`
}

function trendHeight(point: TrendPoint): string {
  return `${Math.max(4, Math.round((point.count / trendMax.value) * 100))}%`
}

function shortDate(value: string): string {
  return value.slice(5)
}

onMounted(load)
</script>

<template>
  <section class="view-stack">
    <div class="view-heading">
      <div>
        <p class="eyebrow">Operations overview</p>
        <h2>运营态势</h2>
        <p class="muted">工单、异常与 SLA 按当前账号的数据范围实时聚合；库存预警为全局仓库口径。</p>
      </div>
      <div class="heading-actions">
        <select v-model.number="days" class="select" @change="load">
          <option :value="7">近 7 天</option>
          <option :value="14">近 14 天</option>
          <option :value="30">近 30 天</option>
        </select>
        <button class="ghost-button" type="button" :disabled="loading" @click="load">
          {{ loading ? '刷新中…' : '刷新' }}
        </button>
      </div>
    </div>

    <p v-if="error" class="notice notice-error">{{ error }}</p>
    <div v-if="loading && !data" class="skeleton-grid">
      <div v-for="n in 6" :key="n" class="skeleton-card" />
    </div>

    <template v-if="data">
      <div class="metric-grid">
        <article class="metric-card">
          <span class="metric-kicker">工单总量</span>
          <strong>{{ data.totalWorkOrders }}</strong>
          <small>未关闭 {{ data.openWorkOrders }} · 已关闭/取消 {{ data.closedWorkOrders }}</small>
        </article>
        <article class="metric-card accent">
          <span class="metric-kicker">进行中异常</span>
          <strong>{{ data.openExceptions }}</strong>
          <small>待处理 + 已确认</small>
        </article>
        <article class="metric-card danger">
          <span class="metric-kicker">SLA 已超时</span>
          <strong>{{ data.slaBreached }}</strong>
          <small>响应或解决任一超时</small>
        </article>
        <article class="metric-card warn">
          <span class="metric-kicker">库存预警</span>
          <strong>{{ data.inventoryWarnings }}</strong>
          <small>全局仓库可用库存 ≤ 5</small>
        </article>
      </div>

      <div class="split-grid">
        <article class="panel">
          <div class="panel-head">
            <div><h3>工单状态</h3><p>当前范围全部工单</p></div>
            <span class="panel-tag">{{ data.workOrdersByStatus.length }} 种状态</span>
          </div>
          <div v-if="data.workOrdersByStatus.length" class="bar-list">
            <div v-for="item in data.workOrdersByStatus" :key="item.name" class="bar-row">
              <span class="bar-label">{{ statusLabel(item.name) }}</span>
              <div class="bar-track"><i :style="{ width: width(item, data.workOrdersByStatus) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
          <p v-else class="empty-inline">当前范围暂无工单。</p>
        </article>

        <article class="panel">
          <div class="panel-head">
            <div><h3>异常类型</h3><p>按异常案例聚合</p></div>
            <span class="panel-tag">{{ data.openExceptions }} 进行中</span>
          </div>
          <div v-if="data.exceptionsByType.length" class="bar-list">
            <div v-for="item in data.exceptionsByType" :key="item.name" class="bar-row">
              <span class="bar-label">{{ item.name }}</span>
              <div class="bar-track"><i :style="{ width: width(item, data.exceptionsByType) }" /></div>
              <b>{{ item.count }}</b>
            </div>
          </div>
          <p v-else class="empty-inline">当前范围暂无异常案例。</p>
        </article>
      </div>

      <article class="panel">
        <div class="panel-head">
          <div><h3>{{ days }} 天新建工单</h3><p>按 UTC 日期聚合，空白日期补 0</p></div>
          <span class="panel-tag">峰值 {{ trendMax }}</span>
        </div>
        <div class="trend-chart">
          <div v-for="point in data.dailyCreated" :key="point.date" class="trend-item">
            <div class="trend-bar-wrap">
              <div class="trend-bar" :style="{ height: trendHeight(point) }"><span>{{ point.count }}</span></div>
            </div>
            <small>{{ shortDate(point.date) }}</small>
          </div>
        </div>
      </article>

      <div class="split-grid">
        <article class="panel">
          <div class="panel-head"><div><h3>优先级分布</h3><p>当前工单范围</p></div></div>
          <div class="chip-list">
            <span v-for="item in data.workOrdersByPriority" :key="item.name" class="stat-chip">
              {{ statusLabel(item.name) }} <b>{{ item.count }}</b>
            </span>
          </div>
          <div class="mini-table">
            <div v-for="item in data.workOrdersByRegion" :key="item.name" class="mini-row">
              <span>{{ item.name }}</span><b>{{ item.count }}</b>
            </div>
          </div>
        </article>

        <article class="panel">
          <div class="panel-head"><div><h3>SLA 状态</h3><p>响应 / 解决</p></div></div>
          <div class="chip-list">
            <span v-for="item in data.slaResponseByStatus" :key="`r-${item.name}`" class="stat-chip">
              响应 {{ statusLabel(item.name) }} <b>{{ item.count }}</b>
            </span>
          </div>
          <div class="chip-list">
            <span v-for="item in data.slaResolutionByStatus" :key="`s-${item.name}`" class="stat-chip">
              解决 {{ statusLabel(item.name) }} <b>{{ item.count }}</b>
            </span>
          </div>
          <p v-if="!data.slaResponseByStatus.length" class="empty-inline">当前范围暂无 SLA 实例。</p>
        </article>
      </div>

      <template v-if="quality">
        <div class="section-divider">
          <div><p class="eyebrow">AI quality</p><h2>AI 与知识质量</h2></div>
          <span class="muted">最近运行结果，不代表在线准确率</span>
        </div>
        <div class="metric-grid compact">
          <article class="metric-card">
            <span class="metric-kicker">知识文档</span>
            <strong>{{ quality.indexedDocuments }}/{{ quality.knowledgeDocuments }}</strong>
            <small>已索引 / 总数</small>
          </article>
          <article class="metric-card">
            <span class="metric-kicker">问答次数</span>
            <strong>{{ quality.knowledgeQueries }}</strong>
            <small>拒答 {{ quality.refusedQueries }}</small>
          </article>
          <article class="metric-card">
            <span class="metric-kicker">AI 调用</span>
            <strong>{{ quality.analyses.reduce((sum, item) => sum + item.total, 0) }}</strong>
            <small>含受理、总结与草稿</small>
          </article>
        </div>

        <div class="split-grid">
          <article class="panel">
            <div class="panel-head"><div><h3>AI 调用构成</h3><p>按分析类型</p></div></div>
            <div v-if="quality.analyses.length" class="bar-list">
              <div v-for="item in quality.analyses" :key="item.analysisType" class="bar-row">
                <span class="bar-label">{{ item.analysisType }}</span>
                <div class="bar-track"><i :style="{ width: `${Math.max(4, Math.round(item.total / qualityMax * 100))}%` }" /></div>
                <b>{{ item.total }}</b>
              </div>
            </div>
            <p v-else class="empty-inline">暂无 AI 调用记录。</p>
          </article>

          <article class="panel">
            <div class="panel-head"><div><h3>最新评测</h3><p>每个数据集最近一次</p></div></div>
            <div v-if="quality.latestEvaluations.length" class="eval-mini-list">
              <div v-for="run in quality.latestEvaluations" :key="run.runNo" class="eval-mini">
                <div>
                  <strong>{{ run.datasetKey }}</strong>
                  <small>{{ run.runNo }} · {{ formatDateTime(run.completedAt) }}</small>
                </div>
                <span class="pill" :class="tone(run.status)">{{ run.passedCases }}/{{ run.totalCases }}</span>
              </div>
            </div>
            <p v-else class="empty-inline">尚未运行评测。</p>
          </article>
        </div>
      </template>

      <p class="data-note">生成时间：{{ formatDateTime(data.generatedAt) }} · 数据来自 /api/v1/reports/dashboard</p>
    </template>
  </section>
</template>