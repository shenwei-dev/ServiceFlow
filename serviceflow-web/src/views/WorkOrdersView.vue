<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { errorMessage, formatDateTime, request, statusLabel, tone } from '../api'
import type { Dict, PageResponse } from '../types'

const rows = ref<Dict[]>([])
const total = ref(0)
const totalPages = ref(0)
const page = ref(1)
const size = 10
const loading = ref(false)
const error = ref('')
const filters = reactive({ status: '', priority: '', region: '' })

const selected = ref<Dict | null>(null)
const timeline = ref<Dict[]>([])
const sla = ref<Dict | null>(null)
const detailLoading = ref(false)
const detailError = ref('')

const statuses = [
  'PENDING_ASSIGNMENT', 'ASSIGNED', 'ACCEPTED', 'REJECTED', 'DIAGNOSING', 'PENDING_PARTS',
  'REPAIRING', 'PENDING_QUOTE', 'PENDING_APPROVAL', 'APPROVED', 'PENDING_ACCEPTANCE',
  'ACCEPTED_BY_CUSTOMER', 'REWORK', 'COMPLETED', 'SETTLED', 'CLOSED', 'CANCELLED'
]
const priorities = ['P1', 'P2', 'P3', 'P4']

async function load(target = 1): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const params = new URLSearchParams({ page: String(target), size: String(size) })
    if (filters.status) params.set('status', filters.status)
    if (filters.priority) params.set('priority', filters.priority)
    if (filters.region.trim()) params.set('region', filters.region.trim())
    const data = await request<PageResponse<Dict>>(`/api/v1/work-orders?${params}`)
    rows.value = data.items
    total.value = data.total
    totalPages.value = data.totalPages
    page.value = data.page
    selected.value = null
    timeline.value = []
    sla.value = null
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

async function open(row: Dict): Promise<void> {
  detailLoading.value = true
  detailError.value = ''
  selected.value = row
  timeline.value = []
  sla.value = null
  try {
    const [detail, history, slaResult] = await Promise.all([
      request<Dict>(`/api/v1/work-orders/${row.id}`),
      request<PageResponse<Dict>>(`/api/v1/work-orders/${row.id}/timeline?page=1&size=20`),
      request<Dict>(`/api/v1/work-orders/${row.id}/sla`).catch(() => null)
    ])
    selected.value = detail
    timeline.value = history.items
    sla.value = slaResult
  } catch (cause) {
    detailError.value = errorMessage(cause)
  } finally {
    detailLoading.value = false
  }
}

function customerName(row: Dict): string {
  return row.customerSnapshot?.customerName ?? row.contactName ?? `客户 #${row.customerId}`
}

function productName(row: Dict): string {
  return row.productSnapshot?.modelName ?? row.productSnapshot?.productName ?? `产品 #${row.customerProductId}`
}

function engineerName(row: Dict): string {
  return row.currentEngineerId ? `工程师 #${row.currentEngineerId}` : '未分配'
}

function reset(): void {
  filters.status = ''
  filters.priority = ''
  filters.region = ''
  load(1)
}

onMounted(() => load(1))
</script>

