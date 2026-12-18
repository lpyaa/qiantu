<script setup lang="ts">
import { ArrowUpRight, CalendarClock, ChartLine, Goal, HeartPulse } from 'lucide-vue-next'
import { tr } from '@shared/stores/preferences'

defineProps<{ tab: number }>()
const planning = [
  { tab: 'goals', icon: Goal, label: ['管理长期目标', 'Manage goals'] },
  { tab: 'subscriptions', icon: CalendarClock, label: ['管理固定订阅', 'Recurring expenses'] },
  { tab: 'scenarios', icon: ChartLine, label: ['模拟月底收支', 'Month-end forecast'] },
] as const
</script>

<template>
  <nav class="manager-links" :aria-label="tab === 0 ? tr('诊断报告', 'Reports') : tr('规划工具', 'Planning tools')">
    <router-link v-if="tab === 0" to="/financial-health">
      <HeartPulse :size="18" />{{ tr('查看完整健康报告', 'Full health report') }}<ArrowUpRight :size="16" />
    </router-link>
    <router-link v-if="tab === 0" to="/analysis">
      <ChartLine :size="18" />{{ tr('统计与历史复盘', 'Trends and reviews') }}<ArrowUpRight :size="16" />
    </router-link>
    <template v-else-if="tab === 1">
      <router-link to="/budget">
        <CalendarClock :size="18" />{{ tr('执行预算与待付', 'Budget and bills') }}<ArrowUpRight :size="16" />
      </router-link>
      <router-link v-for="item in planning" :key="item.tab" :to="{ path: '/planner', query: { tab: item.tab } }">
        <component :is="item.icon" :size="18" />{{ tr(item.label[0], item.label[1]) }}<ArrowUpRight :size="16" />
      </router-link>
    </template>
  </nav>
</template>

<style scoped>
.manager-links {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 200px), 1fr));
  gap: 8px;
  margin-top: 12px;
}
a {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 44px;
  padding: 0 12px;
  border-radius: 10px;
  background: var(--theme-primary-soft);
  color: var(--theme-primary-text);
  text-decoration: none;
  font-size: 14px;
  font-weight: 600;
}
a > :last-child { margin-left: auto; }
a:hover, a:focus-visible { text-decoration: underline; }
</style>
