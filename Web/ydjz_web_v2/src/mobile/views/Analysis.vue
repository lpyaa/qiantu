<script setup lang="ts">
import StatsBridge from '@shared/components/StatsBridge.vue'
import { ref, computed, onActivated, onDeactivated, watch } from 'vue'
import { useRouter } from 'vue-router'
import VChart from 'vue-echarts'
import '@shared/utils/echarts'
import { screenApi } from '@shared/api/screen'
import { categoryIcon as icon } from '@shared/utils/category-icons'
import { analysisApi } from '@shared/api/analysis'
import type { Flow } from '@shared/api/flow'
import { useAnalysisFilterStore } from '@mobile/stores/analysisFilter'
import { useThemeStore } from '@shared/stores/theme'
import { buildStatistics, formatDate, cents, money } from '@mobile/utils/statistics'

const router = useRouter()
const saved = useAnalysisFilterStore()
const theme = useThemeStore()
type Period = 'week' | 'month' | 'year' | 'custom'
type Metric = 'expense' | 'income' | 'balance'
const period = ref<Period>(saved.initialized ? saved.fastChoose === 8 ? 'week' : saved.fastChoose === 5 ? 'year' : saved.fastChoose === 0 ? 'month' : 'custom' : 'month')
const start = ref(saved.initialized ? saved.startDate : '')
const end = ref(saved.initialized ? saved.endDate : '')
const categoryTab = ref<'expense' | 'income'>(saved.initialized && saved.tabIndex === 0 ? 'income' : 'expense')
const rankTab = ref<'expense' | 'income'>('expense')
const metric = ref<Metric>('expense')
const expandedCategories = ref(false)
const expandedRanking = ref(false)
const calendarView = ref(false)
const showSettings = ref(false)
const mergeSubtypes = ref(saved.initialized ? saved.combineSubType : true)
const includeDisabled = ref(saved.initialized ? saved.showDisableAnalysisType : true)
const flows = ref<Flow[]>([])
const loading = ref(false)
const failed = ref(false)
const showRange = ref(false)
const draftRange = ref<Date[]>([])
const detailTitle = ref('')
const detailFlows = ref<Flow[]>([])
const showDetail = ref(false)
const selectedDate = ref('')
let requestId = 0
const today = () => formatDate(new Date())
const parseDate = (value: string) => new Date(`${value}T00:00:00`)
const periodOptions: { label: string; value: Period }[] = [{ label: '周', value: 'week' }, { label: '月', value: 'month' }, { label: '年', value: 'year' }, { label: '自定义', value: 'custom' }]
const metrics: { label: string; value: Metric }[] = [{ label: '支出', value: 'expense' }, { label: '收入', value: 'income' }, { label: '结余', value: 'balance' }]
const colors = { expense: '#2e60ed', income: '#f18a24', balance: '#27b486' }
const palettes = { expense: ['#2e60ed', '#4875ef', '#668cf1', '#85a3f4', '#a3baf7', '#c0cff9', '#dce5fc'], income: ['#f18a24', '#f49e48', '#f7b16c', '#f9c490', '#fbd7b4', '#fde5d0', '#fef1e5'] }
const stats = computed(() => buildStatistics(flows.value, start.value, end.value, mergeSubtypes.value))
const label = (value: Metric) => metrics.find(item => item.value === value)!.label
const categories = computed(() => stats.value.categories.filter(item => item.handle === (categoryTab.value === 'income' ? 0 : 1)))
const categoryTotal = computed(() => stats.value[categoryTab.value])
const visibleCategories = computed(() => expandedCategories.value ? categories.value : categories.value.slice(0, 5))
const ranking = computed(() => flows.value.filter(item => item.handle === (rankTab.value === 'income' ? 0 : 1)).slice().sort((a, b) => cents(b.money) - cents(a.money)))
const visibleRanking = computed(() => expandedRanking.value ? ranking.value : ranking.value.slice(0, 5))
const selectedDay = computed(() => stats.value.days.find(day => day.date === selectedDate.value) || stats.value.days.find(day => day.income || day.expense))
const textColor = computed(() => theme.effectiveTheme === 'dark' ? '#e5e7eb' : '#252b36')
const rangeLabel = computed(() => `${start.value.replace(/-/g, '.')} — ${end.value.replace(/-/g, '.')}`)
const nextDisabled = computed(() => end.value >= today())
const calendarDays = computed(() => {
  if (period.value !== 'month' || !start.value) return []
  const first = parseDate(start.value)
  const count = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate()
  const days = Array.from({ length: count }, (_, i) => stats.value.days.find(d => Number(d.date.slice(-2)) === i + 1) || { date: formatDate(new Date(first.getFullYear(), first.getMonth(), i + 1)), income: 0, expense: 0, balance: 0, cumulative: 0, flows: [] as Flow[] })
  return [...Array.from({ length: (first.getDay() + 6) % 7 }, () => null), ...days]
})
const pieOption = computed(() => ({
  color: palettes[categoryTab.value],
  tooltip: { trigger: 'item', confine: true, renderMode: 'richText', valueFormatter: (value: number) => `¥${money(value)}` },
  series: [{ type: 'pie', radius: ['47%', '66%'], center: ['50%', '50%'], minAngle: 2, avoidLabelOverlap: true,
    itemStyle: { borderWidth: 2, borderColor: theme.effectiveTheme === 'dark' ? '#1b2433' : '#fff' },
    label: { color: textColor.value, fontSize: 10, formatter: '{b}\n{d}%', width: 65, overflow: 'truncate' },
    labelLine: { length: 10, length2: 6 },
    data: categories.value.map(item => ({ name: item.name, value: item.amount })) }],
}))
const trendOption = computed(() => ({
  color: [colors[metric.value]],
  tooltip: { trigger: 'axis', confine: true, renderMode: 'richText', valueFormatter: (value: number) => `¥${money(value)}` },
  grid: { left: 10, right: 10, top: 15, bottom: 30, containLabel: true },
  xAxis: { type: 'category', data: stats.value.days.map(day => day.date.slice(5).replace('-', '.')), axisLine: { show: false }, axisTick: { show: false }, axisLabel: { color: '#8993a6', fontSize: 10, hideOverlap: true } },
  yAxis: { type: 'value', splitNumber: 3, axisLabel: { color: '#8993a6', fontSize: 10, formatter: (value: number) => money(value) }, splitLine: { lineStyle: { color: theme.effectiveTheme === 'dark' ? '#303c4e' : '#eef2f8', type: 'dashed' } } },
  series: [
    { name: label(metric.value), type: 'bar', barMaxWidth: 10, itemStyle: { borderRadius: [5, 5, 0, 0] }, data: stats.value.days.map(day => day[metric.value]) },
    ...(metric.value === 'balance' ? [{ name: '累计结余', type: 'line', symbol: 'none', lineStyle: { width: 2.5 }, data: stats.value.days.map(day => day.cumulative) }] : []),
  ],
}))
function setPeriod(value: Period, anchor = new Date()) {
  if (value === 'custom') {
    draftRange.value = start.value ? [parseDate(start.value), parseDate(end.value)] : []
    showRange.value = true; return
  }
  period.value = value
  let first = new Date(anchor)
  let last = new Date(anchor)
  if (value === 'week') {
    first.setDate(first.getDate() - (first.getDay() + 6) % 7)
    last = new Date(first); last.setDate(last.getDate() + 6)
  } else if (value === 'month') {
    first = new Date(anchor.getFullYear(), anchor.getMonth(), 1)
    last = new Date(anchor.getFullYear(), anchor.getMonth() + 1, 0)
  } else {
    first = new Date(anchor.getFullYear(), 0, 1)
    last = new Date(anchor.getFullYear(), 11, 31)
  }
  start.value = formatDate(first)
  end.value = formatDate(last) > today() ? today() : formatDate(last)
  fetchData()
}
function shift(direction: number) {
  const anchor = parseDate(start.value)
  if (period.value === 'month') anchor.setMonth(anchor.getMonth() + direction)
  else if (period.value === 'year') anchor.setFullYear(anchor.getFullYear() + direction)
  else if (period.value === 'week') anchor.setDate(anchor.getDate() + direction * 7)
  else {
    const length = stats.value.days.length
    const last = parseDate(end.value)
    anchor.setDate(anchor.getDate() + direction * length)
    last.setDate(last.getDate() + direction * length)
    start.value = formatDate(anchor)
    end.value = formatDate(last) > today() ? today() : formatDate(last)
    fetchData(); return
  }
  setPeriod(period.value, anchor)
}
function confirmRange(dates: Date[]) {
  if (dates.length !== 2) return
  period.value = 'custom'
  start.value = formatDate(dates[0]!); end.value = formatDate(dates[1]!)
  showRange.value = false; fetchData()
}
async function fetchData() {
  const id = ++requestId
  loading.value = true; failed.value = false; flows.value = []; selectedDate.value = ''
  expandedCategories.value = false; expandedRanking.value = false
  try {
    const [response, allowed] = await Promise.all([
      screenApi.getFlowByScreen({ startDate: start.value, endDate: end.value, chooseHandle: 3 }),
      includeDisabled.value ? Promise.resolve(null) : analysisApi.getTypeList({ start: start.value, end: end.value, combineSubType: false, showDisableAnalysisType: false }),
    ])
    if (id !== requestId) return
    const allowedNames = allowed ? new Set([
      ...allowed.data.data.allInTypeList.map(item => `0:${item.name}`),
      ...allowed.data.data.allOutTypeList.map(item => `1:${item.name}`),
    ]) : null
    // 与原分类统计一致：统计收支，排除内部转账。
    flows.value = response.data.data.flows.filter(flow => !flow.excludeFromStatistics && (flow.handle === 0 || flow.handle === 1) && flow.fdate.slice(0, 10) >= start.value && flow.fdate.slice(0, 10) <= end.value && (!allowedNames || allowedNames.has(`${flow.handle}:${flow.tname}`)))
  } catch {
    if (id === requestId) failed.value = true
  } finally {
    if (id === requestId) loading.value = false
  }
}
function openDetail(title: string, list: Flow[]) {
  detailTitle.value = title; detailFlows.value = list; showDetail.value = true
}
function selectChartDay(event: { dataIndex?: number }) {
  if (event.dataIndex !== undefined) selectedDate.value = stats.value.days[event.dataIndex]?.date || ''
}
function save() {
  saved.save({ fastChoose: period.value === 'week' ? 8 : period.value === 'year' ? 5 : period.value === 'month' ? 0 : -1, startDate: start.value, endDate: end.value, tabIndex: categoryTab.value === 'income' ? 0 : 1, combineSubType: mergeSubtypes.value, showDisableAnalysisType: includeDisabled.value })
}
watch([start, end, categoryTab, mergeSubtypes, includeDisabled], save)
onActivated(() => {
  if (!start.value || !end.value) setPeriod(period.value)
  else fetchData()
})
onDeactivated(() => { save(); requestId++; loading.value = false })
</script>

