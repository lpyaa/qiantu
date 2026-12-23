<script setup lang="ts">
import ReviewReport from '@shared/components/ReviewReport.vue'
import PulseLink from '@shared/components/PulseLink.vue'
import { computed, ref, watch, onDeactivated, onBeforeUnmount } from 'vue'
import { isEmergencyGoal, monthlyNeed, type SavingsGoal } from '@shared/utils/investment'
import CycleForecast from './CycleForecast.vue'
import InvestmentAssistant from './finance/InvestmentAssistant.vue'
import GoalImpact from './GoalImpact.vue'
import PurchaseComparison from './PurchaseComparison.vue'
import { comparePurchases, purchaseDefaults, type PurchaseMode } from '../utils/purchases'
import { dateKey } from '../utils/audit'
import MonthlyTracking from './MonthlyTracking.vue'
import PurchaseEntry from './PurchaseEntry.vue'
import type {MonthlyRecord} from '@shared/stores/planning'
import MonthlyAdvice from './MonthlyAdvice.vue'
import CategoryPlan from './CategoryPlan.vue'
import CoachActions from './CoachActions.vue'
import CoachText from './CoachText.vue'
import { Sparkles, Wallet, ChartNoAxesCombined, ShoppingBag, PiggyBank, Compass, ChevronDown, CalendarDays } from 'lucide-vue-next'
import { budgetApi, type BudgetInsight, type BudgetSummary } from '@shared/api/budget'
import { askCoach } from '@shared/api/financeReaderAI'
import { goals as accountGoals, months as savedMonths, usePlanning, refreshPlanning, syncError, legacyGoals } from '@shared/stores/planning'
import { availableAccounts } from '@shared/utils/availableAccounts'
import { homeApi } from '@shared/api/home'
import { flowApi } from '@shared/api/flow'
import { monthKey } from '@shared/utils/calendarMonth'
import { cents, spendingPosition, simulate, diagnose, planHabits, monthlyPlan, suggestedStep } from '@shared/utils/coach'

import type {Shortcut} from '@shared/services/chat/ledgerAdvice'
const props = defineProps<{budget?: BudgetSummary;shortcut?:Shortcut}>()
const emit=defineEmits<{consumed:[]}>()
const tab = defineModel<number>({ required: true })
const figuresOpen=ref(false)
watch(tab,()=>{figuresOpen.value=false})
const headings=[
  {icon:ChartNoAxesCombined,title:'这个月，钱花在哪了？'},
  {icon:PiggyBank,title:'下个月，想存下多少？'},
  {icon:ShoppingBag,title:'这笔消费，怎么付合适？'},
  {icon:Compass,title:'先留好生活费，再看闲钱'}
]
function percent(value:number,total:number){
  return total>0 ? Math.max(0,Math.min(100,value/total*100))+'%' : '0%'
}
const trialCap=ref<number>()
const draftBudget = ref('')
const chosenBudget = computed(() => draftBudget.value.trim() ? cents(draftBudget.value)
  : props.budget?.configured ? cents(props.budget.budget) : null)
const current = ref<ReturnType<typeof diagnose>['rows'][number]>()
const currentError = ref(false)
const budgetLeft = computed(() => cents(props.budget?.budget) - cents(props.budget?.spent))
const liquid = ref<number|null>(null)
watch(() => props.budget, async (b, _, cleanup) => {
  let stale = false
  cleanup(() => { stale = true })
  current.value = undefined
  currentError.value = false
  if (!b) return
  const now = new Date()
  const month = monthKey(now)
  const today = month + '-' + String(now.getDate()).padStart(2, '0')
  try {
    const {data} = await flowApi.getMonthList(3, 0, month)
    if (data.code !== 0 || !Array.isArray(data.data?.flows)) throw Error()
    const flows = data.data.flows.filter(f => f.fdate?.slice(0,10) <= today)
    if (!stale) current.value = diagnose([{month,flows}]).rows[0]
  } catch { if (!stale) currentError.value = true }
}, {immediate:true})
const buy = ref(''), save = ref(''), limit = ref('')
const mode = ref<PurchaseMode>('full')
const settings = ref(purchaseDefaults())
function resetPurchase() {
  buy.value = save.value = ''
  mode.value = 'full'
  settings.value = purchaseDefaults()
}
const validPurchase = computed(() => [cents(buy.value), cents(save.value)].every(v => Number.isSafeInteger(v) && v>=0))
const choices = computed(() => props.budget && validPurchase.value
  ? comparePurchases(cents(buy.value),settings.value,dateKey(new Date()),props.budget.cycleEnd) : [])
const selected = computed(() => choices.value.find(o=>o.mode===mode.value))
const purchase = computed(() => tab.value===2 ? selected.value?.plan : null)
const goalLink = computed(() => ({ path:'/planner',query:{tab:'goals'},state:{
  coachPurchase:cents(buy.value),coachDeadline:mode.value==='save'?purchase.value?.payments[0].date:undefined
}}))
const position = computed(() => {
  const b = props.budget, row = current.value
  if (!b || !row) return null
  return spendingPosition(row.income,row.expense,b.configured ? cents(b.budget) : null,cents(b.spent),
    purchase.value?.monthCost ?? 0, purchase.value ? cents(save.value)+purchase.value.monthReserve : 0,
    purchase.value?.cycleCost ?? 0)
})
const question = ref(''), answer = ref(''), error = ref(''), busy = ref(false)
const insight = ref<BudgetInsight>()
const savedGoals = ref(0)
const emergencyGoals=ref<SavingsGoal[]>([])
function loadGoals(){
  try {
    const items=accountGoals.value
    emergencyGoals.value=items.filter(isEmergencyGoal)
    savedGoals.value=items.filter(g=>!isEmergencyGoal(g)).reduce((sum,g)=>sum+Math.max(0,cents(g.current)||0),0)
    goals.value=items.map(g=>({name:g.name,amount:monthlyNeed(cents(g.target),cents(g.current),g.deadline)})).filter(g=>g.amount>0)
  } catch { goals.value=[]; savedGoals.value=0; emergencyGoals.value=[] }
}
const goals = ref<{name:string; amount:number}[]>([])
const money = (n:number) => (n < 0 ? '−¥' : '¥') + (Math.abs(n)/100).toFixed(2)
let request: AbortController | undefined
function reset() {
  request?.abort()
  request = undefined
  busy.value = false
  answer.value = error.value = ''
}
onBeforeUnmount(reset)
onDeactivated(reset)
watch(() => props.budget, async (b, old, cleanup) => {
  insight.value = undefined
  if (!b) return
  if (old && (b.cycleStart !== old.cycleStart || b.cycleEnd !== old.cycleEnd)) {
    endTrial()
    draftBudget.value = ''
    resetPurchase()
    limit.value = ''
  }
  loadGoals()
  if (b.mode !== 'BUDGET') return
  let stale = false
  cleanup(() => { stale = true })
  try {
    const {data} = await budgetApi.getInsights()
    const item = data.data
    if (!stale && data.code === 0 && item.cycleStart === b.cycleStart && item.cycleEnd === b.cycleEnd
      && cents(item.spent) === cents(b.spent)) insight.value = item
  } catch { /* 预测不可用时仍可试算 */ }
}, {immediate:true})

