<script setup lang="ts">
import { tr } from '@shared/stores/preferences' 
import { computed, ref, watch, onActivated, onDeactivated } from 'vue'
import VChart from 'vue-echarts'
import '@shared/utils/echarts'
import { flowApi, type Flow } from '@shared/api/flow'
import { calendarMonth, flowMaxDate, monthKey } from '@shared/utils/calendarMonth'

defineProps<{ privacy: boolean }>()
const now = ref(new Date())
const period = ref(new Date(now.value.getFullYear(), now.value.getMonth(), 1))
const month = computed(() => monthKey(period.value))
const years = computed(() => {
  const latest = Math.max(flowMaxDate(now.value).getFullYear(), period.value.getFullYear())
  const earliest = Math.min(2000, period.value.getFullYear())
  return Array.from({ length: latest - earliest + 1 }, (_, i) => latest - i)
})
const year = computed({
  get: () => period.value.getFullYear(),
  set: (value: number) => { period.value = new Date(value, period.value.getMonth(), 1) },
})
const monthNumber = computed({
  get: () => period.value.getMonth() + 1,
  set: (value: number) => { period.value = new Date(year.value, value - 1, 1) },
})
const selected = ref(now.value.getDate())
const flows = ref<Flow[]>([])
const loading = ref(false)
const failed = ref(false)
let request = 0
async function load() {
  const id = ++request
  loading.value = true
  failed.value = false
  flows.value = []
  try {
    const { data } = await flowApi.getMonthList(3, 0, month.value)
    if (id !== request) return
    if (data.code !== 0) throw new Error(data.msg)
    flows.value = data.data.flows || []
  } catch {
    if (id === request) failed.value = true
  } finally {
    if (id === request) loading.value = false
  }
}
const current = computed(() => month.value === monthKey(now.value))
watch(month, () => {
  selected.value = current.value ? now.value.getDate() : 1
  load()
}, { immediate: true })
let returning = false
onDeactivated(() => { returning = true })
onActivated(() => {
  if (returning) {
    now.value = new Date()
    load()
  }
})
function jumpToToday() {
  now.value = new Date()
  period.value = new Date(now.value.getFullYear(), now.value.getMonth(), 1)
  selected.value = now.value.getDate()
}
const calendar = computed(() => calendarMonth(month.value, flows.value))
const active = computed(() => calendar.value.days[selected.value - 1])
const amount = (cents: number) => (cents / 100).toFixed(2)
function compact(cents: number) {
  const value = cents / 100
  if (value >= 100000000) return +(value / 100000000).toFixed(1) + '亿'
  if (value >= 10000) return +(value / 10000).toFixed(1) + '万'
  return String(value)
}
const chart = computed(() => ({
  tooltip: { trigger: 'axis', valueFormatter: (v: number) => '¥' + v.toFixed(2) },
  legend: { right: 0, textStyle: { color: '#908ba0' } },
  grid: { left: 4, right: 12, top: 42, bottom: 6, containLabel: true },
  xAxis: { type: 'category', data: calendar.value.days.map(d => d.day + tr('日','')), axisLabel: { color: '#908ba0' } },
  yAxis: { type: 'value', axisLabel: { color: '#908ba0' }, splitLine: { lineStyle: { color: '#908ba026' } } },
  series: [
    { name: tr('收入','Income'), color: '#35b38b', data: calendar.value.days.map(d => d.income / 100) },
    { name: tr('支出','Expenses'), color: '#ef6262', data: calendar.value.days.map(d => d.expense / 100) },
  ].map(series => ({ ...series, type: 'line', showSymbol: false, areaStyle: { opacity: 0.08 } })),
}))
</script>

