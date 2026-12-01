<script setup lang="ts">
import { ref } from 'vue'
import { errorMessage, login } from '../api'

const emit = defineEmits<{
  'logged-in': []
}>()

const username = ref('manager01')
const password = ref('')
const loading = ref(false)
const error = ref('')

const demos = [
  { username: 'manager01', label: '服务主管', hint: '看板、异常处置、评测' },
  { username: 'cs01', label: '客服', hint: 'AI 受理与工单查看' },
  { username: 'dispatcher-east', label: '华东调度', hint: '区域工单与派单' },
  { username: 'engineer-e01', label: '华东工程师', hint: '本人范围工单' },
  { username: 'admin', label: '管理员', hint: '全量演示权限' }
]

async function submit(): Promise<void> {
  error.value = ''
  if (!username.value.trim() || !password.value) {
    error.value = '请输入用户名和密码'
    return
  }
  loading.value = true
  try {
    await login(username.value.trim(), password.value)
    emit('logged-in')
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

function fill(name: string): void {
  username.value = name
  error.value = ''
}
</script>

<template>
  <main class="login-page">
    <section class="login-hero">
      <div class="hero-mark">SF</div>
      <p class="eyebrow">ServiceFlow · P9 业务前端</p>
      <h1>把售后工单、异常与 AI 质量放在同一张桌面上。</h1>
      <p class="hero-copy">
        真实后端数据驱动：工单范围、SLA、备件、报价审批、异常 Agent、
        知识检索与评测报告。没有静态假数据。
      </p>
      <div class="hero-grid">
        <div><strong>10</strong><span>业务阶段</span></div>
        <div><strong>29</strong><span>功能权限</span></div>
        <div><strong>117</strong><span>后端测试</span></div>
      </div>
      <div class="hero-note">演示账号密码来自本机 .env 的 SF_DEV_USER_PASSWORD，不会写入仓库。</div>
    </section>

    <section class="login-card">
      <header>
        <p class="eyebrow">欢迎回来</p>
        <h2>登录工作台</h2>
        <p>使用虚构演示账号进入。</p>
      </header>

      <form class="stack" @submit.prevent="submit">
        <label>
          <span>用户名</span>
          <input v-model="username" autocomplete="username" placeholder="manager01" />
        </label>
        <label>
          <span>密码</span>
          <input v-model="password" type="password" autocomplete="current-password" placeholder="输入演示密码" />
        </label>
        <p v-if="error" class="form-error">{{ error }}</p>
        <button class="primary-button wide" type="submit" :disabled="loading">
          {{ loading ? '登录中…' : '进入工作台' }}
        </button>
      </form>

      <div class="demo-list">
        <div class="demo-title">快速选择账号</div>
        <button
          v-for="demo in demos"
          :key="demo.username"
          type="button"
          class="demo-row"
          :class="{ selected: username === demo.username }"
          @click="fill(demo.username)"
        >
          <span>
            <strong>{{ demo.label }}</strong>
            <small>{{ demo.username }}</small>
          </span>
          <em>{{ demo.hint }}</em>
        </button>
      </div>
    </section>
  </main>
</template>