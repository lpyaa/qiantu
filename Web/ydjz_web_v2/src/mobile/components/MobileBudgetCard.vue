<script setup lang="ts">
import { tr } from '@shared/stores/preferences' 
import { computed, onActivated, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { FLOW_CHANGED_EVENT } from '@shared/utils/flow-details'
import { showToast } from 'vant'
import { budgetApi, type BudgetMode, type BudgetSummary } from '@shared/api/budget'

const router = useRouter()
const loading = ref(false)
const summary = ref<BudgetSummary | null>(null)
const mode = ref<BudgetMode>('BUDGET')

const budget = computed(() => Number(summary.value?.budget || 0))
const spent = computed(() => Number(summary.value?.spent || 0))
const remaining = computed(() => Number(summary.value?.remaining || 0))
const projectedRemaining = computed(() => Number(summary.value?.projectedRemaining || 0))
const usedPercent = computed(() => budget.value > 0 ? Math.min(100, spent.value / budget.value * 100) : 0)

async function load() {
  loading.value = true
  try {
    const res = await budgetApi.getSummary({ mode: mode.value })
    if (res.data.code !== 0) throw new Error(res.data.msg || '获取预算失败')
    summary.value = res.data.data
  } catch (error: any) {
    showToast(error?.message || '预算暂时无法加载')
  } finally {
    loading.value = false
  }
}

async function switchMode(next: BudgetMode) {
  if (mode.value === next) return
  mode.value = next
  await load()
}

onMounted(() => { load(); window.addEventListener(FLOW_CHANGED_EVENT, load) })
onUnmounted(() => window.removeEventListener(FLOW_CHANGED_EVENT, load))
onActivated(load)
</script>

<template>
  <section class="mobile-budget-card" @click="router.push('/budget')">
    <div class="card-header">
      <div><span class="accent"></span><strong>{{ tr('周期预算', 'Budget') }}</strong></div>
      <div class="mode-switch" @click.stop>
        <button :class="{ active: mode === 'BUDGET' }" @click="switchMode('BUDGET')">{{ tr('预算周期', 'Cycle') }}</button>
        <button :class="{ active: mode === 'CALENDAR' }" @click="switchMode('CALENDAR')">{{ tr('自然月', 'Month') }}</button>
      </div>
    </div>
    <van-skeleton v-if="loading && !summary" title :row="2" />
    <div v-else-if="summary && !summary.configured" class="empty-budget">
      <div><strong>{{ tr('尚未设置预算', 'No budget yet') }}</strong><span>{{ tr('设置后可查看每日可用和分类额度', 'See daily and category limits.') }}</span></div>
      <van-button size="small" type="primary">{{ tr('去设置', 'Set up') }}</van-button>
    </div>
    <template v-else-if="summary">
      <div class="amount-row">
        <div><small>{{ remaining < 0 ? tr('已超预算','Over budget') : tr('预算剩余','Budget left') }}</small><strong>¥ {{ Math.abs(remaining).toFixed(2) }}</strong></div>
        <div class="daily"><small>{{ tr('每日可用', 'Daily limit') }}</small><strong>¥{{ Number(summary.dailyAvailable || 0).toFixed(2) }}</strong></div>
      </div>
      <div class="progress"><i :class="{ warn: usedPercent >= 80, over: spent > budget }" :style="{ width: `${usedPercent}%` }"></i></div>
      <div class="meta"><span>{{ tr('已用', 'Spent') }} ¥{{ spent.toFixed(2) }}</span><span>{{ tr('计划', 'Planned') }} ¥{{ Number(summary.planned || 0).toFixed(2) }}</span><span>{{ tr('预留待付后','After plans') }} ¥{{ projectedRemaining.toFixed(2) }}</span><span>{{ summary.cycleStart }}—{{ summary.cycleEnd }}</span></div>
      <div class="card-link">{{ tr('分类预算、计划支出与历史周期 ›', 'Categories, plans and history ›') }}</div>
    </template>
  </section>
</template>

<style scoped>
.mobile-budget-card{margin-bottom:16px;padding:18px;background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:18px;box-shadow:var(--theme-shadow);color:var(--color-text-primary)}
.card-header,.card-header>div,.amount-row,.meta,.empty-budget{display:flex;align-items:center}.card-header{justify-content:space-between;gap:10px}.card-header>div:first-child{gap:8px}.accent{width:4px;height:20px;border-radius:4px;background:var(--theme-primary)}
.mode-switch{padding:3px;background:var(--color-bg-page);border-radius:9px}.mode-switch button{border:0;padding:5px 8px;background:transparent;color:var(--color-text-tertiary);border-radius:7px;font-size:11px}.mode-switch button.active{background:var(--color-bg-card);color:var(--theme-primary);box-shadow:var(--theme-shadow)}
.amount-row{justify-content:space-between;margin-top:16px;gap:12px}.amount-row small,.amount-row strong{display:block}.amount-row small{color:var(--color-text-tertiary);font-size:11px}.amount-row strong{margin-top:4px;font-size:24px}.daily{text-align:right}.daily strong{font-size:17px;color:var(--theme-primary)}
.progress{height:8px;margin-top:13px;background:var(--color-bg-page);border-radius:6px;overflow:hidden}.progress i{display:block;height:100%;background:var(--color-income);border-radius:6px}.progress i.warn{background:var(--color-note)}.progress i.over{background:var(--color-expense)}
.meta{flex-wrap:wrap;gap:5px 13px;margin-top:9px;color:var(--color-text-tertiary);font-size:11px}.card-link{margin-top:14px;padding-top:11px;border-top:1px solid var(--color-border-light);color:var(--theme-primary);font-size:13px;text-align:right}.empty-budget{justify-content:space-between;gap:12px;margin-top:14px}.empty-budget strong,.empty-budget span{display:block}.empty-budget span{margin-top:4px;color:var(--color-text-tertiary);font-size:12px}
</style>
