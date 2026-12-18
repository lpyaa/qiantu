<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { showToast } from 'vant'
import VChart from 'vue-echarts'
import { budgetApi, type BudgetTrendPoint } from '@shared/api/budget'

const month = ref(new Date().toISOString().slice(0, 7))
const points = ref<BudgetTrendPoint[]>([])
const loading = ref(false)
const monthLabel = computed(() => month.value.replace('-', '年') + '月')

function range() {
  const [year, value] = month.value.split('-').map(Number)
  const last = new Date(year, value, 0).getDate()
  return { start: `${month.value}-01`, end: `${month.value}-${String(last).padStart(2, '0')}` }
}

async function load() {
  loading.value = true
  try {
    const res = await budgetApi.getTrend(range())
    if (res.data.code !== 0) throw new Error(res.data.msg || '加载月度支出失败')
    points.value = res.data.data || []
  } catch (error: any) {
    points.value = []
    showToast(error?.message || '月度支出暂时无法加载')
  } finally { loading.value = false }
}

function shift(delta: number) {
  const [year, value] = month.value.split('-').map(Number)
  const date = new Date(year, value - 1 + delta, 1)
  month.value = `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`
  load()
}

const option = computed(() => ({
  tooltip: { trigger: 'axis', confine: true, formatter: (items: any[]) => `${items?.[0]?.axisValue}日<br/>实际支出：¥${Number(items?.[0]?.value || 0).toFixed(2)}` },
  grid: { left: 42, right: 12, top: 22, bottom: 28 },
  xAxis: { type: 'category', data: points.value.map(point => String(Number(point.date.slice(8)))), axisLabel: { color: 'var(--color-text-tertiary)' } },
  yAxis: { type: 'value', min: 0, axisLabel: { color: 'var(--color-text-tertiary)' }, splitLine: { lineStyle: { color: 'var(--color-border-light)' } } },
  series: [{ type: 'line', smooth: true, data: points.value.map(point => Number(point.spent)), symbolSize: 5, itemStyle: { color: 'var(--color-expense)' }, lineStyle: { color: 'var(--color-expense)', width: 2 }, areaStyle: { color: 'var(--color-expense-bg)' } }],
}))

onMounted(load)
</script>

<template>
  <section class="monthly-expense-card">
    <div class="chart-header"><strong>月度每日支出</strong><div><button @click="shift(-1)">‹</button><span>{{ monthLabel }}</span><button @click="shift(1)">›</button></div></div>
    <van-loading v-if="loading" class="loading" />
    <div v-else-if="!points.length" class="empty">暂无支出数据</div>
    <VChart v-else :option="option" autoresize class="chart" />
  </section>
</template>

<style scoped>
.monthly-expense-card{margin-bottom:16px;padding:17px 14px 10px;background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:18px;box-shadow:var(--theme-shadow)}.chart-header,.chart-header>div{display:flex;align-items:center}.chart-header{justify-content:space-between;color:var(--color-text-primary)}.chart-header>div{gap:8px;color:var(--color-text-secondary);font-size:12px}.chart-header button{width:25px;height:25px;border:0;border-radius:50%;background:var(--color-bg-page);color:var(--color-text-primary);font-size:18px}.chart{height:210px}.empty,.loading{height:180px;display:flex;align-items:center;justify-content:center;color:var(--color-text-tertiary);font-size:13px}
</style>
