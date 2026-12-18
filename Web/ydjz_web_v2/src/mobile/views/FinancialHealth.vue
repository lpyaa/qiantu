<script setup lang="ts">
import {savedIn,months,usePlanning} from '@shared/stores/planning'
import {monthKey} from '@shared/utils/calendarMonth'
usePlanning()
const currentMonth=monthKey(new Date())
const savingPlan=computed(()=>months.value.find(m=>m.month===currentMonth))
import {saveHealth,settings,historyError,syncHistory} from '@shared/stores/accountHistory'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { closeToast, showLoadingToast, showToast } from 'vant'
import { budgetApi, type BudgetInsight } from '@shared/api/budget'

const configured = ref(false)
const remaining = computed(() => configured.value ? Number((Number(insight.value.budget) - Number(insight.value.spent)).toFixed(2)) : null)
const budgetText = computed(() => configured.value ? money(insight.value.budget) : '未设置')
const remainingText = computed(() => configured.value ? money(remaining.value) : '—')
const router = useRouter()
const loading = ref(false)
const failed = ref(false)
const insight = ref<BudgetInsight | null>(null)
interface ReportSnapshot { id: string; generatedAt: string; score: number; cycleStart: string; cycleEnd: string; spent: string | number; budget: string | number }
const reportHistory=computed(()=>settings.value.health)

const score = computed(() => {
  if (!insight.value) return 0
  let value = 80
  if (configured.value && remaining.value < 0) value -= 25
  value -= Math.min(20, (insight.value.anomalyCount || 0) * 5)
  const rate = Number(insight.value.monthOverMonthRate || 0)
  if (rate > 20) value -= 10
  if (rate < -10) value += 5
  return Math.max(0, Math.min(100, value))
})

const scoreLabel = computed(() => {
  if (score.value >= 80) return '状态良好'
  if (score.value >= 60) return '需要关注'
  return '建议调整'
})

const scoreColor = computed(() => {
  if (score.value >= 80) return '#16a34a'
  if (score.value >= 60) return '#d97706'
  return '#dc2626'
})

function money(value: string | number | undefined) {
  const amount = Number(value || 0)
  return `¥${amount.toFixed(2)}`
}

async function load() {
  loading.value = true
  failed.value = false
  showLoadingToast({ message: '正在生成财务健康分析…', forbidClick: true, duration: 0 })
  try {
    const [response, summary] = await Promise.all([budgetApi.getInsights(),budgetApi.getSummary()])
    if (summary.data.code !== 0 || !summary.data.data) throw Error('读取预算设置失败')
    configured.value = !!summary.data.data.configured
    if (response.data.code !== 0) throw new Error(response.data.msg || '分析失败')
    insight.value = response.data.data
    saveHistory(response.data.data)
    closeToast()
  } catch (error: any) {
    insight.value = null
    failed.value = true
    closeToast()
    showToast(error?.message || '财务健康分析暂时不可用')
  } finally {
    loading.value = false
  }
}

onMounted(() => { void syncHistory(); load() })

function saveHistory(data: BudgetInsight) {
  const item: ReportSnapshot = { id: `${data.cycleStart}-${data.cycleEnd}`, generatedAt: new Date().toISOString(), score: score.value, cycleStart: data.cycleStart, cycleEnd: data.cycleEnd, spent: data.spent, budget: data.budget }
  void saveHealth(item)
}

function exportReport() {
  if (!insight.value) return showToast('暂无可导出的报告')
  const payload = {
    title: '钱途 财务健康报告', generatedAt: new Date().toISOString(),
    score: score.value, scoreLabel: scoreLabel.value,
    cycle: `${insight.value.cycleStart} 至 ${insight.value.cycleEnd}`,
    budget: configured.value ? insight.value.budget : null, spent: insight.value.spent,
    remaining: remaining.value, dailyAverage: insight.value.dailyAverage,
    anomalyCount: insight.value.anomalyCount, categories: insight.value.categories,
    insights: insight.value.insights,
  }
  const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `financial-health-${insight.value.cycleEnd || 'report'}.json`
  link.click()
  URL.revokeObjectURL(url)
  showToast('报告已导出')
}

function printReport() {
  window.print()
}

