<script setup lang="ts">
import { ref } from 'vue'
import { errorMessage, request, statusLabel, tone } from '../api'
import type { Dict } from '../types'

const description = ref('')
const reportedFault = ref('')
const loading = ref(false)
const error = ref('')
const result = ref<Dict | null>(null)

const examples = [
  { text: '打印机冒烟有焦味，无法开机', fault: '无法开机' },
  { text: '打印件出现纵向黑带，颜色异常，影响交付', fault: '黑带' },
  { text: '设备网络离线，IP 连接失败，无法打印', fault: '网络离线' }
]

async function submit(): Promise<void> {
  error.value = ''
  result.value = null
  if (!description.value.trim()) {
    error.value = '请先描述故障现象'
    return
  }
  loading.value = true
  try {
    result.value = await request<Dict>('/api/v1/ai/triage', {
      method: 'POST',
      body: {
        rawDescription: description.value.trim(),
        reportedFault: reportedFault.value.trim() || null
      }
    })
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

function useExample(text: string, fault: string): void {
  description.value = text
  reportedFault.value = fault
  result.value = null
  error.value = ''
}
</script>

<template>
  <section class="view-stack">
    <div class="view-heading">
      <div>
        <p class="eyebrow">AI assist</p>
        <h2>AI 受理建议</h2>
        <p class="muted">只生成类别、优先级、风险、缺失信息与知识引用；不会创建或修改服务请求，必须人工确认。</p>
      </div>
      <span class="panel-tag">requiresHumanConfirmation</span>
    </div>

    <div class="split-grid">
      <article class="panel">
        <div class="panel-head"><div><h3>故障描述</h3><p>真实后端规则或已配置模型</p></div></div>
        <form class="stack" @submit.prevent="submit">
          <label>
            <span>客户原始描述</span>
            <textarea v-model="description" rows="5" placeholder="例如：打印机冒烟有焦味，无法开机" />
          </label>
          <label>
            <span>报修故障（可选）</span>
            <input v-model="reportedFault" class="input" placeholder="例如：无法开机" />
          </label>
          <button class="primary-button" type="submit" :disabled="loading">{{ loading ? '分析中…' : '生成建议' }}</button>
        </form>

        <div class="detail-block">
          <h4>快速示例</h4>
          <div class="example-list">
            <button v-for="item in examples" :key="item.text" type="button" class="example-row" @click="useExample(item.text, item.fault)">
              <strong>{{ item.text }}</strong>
              <small>{{ item.fault }}</small>
            </button>
          </div>
        </div>
      </article>

      <article class="panel">
        <div class="panel-head"><div><h3>建议结果</h3><p>不自动落状态</p></div></div>
        <p v-if="error" class="notice notice-error">{{ error }}</p>
        <div v-if="!result && !error" class="empty-state compact"><h3>等待分析</h3><p>结果将显示类别、优先级、缺失字段、风险与引用。</p></div>
        <template v-else-if="result">
          <div class="result-hero">
            <div>
              <p class="eyebrow">{{ result.analysisNo }}</p>
              <h3>{{ result.suggestedFaultCategory }}</h3>
              <p>{{ result.suggestedPriority }} · 置信度 {{ Number(result.confidence ?? 0).toFixed(2) }}</p>
            </div>
            <span class="pill" :class="tone(result.status)">{{ statusLabel(result.status) }}</span>
          </div>

          <div class="chip-list">
            <span class="stat-chip">来源 {{ result.source }}</span>
            <span v-for="risk in result.riskFlags" :key="risk" class="stat-chip danger-chip">{{ statusLabel(risk) }}</span>
            <span v-if="result.requiresHumanConfirmation" class="stat-chip">需人工确认</span>
          </div>

          <div class="detail-block">
            <h4>缺失信息</h4>
            <ul v-if="result.missingFields?.length" class="plain-list">
              <li v-for="field in result.missingFields" :key="field">{{ field }}</li>
            </ul>
            <p v-else class="muted">无。</p>
          </div>

          <div class="detail-block">
            <h4>知识引用</h4>
            <div v-if="result.knowledgeRefs?.length" class="citation-list">
              <div v-for="ref in result.knowledgeRefs" :key="ref.chunkId ?? ref.docNo" class="citation">
                <strong>{{ ref.title }}</strong>
                <small>{{ ref.docNo }} · 分数 {{ Number(ref.score ?? 0).toFixed(2) }}</small>
                <p>{{ ref.snippet }}</p>
              </div>
            </div>
            <p v-else class="muted">没有可用引用；建议仍需人工判断。</p>
          </div>
        </template>
      </article>
    </div>
  </section>
</template>