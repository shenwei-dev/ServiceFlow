<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { errorMessage, formatDateTime, request, statusLabel, tone } from '../api'
import type { Dict, PageResponse } from '../types'

const docs = ref<Dict[]>([])
const total = ref(0)
const totalPages = ref(0)
const page = ref(1)
const loading = ref(false)
const error = ref('')
const filters = reactive({ keyword: '', status: '' })

const question = ref('')
const asking = ref(false)
const answer = ref<Dict | null>(null)
const askError = ref('')

const selectedDoc = ref<Dict | null>(null)
const chunks = ref<Dict[]>([])
const chunkLoading = ref(false)

async function loadDocs(target = 1): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const params = new URLSearchParams({ page: String(target), size: '8' })
    if (filters.keyword.trim()) params.set('keyword', filters.keyword.trim())
    if (filters.status) params.set('status', filters.status)
    const data = await request<PageResponse<Dict>>(`/api/v1/knowledge/documents?${params}`)
    docs.value = data.items
    total.value = data.total
    totalPages.value = data.totalPages
    page.value = data.page
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

async function ask(): Promise<void> {
  askError.value = ''
  answer.value = null
  if (!question.value.trim()) {
    askError.value = '请输入问题'
    return
  }
  asking.value = true
  try {
    answer.value = await request<Dict>('/api/v1/knowledge/ask', {
      method: 'POST',
      body: { question: question.value.trim(), topK: 5 }
    })
  } catch (cause) {
    askError.value = errorMessage(cause)
  } finally {
    asking.value = false
  }
}

async function openDoc(doc: Dict): Promise<void> {
  selectedDoc.value = doc
  chunks.value = []
  chunkLoading.value = true
  try {
    const data = await request<PageResponse<Dict>>(`/api/v1/knowledge/documents/${doc.id}/chunks?page=1&size=20`)
    chunks.value = data.items
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    chunkLoading.value = false
  }
}

function useQuestion(value: string): void {
  question.value = value
  answer.value = null
  askError.value = ''
}

onMounted(() => loadDocs(1))
</script>

<template>
  <section class="view-stack">
    <div class="view-heading">
      <div>
        <p class="eyebrow">Knowledge & RAG</p>
        <h2>知识库与引用问答</h2>
        <p class="muted">默认使用离线特征哈希与原文摘录；无依据时拒答。引用来自真实切片检索。</p>
      </div>
      <span class="panel-tag">{{ total }} 篇文档</span>
    </div>

    <p v-if="error" class="notice notice-error">{{ error }}</p>

    <div class="split-grid knowledge-grid">
      <article class="panel">
        <div class="panel-head"><div><h3>知识文档</h3><p>按当前数据范围</p></div></div>
        <form class="filter-bar compact" @submit.prevent="loadDocs(1)">
          <input v-model="filters.keyword" class="input" placeholder="标题 / 文档号关键字" />
          <select v-model="filters.status" class="select">
            <option value="">全部状态</option>
            <option value="INDEXED">已索引</option>
            <option value="PENDING">待索引</option>
            <option value="ARCHIVED">已归档</option>
          </select>
          <button class="primary-button" type="submit">查询</button>
        </form>

        <div v-if="loading" class="empty-inline">正在加载文档…</div>
        <div v-else-if="docs.length" class="doc-list">
          <button
            v-for="doc in docs"
            :key="doc.id"
            type="button"
            class="doc-row"
            :class="{ selected: selectedDoc?.id === doc.id }"
            @click="openDoc(doc)"
          >
            <div>
              <strong>{{ doc.title }}</strong>
              <small>{{ doc.docNo }} · v{{ doc.version }} · {{ doc.docType }}</small>
            </div>
            <div class="doc-meta">
              <span class="pill" :class="tone(doc.status)">{{ statusLabel(doc.status) }}</span>
              <small>{{ doc.chunkCount }} 切片</small>
            </div>
          </button>
        </div>
        <p v-else class="empty-inline">没有匹配的文档。</p>

        <div class="pager">
          <button class="ghost-button" type="button" :disabled="page <= 1 || loading" @click="loadDocs(page - 1)">上一页</button>
          <span>第 {{ page }} / {{ Math.max(totalPages, 1) }} 页</span>
          <button class="ghost-button" type="button" :disabled="page >= totalPages || loading" @click="loadDocs(page + 1)">下一页</button>
        </div>

        <div v-if="selectedDoc" class="detail-block">
          <h4>{{ selectedDoc.title }}</h4>
          <p class="muted">{{ selectedDoc.summary || '无摘要' }}</p>
          <div v-if="chunkLoading" class="empty-inline">正在加载切片…</div>
          <div v-else class="chunk-list">
            <div v-for="chunk in chunks" :key="chunk.id" class="chunk">
              <span>#{{ chunk.chunkNo }} · {{ chunk.charCount }} 字</span>
              <strong>{{ chunk.heading || '正文' }}</strong>
              <p>{{ chunk.content }}</p>
            </div>
          </div>
        </div>
      </article>

      <article class="panel ask-panel">
        <div class="panel-head"><div><h3>引用问答</h3><p>拒绝无依据回答</p></div></div>
        <form class="stack" @submit.prevent="ask">
          <label>
            <span>问题</span>
            <textarea v-model="question" rows="4" placeholder="例如：定影组件更换步骤是什么？" />
          </label>
          <button class="primary-button" type="submit" :disabled="asking">{{ asking ? '检索中…' : '提问' }}</button>
        </form>

        <div class="example-list">
          <button type="button" class="example-row" @click="useQuestion('定影组件更换步骤')">
            <strong>定影组件更换步骤</strong><small>手册</small>
          </button>
          <button type="button" class="example-row" @click="useQuestion('保修判定与收费政策')">
            <strong>保修判定与收费政策</strong><small>保修</small>
          </button>
          <button type="button" class="example-row" @click="useQuestion('量子咖啡机保修多久')">
            <strong>量子咖啡机保修多久</strong><small>无依据</small>
          </button>
        </div>

        <p v-if="askError" class="notice notice-error">{{ askError }}</p>
        <div v-if="answer" class="answer-block">
          <div class="answer-head">
            <span class="pill" :class="answer.refused ? 'tone-warn' : 'tone-good'">
              {{ answer.refused ? '已拒答' : '有依据回答' }}
            </span>
            <span class="muted">{{ answer.mode }} · {{ answer.latencyMs }}ms</span>
          </div>
          <p class="answer-copy">{{ answer.answer }}</p>
          <div v-if="answer.citations?.length" class="citation-list">
            <div v-for="citation in answer.citations" :key="citation.citationId" class="citation">
              <strong>{{ citation.title }}</strong>
              <small>{{ citation.docNo }} · {{ citation.heading || '正文' }} · 分数 {{ Number(citation.score ?? 0).toFixed(2) }}</small>
              <p>{{ citation.snippet }}</p>
            </div>
          </div>
        </div>
      </article>
    </div>
  </section>
</template>