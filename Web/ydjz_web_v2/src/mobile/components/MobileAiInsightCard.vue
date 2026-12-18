<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { budgetApi, type BudgetInsight } from '@shared/api/budget'

const data = ref<BudgetInsight | null>(null)
const expanded = ref(false)
const topInsight = computed(() => data.value?.insights?.[0])
const rate = computed(() => Number(data.value?.monthOverMonthRate || 0))
const money = (value: string | number | undefined) => Number(value || 0).toFixed(2)

async function load() {
  try {
    const res = await budgetApi.getInsights()
    if (res.data.code === 0) data.value = res.data.data
  } catch {
    data.value = null
  }
}

onMounted(load)
</script>

<template>
  <section v-if="data" class="insight-card">
    <div class="insight-header"><div><span>✦</span><strong>财务洞察</strong></div><button @click="expanded = !expanded">{{ expanded ? '收起' : '详情' }}⌄</button></div>
    <div class="insight-message"><span class="severity" :class="topInsight?.severity?.toLowerCase()">{{ topInsight?.severity === 'HIGH' ? '需关注' : topInsight?.severity === 'MEDIUM' ? '提醒' : '平稳' }}</span><strong>{{ topInsight?.title }}</strong><p>{{ topInsight?.detail }}</p><small>依据：{{ topInsight?.evidence }}</small></div>
    <div class="metrics"><div><small>预计周期支出</small><b>¥{{ money(data.forecast) }}</b></div><div><small>较上周期</small><b :class="{ up: rate > 0 }">{{ rate >= 0 ? '+' : '' }}{{ rate.toFixed(1) }}%</b></div><div><small>异常消费</small><b>{{ data.anomalyCount }} 笔</b></div></div>
    <div v-if="expanded" class="details"><strong>主要支出分类</strong><div v-for="item in data.categories" :key="item.name"><span>{{ item.name }}</span><span>¥{{ money(item.amount) }} · {{ Number(item.share).toFixed(1) }}%</span></div><strong>全部建议</strong><p v-for="item in data.insights" :key="item.title"><b>{{ item.title }}</b>{{ item.detail }}</p></div>
  </section>
</template>

<style scoped>
.insight-card{margin-bottom:16px;padding:18px;background:var(--color-bg-card);border:1px solid var(--theme-primary-soft);border-radius:18px;box-shadow:var(--theme-shadow);color:var(--color-text-primary)}.insight-header,.insight-header>div,.metrics,.details div{display:flex;align-items:center}.insight-header{justify-content:space-between}.insight-header>div{gap:7px}.insight-header>div span{color:var(--theme-primary);font-size:20px}.insight-header button{border:0;background:transparent;color:var(--theme-primary)}.insight-message{margin-top:13px}.severity{display:inline-block;margin-right:7px;padding:3px 7px;border-radius:10px;background:var(--theme-primary-soft);color:var(--theme-primary);font-size:11px}.severity.high{background:var(--color-expense-bg);color:var(--color-expense)}.severity.medium{background:var(--theme-primary-soft);color:var(--color-note)}.insight-message p{margin:8px 0 5px;color:var(--color-text-secondary);font-size:13px;line-height:1.6}.insight-message small{color:var(--color-text-tertiary);font-size:11px}.metrics{justify-content:space-between;gap:8px;margin-top:15px;padding-top:13px;border-top:1px dashed var(--color-border)}.metrics small,.metrics b{display:block}.metrics small{color:var(--color-text-tertiary);font-size:10px}.metrics b{margin-top:4px;font-size:13px}.metrics b.up{color:var(--color-expense)}.details{margin-top:14px;padding-top:12px;border-top:1px dashed var(--color-border);font-size:12px}.details>strong{display:block;margin:9px 0}.details div{justify-content:space-between;padding:5px 0;color:var(--color-text-secondary)}.details p{color:var(--color-text-secondary);line-height:1.5}.details p b{margin-right:6px;color:var(--color-text-primary)}
</style>
