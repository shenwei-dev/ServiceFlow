<script setup lang="ts">
import { computed } from 'vue'
import type { UserProfile } from '../types'
import { hasPermission, roleLabel } from '../api'

const props = defineProps<{
  user: UserProfile
  route: string
}>()

const emit = defineEmits<{
  navigate: [route: string]
  logout: []
}>()

const items = computed(() =>
  [
    { key: 'dashboard', label: '运营看板', mark: '总', hint: '工单、异常、SLA 实时聚合', permission: 'work-order:read' },
    { key: 'workorders', label: '工单中心', mark: '单', hint: '范围查询与时间线', permission: 'work-order:read' },
    { key: 'exceptions', label: '异常协同', mark: '异', hint: 'Agent 调查与人工处置', permission: 'work-order:read' },
    { key: 'ai-triage', label: 'AI 受理', mark: 'AI', hint: '建议、风险与知识引用', permission: 'service-request:write' },
    { key: 'knowledge', label: '知识库', mark: '知', hint: '检索问答与引用', permission: 'knowledge:read' },
    { key: 'evaluations', label: '质量评测', mark: '评', hint: '黄金集、指标与逐用例报告', permission: 'evaluation:run' }
  ].filter((item) => hasPermission(item.permission))
)

const current = computed(() => items.value.find((item) => item.key === props.route))
const title = computed(() => current.value?.label ?? 'ServiceFlow')
const subtitle = computed(() => current.value?.hint ?? '企业售后维修与工单协同平台')

const scopeText = computed(() => {
  if (props.user.allRegions) return '全部区域'
  if (props.user.regions.length === 0) return '未配置区域'
  return props.user.regions.join(' / ')
})
</script>

<template>
  <div class="app-frame">
    <aside class="sidebar">
      <div class="brand">
        <div class="brand-mark">SF</div>
        <div>
          <strong>ServiceFlow</strong>
          <small>售后维修协同平台</small>
        </div>
      </div>

      <nav class="nav">
        <button
          v-for="item in items"
          :key="item.key"
          type="button"
          class="nav-item"
          :class="{ active: route === item.key }"
          :aria-label="item.label"
          :title="item.label"
          @click="emit('navigate', item.key)"
        >
          <span class="nav-mark">{{ item.mark }}</span>
          <span class="nav-copy">
            <strong>{{ item.label }}</strong>
            <small>{{ item.hint }}</small>
          </span>
        </button>
      </nav>

      <div class="sidebar-foot">
        <div class="scope-label">数据范围</div>
        <div class="scope-value">{{ scopeText }}</div>
        <div class="scope-meta">权限 {{ user.permissions.length }} 项 · {{ user.roles.map(roleLabel).join(' / ') }}</div>
      </div>
    </aside>

    <div class="main-shell">
      <header class="topbar">
        <div>
          <h1>{{ title }}</h1>
          <p>{{ subtitle }}</p>
        </div>
        <div class="topbar-user">
          <div class="avatar">{{ user.displayName.slice(0, 1) }}</div>
          <div class="user-copy">
            <strong>{{ user.displayName }}</strong>
            <small>{{ user.username }} · {{ user.roles.map(roleLabel).join(' / ') }}</small>
          </div>
          <button class="ghost-button" type="button" @click="emit('logout')">退出</button>
        </div>
      </header>

      <main class="content">
        <slot />
      </main>
    </div>
  </div>
</template>