function exportReportPng() {
  if (!insight.value) return showToast('暂无可导出的报告')
  const canvas = document.createElement('canvas')
  canvas.width = 1200; canvas.height = 760
  const ctx = canvas.getContext('2d')
  if (!ctx) return showToast('当前浏览器不支持 PNG 导出')
  ctx.fillStyle = '#f8fafc'; ctx.fillRect(0, 0, canvas.width, canvas.height)
  ctx.fillStyle = '#1e293b'; ctx.font = 'bold 34px Arial'; ctx.fillText('钱途 财务健康报告', 56, 70)
  ctx.font = '22px Arial'; ctx.fillStyle = '#64748b'; ctx.fillText(`${insight.value.cycleStart} 至 ${insight.value.cycleEnd}`, 58, 110)
  ctx.fillStyle = scoreColor.value; ctx.font = 'bold 96px Arial'; ctx.fillText(String(score.value), 70, 235)
  ctx.font = '24px Arial'; ctx.fillStyle = '#475569'; ctx.fillText(`健康分 · ${scoreLabel.value}`, 75, 275)
  const rows = [['预算', budgetText.value], ['已用', money(insight.value.spent)], ['预算剩余', remainingText.value], ['异常项', `${insight.value.anomalyCount || 0} 项`]]
  rows.forEach(([label, value], index) => { const x = 380 + (index % 2) * 350; const y = 175 + Math.floor(index / 2) * 120; ctx.fillStyle = '#ffffff'; ctx.fillRect(x, y, 300, 86); ctx.fillStyle = '#64748b'; ctx.font = '18px Arial'; ctx.fillText(label, x + 20, y + 30); ctx.fillStyle = '#0f172a'; ctx.font = 'bold 25px Arial'; ctx.fillText(value, x + 20, y + 65) })
  ctx.fillStyle = '#334155'; ctx.font = 'bold 22px Arial'; ctx.fillText('支出重点', 70, 390)
  ;(insight.value.categories || []).slice(0, 5).forEach((item, index) => { ctx.fillStyle = '#475569'; ctx.font = '20px Arial'; ctx.fillText(`${item.name}  ${money(item.amount)}  (${item.share}%)`, 80, 435 + index * 42) })
  const link = document.createElement('a'); link.href = canvas.toDataURL('image/png'); link.download = `financial-health-${insight.value.cycleEnd || 'report'}.png`; link.click(); showToast('PNG 报告已导出')
}
</script>

<template>
  <div class="health-page">
    <div class="report-toolbar">
      <button type="button" @click="printReport">打印 / PDF</button>
      <button type="button" @click="exportReport">导出 JSON</button>
      <button type="button" @click="exportReportPng">导出 PNG</button>
    </div>
    <van-nav-bar title="财务健康" left-arrow fixed placeholder @click-left="router.back()">
      <template #right><div class="nav-actions"><van-icon name="print" @click="printReport" /><van-icon name="down" @click="exportReport" /><van-icon name="photo-o" @click="exportReportPng" /></div></template>
    </van-nav-bar>

    <div v-if="loading" class="state-card">正在分析本周期收支…</div>
    <div v-else-if="failed" class="state-card">
      <van-empty image="network" description="分析失败，请稍后重试" />
      <van-button block type="primary" @click="load">重新分析</van-button>
    </div>
    <template v-else-if="insight">
      <p>本月已确认储蓄 {{ money(savedIn(currentMonth)/100) }} <span v-if="savingPlan"> / 目标 {{money(savingPlan.saving/100)}}</span></p>
      <section class="score-card">
        <div class="score-ring" :style="{ '--score-color': scoreColor, '--score': `${score * 3.6}deg` }">
          <div class="score-inner"><strong>{{ score }}</strong><span>健康分</span></div>
        </div>
        <div class="score-copy">
          <h2>{{ scoreLabel }}</h2>
          <p>{{ insight.cycleStart }} 至 {{ insight.cycleEnd }}</p>
          <p>本周期预算内支出 {{ money(insight.spent) }}，含待付预计支出 {{ money(insight.forecast) }}</p>
        </div>
      </section>

      <section class="metric-grid">
        <div><span>预算</span><strong>{{ budgetText }}</strong></div>
        <div><span>{{remaining<0?'已超预算':'预算剩余'}}</span><strong>{{ remaining<0 ? money(-remaining) : remainingText }}</strong></div>
        <div><span>日均支出</span><strong>{{ money(insight.dailyAverage) }}</strong></div>
        <div><span>异常项</span><strong>{{ insight.anomalyCount || 0 }} 项</strong></div>
      </section>

      <section class="panel-card" v-if="insight.categories?.length">
        <h3>支出重点</h3>
        <div v-for="item in insight.categories.slice(0, 5)" :key="item.name" class="category-row">
          <span>{{ item.name }}</span><strong>{{ money(item.amount) }}</strong><em>{{ item.share }}%</em>
        </div>
      </section>

      <section class="panel-card" v-if="insight.insights?.length">
        <h3>分析建议</h3>
        <div v-for="item in insight.insights" :key="`${item.type}-${item.title}`" class="insight-row">
          <strong>{{ item.title }}</strong><p>{{ item.detail }}</p><small>{{ item.evidence }}</small>
        </div>
      </section>

      <section class="panel-card" v-if="reportHistory.length">
        <h3>历史报告 · 账号同步</h3><p v-if="historyError">{{historyError}}</p>
        <div v-for="item in reportHistory" :key="item.id" class="history-row">
          <div><strong>{{ item.cycleStart }} 至 {{ item.cycleEnd }}</strong><small>生成于 {{ new Date(item.generatedAt).toLocaleString() }}</small></div>
          <span>健康分 {{ item.score }}</span>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.health-page { min-height: 100vh; padding: 16px; padding-bottom: 100px; background: var(--color-bg-page); }
