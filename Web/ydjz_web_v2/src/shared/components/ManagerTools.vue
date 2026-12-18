<script setup lang="ts">
import {useRoute,useRouter} from 'vue-router'
import {reviewDraft} from '../stores/reviewDraft'
import type {Shortcut} from '@shared/services/chat/ledgerAdvice'
import { ref, watch, onActivated, onDeactivated, onBeforeUnmount } from 'vue'
import { budgetApi, type BudgetSummary } from '@shared/api/budget'
import { FLOW_CHANGED_EVENT } from '@shared/utils/flow-details'
import { tr } from '@shared/stores/preferences'
import FinanceCoach from './FinanceCoach.vue'
import ManagerLinks from './ManagerLinks.vue'

const chatting = defineModel<boolean>({ required: true })
const tools = [
  ['财务诊断', 'Review'], ['月度规划', 'Plan'],
  ['消费决策', 'Decide'], ['理财助手', 'Invest'],
]
const tab = ref(0)
const shortcut=ref<Shortcut>()
function openShortcut(item:Shortcut){
  tab.value=item.kind==='purchase'?2:item.kind==='review'||item.kind==='health'?0:1
  shortcut.value={...item}
  chatting.value=false
}
defineExpose({openShortcut})
const route=useRoute(),router=useRouter()
watch(()=>route?.fullPath,()=>{
  if(route?.path!=='/ai'||route.query.tool!=='plan')return
  openShortcut({kind:'budget',reviewDraft:reviewDraft.value})
  reviewDraft.value=undefined
  void router.replace({path:route.path,query:{...route.query,tool:undefined}})
},{immediate:true})
const panel = ref<HTMLElement>()
const budget = ref<BudgetSummary>()
const failed = ref(false)
const active = ref(true)
let revision = 0

async function refresh() {
  const id = ++revision
  failed.value = false
  try {
    const { data } = await budgetApi.getSummary({ mode: 'BUDGET' })
    if (data.code !== 0 || !data.data) throw new Error()
    if (id === revision) budget.value = data.data
  } catch {
    if (id === revision) failed.value = true
  }
}

onActivated(() => { active.value = true })
onDeactivated(() => { active.value = false })
onBeforeUnmount(() => { revision++ })
watch([chatting, active], ([chat, visible], _, cleanup) => {
  if (chat || !visible) return
  refresh()
  window.addEventListener(FLOW_CHANGED_EVENT, refresh)
  cleanup(() => {
    revision++
    window.removeEventListener(FLOW_CHANGED_EVENT, refresh)
  })
}, { immediate: true })
watch([tab, chatting], () => {
  if (panel.value && getComputedStyle(panel.value).overflowY === 'visible') {
    window.scrollTo(0, 0)
  } else {
    panel.value?.scrollTo(0, 0)
  }
})
</script>

<template>
  <nav aria-label="财务管家功能" class="manager-tabs">
    <button :aria-pressed="chatting" @click="chatting = true">{{ tr('AI 对话', 'Chat') }}</button>
    <button v-for="([label, en], i) in tools" :key="label"
      :aria-pressed="!chatting && tab === i" @click="tab = i; chatting = false">
      {{ tr(label, en) }}
    </button>
  </nav>
  <div v-show="!chatting" ref="panel" class="manager-panel">
    <p v-if="failed" role="alert">预算加载失败，<button @click="refresh">重新加载</button></p>
    <p v-else-if="!budget" role="status">正在加载本期预算…</p>
    <ManagerLinks v-if="!chatting && (tab === 0 || tab === 1)" :tab="tab" />
    <FinanceCoach v-if="budget" v-show="!failed" v-model="tab" :budget="budget" :shortcut="shortcut" @consumed="shortcut=undefined" />
  </div>
</template>

<style scoped>
.manager-tabs {
  display: flex;
  flex: none;
  justify-content: center;
  background: var(--color-bg-card);
  border-bottom: 1px solid var(--color-border);
}
button {
  border: none;
  background: transparent;
  cursor: pointer;
  color: var(--theme-primary-text);
}
.manager-tabs button {
  flex: 1;
  max-width: 150px;
  padding: 12px 0;
  font-size: clamp(13px, 3.65vw, 17px);
  color: var(--color-text-secondary);
  border-bottom: 3px solid transparent;
}
button[aria-pressed="true"] {
  color: var(--theme-primary-text);
  border-color: var(--theme-primary);
  font-weight: 600;
}
.manager-panel {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: clamp(10px, 2vw, 24px);
  color: var(--color-text-primary);
}
.manager-panel p { text-align: center; }
</style>
