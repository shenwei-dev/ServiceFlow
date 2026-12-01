<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { clearSession, hasPermission, restoreSession, session } from './api'
import AppShell from './components/AppShell.vue'
import LoginView from './components/LoginView.vue'
import DashboardView from './views/DashboardView.vue'
import WorkOrdersView from './views/WorkOrdersView.vue'
import ExceptionsView from './views/ExceptionsView.vue'
import AiTriageView from './views/AiTriageView.vue'
import KnowledgeView from './views/KnowledgeView.vue'
import EvaluationsView from './views/EvaluationsView.vue'

const route = ref(currentRoute())

const routePermissions: Record<string, string> = {
  dashboard: 'work-order:read',
  workorders: 'work-order:read',
  exceptions: 'work-order:read',
  'ai-triage': 'service-request:write',
  knowledge: 'knowledge:read',
  evaluations: 'evaluation:run'
}

const availableRoutes = computed(() =>
  Object.entries(routePermissions)
    .filter(([, permission]) => hasPermission(permission))
    .map(([key]) => key)
)

function currentRoute(): string {
  const value = window.location.hash.replace(/^#\/?/, '')
  return value || 'dashboard'
}

function syncRoute(): void {
  route.value = currentRoute()
}

function navigate(next: string): void {
  if (route.value === next) return
  window.location.hash = `#/${next}`
  route.value = next
}

function logout(): void {
  clearSession()
  window.location.hash = ''
}

watch(
  () => session.user,
  () => {
    if (!session.user) return
    if (!availableRoutes.value.includes(route.value)) {
      navigate(availableRoutes.value[0] ?? 'dashboard')
    }
  },
  { immediate: true }
)

onMounted(async () => {
  window.addEventListener('hashchange', syncRoute)
  await restoreSession()
})

onUnmounted(() => window.removeEventListener('hashchange', syncRoute))
</script>

<template>
  <div v-if="!session.ready" class="boot-screen">
    <div class="boot-mark">SF</div>
    <p>正在恢复会话…</p>
  </div>

  <LoginView v-else-if="!session.user" @logged-in="navigate('dashboard')" />

  <AppShell
    v-else
    :user="session.user"
    :route="route"
    @navigate="navigate"
    @logout="logout"
  >
    <DashboardView v-if="route === 'dashboard'" />
    <WorkOrdersView v-else-if="route === 'workorders'" />
    <ExceptionsView v-else-if="route === 'exceptions'" />
    <AiTriageView v-else-if="route === 'ai-triage'" />
    <KnowledgeView v-else-if="route === 'knowledge'" />
    <EvaluationsView v-else-if="route === 'evaluations'" />
    <section v-else class="empty-state">
      <h2>页面不存在</h2>
      <p>当前账号没有该页面权限，或地址有误。</p>
    </section>
  </AppShell>
</template>