.report-toolbar { display: flex; justify-content: flex-end; gap: 10px; margin: 4px 0 14px; }
.report-toolbar button { border: 1px solid var(--color-border); border-radius: 8px; padding: 8px 12px; background: var(--color-bg-card); color: var(--color-text-primary); cursor: pointer; font-size: 13px; }
.report-toolbar button:hover { border-color: var(--color-transfer); color: var(--color-transfer); }
.nav-actions { display: flex; gap: 16px; align-items: center; font-size: 19px; }
.state-card, .score-card, .metric-grid, .panel-card { margin-bottom: 14px; border-radius: 16px; background: var(--color-bg-card); }
.state-card { padding: 24px 16px; text-align: center; }
.score-card { display: flex; align-items: center; gap: 18px; padding: 22px 18px; }
.score-ring { width: 112px; height: 112px; flex: 0 0 112px; display: grid; place-items: center; border-radius: 50%; background: conic-gradient(var(--score-color) var(--score), var(--color-border-light) 0); }
.score-inner { width: 86px; height: 86px; display: flex; flex-direction: column; align-items: center; justify-content: center; border-radius: 50%; background: var(--color-bg-card); }
.score-inner strong { font-size: 30px; color: var(--score-color); line-height: 1; }.score-inner span { margin-top: 6px; font-size: 12px; color: var(--color-text-tertiary); }
.score-copy { min-width: 0; }.score-copy h2 { margin: 0 0 8px; font-size: 20px; color: var(--color-text-primary); }.score-copy p { margin: 5px 0; font-size: 13px; color: var(--color-text-secondary); line-height: 1.45; }
.metric-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 1px; overflow: hidden; background: var(--color-border-light); }.metric-grid div { padding: 15px; background: var(--color-bg-card); }.metric-grid span, .metric-grid strong { display: block; }.metric-grid span { font-size: 12px; color: var(--color-text-tertiary); }.metric-grid strong { margin-top: 6px; font-size: 17px; color: var(--color-text-primary); }
.panel-card { padding: 18px; }.panel-card h3 { margin: 0 0 12px; font-size: 16px; color: var(--color-text-primary); }.category-row { display: grid; grid-template-columns: 1fr auto auto; gap: 10px; align-items: center; padding: 11px 0; border-bottom: 1px solid var(--color-border-light); font-size: 14px; }.category-row:last-child { border-bottom: 0; }.category-row strong { color: var(--color-text-primary); }.category-row em { min-width: 42px; text-align: right; color: var(--color-text-tertiary); font-style: normal; font-size: 12px; }.insight-row { padding: 11px 0; border-bottom: 1px solid var(--color-border-light); }.insight-row:last-child { border-bottom: 0; }.insight-row strong { color: var(--color-text-primary); font-size: 14px; }.insight-row p { margin: 6px 0; color: var(--color-text-secondary); font-size: 13px; line-height: 1.5; }.insight-row small { color: var(--color-text-tertiary); font-size: 11px; }
.history-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 11px 0; border-bottom: 1px solid var(--color-border-light); }.history-row:last-child { border-bottom: 0; }.history-row strong, .history-row small { display: block; }.history-row strong { font-size: 13px; color: var(--color-text-primary); }.history-row small { margin-top: 4px; font-size: 11px; color: var(--color-text-tertiary); }.history-row > span { white-space: nowrap; color: var(--color-transfer); font-size: 13px; }
</style>

<style>
@media print {
  .health-page { padding: 0; background: #fff; }
  .van-nav-bar, .nav-actions, .report-toolbar { display: none !important; }
  .score-card, .metric-grid, .panel-card { break-inside: avoid; box-shadow: none; }
}
</style>