<template>
  <section class="cash">
    <header>
      <strong>{{ tr('收支日历', 'Cash flow') }}</strong>
      <button v-if="!current" class="today" @click="jumpToToday">{{ tr('回到本月', 'Today') }}</button>
      <div class="period">
        <button :aria-label="tr('上个月', 'Previous month')" @click="monthNumber--">‹</button>
        <select v-model="year" :aria-label="tr('选择年份', 'Year')">
          <option v-for="y in years" :key="y" :value="y">{{ y }}{{ tr('年', '') }}</option>
        </select>
        <select v-model="monthNumber" :aria-label="tr('选择月份', 'Month')">
          <option v-for="m in 12" :key="m" :value="m">{{ tr(m + '月', String(m).padStart(2, '0')) }}</option>
        </select>
        <button :aria-label="tr('下个月', 'Next month')" @click="monthNumber++">›</button>
      </div>
    </header>
    <div v-if="privacy" class="status">{{ tr('隐私模式已开启', 'Privacy mode is on') }}</div>
    <div v-else-if="failed" class="status">收支加载失败 <button @click="load">{{ tr('重试', 'Retry') }}</button></div>
    <div v-else-if="loading" class="status">{{ tr('正在加载收支…', 'Loading…') }}</div>
    <div v-else class="panels">
      <div>
        <div class="week">
          <span v-for="label in tr('一二三四五六日', 'Mo Tu We Th Fr Sa Su').split(tr('', ' '))" :key="label">{{ label }}</span>
          <button v-for="d in calendar.days" :key="d.day"
            :style="d.day === 1 ? { gridColumnStart: calendar.offset + 1 } : undefined"
            :aria-pressed="selected === d.day" :aria-current="current && d.day === now.getDate() ? 'date' : undefined"
            :aria-label="d.day + '日 收入' + amount(d.income) + ' 支出' + amount(d.expense)"
            @click="selected = d.day">
            <b>{{ d.day }}</b>
            <span class="income" :class="{ long: compact(d.income).length > 5 }">{{ d.income ? '+' + compact(d.income) : '' }}</span>
            <span class="expense" :class="{ long: compact(d.expense).length > 5 }">{{ d.expense ? '−' + compact(d.expense) : '' }}</span>
          </button>
        </div>
        <div class="summary" aria-live="polite">
          <b>{{ selected }}{{ tr('日','') }}</b>
          <span class="income">{{ tr('收入', 'In') }} ¥{{ amount(active.income) }}</span>
          <span class="expense">{{ tr('支出', 'Out') }} ¥{{ amount(active.expense) }}</span>
        </div>
      </div>
      <div class="trend">
        <strong>{{ tr('每日收支趋势', 'Daily cash flow') }}</strong>
        <VChart v-if="calendar.days.some(d => d.income || d.expense)" :option="chart" autoresize class="plot" />
        <div v-else class="status">{{ tr('该月暂无收支', 'No entries this month') }}</div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.cash {
  container-type: inline-size;
  margin-bottom: 20px;
  padding: clamp(12px, 2vw, 22px);
  border-radius: 18px;
  background: var(--color-bg-card);
  color: var(--color-text-primary);
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}
header, .summary, .status { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
header { margin-bottom: 16px; }
strong { font-size: 16px; margin-right: auto; }
button {
  background: var(--color-bg-page);
  border: none;
  border-radius: 9px;
  color: inherit;
  cursor: pointer;
  font: inherit;
  padding: 0;
}
header button, .status button { min-width: 32px; height: 32px; padding: 0 6px; }
.today { color: var(--color-transfer); background: var(--color-transfer-bg); }
.period { display: flex; gap: 4px; align-items: center; }
.period button { font-size: 22px; }
.period select {
  height: 34px;
  padding: 0 5px;
  border: 1px solid var(--color-border);
  border-radius: 9px;
  color: inherit;
  background: var(--color-bg-card);
  font: inherit;
  font-weight: 600;
  cursor: pointer;
}
.panels { display: grid; grid-template-columns: 1fr 1fr; gap: 28px; }
.panels > div { min-width: 0; }
.week { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); gap: 4px; }
.week > span { text-align: center; padding-bottom: 6px; color: var(--color-text-secondary); }
.week button { display: grid; place-items: center; grid-template-rows: 21px 16px 16px; padding: 4px 0; }
.week button[aria-current] b { color: var(--color-transfer); text-decoration: underline; text-underline-offset: 3px; }
.week button:hover, .week button[aria-pressed=true] {
  background: var(--color-transfer-bg);
  box-shadow: inset 0 0 0 1.5px var(--color-transfer);
}
.week button span { font-size: 12px; white-space: nowrap; }
.income { color: color-mix(in srgb, var(--color-income) 78%, var(--color-text-primary)); }
.expense { color: color-mix(in srgb, var(--color-expense) 80%, var(--color-text-primary)); }
.summary { justify-content: space-between; margin-top: 14px; font-size: 13px; }
.trend { display: flex; flex-direction: column; }
.plot, .status { flex: 1; min-height: 220px; }
.status { justify-content: center; color: var(--color-text-secondary); }
@container (max-width: 800px) {
  .panels { grid-template-columns: minmax(0, 1fr); gap: 22px; }
  .plot { height: 220px; flex: none; }
}
@container (max-width: 420px) {
  header, .summary { gap: 4px; font-size: 12px; }
  .period { width: 100%; margin-top: 6px; font-size: 14px; }
  .period select { flex: 1; min-width: 0; text-align: center; }
  .period button, .period select { height: 38px; }
  .week { gap: 2px; }
  .week button span { font-size: clamp(9px, 3.2cqw, 12px); letter-spacing: -0.3px; }
}
@container (max-width: 500px) {
  .week button span.long { font-size: min(11px, 2.7cqw); }
}
</style>
