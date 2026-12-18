<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import VChart from 'vue-echarts'
import { budgetApi, type BudgetTrendPoint } from '@shared/api/budget'

const month = ref(new Date().toISOString().slice(0, 7))
const points = ref<BudgetTrendPoint[]>([])
const loading = ref(false)
const monthLabel = computed(() => month.value.replace('-', '年') + '月')
function range() { const [y, m] = month.value.split('-').map(Number); const last = new Date(y, m, 0).getDate(); return { start: `${month.value}-01`, end: `${month.value}-${String(last).padStart(2, '0')}` } }
async function load() { loading.value = true; try { const r = await budgetApi.getTrend(range()); if (r.data.code !== 0) throw new Error(r.data.msg || '加载月度支出失败'); points.value = r.data.data } catch (e: any) { points.value = []; ElMessage.error(e?.message || '加载月度支出失败') } finally { loading.value = false } }
function shift(delta: number) { const [y, m] = month.value.split('-').map(Number); const d = new Date(y, m - 1 + delta, 1); month.value = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`; load() }
const option = computed(() => ({ tooltip: { trigger: 'axis', formatter: (items: any[]) => `${items?.[0]?.axisValue}<br/>实际支出：¥${Number(items?.[0]?.value || 0).toFixed(2)}` }, grid: { left: 48, right: 22, top: 24, bottom: 32 }, xAxis: { type: 'category', data: points.value.map(p => p.date.slice(8)), axisLabel: { formatter: (v: string) => `${Number(v)}日` } }, yAxis: { type: 'value', min: 0 }, series: [{ name: '实际支出', type: 'line', smooth: true, data: points.value.map(p => Number(p.spent)), symbol: 'circle', symbolSize: 6, itemStyle: { color: '#ef6262' }, lineStyle: { color: '#ef6262', width: 2 }, areaStyle: { color: 'rgba(239,98,98,.12)' } }] }))
onMounted(load)
</script>

<template><section class="monthly-chart" v-loading="loading"><div class="monthly-header"><strong>月度每日支出</strong><div class="month-switch"><button @click="shift(-1)">‹</button><span>{{ monthLabel }}</span><button @click="shift(1)">›</button></div></div><div v-if="!loading && !points.length" class="empty">暂无支出数据</div><VChart v-else :option="option" autoresize class="chart" /></section></template>

<style scoped>
.monthly-chart{padding:20px 24px;background:var(--color-bg-primary,#fff);border:1px solid var(--color-border,#e5e7eb);border-radius:18px}.monthly-header{display:flex;align-items:center;justify-content:space-between;font-size:16px;color:var(--color-text-primary)}.month-switch{display:flex;align-items:center;gap:10px;color:var(--color-text-secondary);font-size:14px}.month-switch button{width:26px;height:26px;border:0;border-radius:50%;background:var(--color-bg-page,#f4f6fa);color:var(--color-text-primary);font-size:20px;line-height:20px;cursor:pointer}.chart{height:230px;margin-top:10px}.empty{height:230px;display:flex;align-items:center;justify-content:center;color:var(--color-text-tertiary)}
</style>
