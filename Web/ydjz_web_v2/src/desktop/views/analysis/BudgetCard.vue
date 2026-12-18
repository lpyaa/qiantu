<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { budgetApi, type BudgetSummary, type BudgetTrendPoint } from '@shared/api/budget'
import VChart from 'vue-echarts'
import { use } from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent, LegendComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
use([LineChart, GridComponent, TooltipComponent, LegendComponent, CanvasRenderer])

const summary = ref<BudgetSummary | null>(null)
const amount = ref(0)
const startDay = ref(1)
const saving = ref(false)
const trend = ref<BudgetTrendPoint[]>([])
const load = async () => {
  try {
    const r = await budgetApi.getSummary()
    if (r.data.code !== 0) throw new Error(r.data.msg || '获取预算失败')
    summary.value = r.data.data
    amount.value = Number(r.data.data.budget)
    startDay.value = r.data.data.startDay
    // 趋势图是附加展示，失败时不能让预算配置被误报为失败。
    try {
      const t = await budgetApi.getTrend({ start: r.data.data.cycleStart, end: r.data.data.cycleEnd })
      trend.value = t.data.code === 0 ? t.data.data : []
    } catch { trend.value = [] }
  } catch (error: any) {
    ElMessage.error(error?.message || '获取预算失败')
  }
}
const save = async () => {
  if (!Number.isFinite(Number(amount.value)) || Number(amount.value) < 0) { ElMessage.warning('预算金额不能为负数'); return }
  if (!Number.isInteger(Number(startDay.value)) || Number(startDay.value) < 1 || Number(startDay.value) > 28) { ElMessage.warning('周期起始日必须为 1~28 日'); return }
  saving.value = true
  try {
    const r = await budgetApi.updateConfig({ amount: Number(amount.value).toFixed(2), startDay: Number(startDay.value) })
    if (r.data.code !== 0) throw new Error(r.data.msg || '保存失败')
    await load()
    ElMessage.success('预算已保存')
  } catch (error: any) { ElMessage.error(error?.message || '保存预算失败') } finally { saving.value = false }
}
const chartOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  legend: { data: ['每日支出', '预算日均'], top: 0 },
  grid: { left: 42, right: 16, top: 34, bottom: 28 },
  xAxis: { type: 'category', data: trend.value.map(item => item.date.slice(5)) },
  yAxis: { type: 'value', min: 0 },
  series: [
    { name: '每日支出', type: 'line', smooth: true, data: trend.value.map(item => Number(item.spent)), itemStyle: { color: '#ef4444' }, areaStyle: { opacity: 0.12 } },
    { name: '预算日均', type: 'line', smooth: true, data: trend.value.map(item => Number(item.dailyBudget)), itemStyle: { color: '#10b981' }, lineStyle: { type: 'dashed' } },
  ],
}))
onMounted(load)
</script>

<template>
  <div class="budget-card" v-loading="saving">
    <div class="budget-title">周期预算</div>
    <div class="budget-form"><span>预算金额</span><el-input-number v-model="amount" :min="0" :precision="2" :step="100" /><span>每月</span><el-select v-model="startDay" style="width:90px"><el-option v-for="day in 28" :key="day" :label="`${day}日`" :value="day" /></el-select><el-button type="primary" size="small" @click="save">保存</el-button></div>
    <div v-if="summary?.configured" class="budget-stats"><span>周期：{{ summary.cycleStart }} ~ {{ summary.cycleEnd }}</span><span>已用 ¥{{ summary.spent }}</span><span :class="Number(summary.remaining) < 0 ? 'over' : ''">{{ Number(summary.remaining) < 0 ? '超支' : '剩余' }} ¥{{ Math.abs(Number(summary.remaining)).toFixed(2) }}</span><strong>未来 {{ summary.remainingDays }} 天每日可支出约 ¥{{ summary.dailyAvailable }}</strong></div>
    <div v-if="summary?.configured && Number(summary.budget) > 0 && trend.length" class="budget-trend"><VChart :option="chartOption" autoresize /></div>
    <div v-else-if="summary && !summary.configured" class="budget-empty">尚未设置预算，设置金额后显示周期趋势</div>
  </div>
</template>

<style scoped>
.budget-card{margin-bottom:16px;padding:16px 20px;background:var(--color-bg-primary,#fff);border:1px solid var(--color-border,#e5e7eb);border-radius:12px}.budget-title{font-size:16px;font-weight:600;margin-bottom:12px}.budget-form{display:flex;align-items:center;gap:10px;flex-wrap:wrap;color:var(--color-text-secondary)}.budget-stats{display:flex;gap:18px;flex-wrap:wrap;margin-top:14px;color:var(--color-text-secondary);font-size:13px}.budget-stats strong{color:var(--color-transfer)}.budget-stats .over{color:#ef4444;font-weight:600}.budget-trend{height:220px;margin-top:12px}.budget-empty{margin-top:14px;color:var(--color-text-tertiary);font-size:13px}
</style>