function endTrial(){
  trialCap.value=undefined
}
const cap = computed(() => trialCap.value ?? cents(props.budget?.configured ? props.budget.budget : limit.value))
const result = computed(() => {
  const b = props.budget
  if (!b || (trialCap.value==null && !b.configured && !(cap.value > 0))) return null
  return simulate(cap.value,cents(b.spent),cents(b.planned),b.remainingDays,purchase.value?.cycleCost ?? 0)
})
const outlook = computed(() => {
  const b = props.budget
  if (!b || !result.value || !insight.value || cents(b.spent) <= 0) return null
  return cap.value - cents(insight.value.forecast) - (purchase.value?.cycleCost ?? 0)
})
usePlanning()
watch(accountGoals,loadGoals,{immediate:true})
watch(tab,()=>refreshPlanning())
watch([tab, () => props.budget],async ([active],_,cleanup) => {
  let stale = false
  cleanup(() => { stale = true })
  liquid.value = null
  if (active !== 2) return
  try {
    const {data} = await homeApi.getHomeInfoByYear(new Date().getFullYear())
    if (stale || data.code !== 0 || !Array.isArray(data.data?.accounts)) return
    const selected = availableAccounts(data.data.accounts).filter(a => a.used)
    if (selected.length) liquid.value = selected.reduce((sum,a) => sum + a.amount,0)
  } catch { /* 余额不可用时仍可独立比较收支和预算 */ }
}, {immediate:true})
const history = ref<ReturnType<typeof diagnose>>()
const historyError = ref(false), retry = ref(0)
const income = ref(''), floor = ref(''), target = ref('')
const yuan = (value:number) => (value/100).toFixed(2)
watch([() => props.budget, retry],async ([b],_,cleanup) => {
  if (!b) return
  let stale = false
  cleanup(() => { stale = true })
  historyError.value = false
  history.value = undefined
  const now = new Date()
  try {
    const records = await Promise.all([3,2,1].map(async offset => {
      const month = monthKey(new Date(now.getFullYear(),now.getMonth()-offset,1))
      const {data} = await flowApi.getMonthList(3,0,month)
      if (data.code !== 0 || !Array.isArray(data.data?.flows)) throw new Error()
      return {month,flows:data.data.flows}
    }))
    if (!stale) history.value = diagnose(records)
  } catch { if (!stale) historyError.value = true }
}, { immediate: true })
const pay = computed(() => income.value.trim() ? cents(income.value) : history.value?.income || 0)
const nextMonth = computed(() => {
  const now = new Date()
  const end = new Date(now.getFullYear(),now.getMonth()+2,0)
  return {label:monthKey(end), days:end.getDate()}
})
const plan = computed(() => monthlyPlan(pay.value,cents(target.value),cents(floor.value),
  history.value?.expense ?? null,chosenBudget.value,nextMonth.value.days))
const preview=computed(()=>{
  const b=props.budget
  if (!b || !(chosenBudget.value>0)) return null
  return simulate(chosenBudget.value,cents(b.spent),cents(b.planned),b.remainingDays,0)
})
const goalImpact=ref<InstanceType<typeof GoalImpact>>()
const goalOptions = computed(() => choices.value.flatMap(o=>o.plan && o.mode!=='save'
  ? [{label:o.mode==='monthly'?'分期首期':o.label,cost:o.plan.todayCost,active:o.mode===mode.value}] : []))