<template>
  <section class="view-stack">
    <div class="view-heading">
      <div>
        <p class="eyebrow">Work orders</p>
        <h2>工单中心</h2>
        <p class="muted">按数据范围查询；点击工单查看状态时间线与 SLA。质检、备件与结算操作仍由后端状态机控制。</p>
      </div>
      <span class="panel-tag">共 {{ total }} 单</span>
    </div>

    <form class="filter-bar" @submit.prevent="load(1)">
      <select v-model="filters.status" class="select">
        <option value="">全部状态</option>
        <option v-for="item in statuses" :key="item" :value="item">{{ statusLabel(item) }}</option>
      </select>
      <select v-model="filters.priority" class="select">
        <option value="">全部优先级</option>
        <option v-for="item in priorities" :key="item" :value="item">{{ item }}</option>
      </select>
      <input v-model="filters.region" class="input" placeholder="区域，如 CN-EAST" />
      <button class="primary-button" type="submit">查询</button>
      <button class="ghost-button" type="button" @click="reset">重置</button>
    </form>

    <p v-if="error" class="notice notice-error">{{ error }}</p>

    <div class="workbench-grid">
      <article class="panel table-panel">
        <div v-if="loading" class="empty-inline">正在加载工单…</div>
        <table v-else-if="rows.length" class="data-table">
          <thead>
            <tr>
              <th>工单</th>
              <th>客户 / 产品</th>
              <th>状态</th>
              <th>优先级</th>
              <th>区域</th>
              <th>创建时间</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="row in rows"
              :key="row.id"
              :class="{ selected: selected?.id === row.id }"
              @click="open(row)"
            >
              <td>
                <strong class="link-like">{{ row.workOrderNo }}</strong>
                <small class="cell-sub">{{ row.faultCategory }}</small>
              </td>
              <td>
                {{ customerName(row) }}
                <small class="cell-sub">{{ productName(row) }}</small>
              </td>
              <td><span class="pill" :class="tone(row.status)">{{ statusLabel(row.status) }}</span></td>
              <td>{{ row.priority }}</td>
              <td>{{ row.regionCode }}</td>
              <td class="nowrap">{{ formatDateTime(row.createdAt) }}</td>
            </tr>
          </tbody>
        </table>
        <p v-else class="empty-inline">没有匹配的工单。</p>

        <div class="pager">
          <button class="ghost-button" type="button" :disabled="page <= 1 || loading" @click="load(page - 1)">上一页</button>
          <span>第 {{ page }} / {{ Math.max(totalPages, 1) }} 页</span>
          <button class="ghost-button" type="button" :disabled="page >= totalPages || loading" @click="load(page + 1)">下一页</button>
        </div>
      </article>

      <aside class="panel detail-panel">
        <template v-if="selected">
          <div class="panel-head">
            <div>
              <p class="eyebrow">Detail</p>
              <h3>{{ selected.workOrderNo }}</h3>
              <p>{{ customerName(selected) }} · {{ productName(selected) }}</p>
            </div>
            <span class="pill" :class="tone(selected.status)">{{ statusLabel(selected.status) }}</span>
          </div>

          <p v-if="detailError" class="notice notice-error">{{ detailError }}</p>
          <p v-if="detailLoading" class="empty-inline">正在加载详情…</p>

          <div class="detail-grid">
            <div><span>故障类别</span><strong>{{ selected.faultCategory }}</strong></div>
            <div><span>优先级</span><strong>{{ selected.priority }}</strong></div>
            <div><span>保修</span><strong>{{ selected.warrantyStatus }}</strong></div>
            <div><span>工程师</span><strong>{{ engineerName(selected) }}</strong></div>
            <div><span>区域</span><strong>{{ selected.regionCode }}</strong></div>
            <div><span>返修</span><strong>{{ selected.reworkCount }} 次</strong></div>
          </div>

          <div class="detail-block">
            <h4>故障描述</h4>
            <p>{{ selected.faultDescription }}</p>
          </div>

          <div v-if="sla" class="detail-block">
            <h4>SLA</h4>
            <div class="detail-grid compact">
              <div><span>响应</span><strong>{{ statusLabel(sla.responseStatus) }}</strong></div>
              <div><span>解决</span><strong>{{ statusLabel(sla.resolutionStatus) }}</strong></div>
              <div><span>响应截止</span><strong>{{ formatDateTime(sla.responseDueAt) }}</strong></div>
              <div><span>解决截止</span><strong>{{ formatDateTime(sla.resolutionDueAt) }}</strong></div>
            </div>
          </div>

          <div class="detail-block">
            <h4>状态时间线</h4>
            <div v-if="timeline.length" class="timeline">
              <div v-for="entry in timeline" :key="entry.type + entry.occurredAt + entry.title" class="timeline-item">
                <span class="timeline-dot" />
                <div>
                  <strong>{{ entry.title }}</strong>
                  <small>{{ formatDateTime(entry.occurredAt) }} · {{ entry.actor || '系统' }}</small>
                  <p v-if="entry.detail">{{ entry.detail }}</p>
                </div>
              </div>
            </div>
            <p v-else class="empty-inline">暂无时间线。</p>
          </div>
        </template>
        <div v-else class="empty-state compact">
          <h3>选择一张工单</h3>
          <p>左侧列表来自真实后端；详情会加载时间线与 SLA。</p>
        </div>
      </aside>
    </div>
  </section>
</template>