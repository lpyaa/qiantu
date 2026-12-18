<script setup lang="ts">
import { tr } from '@shared/stores/preferences' 
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { useDailyRefresh, getDailySummary, type DailySummary } from '@shared/services/dailySummary'

const router = useRouter(); const loading = ref(true); const summary = ref<DailySummary | null>(null)
function money(value: number) { return `¥${value.toFixed(2)}` }
let version=0
async function load() {
  const id=++version
  loading.value = !summary.value
  try {
    const result=await getDailySummary()
    if(id===version)summary.value=result
  } catch {
    if(id!==version)return
    summary.value=null
    showToast('今日数据暂时无法加载') } finally { if(id===version)loading.value = false } }
function addFlow() { router.push('/flow/add?source=daily-card') }
useDailyRefresh(load)
</script>

<template>
  <section class="daily-card">
    <div class="daily-head"><div><strong>{{ tr('今日概览', 'Today') }}</strong><small>{{ summary?.date || '加载中…' }}</small></div><button type="button" @click="load">{{ tr('刷新', 'Refresh') }}</button></div>
    <div v-if="loading" class="daily-loading">正在读取今日收支…</div>
    <template v-else-if="summary">
      <div class="daily-metrics"><div><span>{{ tr('收入', 'Income') }}</span><strong class="income">{{ money(summary.income) }}</strong></div><div><span>{{ tr('支出', 'Expenses') }}</span><strong class="expense">{{ money(summary.expense) }}</strong></div><div><span>{{ (summary.todayLeft ?? 0)<0 ? tr('今日预算超出','Over today') : tr('今日预算剩余','Left today') }}</span>
        <strong :class="{expense:(summary.todayLeft ?? 0)<0}">{{ summary.dailyBudget == null ? tr('未设置','Not set') : summary.todayLeft==null ? '—' : money(Math.abs(summary.todayLeft)) }}</strong>
        <small v-if="summary.dailyBudget!=null">{{tr('日均可用','Daily avg')}} {{money(summary.dailyBudget)}}</small></div></div>
      <button class="quick-add" type="button" @click="addFlow">{{ tr('＋ 直接记账', '＋ Add entry') }}</button>
    </template>
  </section>
</template>

<style scoped>
.daily-card{margin-bottom:16px;padding:16px;border-radius:16px;background:var(--color-bg-card);box-shadow:0 4px 18px rgba(31,41,55,.06)}.daily-head{display:flex;justify-content:space-between;align-items:center}.daily-head strong,.daily-head small{display:block}.daily-head strong{font-size:16px;color:var(--color-text-primary)}.daily-head small{margin-top:4px;font-size:12px;color:var(--color-text-tertiary)}.daily-head button{border:0;background:transparent;color:var(--color-transfer);font-size:13px}.daily-loading{padding:22px 0;color:var(--color-text-tertiary);font-size:13px}.daily-metrics{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin:16px 0}.daily-metrics div{padding:11px 8px;border-radius:10px;background:var(--color-bg-page)}.daily-metrics span,.daily-metrics strong{display:block}.daily-metrics span{font-size:11px;color:var(--color-text-tertiary)}.daily-metrics strong{margin-top:5px;font-size:15px;color:var(--color-text-primary)}.daily-metrics .income{color:var(--color-income)}.daily-metrics .expense{color:var(--color-expense)}.quick-add{width:100%;padding:11px;border:0;border-radius:10px;background:var(--color-transfer);color:#fff;font-size:14px;font-weight:600}
.daily-metrics>div{min-width:0;overflow-wrap:anywhere}.daily-metrics small{font-size:12px;color:var(--color-text-secondary)}
</style>