const receipt = ref('')
const categories=ref<InstanceType<typeof CategoryPlan>>()
const trackingDraft=computed<MonthlyRecord|undefined>(()=>{
  if(tab.value!==1 || !plan.value)return
  return {month:nextMonth.value.label,version:0,income:pay.value,floor:cents(floor.value),
    saving:cents(target.value),budget:chosenBudget.value,confirmed:0,
    categories:categories.value?.allocations||{},advice:planningAI.value?.actions||''}
})
function restorePlan(p:MonthlyRecord){
  reviewContext.value='' 
  income.value=yuan(p.income);floor.value=yuan(p.floor);target.value=yuan(p.saving)
  draftBudget.value=p.budget==null?'':yuan(p.budget)
  panel.value?.scrollIntoView({block:'start'})
}
const planningAI = ref<InstanceType<typeof MonthlyAdvice>>()
const budgetDetails = ref<HTMLDetailsElement>()
const habits = computed(()=>planHabits(history.value?.rows || [],current.value))
const lowMonth = computed(()=>history.value?.rows.find(r=>r.income===history.value.stressIncome)?.month)
function afterSave(message:string) {
  receipt.value=message
  resetPurchase()
  reset()
}
const sameLimit = computed(()=>props.budget?.configured && chosenBudget.value===cents(props.budget.budget))
const reviewContext=ref('')
function fromReview(base:{income:number;budget?:number;saving?:number;floor?:number;advice?:string;month:string}){
  tab.value=1
  income.value=base.income>0?yuan(base.income):''
  draftBudget.value=base.budget!=null?yuan(base.budget):''
  floor.value=base.floor!=null?yuan(base.floor):''
  target.value=base.saving!=null?yuan(base.saving):''
  reviewContext.value=base.advice?base.month+' 复盘建议：'+base.advice.slice(-480):''
  receipt.value='已带入复盘参考值，请核对收入、生活预算与储蓄目标后生成下月规划。'
}
function reviewPlan() {
  tab.value=1
  if (!target.value && history.value?.months) target.value=yuan(Math.max(0,history.value.income-history.value.expense))
}
const prompts = [
  ['结余变化是收入、消费次数还是单笔金额造成的？','哪些月份入不敷出？','怎样判断是偶发支出还是习惯变化？'],
  [],
  ['一次付清、分期和先攒再买，哪种更适合我？','分期比一次付清多花多少？','本月能攒够吗？','这次付款会让储蓄目标推迟多久？']
]
watch(tab,t=>{ if(t!==2)endTrial(); question.value = ''; reset() })
function applyPlan() {
  if (!preview.value) return
  trialCap.value=chosenBudget.value
  resetPurchase()
  tab.value = 2
}
const budgetAction = ref<InstanceType<typeof CoachActions>>()
const purchaseAction = ref<InstanceType<typeof CoachActions>>()
const steps = computed(()=>{
  if (tab.value===0) return ['制定月度计划','查看上月明细']
  if (tab.value===1) {
    const list=['调整月度计划']
    if (chosenBudget.value>0 && !sameLimit.value && props.budget.mode==='BUDGET') list.push('预览总预算')
    if (preview.value) list.push('试算本期消费')
    return list
  }
  const list=['调整消费金额']
  if (purchase.value) {
    list.push('建立攒钱目标')
    if (mode.value!=='save' && result.value && result.value.after>=0) list.push('预览待付计划')
  }
  return list
})
const recommended = computed(()=>!busy.value && !error.value && suggestedStep(answer.value,steps.value))
const panel = ref<HTMLElement>()
function jumpTo(selector:string){
  const el=panel.value?.querySelector<HTMLElement>(selector)
  if(!el)return
  if(el instanceof HTMLDetailsElement)el.open=true
  el.tabIndex=-1
  el.focus({preventScroll:true})
  el.scrollIntoView({block:'start'})
}
watch(()=>props.shortcut,item=>{
  if(!item)return
  if(item.reviewDraft)fromReview(item.reviewDraft)
  if(item.kind==='budget'&&item.amount>0)draftBudget.value=yuan(item.amount)
  if(item.kind==='savings'&&item.amount>0)target.value=yuan(item.amount)
  if(item.kind==='purchase'){endTrial();resetPurchase();buy.value=item.amount>0?yuan(item.amount):''}
  if(item.amount>0)receipt.value='已带入 '+money(item.amount)+'，请核对后再确认。'
  emit('consumed')
},{immediate:true})
function takeStep(step:string) {
  if (!steps.value.includes(step)) return
  if (step==='制定月度计划') reviewPlan()
  if (step==='试算本期消费') applyPlan()
  if (step==='预览总预算') {
    if (budgetDetails.value) budgetDetails.value.open=true
    return budgetAction.value?.preview()
  }
  if (step==='预览待付计划') return purchaseAction.value?.preview()
  panel.value?.scrollIntoView({block:'start'})
  if (step.startsWith('调整')) panel.value?.querySelector<HTMLInputElement>('.fields input')?.focus()
}
const currentPlan=computed(()=>savedMonths.value.find(m=>m.month===monthKey(new Date())))
const summary = computed(() => {
  const b = props.budget, r = result.value, d = history.value, m = plan.value
  if (!b || tab.value===3) return ''
  const past = d?.months ? {
    有记录月数:d.months,月均收入:money(d.income),月均支出:money(d.expense),
    各月收入与支出:d.rows.map(row=>row.count ? [row.month,money(row.income),money(row.expense)] : [row.month,'无记录']),
    连续三月有支出的分类月均:d.frequent.map(f=>[f.name.slice(0,40),money(f.average)]),
    上月较前月变化:d.comparison && {收入:money(d.comparison.income),支出:money(d.comparison.expense),结余:money(d.comparison.balance)},
    主要分类变化:d.changes.slice(0,4).map(c=>({分类:c.name.slice(0,40),支出变化:money(c.delta),前月笔数:c.before.length,上月笔数:c.after.length,
      次数影响:c.frequency==null?null:money(c.frequency),单笔金额影响:c.price==null?null:money(c.price),上月最大单笔:money(c.largest)})),
    最近两月支出增加最多的分类:d.increase && [d.increase.name.slice(0,40),money(d.increase.delta)]
  } : '没有可用历史'
  const actual = position.value && {
    本月收入:money(current.value.income),本月实际支出:money(current.value.expense),本月实际结余:money(position.value.balance),
    预算周期:[b.cycleStart,b.cycleEnd],已设预算:b.configured?money(cents(b.budget)):null,
    预算内支出:money(cents(b.spent)),预算剩余:b.configured?money(position.value.budgetLeft):null
  }
  if (tab.value === 0) return d?.months || current.value?.count ? JSON.stringify({任务:'诊断，各月按收入、支出排序。仅有记录月计入均值，缺流水不代表没有收支。',本月与预算:actual,历史:past}) : ''
  if (tab.value === 1) {
    if (!m || (!d && !historyError.value) || (!current.value && !currentError.value)) return ''
    const input = {
      账号储蓄目标月需:goals.value.slice(0,6).map(g=>[g.name.slice(0,32),money(g.amount)]),
      任务:'个性化月度规划',规划月份:nextMonth.value.label,天数:nextMonth.value.days,
      本月与预算:reviewContext.value?{...actual,复盘摘要:reviewContext.value}:actual || '本月数据读取失败',本月记录数:current.value?.count,
      目标判断:!target.value.trim()?'目标未填写':!floor.value.trim()?'必要开销未填，待确认':m.savingsGap||m.budgetGap?'存在缺口，先调整':'按测算可达成',
      近期收支:d?.rows.map(row=>row.count?[row.month,'收入'+money(row.income),'支出'+money(row.expense)]:[row.month,'无记录']),
      历史:historyError.value?'历史读取失败':past,消费习惯:habits.value,
      独立生活预算:chosenBudget.value!=null?money(chosenBudget.value):null,
      预计收入:money(pay.value),收入来源:income.value.trim()?'用户填写':'有记录月份均值',
      必要支出:floor.value.trim()?money(cents(floor.value)):null,储蓄目标:target.value.trim()?money(cents(target.value)):null,
      储蓄缺口:money(m.savingsGap),必要开销超预算:money(m.budgetGap),最多可存:money(m.maxSaving),
      建议总支出:money(m.spending),预计结余:money(m.balance),每月弹性额度:money(m.flexible),
      每周弹性额度:money(m.weekly),完整周数:m.weeks,尾段天数:m.lastDays,尾段额度:money(m.lastAmount),
      比历史月均需少花:m.reduction==null?'未知':money(m.reduction)
    }
    return JSON.stringify(input)
  }
  const p = purchase.value
  if (!p || (!r && !actual)) return ''
  return JSON.stringify({
    选择:selected.value.label,商品总价:money(cents(buy.value)),含费合计:money(p.total),
    说明:'首期今天支付。分期按月付款，后续仍需支付。先攒再买在攒够当日付清，攒钱不扣预算。日均使用成本不代表每日付款。',
    储蓄目标影响:goalImpact.value?.facts,
    今日付款后可用账户合计:liquid.value==null?null:money(liquid.value-p.todayCost),
    本月与预算:actual,本月付款后结余:actual?money(position.value.afterPurchase):null,
    扣除本月攒钱和额外储蓄后余量:actual?money(position.value.afterSaving):null,
    历史月均结余:d?.months ? money(d.income-d.expense) : null,
    预计使用天数:p.dailyUse==null?null:Number(settings.value.useDays),
    方案对比:choices.value.flatMap(({label,mode,plan:q})=>q ? [{
      方式:label,总付款:money(q.total),手续费:money(q.total-cents(buy.value)),付款次数:q.payments.length,
      今日付款:money(q.todayCost),本月付款:money(q.monthCost),本期付款:money(q.cycleCost),
      最后付款日:q.payments[q.payments.length-1].date,本月另留攒钱款:money(q.monthReserve),
      攒钱天数:mode==='save'?Number(settings.value.savingDays):undefined,
      日均使用成本:q.dailyUse==null?null:money(q.dailyUse),
      预留待付后预算余量:r?money(r.before-q.cycleCost):null,
      按原消费速度预计期末余量:outlook.value===null?'未知':money(outlook.value+p.cycleCost-q.cycleCost)
    }] : []),
    周期:[b.cycleStart,b.cycleEnd],含今天剩余天数:b.remainingDays,
    试算预算:r?money(cap.value):null,临时上限:trialCap.value!=null||!b.configured,已花:money(cents(b.spent)),待付计划:money(cents(b.planned)),
    本期新增付款:money(p.cycleCost),额外储蓄:money(cents(save.value)),
    试算前日均上限:r?money(r.dailyBefore):null,试算后日均上限:r?money(r.dailyAfter):null,预留待付后预算余量:r?money(r.after):null,
    按当前速度预计期末预算余量:outlook.value === null ? '未知' : money(outlook.value),
    主要支出:insight.value?.categories?.slice(0,4).map(c => [c.name.slice(0,40),money(cents(c.amount))])
  })
})
watch([summary,question],reset,{flush:'sync'})
async function ask() {
  if (!summary.value || busy.value) return
  reset()
  const current = request = new AbortController()
  busy.value = true
  try {
    const prompt = question.value.trim() || prompts[tab.value][0]
    const guide = '预算仅衡量限额，储蓄不扣预算，待付不算已花。实际结余等于收入减实际支出，不等于预算剩余或账户余额。未设预算不判断超支。请依据数据区分原因与推测，指出一处限制。最后单独一行写“建议下一步：操作名”，操作名只能从以下选一个，不要添加其他文字：'+steps.value.join('、')
    await askCoach(summary.value,prompt+'\n'+guide,
      current.signal, part => { if (current === request) answer.value += part })
  } catch {
    if (current === request) error.value = 'AI 解读未完成，请检查 AI 服务后重试。上方试算仍可使用。'
  } finally { if (current === request) busy.value = false }
}
const historyPeak=computed(()=>Math.max(1,...(history.value?.rows||[]).flatMap(r=>[r.income,r.expense])))
const portions=computed(()=>plan.value?[
  {label:'必要开销',amount:cents(floor.value),color:'#6279dd'},
  {label:'弹性消费',amount:plan.value.flexible,color:'#edaa43'},
  {label:'目标储蓄',amount:cents(target.value),color:'#26aa90'},
  {label:'机动余额',amount:plan.value.buffer,color:'#a48cdc'}
].filter(item=>item.amount>0):[])
</script>

