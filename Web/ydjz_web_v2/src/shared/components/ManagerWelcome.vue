<script setup lang="ts">
import { goalPrompt, reviewPrompt, savingsPrompt } from '@shared/services/chat/ledgerAdvice'
import {goals,usePlanning} from '@shared/stores/planning'
import { computed } from 'vue'
import { Sparkles, ChartPie, PiggyBank, CalendarRange, ArrowUpLeft } from 'lucide-vue-next'
import { profile } from '@shared/stores/profile'
import { tr } from '@shared/stores/preferences'

defineEmits<{ draft: [text: string] }>()
usePlanning()
const goal = computed(() => goals.value.find(g=>g.current<g.target)?.name || profile.value?.goal?.trim())
const prompts = computed(() => [
  {
    icon: ChartPie, label: tr('复盘本月支出', 'Review spending'),
    text: tr(...reviewPrompt),
  },
  {
    icon: PiggyBank, label: tr('制定储蓄计划', 'Plan savings'),
    text: goal.value ? tr(...goalPrompt(goal.value)) : tr(...savingsPrompt),
  },
  {
    icon: CalendarRange, label: tr('安排下月预算', 'Plan a budget'),
    text: tr('请根据我最近的消费习惯，列出下个月各类支出的预算建议，区分固定开销和可调整的支出。', 'Suggest a budget for next month based on my spending, separating fixed and flexible costs.'),
  },
])
</script>

<template>
  <section class="welcome">
    <div class="mark"><Sparkles :size="30" /></div>
    <h1>{{ tr('你好', 'Hello') }}{{ profile?.nickname ? '，' + profile.nickname : '' }}</h1>
    <p>{{ goal ? tr('我的目标 · ', 'My goal · ') + goal : tr('今天想聊聊哪一笔开销，或是下一步的计划？', 'What would you like to plan today?') }}</p>
    <div class="suggestions">
      <button v-for="item in prompts" :key="item.label" @click="$emit('draft', item.text)">
        <component :is="item.icon" :size="21" />
        {{ item.label }}
        <ArrowUpLeft :size="16" />
      </button>
    </div>
  </section>
</template>

<style scoped>
.welcome {
  width: min(100%, 800px);
  margin: auto;
  padding: 22px 0;
  text-align: center;
  color: var(--color-text-primary);
  overflow-wrap: anywhere;
}
.mark {
  display: grid;
  place-items: center;
  width: 62px;
  height: 62px;
  margin: auto;
  background: var(--theme-brand);
  box-shadow: 0 10px 28px var(--color-transfer-bg);
  color: white;
  border-radius: 22px;
}
h1 { font-size: clamp(25px, 3vw, 34px); margin: 18px 0 8px; }
p { color: var(--color-text-secondary); line-height: 1.6; font-size: clamp(16px, 1.3vw, 18px); margin: 0; }
.suggestions { display: flex; gap: 12px; margin-top: 30px; }
button {
  min-width: 0;
  flex: 1;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 20px 16px;
  border: 1px solid var(--color-border);
  background: var(--color-bg-card);
  border-radius: 16px;
  font: inherit;
  font-size: 16px;
  color: inherit;
  cursor: pointer;
}
button:hover { background: var(--theme-primary-soft); border-color: var(--theme-primary); }
button svg { color: var(--theme-primary-text); }
button svg:last-child { margin-left: auto; }
@media (max-width: 760px) {
  .suggestions { flex-direction: column; gap: 9px; margin-top: 20px; }
  button { padding: 13px 16px; }
  .welcome { padding: 10px 0; }
}
</style>