<template>
  <main class="analysis-page">
    <header class="page-header">
      <div><span class="eyebrow">EASYACCOUNTS</span><h1>收支分析<span class="title-dot"></span></h1></div>
      <div class="header-actions"><button class="header-button" aria-label="统计设置" @click="showSettings = true"><van-icon name="filter-o" size="20" /></button><button class="header-button" aria-label="刷新统计" :disabled="loading" @click="fetchData"><van-icon name="replay" size="20" /></button></div>
    </header>
    <StatsBridge />
    <nav class="period-tabs" aria-label="统计周期">
      <button v-for="item in periodOptions" :key="item.value" :class="{ active: period === item.value }" @click="setPeriod(item.value)">{{ item.label }}</button>
    </nav>
    <div class="range-navigation">
      <button aria-label="上一周期" @click="shift(-1)"><van-icon name="arrow-left" /></button>
      <button class="range-label" @click="setPeriod('custom')">{{ rangeLabel }}<van-icon name="arrow-down" size="12" /></button>
      <button aria-label="下一周期" :disabled="nextDisabled" @click="shift(1)"><van-icon name="arrow" /></button>
    </div>
    <div v-if="loading" class="status-card"><van-loading size="24">正在整理你的账单…</van-loading></div>
    <div v-else-if="failed" class="status-card"><van-empty image="network" description="统计加载失败"><button class="retry" @click="fetchData">重新加载</button></van-empty></div>
    <template v-else>
      <section class="summary-card" aria-label="收支总计">
        <div v-for="item in metrics" :key="item.value"><span>{{ item.label }}</span><strong :style="{ color: colors[item.value] }">{{ stats[item.value] < 0 ? '−' : '' }}<small>¥</small>{{ money(Math.abs(stats[item.value])) }}</strong></div>
      </section>
      <section class="stat-card">
        <div class="section-heading"><h2>{{ label(categoryTab) }}分类构成</h2><div class="segments" :style="{ '--active': colors[categoryTab] }"><button v-for="tab in (['expense', 'income'] as const)" :key="tab" :class="{ active: categoryTab === tab }" @click="categoryTab = tab">{{ label(tab) }}</button></div></div>
        <div v-if="categories.length" class="donut-wrap"><VChart class="donut-chart" :option="pieOption" autoresize /><div class="donut-center"><span>{{ label(categoryTab) }}</span><strong>¥{{ money(categoryTotal) }}</strong></div></div>
        <van-empty v-else :description="`这段时间还没有${label(categoryTab)}记录`" image-size="90" />
        <button v-for="(item, index) in visibleCategories" :key="item.name" class="category-row" @click="openDetail(item.name, item.flows)">
          <span class="category-icon">{{ icon(item.name, item.icon) }}</span>
          <span class="category-body"><span class="category-top"><span class="category-name">{{ item.name }}</span><span class="percent">{{ categoryTotal ? (item.amount / categoryTotal * 100).toFixed(2) : '0.00' }}%</span><strong>¥{{ money(item.amount) }}</strong><van-icon name="arrow" /></span><span class="category-bottom"><span class="progress-track"><span :style="{ width: `${categoryTotal ? item.amount / categoryTotal * 100 : 0}%`, background: palettes[categoryTab][Math.min(index, 6)] }"></span></span><span>{{ item.flows.length }}笔</span></span></span>
        </button>
        <button v-if="categories.length > 5" class="expand-button" @click="expandedCategories = !expandedCategories"><van-icon :name="expandedCategories ? 'arrow-up' : 'arrow-down'" />{{ expandedCategories ? '收起' : `展开全部 ${categories.length} 个分类` }}</button>
      </section>
      <section class="stat-card">
        <div class="section-heading"><h2>每日{{ label(metric) }}趋势</h2><div class="segments" :style="{ '--active': colors[metric] }"><button v-for="item in metrics" :key="item.value" :class="{ active: metric === item.value }" @click="metric = item.value">{{ item.label }}</button></div></div>
        <button v-if="selectedDay" class="trend-caption" @click="openDetail(selectedDay.date, selectedDay.flows)"><span>{{ selectedDay.date.slice(5).replace('-', '月') }}日</span>{{ label(metric) }} ¥{{ money(selectedDay[metric]) }}<template v-if="metric === 'balance'"> · 累计 ¥{{ money(selectedDay.cumulative) }}</template><van-icon name="arrow" /></button>
        <p v-else class="chart-hint">暂无收支记录，记一笔看看趋势吧</p>
        <VChart class="trend-chart" :option="trendOption" autoresize @click="selectChartDay" />
        <p class="chart-hint">{{ metric === 'balance' ? '柱形为每日结余，折线为本周期累计结余' : '点击柱形查看当日金额与账单' }}</p>
      </section>
      <section class="stat-card ranking-card">
        <div class="section-heading"><h2>单笔{{ label(rankTab) }}排行</h2><div class="segments" :style="{ '--active': colors[rankTab] }"><button v-for="tab in (['expense', 'income'] as const)" :key="tab" :class="{ active: rankTab === tab }" @click="rankTab = tab; expandedRanking = false">{{ label(tab) }}</button></div></div>
        <button v-for="(flow, index) in visibleRanking" :key="flow.id" class="ranking-row" @click="router.push(`/flow/edit/${flow.id}`)"><span class="rank" :class="{ top: index < 3 }">{{ index + 1 }}</span><span class="category-icon">{{ icon(flow.tname, flow.icon) }}</span><span class="ranking-text"><b>{{ flow.tname }}</b><span>{{ flow.note || flow.fdate.slice(0, 10) }}</span></span><strong>¥{{ money(cents(flow.money)) }}</strong><van-icon name="arrow" /></button>
        <van-empty v-if="!ranking.length" description="暂无排行记录" image-size="75" />
        <button v-if="ranking.length > 5" class="expand-button" @click="expandedRanking = !expandedRanking"><van-icon :name="expandedRanking ? 'arrow-up' : 'arrow-down'" />{{ expandedRanking ? '收起' : '展开全部' }}</button>
      </section>
      <section class="stat-card bill-card">
        <div class="section-heading"><h2>账单汇总</h2><div v-if="period === 'month'" class="segments"><button :class="{ active: !calendarView }" @click="calendarView = false">列表</button><button :class="{ active: calendarView }" @click="calendarView = true">日历</button></div><span v-else class="muted">共 {{ stats.days.length }} 天</span></div>
        <template v-if="calendarView && period === 'month'">
          <div class="calendar-grid"><span v-for="day in ['一','二','三','四','五','六','日']" :key="day" class="weekday">{{ day }}</span><template v-for="(day, i) in calendarDays" :key="i"><button v-if="day" class="calendar-day" :disabled="day.date > end" :class="{ positive: day.balance > 0, negative: day.balance < 0 }" :aria-label="`${day.date} 结余 ${money(day.balance)}`" @click="openDetail(day.date, day.flows)"><b>{{ Number(day.date.slice(-2)) }}</b><small v-if="day.income || day.expense">{{ money(day.balance) }}</small></button><span v-else></span></template></div>
          <p class="chart-hint"><span class="expense">蓝色：支出较多</span> · <span class="income">橙色：收入较多</span></p>
        </template>
        <div v-else class="table-scroll"><table><thead><tr><th>日期</th><th>支出</th><th>收入</th><th>结余</th></tr></thead><tbody><tr class="total-row"><th>总计</th><td class="expense">{{ money(stats.expense) }}</td><td class="income">{{ money(stats.income) }}</td><td class="balance">{{ money(stats.balance) }}</td></tr><tr><th>日均</th><td class="expense">{{ money(stats.expense / (stats.days.length || 1)) }}</td><td class="income">{{ money(stats.income / (stats.days.length || 1)) }}</td><td class="balance">{{ money(stats.balance / (stats.days.length || 1)) }}</td></tr><tr v-for="day in [...stats.days].reverse()" :key="day.date"><th><button class="day-link" @click="openDetail(day.date, day.flows)">{{ day.date.slice(5).replace('-', '.') }}</button></th><td class="expense">{{ money(day.expense) }}</td><td class="income">{{ money(day.income) }}</td><td class="balance">{{ money(day.balance) }}</td></tr></tbody></table></div>
      </section>
    </template>
    <van-calendar teleport="body" v-model:show="showRange" type="range" title="选择统计时间" :min-date="new Date(2021, 0, 1)" :max-date="new Date()" :default-date="draftRange.length ? draftRange : null" :allow-same-day="true" color="var(--theme-primary)" @confirm="confirmRange" />
    <van-popup teleport="body" v-model:show="showSettings" position="bottom" round closeable class="settings-popup"><h2>统计设置</h2><van-cell title="合并子分类"><template #right-icon><van-switch v-model="mergeSubtypes" size="21" aria-label="合并子分类" /></template></van-cell><van-cell title="包含停用统计的分类"><template #right-icon><van-switch v-model="includeDisabled" size="21" aria-label="包含停用统计的分类" @change="fetchData" /></template></van-cell></van-popup>
    <van-popup teleport="body" v-model:show="showDetail" position="bottom" round closeable class="detail-popup"><h2>{{ detailTitle }}</h2><p class="muted">共 {{ detailFlows.length }} 笔记录</p><div class="detail-list"><button v-for="flow in detailFlows" :key="flow.id" class="detail-row" @click="showDetail = false; router.push(`/flow/edit/${flow.id}`)"><span class="category-icon">{{ icon(flow.tname, flow.icon) }}</span><span class="ranking-text"><b>{{ flow.tname }}</b><span>{{ flow.fdate.slice(0,10) }} · {{ flow.note || flow.aname }}</span></span><strong :class="flow.handle === 0 ? 'income' : 'expense'">{{ flow.handle === 0 ? '+' : '−' }}¥{{ money(cents(flow.money)) }}</strong><van-icon name="arrow" /></button><van-empty v-if="!detailFlows.length" description="当天暂无记录" /></div></van-popup>
  </main>
