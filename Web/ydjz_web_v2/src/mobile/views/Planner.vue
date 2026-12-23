<script setup lang="ts">
import DepositForm from '@shared/components/DepositForm.vue' 
import { accountStorageKey } from '@shared/utils/storage'
import { monthlyNeed } from '@shared/utils/investment'
import CycleForecast from '@shared/components/CycleForecast.vue'
import { cents } from '@shared/utils/coach'
import { computed, onMounted, onActivated, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { showToast } from 'vant'
import { flowApi, type Flow } from '@shared/api/flow'
import { budgetApi, type BudgetInsight, type BudgetSummary } from '@shared/api/budget'

type Goal = { id: string; name: string; target: number; current: number; deadline: string }
type Subscription = { id: string; name: string; amount: number; cycle: string; confirmed: boolean }
const router = useRouter(); const tab = ref<'subscriptions' | 'goals' | 'scenarios'>('subscriptions'); const loading = ref(false)
const flows = ref<Flow[]>([]); const insight = ref<BudgetInsight | null>(null)
import {goals, goalVersion, saveGoals, refreshPlanning, usePlanning, syncError, importable, importGoals, legacyGoals, ready, savingPlanning} from '@shared/stores/planning'
import { nanoid } from 'nanoid'
usePlanning()
const editVersion=ref(0)
const subscriptions = ref<Subscription[]>([])
const budget=ref<BudgetSummary>()
const goalName = ref(''); const goalTarget = ref<number | undefined>(); const goalCurrent = ref<number | undefined>(); const goalDeadline = ref('')

const money = (v: number | string | undefined) => `¥${Number(v || 0).toFixed(2)}`
const detected = computed(() => {
  const groups = new Map<string, { name: string; amount: number; count: number; months: Set<string> }>()
  for (const flow of flows.value.filter(item => item.handle === 1)) {
    const name = flow.tname?.trim() || flow.note?.trim() || '未分类支出'
    const amount = Number(flow.money || 0); const month = flow.fdate?.slice(0, 7) || ''
    const key = `${name}|${amount.toFixed(2)}`; const current = groups.get(key) || { name, amount, count: 0, months: new Set<string>() }; current.count++; if (month) current.months.add(month); groups.set(key, current)
  }
  return [...groups.values()].filter(item => item.months.size >= 2).map(item => ({ ...item, monthCount: item.months.size })).sort((a, b) => b.monthCount - a.monthCount || b.count - a.count).slice(0, 8)
})
async function load() {
  loading.value = true
  try {
    const now = new Date(); const months: string[] = []
    for (let i = 0; i < 6; i++) { const d = new Date(now.getFullYear(), now.getMonth() - i, 1); months.push(`${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`) }
    const [flowResults, forecast] = await Promise.allSettled([
      Promise.all(months.map(month => flowApi.getMonthList(3, 0, month))),
      Promise.all([budgetApi.getInsights(),budgetApi.getSummary({mode:'BUDGET'})])
    ])
    if(forecast.status==='fulfilled'){
      const [a,b]=forecast.value
      if(a.data.code===0&&b.data.code===0){insight.value=a.data.data;budget.value=b.data.data}
    }
    if(flowResults.status==='fulfilled')flows.value=flowResults.value.flatMap(response=>response.data.data?.flows||[])
    else showToast('订阅记录暂时无法加载')
  } catch { showToast('规划数据暂时无法加载') } finally { loading.value = false }
}
function loadLocal() {
  try {subscriptions.value=JSON.parse(localStorage.getItem(accountStorageKey('easyaccounts.subscriptions'))||'[]')}
  catch {subscriptions.value=[]}
}
async function adoptLocal(){
  if(!window.confirm('将本机旧目标合并到当前登录账号？同 ID 的目标保留服务端版本，原数据在本机备份。'))return
  try { await importGoals();showToast('目标已合并') } catch {showToast('合并失败，请检查后重试')}
}
function saveSubscriptions() { localStorage.setItem(accountStorageKey('easyaccounts.subscriptions'), JSON.stringify(subscriptions.value)) }
function createSchedule(item: { name: string; amount: number; monthCount?: number }) {
  const prefill = { name: item.name, amount: String(item.amount), note: `固定支出候选：${item.name}；最近 ${item.monthCount || 2} 个月重复出现` }
  if (window.location.pathname.startsWith('/m')) {
    router.push({ path: '/setting/scheduled-flow/add', query: { source: 'planner', ...prefill, start: '1' } })
  } else {
    sessionStorage.setItem('plannerScheduledPrefill', JSON.stringify(prefill))
    router.push('/setting?openScheduledCreate=1')
  }
}
const route = useRoute()
const draftHint = ref('')
const editingId = ref('')
const updatedAmount = ref('')
function receiveCoachPlan() {
  if (route.path !== '/planner') return
  const selected = route.query.tab
  if (selected !== 'goals' && selected !== 'subscriptions' && selected !== 'scenarios') return
  tab.value = selected
  if (selected !== 'goals') return
  const {coachMonthly,coachPurchase,coachDeadline,coachEmergency,coachName,...rest}=window.history.state || {}
  const value=coachMonthly || coachPurchase || coachEmergency
  if (!Number.isSafeInteger(value) || value<=0) return
  window.history.replaceState(rest,'')
  goalCurrent.value=0
  goalTarget.value=value/100
  goalName.value=coachName || (coachMonthly?'月度储蓄':coachEmergency?'应急金补足':'购物储蓄')
  const now=new Date()
  const end=new Date(now.getFullYear(),now.getMonth()+2,0)
  goalDeadline.value=coachMonthly ? [end.getFullYear(),String(end.getMonth()+1).padStart(2,'0'),end.getDate()].join('-') : coachPurchase && coachDeadline || ''
  draftHint.value=coachEmergency?'已带入应急金缺口，请核对金额并选择截止日期。':coachMonthly?'已带入一个月的储蓄额，默认截止下月底。核对后创建。':goalDeadline.value?'已带入商品总价和预计攒够日期，请核对后创建。':'已带入商品总价，请填写目标名称和截止日。'
}
watch(()=>route.fullPath,receiveCoachPlan,{flush:'post'})
async function addGoal() {
  const amount=cents(goalTarget.value), current=cents(goalCurrent.value)
  if (!goalName.value.trim() || !(amount>0) || !goalDeadline.value) return showToast('请填写目标名称、正数金额和截止日期')
  if (!(current>=0 && current<=amount)) return showToast('已存金额必须在 0 和目标金额之间')
  try {
    await saveGoals([...goals.value,{id:nanoid(),name:goalName.value.trim(),target:amount/100,current:current/100,deadline:goalDeadline.value}])
  } catch {return showToast('创建失败，请刷新核对')}
  goalName.value='';goalTarget.value=goalCurrent.value=undefined;goalDeadline.value=draftHint.value=''
  showToast('目标已创建')
}
async function updateProgress(goal:Goal) {
  const value=cents(updatedAmount.value)
  if (!updatedAmount.value.trim() || !(value>=0 && value<=cents(goal.target))) return showToast('请核对累计已存金额')
  if(editVersion.value!==goalVersion.value)return showToast('目标已变化，请取消编辑并重新核对')
  try {await saveGoals(goals.value.map(g=>g.id===goal.id?{...g,current:value/100}:g),editVersion.value)}
  catch {return showToast('保存失败，请刷新核对')}
  editingId.value=''
  showToast('已更新储蓄进度，未修改账户余额')
}
function monthlyRequired(goal: Goal) { return monthlyNeed(cents(goal.target),cents(goal.current),goal.deadline)/100 }
async function removeGoal(id:string){
  if (!window.confirm('确定删除此储蓄目标？其他设备也会同步删除。'))return
  try {await saveGoals(goals.value.filter(g=>g.id!==id))} catch {showToast('删除失败，请刷新核对')}
}
onMounted(() => { loadLocal(); receiveCoachPlan(); load() })
onActivated(() => { loadLocal(); receiveCoachPlan() })
</script>

<template>
  <div class="planner-page">
    <van-nav-bar title="财务规划中心" left-arrow fixed placeholder @click-left="router.back()" />
    <div class="tabs"><button :class="{active: tab === 'subscriptions'}" @click="tab = 'subscriptions'">订阅雷达</button><button :class="{active: tab === 'goals'}" @click="tab = 'goals'">目标资金桶</button><button :class="{active: tab === 'scenarios'}" @click="tab = 'scenarios'">预测模拟</button></div>
    <div v-if="loading" class="state">正在分析你的财务数据…</div>
    <template v-else>
      <section v-if="tab === 'subscriptions'" class="panel"><h2>固定支出候选</h2><p class="hint">分析最近 6 个月的支出；同一摘要和金额至少出现在 2 个不同月份，才会列为候选。点击候选后直接进入原有定时记账页面，已识别的信息会自动带入。</p><div v-if="!detected.length" class="empty">暂未发现明显的重复支出</div><div v-for="item in detected" :key="`${item.name}-${item.amount}`" class="row"><div><strong>{{ item.name }}</strong><small>{{ money(item.amount) }} · {{ item.monthCount }} 个月 / {{ item.count }} 笔</small></div><button class="schedule-btn" @click="createSchedule(item)">创建定时记账</button></div></section>
      <section v-else-if="tab === 'goals'" class="panel"><p v-if="syncError">{{syncError}}</p>
        <button @click="refreshPlanning">刷新账号目标</button>
        <div v-if="legacyGoals.length"><p>本机旧目标 {{legacyGoals.length}} 个，可合并 {{importable.length}} 个。{{legacyGoals.map(g=>g.name).join('、')}}</p><button :disabled="!ready || savingPlanning" @click="adoptLocal">合并本机旧目标</button></div>
        <DepositForm/><h2>创建财务目标</h2><p v-if="draftHint" class="hint">{{ draftHint }}</p><div class="form"><input v-model="goalName" placeholder="例如：旅行基金" /><input v-model.number="goalTarget" type="number" placeholder="目标金额" /><input v-model.number="goalCurrent" type="number" placeholder="已存金额（可填 0）" /><input v-model="goalDeadline" type="date" /><button :disabled="!ready || savingPlanning" @click="addGoal">创建目标</button></div><h2 v-if="goals.length">我的目标</h2><div v-for="goal in goals" :key="goal.id" class="goal"><div class="goal-head"><strong>{{ goal.name }}</strong><button @click="removeGoal(goal.id)">删除</button></div><div class="goal-meta"><span>{{ money(goal.current) }} / {{ money(goal.target) }}</span><span>截止 {{ goal.deadline }}</span></div><div class="progress"><i :style="{width: `${Math.min(100, goal.current / goal.target * 100)}%`}"></i></div><div class="goal-plan">还需 {{ money(Math.max(0, goal.target - goal.current)) }}，每月约存 {{ money(monthlyRequired(goal)) }}</div>
        <div class="form" v-if="editingId===goal.id">
          <label>校正累计已存（不计入本月，新增请用上方存入）<input inputmode="decimal" v-model="updatedAmount" /></label>
          <button @click="updateProgress(goal)">保存进度</button><button @click="editingId=''">取消</button>
        </div>
        <button v-else @click="editVersion=goalVersion;editingId=goal.id;updatedAmount=String(goal.current)">更新已存金额</button></div></section>
      <section v-else-if="insight&&budget" class="panel"><CycleForecast :insight="insight" :budget="budget"/></section>
      <p v-else>暂无预测数据。<button @click="load">重新加载</button></p>
    </template>
  </div>
</template>

<style scoped>
.planner-page{min-height:100vh;padding:16px;padding-bottom:100px;background:var(--color-bg-page)}.tabs{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin:4px 0 14px}.tabs button{padding:10px 4px;border:0;border-radius:10px;background:var(--color-bg-card);color:var(--color-text-secondary)}.tabs button.active{background:var(--color-transfer);color:#fff}.panel{padding:18px;border-radius:16px;background:var(--color-bg-card)}h2{margin:0 0 12px;font-size:17px;color:var(--color-text-primary)}.hint,.empty{font-size:13px;line-height:1.5;color:var(--color-text-tertiary)}.row{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:13px 0;border-bottom:1px solid var(--color-border-light)}.row strong,.row small{display:block}.row strong{font-size:14px;color:var(--color-text-primary)}.row small{margin-top:4px;font-size:12px;color:var(--color-text-tertiary)}.row-actions{display:flex;gap:6px;align-items:center}.row button,.form button{border:0;border-radius:8px;padding:8px 10px;background:var(--color-transfer);color:#fff;font-size:12px}.row .schedule-btn{background:var(--color-income)}.confirmed{color:var(--color-income);font-size:12px}.form{display:grid;gap:10px;margin-bottom:20px}.form input{padding:11px;border:1px solid var(--color-border);border-radius:8px;background:var(--color-bg-page);color:var(--color-text-primary)}.goal{padding:14px 0;border-bottom:1px solid var(--color-border-light)}.goal-head,.goal-meta{display:flex;justify-content:space-between;gap:10px}.goal-head strong{color:var(--color-text-primary)}.goal-head button{border:0;background:transparent;color:var(--color-expense);font-size:12px}.goal-meta{margin:8px 0;color:var(--color-text-tertiary);font-size:12px}.progress{height:8px;border-radius:5px;background:var(--color-border-light);overflow:hidden}.progress i{display:block;height:100%;background:var(--color-income)}.goal-plan{margin-top:8px;color:var(--color-transfer);font-size:12px}.explain{margin-bottom:16px;padding:14px;border-radius:10px;background:var(--color-transfer-bg);color:var(--color-text-secondary);font-size:13px;line-height:1.5}.explain strong{color:var(--color-text-primary)}.explain p{margin:6px 0}.formula{margin-top:10px;padding:8px;border-radius:8px;background:var(--color-bg-card);color:var(--color-transfer);font-size:12px}.example{margin-top:8px;color:var(--color-text-tertiary);font-size:12px}.forecast{padding:18px;border-radius:12px;background:var(--color-bg-page);margin-bottom:20px}.forecast span,.forecast strong,.forecast small{display:block}.forecast span{color:var(--color-text-tertiary);font-size:13px}.forecast strong{margin:6px 0;font-size:30px;color:var(--color-transfer)}.forecast small{color:var(--color-text-tertiary)}.scenario-result{padding:14px;border-radius:10px;background:var(--color-transfer-bg);color:var(--color-text-secondary)}.scenario-result strong{color:var(--color-transfer)}.state{text-align:center;padding:50px 0;color:var(--color-text-tertiary)}
</style>