<template>
  <section v-if="budget" class="coach" :class="'mode-'+tab">
    <div class="intro">
      <div class="topic"><component :is="headings[tab].icon" :size="22"/>{{headings[tab].title}}</div>
      <button v-if="tab!==0" class="brief" :aria-expanded="figuresOpen" @click="figuresOpen=!figuresOpen">
        <span v-if="position">本月结余 <b :class="{risk:position.balance<0}">{{money(position.balance)}}</b></span>
        <span v-if="budget.configured">{{budgetLeft<0?'已超预算':'预算剩余'}} <b :class="{risk:budgetLeft<0}">{{money(Math.abs(budgetLeft))}}</b></span>
        <span v-else>未设预算</span>
        <span>{{figuresOpen?'收起':'明细'}} <ChevronDown :size="15"/></span>
      </button>
    </div>
    <p v-if="syncError" class="risk">{{syncError}} <button class="soft" @click="refreshPlanning">重试同步</button></p>
    <p v-if="legacyGoals.length"><router-link to="/planner?tab=goals">发现本机旧目标，核对并合并至账号 ↗</router-link></p>
    <div v-show="tab===0||figuresOpen" class="overview">
    <section class="tile income-tile">
    <header>
      <strong><Sparkles :size="18"/> 本月实际收支</strong>
      <span>自然月 · 截至今天</span>
    </header>
    <div v-if="position" class="results">
      <span>已入账收入<b>{{money(current.income)}}</b></span>
      <span>实际支出<b>{{money(current.expense)}}</b></span>
      <span>实际结余<b :class="{risk:position.balance<0}">{{money(position.balance)}}</b></span>
    </div>
    <p v-if="currentError">本月流水读取失败，暂不计算结余。</p>
    <p v-else-if="!current">正在核对本月收支…</p>
    <p v-else-if="!current.count">本月暂无可统计的收支。</p>
    <p v-else-if="!current.income">本月暂无已入账收入，结余仅反映已记流水。</p>
    <div v-if="position && current.income>0" class="gauge">
      <div class="track"><i :style="{width:percent(current.expense,current.income)}"></i></div>
      支出占收入 {{(current.expense/current.income*100).toFixed(1)}}%
    </div>
    </section>
    <section class="tile">
    <div class="lead">
      <strong><Wallet :size="18"/> 生活预算</strong><span>{{ budget.cycleStart }} 至 {{ budget.cycleEnd }}</span>
    </div>
    <div v-if="budget.configured" class="results">
      <span>自定预算<b>{{money(cents(budget.budget))}}</b></span>
      <span>预算内支出<b>{{money(cents(budget.spent))}}</b></span>
      <span>{{budgetLeft<0?'已超预算':'预算剩余'}}<b :class="{risk:budgetLeft<0}">{{money(Math.abs(budgetLeft))}}</b></span>
    </div>
    <p v-else>未设置生活预算，仍可分析收支、规划储蓄和试算消费。</p>
    <div v-if="budget.configured" class="gauge">
      <div class="track"><i :class="{over:budgetLeft<0}" :style="{width:percent(cents(budget.spent),cents(budget.budget))}"></i></div>
      <span v-if="cents(budget.budget)>0">已用 {{(cents(budget.spent)/cents(budget.budget)*100).toFixed(1)}}%</span>
      <span>待付 {{money(cents(budget.planned))}} 未计入支出</span>
    </div>
    <p v-if="budget.configured && insight && cents(budget.spent)>0">按当前消费速度，含待付预计期末预算内支出 {{ money(cents(insight.forecast)) }}，{{cents(insight.forecast)>cents(budget.budget)?'预计超预算':'预计剩余'}} {{money(Math.abs(cents(budget.budget)-cents(insight.forecast)))}}。</p>
    </section>
    </div>
    <div class="panel" ref="panel">
      <div class="reply" role="status" v-if="receipt">{{ receipt }} <button class="soft" @click="receipt=''">知道了</button></div>
      <p v-if="historyError && tab!==2">历史数据加载失败。<button class="soft" @click="retry++">重新加载</button></p>
      <p v-else-if="!history && tab!==2">正在分析最近三个完整自然月…</p>
      <InvestmentAssistant v-show="tab===3" :active="tab===3" :budget="budget"
        :records="history?.rows" :actual-spent="current?.expense" :pay="pay" :custom-pay="!!income.trim()" :living="history?.expense||0" :floor="cents(floor)"
        :saving="cents(target)" :saved-goals="savedGoals" :emergency-goals="emergencyGoals" @goal-saved="loadGoals" :goal-total="goals.reduce((sum,g)=>sum+g.amount,0)" :low="history?.stressIncome"
        :planned="cents(budget.planned)" :months="history?.months||0" :loading="!history && !historyError" @plan="tab=1"/>
      <section v-if="tab===0 && insight?.insights?.length" class="tile">
        <strong>财务洞察 · 本期账本</strong>
        <p v-for="item in insight.insights" :key="item.type"><b>{{item.title}}</b> · {{item.detail}}<br/>{{item.evidence}}</p>
        <p>本期异常提醒 {{insight.anomalyCount}} 笔 · 上期支出 {{money(cents(insight.previousSpent))}}</p>
        <details v-if="insight.categories?.length"><summary>查看主要支出</summary>
          <p v-for="c in insight.categories" :key="c.name">{{c.name}}　{{money(cents(c.amount))}}</p>
        </details>
      </section>
      <details v-if="tab===1 && insight" class="tile">
        <summary>预测模拟 · 调整本期剩余开销</summary>
        <CycleForecast :budget="budget" :insight="insight"/>
      </details>
      <div v-if="tab===0" class="shortcuts">
        <PulseLink compact />
        <ReviewReport @plan="fromReview"/>
      </div>
      <div v-if="tab===0 && currentPlan" class="snapshot tile">
        <strong><PiggyBank :size="19"/> 本月储蓄进度</strong>
        <div v-if="currentPlan.saving>0" class="track"><i :style="{width:percent(currentPlan.confirmed,currentPlan.saving)}"></i></div>
        <p>已确认 {{money(currentPlan.confirmed)}} · 计划 {{money(currentPlan.saving)}} ·
          {{currentPlan.saving===0?'未设正额目标':currentPlan.confirmed>=currentPlan.saving?'已达标':'还需存入 '+money(currentPlan.saving-currentPlan.confirmed)}}</p>
        <button class="soft" @click="tab=1">在月度规划中核对已存金额</button>
      </div>
      <section v-if="tab===0 && history" class="tile">
        <strong><CalendarDays :size="19"/> 近三个完整月</strong>
        <p v-if="!history.months">过去三个完整自然月暂无可统计的收支。可在月度规划填写收入，或直接试算一笔消费。</p>
        <template v-else>
          <div class="results">
            <span>月均收入<b>{{ money(history.income) }}</b></span>
            <span>月均支出<b>{{ money(history.expense) }}</b></span>
            <span>月均结余<b :class="{risk:history.income<history.expense}">{{ money(history.income-history.expense) }}</b></span>
          </div>
          <table class="history-table">
            <thead><tr><th>自然月</th><th>收入</th><th>支出</th><th>结余</th></tr></thead>
            <tbody><tr v-for="r in history.rows" :key="r.month">
              <td>{{ r.month }}</td>
              <template v-if="r.count"><td>{{ money(r.income) }}<i :style="{width:percent(r.income,historyPeak)}"></i></td><td>{{ money(r.expense) }}<i :style="{width:percent(r.expense,historyPeak)}"></i></td><td :class="{risk:r.expense>r.income}">{{ money(r.income-r.expense) }}</td></template>
              <td v-else colspan="3">无记录</td>
            </tr></tbody>
          </table>
          <p>按有记录的 {{ history.months }} 个月计算，{{ history.deficits }} 个月支出超过收入。已排除转账和不计入统计的账单。漏记可能影响结果。</p>
          <div v-if="history.frequent.length" class="row">连续三个月都有支出
            <span v-for="f in history.frequent" :key="f.name" class="habit">{{ f.name }} · 月均 {{ money(f.average) }}</span>
          </div>
          <div class="reply" v-if="history.comparison">
            <b>上月结余比前月{{ history.comparison.balance<0?'减少':'增加' }} {{ money(Math.abs(history.comparison.balance)) }}</b>
            <p>收入变化 {{ money(history.comparison.income) }}，支出变化 {{ money(history.comparison.expense) }}。展开分类可核对次数、单笔金额和对应明细。</p>
            <details v-for="c in history.changes.slice(0,5)" :key="c.name">
              <summary>{{ c.name }} · {{ c.delta>0?'多花':'少花' }} {{ money(Math.abs(c.delta)) }}</summary>
              <p>前月 {{ c.before.length }} 笔，共 {{ money(c.base) }}，上月 {{ c.after.length }} 笔，共 {{ money(c.value) }}。</p>
              <p v-if="c.frequency!=null">按前月单笔均价估算，次数变化影响 {{ money(c.frequency) }}，单笔金额变化影响 {{ money(c.price) }}。上月最大一笔为 {{ money(c.largest) }}。</p>
              <p v-else>仅一个月有该类记录，暂时无法拆分次数和单笔金额的影响。</p>
              <div class="bills"><div v-for="(bill,i) in [...c.after,...c.before]" :key="i">{{ bill.day }} · {{ money(bill.amount) }}</div></div>
            </details>
            <p v-if="history.changes.length>5">显示金额变动最大的五类。</p>
            <div class="row"><router-link v-for="r in history.rows.slice(-2)" :key="r.month" :to="{path:'/flow',query:{month:r.month}}">{{ r.month }} 全部明细 ↗</router-link></div>
          </div>
          <button class="soft" @click="reviewPlan">按历史月均收支制定计划 →</button>
        </template>
      </section>
      <template v-if="tab===1">
        <nav class="jumps" aria-label="月度规划快捷入口">
          <button v-if="plan" class="soft" @click="jumpTo('.monthly-ai')">AI 规划 ↓</button>
          <button class="soft" @click="jumpTo('.tracking')">计划执行 ↓</button>
          <button v-if="preview" class="soft" @click="jumpTo('.budget-details')">预算调整 ↓</button>
        </nav>
        <section class="tile inputs-card">
        <details v-if="reviewContext"><summary>已带入复盘摘要，生成下月规划时一并参考</summary>
          <p>{{reviewContext}}</p><button class="soft" @click="reviewContext=''">移除摘要</button>
        </details>
        <strong><CalendarDays :size="18"/> 下月收支试算</strong>
        <details><summary>收入和预算怎么填？</summary>
          <p>收入默认取有记录月份的均值。房租、基本餐饮等必要开销计入生活预算，预算外另有支出时请先从预计收入中扣除。</p>
          <p>填写后自动测算，再点击下方按钮生成 AI 个性化规划。</p>
        </details>
        <div class="fields">
          <label>预计收入（元）<input v-model="income" inputmode="decimal" :placeholder="history?.income ? yuan(history.income) : '填写月收入'"/></label>
          <label>必要支出（元）<input v-model="floor" inputmode="decimal" placeholder="0.00"/></label>
          <label>想存下（元）<input v-model="target" inputmode="decimal" placeholder="0.00"/></label>
        </div>
        <div v-if="goals.length" class="row">带入目标月均所需
          <button v-if="goals.length>1" class="soft" @click="target=yuan(goals.reduce((s,g)=>s+g.amount,0))">全部目标</button>
          <button v-for="(g,i) in goals" :key="i" class="soft" @click="target=yuan(g.amount)">{{ g.name }} · {{ money(g.amount) }}</button>
        </div>
        <div class="trial">
          <label>生活预算（元，可选）<input v-model="draftBudget" inputmode="decimal" maxlength="14" :placeholder="budget.configured ? yuan(cents(budget.budget)) : '不设预算，按收支规划'"/></label>
          <p>留空{{budget.configured?'沿用账本预算 '+money(cents(budget.budget)):'按收入和储蓄目标试算'}}。试算不会修改账本。</p>
        </div>
        </section>
        <p v-if="draftBudget.trim() && !(chosenBudget>0)" class="risk">请填写正数预算，最多两位小数。</p>
        <p v-else-if="!plan">请填写正数收入，必要支出与储蓄目标须非负，最多两位小数。</p>
        <section v-else class="advice" aria-live="polite">
          <strong>{{nextMonth.label}} · 下月行动建议 · 基础测算</strong>
          <template v-if="plan.savingsGap || plan.budgetGap">
            <b class="risk">先调整计划，暂不安排弹性消费</b>
            <p v-if="cents(floor)>pay">必要支出已超过收入 {{money(cents(floor)-pay)}}。先暂停储蓄，核对可延期的支出或补足收入缺口。</p>
            <p v-else-if="plan.savingsGap">预留必要开销后，最多能存 {{money(plan.maxSaving)}}，比目标少 {{money(plan.savingsGap)}}。建议把下月目标降到 {{money(plan.maxSaving)}} 或延长储蓄期限。</p>
            <p v-if="plan.budgetGap">必要支出超过生活预算 {{money(plan.budgetGap)}}。请核对必要开销，若不能削减，预算至少需 {{money(cents(floor))}} 才能覆盖。提高预算不会增加收入。</p>
            <button v-if="plan.savingsGap && pay>=cents(floor)" class="soft" @click="target=yuan(plan.maxSaving)">按可存金额重新试算</button>
          </template>
          <template v-else>
            <b>{{!floor.trim()?'请先核对必要开销，以下为初步试算':cents(target)>0?'按以下安排可达到储蓄目标':'按以下安排预计可结余 '+money(plan.balance)}}</b>
            <div class="results">
              <span>建议支出上限<b>{{money(plan.spending)}}</b></span>
              <span>弹性消费总额<b>{{money(plan.flexible)}}</b></span>
              <span>每周弹性额度<b>{{money(plan.weekly)}}</b></span>
            </div>
            <div class="allocation-bar" aria-label="预计收入分配">
              <div class="track"><i v-for="part in portions" :key="part.label" :style="{width:percent(part.amount,pay),background:part.color}"></i></div>
              <span v-for="part in portions" :key="part.label"><i :style="{background:part.color}"></i>{{part.label}} {{money(part.amount)}}</span>
            </div>
            <details><summary>查看每周执行建议</summary>
            <ol>
              <li>收入到账后，先留出必要开销 {{money(cents(floor))}}<template v-if="cents(target)>0">，再单独存下 {{money(cents(target))}}</template>。<template v-if="!floor.trim()">尚未填写必要开销，当前按 0 元计算，请先补齐房租、餐饮等费用。</template></li>
              <li v-if="plan.flexible">从 1 日开始，每 7 天的聚餐、购物和娱乐等合计控制在 {{money(plan.weekly)}} 以内，连续 {{plan.weeks}} 周。<template v-if="plan.lastDays">最后 {{plan.lastDays}} 天合计留 {{money(plan.lastAmount)}}。</template>每周末核对一次，超出部分从下一周扣回。</li>
              <li v-else>必要开销已用完建议额度，下月先暂停非必要购物。</li>
              <li>按上限花完，月底预计结余 {{money(plan.balance)}}。<template v-if="plan.buffer>0">其中 {{money(plan.buffer)}} 可留作应急备用，月底未用再转入储蓄。</template></li>
            </ol></details>
            <p v-if="chosenBudget!=null && chosenBudget>plan.spending">按可用收入安排，建议比生活预算少花 {{money(chosenBudget-plan.spending)}}。这不会改变账本预算。</p>
            <p v-if="!target.trim() && history?.expense>0 && pay>history.expense && plan.maxSaving>0">未填写储蓄目标。参考以往月均支出，建议先试存 {{money(Math.min(plan.maxSaving,pay-history.expense))}}。
              <button class="soft" @click="target=yuan(Math.min(plan.maxSaving,pay-history.expense))">带入建议储蓄额</button>
            </p>
            <p v-if="plan.reduction">比历史月均支出需少花 {{money(plan.reduction)}}。先从可推迟的购物、娱乐中调整，必要开销优先。</p>
            <router-link v-if="cents(target)>0" :to="{path:'/planner',query:{tab:'goals'},state:{coachMonthly:cents(target)}}">用月储蓄额创建目标 ↗</router-link>
          </template>
        </section>
        <MonthlyAdvice v-if="plan" ref="planningAI" :plan="plan" :summary="summary" :income="pay" :floor="cents(floor)" :saving="cents(target)"
          :budget="chosenBudget" :steps="steps" :low="history?.stressIncome" :low-month="lowMonth"
          :categories="habits.分类.slice(0,3).map(item=>item.名称)" @step="takeStep" @apply-income="income=yuan($event)"/>
        <MonthlyTracking :draft="trackingDraft" :generating="!!planningAI?.busy || categories?.loading || categories?.invalid" @restore="restorePlan"/>
        <details v-if="preview" ref="budgetDetails"  class="budget-details">
          <summary>预算调整与保存</summary>
          <div class="trial">
            <strong>本期预算试算 · {{money(chosenBudget)}}</strong>
            <p>以此试算本期，扣除预算内已花 {{money(cents(budget.spent))}} 和待付 {{money(cents(budget.planned))}}，还剩 {{budget.remainingDays}} 天。</p>
            <div class="results">
              <span>{{preview.after<0?'预计超预算':'本期还可花'}}<b :class="{risk:preview.after<0}">{{money(Math.abs(preview.after))}}</b></span>
              <span>预算日均可用<b>{{money(preview.dailyAfter)}}</b></span>
            </div>
            <button @click="applyPlan">按规划试算一笔消费 →</button>
            <CoachActions ref="budgetAction" :budget="budget" :ceiling="chosenBudget" @saved="afterSave"/>
        </div>
        <CategoryPlan ref="categories" v-if="history && preview && plan?.spending>0 && !plan.savingsGap && !plan.budgetGap" :history="history.rows" :budget="budget"
          :ceiling="plan.spending" @saved="receipt=$event"/>
        </details>
      </template>
      <template v-if="tab===2">
      <section class="tile inputs-card">
      <strong><ShoppingBag :size="18"/> 消费试算</strong>
      <div v-if="trialCap!=null" class="row">
        <b>试算预算 {{money(trialCap)}} · 账本总预算未变</b>
        <button class="soft" @click="tab=1">返回月度规划</button>
        <button class="soft" @click="endTrial">{{budget.configured?'改用账本预算':'自定临时上限'}}</button>
      </div>
      <div class="fields">
        <label v-if="trialCap==null && !budget.configured">本期临时预算（选填）<input v-model="limit" inputmode="decimal" maxlength="14" placeholder="含已花金额"/></label>
        <label>商品总价（元）<input v-model="buy" inputmode="decimal" maxlength="14" placeholder="0.00"/></label>
        <label>额外储蓄（元）<input v-model="save" inputmode="decimal" maxlength="14" placeholder="0.00"/></label>
      </div>
      <div v-if="goals.length" class="row">带入目标月均所需
        <button v-for="(g,i) in goals" :key="i" class="soft" @click="save=(g.amount/100).toFixed(2)">{{ g.name }} · {{ money(g.amount) }}</button>
      </div>
      <p v-if="!validPurchase" class="risk">消费和储蓄须为非负金额，最多两位小数。</p>
      <PurchaseComparison v-else-if="choices.length" v-model="mode" v-model:settings="settings"
        :choices="choices" :available="result?.before ?? null"/>
      <p v-else>输入商品总价，比较一次付清、按月分期和先攒再买，也可以按使用天数分摊成本。</p>
      </section>
      <template v-if="purchase">
        <section class="tile">
          <strong><Wallet :size="18"/> {{selected.label}} · 收支与预算</strong>
          <p>今天付 {{money(purchase.todayCost)}}，本期计入预算 {{money(purchase.cycleCost)}}。</p>
          <div v-if="position" class="results">
            <span>{{mode==='save'?'本月付款后结余':'购买后本月结余'}}<b :class="{risk:position.afterPurchase<0}">{{money(position.afterPurchase)}}</b></span>
            <span>再预留储蓄后<b :class="{risk:position.afterSaving<0}">{{money(position.afterSaving)}}</b></span>
          </div>
          <small v-if="position">按本月已记收支扣除本月付款 {{money(purchase.monthCost)}}，再预留{{purchase.monthReserve?'攒钱款 '+money(purchase.monthReserve)+' 和':''}}额外储蓄 {{money(cents(save))}}。不含未来收入和其他待付。</small>
          <p v-if="position && goals.length">储蓄目标本月合计需存 {{money(goals.reduce((s,g)=>s+g.amount,0))}}，按本月结余{{purchase.monthReserve?'扣除攒钱款后':''}}还差 {{money(Math.max(0,goals.reduce((s,g)=>s+g.amount,0)-position.afterPurchase+purchase.monthReserve))}}。仅供比较。</p>
          <p v-if="liquid!=null">可用账户估算合计 {{money(liquid)}}，今日付款后 <b :class="{risk:liquid<purchase.todayCost}">{{money(liquid-purchase.todayCost)}}</b>。</p>
          <p v-else>暂无可用账户余额估算，请核对付款账户。</p>
          <p v-if="budget.configured && position && trialCap!=null" :class="{risk:position.afterBudget<0}">按账本预算计算，未预留其他待付时{{position.afterBudget<0?'超出':'剩余'}} {{money(Math.abs(position.afterBudget))}}。</p>
          <template v-if="result">
            <div class="results">
              <span>原日均上限<b>{{ money(result.dailyBefore) }}</b></span>
              <span>试算后日均<b>{{ money(result.dailyAfter) }}</b></span>
              <span>预留待付后<b :class="{risk:result.after<0}">{{ money(result.after) }}</b></span>
            </div>
            <small v-if="outlook!=null">按目前消费速度，预计期末预算{{outlook<0?'超出':'剩余'}} {{money(Math.abs(outlook))}}。</small>
            <small>已预留的支出请勿重复填写。</small>
          </template>
          <p v-else-if="limit.trim()" class="risk">临时预算须为正数，最多两位小数。</p>
          <p v-else>未设预算，不判断是否超支。</p>
          <details><summary>结余、账户和预算怎么算？</summary>
            <p>结余按自然月计算。可用账户按正余额资产账户估算，排除负债、冻结及按名称识别的投资和应急资金，未预留待付款。</p>
            <p v-if="result">本期截至 {{budget.cycleEnd}}。试算预算 {{ money(cap) }} − 预算内已花 {{ money(cents(budget.spent)) }} − 待付 {{ money(cents(budget.planned)) }} − 本期新增付款 {{ money(purchase.cycleCost) }}。</p>
          </details>
          <div class="row">
            <PurchaseEntry v-if="mode==='full'" :price="purchase.total" @saved="afterSave"/>
            <router-link v-if="mode==='save'" :to="goalLink">带入金额和日期建立攒钱目标 ↗</router-link>
            <CoachActions v-else ref="purchaseAction" :budget="budget" :purchase="purchase" @saved="afterSave"/>
          </div>
          <small v-if="mode==='monthly'">保存后，每期到期时可在预算的待付计划中单独记账。</small>
        </section>
        <GoalImpact v-if="mode!=='save'" ref="goalImpact" :options="goalOptions"/>
      </template>
      </template>
      <section v-if="summary && tab!==1" class="tile ask">
        <strong><Sparkles :size="18"/> 问问 AI</strong>
        <div class="row">
          <button class="soft" v-for="q in prompts[tab]" :key="q" @click="question=q">{{ q }}</button>
        </div>
        <form @submit.prevent="ask">
          <input v-model="question" aria-label="向财务管家提问" :placeholder="prompts[tab][0]" maxlength="350"/>
          <button v-if="!busy" type="submit">请 AI 分析并建议下一步</button>
          <button v-else type="button" @click="reset">停止</button>
        </form>
        <small>点击解读会向模型发送当前分析所用的收支汇总、分类名称及金额、所选目标和试算数据及问题。不会发送逐笔流水。</small>
        <div v-if="answer || busy" class="reply" role="status"><CoachText :text="answer || '正在分析数据与可选方案…'"/></div>
        <div v-if="answer && !busy && !error" class="row">
          <span v-if="!recommended">可选操作</span>
          <template v-for="step in (recommended ? [recommended] : steps)" :key="step">
            <router-link v-if="step==='查看上月明细'" :to="{path:'/flow',query:{month:history.rows[2].month}}">查看上月明细 ↗</router-link>
            <router-link v-else-if="step==='建立攒钱目标'" :to="goalLink">带入金额建立目标 ↗</router-link>
            <button v-else @click="takeStep(step)">{{ step }} →</button>
          </template>
        </div>
        <p v-if="error" class="risk">{{ error }}</p>
      </section>
      <div v-if="tab!==3" class="row">
        <button class="soft" @click="planningAI?.reset();endTrial();resetPurchase();draftBudget=income=floor=target=limit=question='';reset()">清空试算</button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.coach{--accent:var(--theme-primary,#5753bc);padding:0;max-width:1120px;margin-inline:auto;margin-bottom:16px;color:var(--color-text-primary);font-size:clamp(14px,1.2vw,16px);line-height:1.65;overflow-wrap:anywhere;container-type:inline-size}
header,.lead,.fields,.results,.row,form,strong,button{display:flex;align-items:center;gap:10px}
header,.lead{justify-content:space-between;flex-wrap:wrap}
header span,p,small{font-size:clamp(13px,1.1vw,15px);color:var(--color-text-secondary)}
strong,a{color:var(--accent);text-decoration:none}
strong{font-size:17px;gap:6px}
.lead,.row,.results,form,.reply{margin-top:14px}
.lead b{font-size:19px}
p{margin:4px 0}
button{font:inherit;font-weight:600;border:0;border-radius:10px;padding:9px 14px;background:var(--accent);color:white;cursor:pointer;justify-content:center}
.advice{margin:16px 0;padding:16px;border:1px solid var(--color-border);border-radius:12px;background:var(--color-bg-card)}
.advice>strong{margin-bottom:6px}
.advice ol{padding-left:1.4em;margin:12px 0}
.advice li+li{margin-top:6px}
.advice li::marker{color:var(--theme-primary-text);font-weight:600}
.advice .results{flex-wrap:wrap}
.advice .results span{min-width:90px}
.trial{margin:14px 0;padding:14px;border-radius:12px;background:var(--theme-primary-soft,#eeefff)}
.trial button{margin-top:10px}
.trial .results{margin:10px 0}
.panel{margin-top:12px}
label,.results span,form input{flex:1;min-width:0}
input,.results,.reply{background:var(--color-bg-container,#fff);border-radius:10px;padding:11px}
input{display:block;border:1px solid var(--color-border,#ddd);color:inherit;font:inherit;box-sizing:border-box;width:100%;margin-top:4px}
form input{margin:0}
.results b{display:block;font-size:17px;font-variant-numeric:tabular-nums}
.row{flex-wrap:wrap}
.soft{color:var(--accent);background:var(--theme-primary-soft,#eeefff);padding:6px 10px;max-width:100%}
.risk{color:var(--color-expense,#b84829)}
.reply{white-space:pre-wrap;font-size:16px;line-height:1.85}
small{display:block;margin-top:7px}
@container(max-width:520px){.lead button,form button{width:100%}.lead b{font-size:16px}.results b{font-size:14px}.results{font-size:12px;gap:5px}.fields{flex-wrap:wrap}.fields label{flex-basis:45%}form{display:grid;grid-template-columns:1fr}input{font-size:16px}header{gap:2px}}
details{padding:8px 0;border-bottom:1px solid var(--color-border,#ddd)}
summary{cursor:pointer;font-weight:600}
.bills{max-height:150px;overflow:auto;font-size:clamp(13px,1.1vw,15px);font-variant-numeric:tabular-nums}
.habit{background:var(--color-bg-container,#fff);border-radius:8px;padding:5px 9px}
table{width:100%;table-layout:fixed;border-collapse:collapse;margin:12px 0;font-variant-numeric:tabular-nums}
th,td{text-align:right;padding:9px 2px;border-bottom:1px solid var(--color-border,#ddd)}
th:first-child,td:first-child{text-align:left}
th{color:var(--color-text-secondary);font-size:clamp(13px,1.1vw,15px)}
@container(max-width:420px){table{font-size:12px}.fields label{flex-basis:100%}}
/* 管家内容随面板宽度排版，包括桌面侧栏 */
.coach{--tint:var(--theme-primary,#6377da);--paper:var(--color-bg-card,#fff);--edge:var(--color-border,#dce2ef)}
.mode-1{--tint:#239c85}.mode-2{--tint:#d58c34}.mode-3{--tint:#9671d9}
.intro,.topic,.brief,.brief span,.gauge,.allocation-bar,.allocation-bar span{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.intro{justify-content:space-between;margin:0 0 14px}
.topic{font-size:clamp(17px,2.2cqi,22px);font-weight:700;letter-spacing:.02em}
.topic svg{padding:9px;border-radius:14px;background:color-mix(in srgb,var(--tint) 13%,transparent);color:var(--tint);box-sizing:content-box}
.brief{font-size:14px;background:var(--paper);color:inherit;border:1px solid var(--edge);gap:8px 16px;font-weight:400;justify-content:space-between}
.brief span{gap:4px}.brief span:last-child{color:var(--theme-primary-text,var(--accent))}
.brief[aria-expanded=true] svg{transform:rotate(180deg)}
.tile,.advice,.panel>.budget-details,.panel :deep(.tracking),.panel :deep(.adjust),.panel :deep(.monthly-ai),.panel :deep(.impact){
  padding:clamp(12px,2cqi,22px);border:1px solid var(--edge);border-radius:18px;background:var(--paper);box-shadow:0 4px 16px #23396508;min-width:0
}
.panel>.tile,.panel>.budget-details{margin:12px 0}
.tile>strong,.tile .lead strong,.tile header strong,.advice>strong{color:var(--theme-primary-text,var(--accent))}
.tile>.lead,.tile>.row:first-child{margin:0}
.tile>.lead span{font-size:13px;color:var(--color-text-secondary)}
.overview{display:grid;gap:12px}
.overview .tile,.inputs-card{background:linear-gradient(130deg,color-mix(in srgb,var(--tint) 6%,var(--paper)),var(--paper) 72%)}
.overview .income-tile{--tint:#24a890}
.results{background:none;gap:8px;padding:0;align-items:stretch;margin:12px 0}
.results span{padding:10px;border-radius:12px;background:color-mix(in srgb,var(--tint) 7%,var(--paper));font-size:14px;color:var(--color-text-secondary)}
.results b{font-size:clamp(15px,2cqi,21px);font-weight:650;line-height:1.6;color:var(--color-text-primary)}
.results b.risk{color:var(--color-expense,#b84829)}
.gauge,.allocation-bar{margin:12px 0 4px;font-size:13px;color:var(--color-text-secondary);justify-content:space-between}
.track{width:100%;height:9px;display:flex;overflow:hidden;background:color-mix(in srgb,var(--tint) 14%,transparent);border-radius:8px}
.track i{background:var(--tint);transition:width .3s}
.track .over{background:var(--color-expense,#cf584b)}
.snapshot .track{margin:9px 0;--tint:#239c85}
.allocation-bar .track{height:14px;margin-bottom:3px}
.allocation-bar span i{height:10px;width:10px;border-radius:50%}
.history-table i{display:block;height:4px;margin:5px 0 0 auto;background:#26ab94;border-radius:5px}
.history-table td:nth-child(3) i{background:#e7a24a}
.history-table td{padding-inline:6px}
.tile .fields{margin-top:12px;align-items:flex-end}
.inputs-card .trial{margin:12px 0 0;background:color-mix(in srgb,var(--tint) 7%,transparent)}
.inputs-card .trial p,.tile small,details p{font-size:13px}
.tile details,.advice details{border:none;background:color-mix(in srgb,var(--tint) 5%,transparent);padding:10px 12px;margin-top:10px;border-radius:12px}
summary{font-size:14px;color:var(--theme-primary-text,var(--accent))}
.advice>strong,.tile>strong{margin-bottom:8px}
.advice>p,.tile>p,.advice li{line-height:1.75;margin:8px 0}
.advice li{padding:6px}
.ask .row{margin:8px 0}.ask small{font-size:12px}
button:focus-visible,summary:focus-visible,input:focus-visible{outline:2px solid var(--accent);outline-offset:2px}
@media (hover:hover){button:hover{filter:brightness(.96)}}
@media (prefers-reduced-motion:reduce){.track i{transition:none}}
@container(min-width:860px){.overview{grid-template-columns:repeat(2,minmax(0,1fr))}}
@container(max-width:520px){
 .brief{width:100%;font-size:13px;gap:6px;padding:10px}
 .results span{padding:8px 4px;font-size:12px;text-align:center}
 .results b{font-size:clamp(12px,4.1cqi,16px)}
 .advice .results span{min-width:0}
 .fields label{font-size:14px}.results{gap:4px}
 .fields label{flex:1 1 42%;min-width:114px}
 .fields label:first-child:nth-last-child(3){flex-basis:100%}
 .allocation-bar{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));font-size:12px}
 .allocation-bar .track{grid-column:1/-1}.allocation-bar span{gap:4px}
 .brief span{font-size:12px}
 .tile .lead,header{gap:4px}.tile .lead span,header span{font-size:12px}
 .tile strong,.advice>strong{font-size:16px}
 .history-table td{padding-inline:2px}
 .row button{font-size:14px;min-height:40px}
}
.jumps{display:flex;flex-wrap:wrap;gap:6px}
.jumps button{padding:8px;font-size:14px;color:var(--theme-primary-text,var(--accent))}
.panel :deep(.monthly-ai),.panel :deep(.tracking),.budget-details{scroll-margin-top:12px}
@container(max-width:420px){.jumps button{flex:1;font-size:13px;padding:10px 3px}}
</style>