</template>

<style scoped>
.analysis-page { --card: var(--color-bg-card); --ink: var(--color-text-primary); --subtle: var(--color-text-secondary); --track: var(--color-bg-container); --tint: var(--theme-primary-soft); min-height: 100vh; color: var(--ink); padding: 74px 16px 130px; font-variant-numeric: tabular-nums; }
button { font: inherit; border: 0; cursor: pointer; color: inherit; background: none; -webkit-tap-highlight-color: transparent; }
button:focus-visible { outline: 2px solid var(--theme-primary); outline-offset: 3px; }
button:disabled { opacity: .3; cursor: default; }
.page-header { display: flex; align-items: center; justify-content: space-between; margin: 0 4px 25px; }
.eyebrow { font-size: 10px; letter-spacing: 2px; font-weight: 700; color: var(--theme-primary-text); }
h1 { margin: 5px 0 0; font-size: 25px; letter-spacing: 1px; display: flex; align-items: center; gap: 8px; }
.title-dot { width: 7px; height: 7px; background: var(--theme-primary); border-radius: 50%; }
.header-button { display: grid; place-items: center; width: 40px; height: 40px; background: var(--card); border-radius: 14px; color: #637a9e; }
.header-actions { display: flex; gap: 8px; }
.settings-popup { box-sizing: border-box; padding: 24px 20px max(28px,env(safe-area-inset-bottom)); }
.settings-popup h2 { margin-bottom: 22px; }
.period-tabs { display: flex; padding: 5px; border-radius: 28px; background: var(--theme-primary-soft); }
.period-tabs button { flex: 1; padding: 10px 0; color: #7e889b; border-radius: 24px; }
.period-tabs button.active { background: var(--card); color: var(--ink); box-shadow: 0 2px 8px #7292d40a; }
.range-navigation { display: flex; justify-content: space-between; align-items: center; padding: 20px 0; gap: 3px; }
.range-navigation > button:not(.range-label) { padding: 8px 6px; color: #8996ac; }
.range-label { font-size: clamp(12px,3.7vw,17px); font-weight: 650; display: flex; align-items: center; justify-content: center; gap: 7px; }
.summary-card { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); background: var(--card); border-radius: 22px; padding: 26px 5px; margin-bottom: 24px; }
.summary-card > div { text-align: center; min-width: 0; }
.summary-card > div + div { border-left: 1px solid var(--track); }
.summary-card span { display: block; font-size: 13px; color: var(--subtle); margin-bottom: 9px; }
.summary-card strong { font-size: clamp(15px,4.7vw,23px); font-weight: 700; letter-spacing: -.5px; overflow-wrap: anywhere; }
.summary-card small { font-size: .7em; margin-right: 2px; }
.stat-card { border-radius: 22px; background: var(--card); padding: 20px 16px 12px; margin-bottom: 22px; overflow: hidden; }
.section-heading { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 10px; }
h2 { font-size: 17px; margin: 0; font-weight: 700; }
.segments { --active: var(--theme-primary); display: flex; flex-shrink: 0; border-radius: 25px; background: var(--track); padding: 3px; }
.segments button { padding: 5px 13px; color: var(--subtle); font-size: 13px; border-radius: 20px; transition: background .2s; }
.segments button.active { background: var(--active); color: white; }
.donut-wrap { position: relative; height: 285px; }
.donut-chart { height: 100%; }
.donut-center { position: absolute; top: 50%; left: 50%; transform: translate(-50%,-50%); pointer-events: none; text-align: center; max-width: 43%; }
.donut-center span { display: block; color: var(--subtle); font-size: 13px; margin-bottom: 5px; }
.donut-center strong { font-size: clamp(17px,5vw,24px); overflow-wrap: anywhere; }
.category-row { display: flex; width: 100%; align-items: center; gap: 12px; padding: 14px 0; text-align: left; }
.category-icon { flex-shrink: 0; width: 36px; height: 39px; display: grid; place-items: center; font-size: 26px; }
.category-body { flex: 1; min-width: 0; }
.category-top { display: flex; align-items: baseline; gap: 6px; }
.category-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 15px; font-weight: 600; }
.percent { color: var(--subtle); font-size: 11px; white-space: nowrap; }
.category-top strong { margin-left: auto; font-size: 15px; white-space: nowrap; }
.category-top .van-icon,.ranking-row > .van-icon,.detail-row > .van-icon { color: #abb3c1; font-size: 12px; }
.category-bottom { display: flex; align-items: center; gap: 16px; margin-top: 12px; font-size: 11px; color: var(--subtle); }
.progress-track { flex: 1; height: 5px; border-radius: 5px; background: var(--track); overflow: hidden; }
.progress-track > span { display: block; height: 100%; border-radius: inherit; }
.expand-button { width: 100%; padding: 17px 0 10px; color: #8b96a9; font-size: 12px; display: flex; align-items: center; justify-content: center; gap: 7px; }
.trend-caption { display: flex; align-items: center; gap: 6px; justify-content: center; max-width: 100%; width: max-content; margin: 20px auto 3px; padding: 7px 10px; border: 1px solid #dfe5ef; border-radius: 20px; font-size: 11px; flex-wrap: wrap; }
.trend-caption span { color: var(--subtle); }
.trend-chart { height: 235px; }
.chart-hint { color: var(--subtle); font-size: 10px; text-align: center; margin: 5px 0 9px; }
.ranking-row,.detail-row { display: flex; align-items: center; width: 100%; gap: 10px; padding: 16px 0; text-align: left; }
.ranking-row:nth-of-type(-n+3) { background: linear-gradient(90deg,var(--tint),transparent); }
.rank { color: var(--subtle); width: 14px; text-align: center; font-size: 14px; }
.rank.top { color: var(--theme-primary); }
.ranking-text { min-width: 0; flex: 1; display: grid; gap: 6px; }
.ranking-text b { font-size: 14px; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ranking-text > span { font-size: 12px; color: var(--subtle); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ranking-row strong,.detail-row strong { font-size: 14px; white-space: nowrap; }
.table-scroll { overflow-x: auto; margin-top: 20px; }
table { width: 100%; border-collapse: collapse; font-size: 13px; text-align: right; white-space: nowrap; }
th,td { padding: 15px 7px; font-weight: 500; }
thead { background: #edf2fe; }
thead th { font-size: 13px; font-weight: 600; }
th:first-child { text-align: left; }
tbody tr:nth-child(even) { background: var(--tint); }
.total-row td { font-weight: 700; }
.expense { color: #2e60ed; }.income { color: #ed8b25; }.balance { color: #27b486; }
.day-link { padding: 0; text-decoration: underline; text-decoration-color: #d9e2f5; text-underline-offset: 4px; }
.calendar-grid { display: grid; grid-template-columns: repeat(7,minmax(0,1fr)); gap: 4px; margin: 20px 0; }
.weekday { color: var(--subtle); text-align: center; font-size: 12px; padding-bottom: 8px; }
.calendar-day { min-height: 54px; padding: 7px 1px; border-radius: 10px; display: flex; flex-direction: column; align-items: center; gap: 5px; background: var(--track); }
.calendar-day small { font-size: 9px; max-width: 100%; overflow: hidden; }
.calendar-day.negative { background: #e9efff; color: #315aac; }.calendar-day.positive { background: #fff0df; color: #ac6a24; }
.muted { color: var(--subtle); font-size: 12px; }
.status-card { background: var(--card); border-radius: 22px; padding: 50px 10px; text-align: center; }
.retry { background: var(--theme-primary); padding: 10px 24px; border-radius: 20px; color: white; }
.detail-popup { --subtle: #9299a8; padding: 24px 20px max(24px,env(safe-area-inset-bottom)); max-height: 80vh; box-sizing: border-box; }
.detail-list { overflow-y: auto; max-height: 60vh; }
:global(html.dark .analysis-page) { --card: #1b2433; --ink: #e5e7eb; --subtle: #9aa7bd; --track: #263244; --tint: #202d43; background: linear-gradient(#17263d,#121a28 700px); }
:global(html.dark .analysis-page .period-tabs) { background: #253550; }
:global(html.dark .analysis-page thead) { background: #263650; }
:global(html.dark .analysis-page .calendar-day.negative) { background: #253c64; color: #b6ceff; }
:global(html.dark .analysis-page .calendar-day.positive) { background: #523c29; color: #ffd2a1; }
@media (min-width: 600px) { .analysis-page { padding-left: max(24px,calc((100% - 680px)/2)); padding-right: max(24px,calc((100% - 680px)/2)); }.stat-card { padding: 24px; }.donut-wrap { height: 330px; } }
@media (max-width: 360px) { .analysis-page { padding-left: 10px; padding-right: 10px; }.stat-card { padding-left: 12px; padding-right: 12px; } h2 { font-size: 15px; }.segments button { padding: 5px 10px; }.category-row { gap: 7px; }.category-top { gap: 4px; }.category-top strong { font-size: 13px; } }
</style>

