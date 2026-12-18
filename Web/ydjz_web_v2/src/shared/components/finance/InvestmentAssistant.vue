<script setup lang="ts">
import CoachText from '../CoachText.vue'
import { nextTick, computed, ref, watch, onDeactivated, onBeforeUnmount } from 'vue'
import { availableAccounts } from '@shared/utils/availableAccounts'
import { cents } from '@shared/utils/coach'
import { homeApi, type HomeInfo } from '@shared/api/home'
import type { BudgetSummary } from '@shared/api/budget'
import { goals as syncedGoals, saveGoals } from '@shared/stores/planning'
import { emergencyTarget, isEmergencyGoal, monthlyNeed, type SavingsGoal, estimateCash, recurringPlan, assess, stressBalance } from '@shared/utils/investment'
import { askCoach } from '@shared/api/financeReaderAI'
import FundReplay from './FundReplay.vue'
import AllocationPlan from './AllocationPlan.vue'
import FundMatches from './FundMatches.vue'
import type { Candidate } from '@shared/utils/funds'
import FundCompare from './FundCompare.vue'
import InvestmentNews from './InvestmentNews.vue'

const props=defineProps<{records?:{month:string;income:number;expense:number;count:number}[]; emergencyGoals:SavingsGoal[]; active:boolean; actualSpent?:number; budget:BudgetSummary; customPay:boolean; floor:number; pay:number; living:number; saving:number; goalTotal:number; savedGoals:number; low?:number; planned:number; months:number; loading:boolean}>()
const emit=defineEmits<{plan:[]; goalSaved:[]}>()
const section=ref(0)
const values=ref<Record<string,string>>({})
const debt=ref(''), horizon=ref(''), risk=ref(''), checked=ref(false)
const chosen=ref('')
const autoNews=ref(false)
const yuan=(n:number)=>(n/100).toFixed(2)
const money=(n:number)=>(n<0?'−¥':'¥')+yuan(Math.abs(n))

const home=ref<HomeInfo>()
const fetching=ref(false), failed=ref(false), refresh=ref(0)
const loading=computed(()=>props.loading||fetching.value)
watch([()=>props.active,()=>props.budget,refresh],async ([active],_,cleanup)=>{
  if(!active)return
  let stale=false
  cleanup(()=>{stale=true})
  fetching.value=true
  failed.value=false
  home.value=undefined
  try{
    const {data}=await homeApi.getHomeInfoByYear(new Date().getFullYear())
    if(data.code!==0||!Array.isArray(data.data?.accounts))throw Error()
    if(!stale)home.value=data.data
  }catch{if(!stale)failed.value=true}
  finally{if(!stale)fetching.value=false}
},{immediate:true})
const deductSaved=ref(true), deductEmergency=ref(true)
const coverage=ref(3)
const compareCoverage=ref(false)
const linked=computed(()=>props.emergencyGoals[0])
const saved=computed(()=>props.emergencyGoals.reduce((sum,g)=>sum+cents(g.current),0))
const linkedTarget=computed(()=>props.emergencyGoals.reduce((sum,g)=>sum+cents(g.target),0))
const deadline=ref(''), notice=ref('')
watch(()=>linked.value?.deadline,d=>{
  deadline.value=d||new Date(Date.now()+360*86400000).toISOString().slice(0,10)
},{immediate:true})
function chooseCoverage(n:number){
  coverage.value=n
  compareCoverage.value=true
  delete values.value.required
}
const include=ref<Record<string,boolean>>({})
const accounts=computed(()=>availableAccounts(home.value?.accounts||[],include.value))
const balance=computed(()=>home.value?accounts.value.reduce((sum,a)=>sum+(a.used?a.amount:0),0):NaN)
const spent=computed(()=>props.actualSpent ?? (home.value ? cents(home.value.curOutCome) : NaN))
function fallback(n:number){return Number.isSafeInteger(n)&&n>=0?yuan(n):''}
function read(key:string,base:number){
  const text=values.value[key]??fallback(base)
  return text.trim()?cents(text):NaN
}
const defaults=computed(()=>{
  const recent=props.months>0
  const expense=props.living || spent.value || 0
  const living=Math.max(expense,props.floor)||NaN
  const useLinked=linkedTarget.value>0&&!compareCoverage.value
  const target=useLinked?linkedTarget.value:emergencyTarget(read('living',living),coverage.value)
  return [
    {key:'income',label:'预计月收入',base:props.customPay||recent?props.pay:home.value?cents(home.value.curIncome):NaN,
      source:props.customPay?'月度规划':recent?'近 '+props.months+' 个记账月均收入':'本月已入账，请核对'},
    {key:'living',label:'日常月支出（含房租等）',base:living,
      source:props.floor>expense?'规划必要支出':props.living?'近 '+props.months+' 个记账月均支出':expense?'本月已支出，请核对整月金额':'请填写实际月支出'},
    {key:'savings',label:'每月储蓄目标',base:Math.max(props.saving,props.goalTotal),
      source:props.saving>props.goalTotal?'月度规划':props.goalTotal?'攒钱目标每月所需合计':'暂无目标，暂按 0 元'},
    {key:'extra',label:'其他月支出（含还款）',base:0,source:'仅填尚未计入的支出'},
    {key:'reserve',label:'已备应急金',base:saved.value,source:linked.value?'来自应急金目标已存金额':'未关联，可填已存金额'},
    {key:'required',label:'应急金目标',base:target,source:useLinked?'已关联目标合计':target?'日常月支出 × '+coverage.value+' 个月':'请先核对日常月支出'}
  ]
})
const amounts=computed(()=>Object.fromEntries(defaults.value.map(f=>[f.key,read(f.key,f.base)])))
const estimate=computed(()=>{
  const p=amounts.value
  return estimateCash(balance.value,p.living,spent.value,props.planned,p.savings+(deductSaved.value?props.savedGoals:0),p.extra,deductEmergency.value?p.reserve:0)
})
const fields=computed(()=>[...defaults.value,
  {key:'cash',label:'当前闲钱',base:estimate.value?.cash??NaN,source:estimate.value?'账户余额扣除预留后估算':'请核对账户或手填'}
])
const automatic=['income','living','savings','cash','reserve','required']
function resetAuto(){
  compareCoverage.value=false
  for(const key of automatic)delete values.value[key]
}
const profile=computed(()=>{
  const p=amounts.value
  return {income:p.income,living:p.living,savings:p.savings,extra:p.extra,
    cash:read('cash',estimate.value?.cash??NaN),reserve:p.reserve,required:p.required,debt:debt.value,horizon:horizon.value,risk:risk.value}
})
const gap=computed(()=>Math.max(0,profile.value.required-profile.value.reserve))
const monthly=computed(()=>monthlyNeed(profile.value.required,profile.value.reserve,deadline.value))
const canSave=computed(()=>!loading.value && props.emergencyGoals.length<=1 && profile.value.required>0 &&
  profile.value.reserve>=0 && profile.value.reserve<=profile.value.required && Date.parse(deadline.value)>Date.now() &&
  Number.isSafeInteger(monthly.value))
watch([()=>profile.value.required,()=>profile.value.reserve,deadline],()=>notice.value='',{flush:'sync'})
async function saveEmergency(){
  if(!canSave.value)return
  try{
    const items:SavingsGoal[]=syncedGoals.value.map(g=>({...g}))
    const matches=items.filter(isEmergencyGoal)
    if(JSON.stringify(matches)!==JSON.stringify(props.emergencyGoals)){
      emit('goalSaved')
      notice.value='储蓄进度有变化，请重新核对后保存。'
      return
    }
    const plan={kind:'emergency',target:profile.value.required/100,current:profile.value.reserve/100,deadline:deadline.value}
    if(matches.length)Object.assign(matches[0],plan)
    else items.push({id:String(Date.now()),name:'应急金',...plan})
    await saveGoals(items)
    delete values.value.reserve
    emit('goalSaved')
    nextTick(()=>{notice.value='已同步到账号储蓄目标，账户余额未变动。'})
  }catch{notice.value='未能保存，请刷新账号目标后核对。'}
}
const stressEnabled=ref(false)
// 手填值按账户保存在本机。未覆盖的字段继续使用账本和规划的最新值。
const draftMessage=ref('将自动保存在本机当前账户。')
const draftKey='easyaccounts.investment.v1:'+(localStorage.getItem('easyaccounts.userId')||'legacy')
try{
  const draft=JSON.parse(localStorage.getItem(draftKey)||'null')
  if(draft){
    for(const {key} of fields.value){
      const value=draft.values?.[key]
      if(typeof value==='string' && value.trim() && value.length<=14)values.value[key]=value
    }
    coverage.value=draft.coverage===6?6:3
    deductEmergency.value=draft.deductEmergency!==false
    if(draft.coverage==null && Number(values.value.required)===0)delete values.value.required
    if(draft.coverage==null && linked.value && Number(values.value.reserve)===0)delete values.value.reserve
    deductSaved.value=draft.deductSaved!==false
    if(draft.include && typeof draft.include==='object')include.value=draft.include
    debt.value=draft.debt||''
    risk.value=draft.risk||''
    horizon.value=draft.horizon||''
    stressEnabled.value=draft.stressEnabled===true
    draftMessage.value='已恢复上次填写的内容，请核对当前闲钱和用款时间。'
  }
}catch{draftMessage.value='未能读取本机记录，请核对输入。'}
let clearing=false
watch([values,include,deductSaved,coverage,deductEmergency,debt,horizon,risk,stressEnabled],()=>{
  if(clearing)return
  try{
    localStorage.setItem(draftKey,JSON.stringify({values:values.value,include:include.value,coverage:coverage.value,deductEmergency:deductEmergency.value,deductSaved:deductSaved.value,debt:debt.value,horizon:horizon.value,
      risk:risk.value,stressEnabled:stressEnabled.value}))
    draftMessage.value='已自动保存在本机当前账户。'
  }catch{draftMessage.value='本机保存失败，离开后可能需要重新填写。'}
},{deep:true,flush:'sync'})
function clearDraft(){
  clearing=true
  try{
    checked.value=false
    values.value={}
    include.value={}
    compareCoverage.value=false
    coverage.value=3
    deductEmergency.value=true
    deductSaved.value=true
    debt.value=horizon.value=risk.value=''
    stressEnabled.value=false
    localStorage.removeItem(draftKey)
    draftMessage.value='已清除手填内容，自动估算值仍跟随账本更新。'
  }catch{draftMessage.value='本机记录未能清除，请检查浏览器存储设置。'}
  finally{clearing=false}
}
const stress=computed(()=>stressEnabled.value ? stressBalance(profile.value,props.low) : null)
const result=computed(()=>assess(profile.value))
const ready=computed(()=>!loading.value&&checked.value&&result.value)
watch([profile,()=>props.planned,loading],()=>{checked.value=false},{flush:'sync'})
const candidates=ref<object[]>([])
const comparison=ref<Candidate[]>([])
const forecast=ref(false), payment=ref(''), duration=ref(3)
const recurring=computed(()=>ready.value&&forecast.value?
  recurringPlan(ready.value.monthly,cents(payment.value),duration.value):null)
const screeningLimit=computed(()=>forecast.value?recurring.value?.payment||0:ready.value?.limit||0)
watch(ready,r=>{
  chosen.value=''
  candidates.value=[]
  comparison.value=[]
  forecast.value=!!r?.forecastOnly
  payment.value=r&&r.monthly>0?yuan(Math.floor(r.monthly/5)):''
  duration.value=3
},{flush:'sync'})
watch(screeningLimit,()=>{candidates.value=[];comparison.value=[]},{flush:'sync'})
function compare(items:Candidate[]){
  comparison.value=items
  section.value=2
}
const funds:Record<string,{kind:string;why:string;risk:string}>={
  money:{kind:'货币市场基金',why:'按你选择的用款期限和风险偏好，可先比较流动性、到账时间和费用。',risk:'收益随市场利率变化，仍有亏损和赎回延迟风险，不等同于存款。'},
  bond:{kind:'超短债基金',why:'你预计至少一年不用这笔钱，也能接受一定亏损，因此可以比较超短债基金。',risk:'利率上升或发行人信用恶化时净值可能下跌。超短债不保证短期盈利。'},
  index:{kind:'宽基指数联接基金',why:'你选择了至少五年不用且能承受较大亏损，因此纳入宽基指数联接基金。',risk:'股票市场下跌可能带来较大且持续的亏损，也存在跟踪偏差。'}
}
const selected=computed(()=>ready.value?.kinds?.includes(chosen.value)?chosen.value:'all')
const fund=computed(()=>funds[selected.value])
const choices=ref<Candidate[]>([])
const replayId=ref('')
const replayBox=ref<HTMLElement>()
async function showReplay(id:string){
  replayId.value=''
  await nextTick()
  replayId.value=id
  await nextTick()
  replayBox.value?.scrollIntoView({block:'start'})
}
const newsKinds=computed(()=>selected.value==='all'?ready.value?.kinds||[]:[selected.value])
const focus=computed(()=>newsKinds.value.map(k=>funds[k].kind).join('、')||'基金风险与信息可信度')
function openNews(auto:boolean){
  autoNews.value=auto
  section.value=1
}
const report=ref(''),busy=ref(false)
let current:AbortController|undefined
function stop(){current?.abort();current=undefined;report.value='';busy.value=false}
watch([ready,selected,recurring,forecast,stressEnabled,stress,candidates],stop,{flush:'sync'})
onBeforeUnmount(stop)
onDeactivated(stop)
async function explain(){
  const r=ready.value
  if (!r||busy.value)return
  stop()
  const req=current=new AbortController()
  busy.value=true
  try{
    const data=JSON.stringify({预计月结余:money(r.monthly),模式:forecast.value?'未来结余定投预演':'当前闲钱评估',
      定投试算:recurring.value?{每月:money(recurring.value.payment),月数:duration.value,累计本金:money(recurring.value.total),每月余量:money(recurring.value.remaining)}:undefined,
      资金期限:horizon.value,风险偏好:risk.value,
      收入压力测试仅供风险提示:stress.value==null?undefined:{历史最低月收入:money(props.low),极端情况下月结余:money(stress.value)},
      应急金缺口仅作提醒:profile.value.required?money(r.gap):'未设目标',限制因素:r.reasons,本次闲钱筛选参考额:money(r.limit),比较类型:fund.value?.kind,风险:fund.value?.risk,类别依据:fund.value?.why,当前排名前五的已核验候选:candidates.value})
    await askCoach(data,'只做理财准备度分析。未来结余定投预演中，说明每月预算、资金期限与候选门槛如何匹配，结余未到账不能当作现有闲钱，提示核实定投资格与最低扣款金额。应急金目标为可选项，缺口仅提醒，不单独限制试算。以预计月结余为准，压力测试仅供提示，不改变筛选参考额和筛选结果。解释主要限制、现金流变差时的影响和购买前该核实什么。有限制因素就先解决它，不能建议申购。有候选时按已给排序解释前两只的匹配理由、分数差异、风险和不适合的情景。匹配分不代表收益或概率。无候选不点名，缺失数据不推断，不要把最高费率当实付。禁止给出买卖指令、收益预测、其他产品或额外投资金额。',req.signal,
      text=>{if(req===current)report.value+=text})
  }catch{if(req===current)report.value='AI 分析未完成，请稍后重试。'}
  finally{if(req===current)busy.value=false}
}
</script>
<template>
  <section class="invest">
    <div class="bar tools">
      <button :aria-pressed="section===0" @click="section=0">闲钱与选基</button>
      <button :aria-pressed="section===2" @click="compare([])">同类基金对比</button>
      <button :aria-pressed="section===1" @click="openNews(false)">理财信息分析</button>
    </div>
    <div v-show="section===0">
      <section class="step">
      <h3><i>1</i>核对每月收支与闲钱</h3>
      <div class="bar"><small>{{draftMessage}}</small><button class="clear" type="button" @click="clearDraft">清除本机填写记录</button></div>
      <div class="bar">
        <b>{{loading?'正在读取账本…':'核对账本估算（元）'}}</b>
        <button v-if="automatic.some(k=>values[k]!=null)" type="button" @click="resetAuto">恢复全部自动估算</button>
      </div>
      <p v-if="savedGoals && deductSaved">已预留目标中存下的 {{money(savedGoals)}}。若与已排除账户重复，请在下方核对账户。</p>
      <p v-if="failed">未能读取账户余额，请手填闲钱或 <button class="clear" @click="refresh++">重新读取余额</button></p>
      <p v-else-if="!months&&!loading">近三个完整月缺少可用记录，请核对整月收入和支出。</p>
      <div class="grid amounts">
        <div v-for="f in fields" :key="f.key">
          <label>{{ f.label }}
            <input :value="values[f.key]??fallback(f.base)" inputmode="decimal" placeholder="请填写" maxlength="14"
              @input="values[f.key]=($event.target as HTMLInputElement).value"
              @blur="!values[f.key]?.trim() && delete values[f.key]"/>
          </label>
          <button v-if="automatic.includes(f.key)&&values[f.key]!=null" type="button" class="clear revert"
            @click="delete values[f.key]">手填 · 恢复估算 {{fallback(f.base)}}</button>
          <small v-else>{{f.source}}</small>
        </div>
      </div>
      <details class="help"><summary>自动估算和手填金额怎么切换？</summary>
        <p>自动值会随账本更新。手填后以你的金额为准，清空并移开光标即可恢复估算。储蓄取月度规划和攒钱目标月均所需的较大值。</p>
      </details>
      </section>
      <section class="step">
      <h3><i>2</i>分配月收入与预留应急金</h3>
      <AllocationPlan :profile="profile" :records="records" :months="months" :low="low" :need="monthly" :goals="emergencyGoals"
        :source="fields.slice(0,2).map(f=>values[f.key]!=null?'手动填写':f.source)" />
      <h3>应急金能支持多久？</h3>
      <p>收入暂停时，房租、吃饭和日常账单还要继续支付。单独留一笔能随时取用的钱，可以减少临时借款或被迫赎回基金的需要。</p>
      <p v-if="profile.living>0&&profile.reserve>=0&&profile.required>=0">按每月日常支出 {{money(profile.living)}} 估算，已备 {{money(profile.reserve)}} 可覆盖约 {{(profile.reserve/profile.living).toFixed(1)}} 个月。当前目标 {{money(profile.required)}}，约 {{(profile.required/profile.living).toFixed(1)}} 个月。未计单列的还款等支出，可按实际需要调整。</p>
      <aside class="emergency">
        <div class="reserve" v-if="profile.required>0 && profile.reserve>=0">
          <progress aria-label="应急金完成进度" :max="profile.required" :value="Math.max(0,profile.reserve)"></progress>
          <b>{{Math.min(100,Math.floor(profile.reserve/profile.required*100))}}%</b>
        </div>
        <div class="bar">
          <button v-for="n in [3,6]" :key="n" type="button" :aria-pressed="coverage===n && (!linked||compareCoverage) && values.required==null"
            @click="chooseCoverage(n)">{{n}} 个月 · {{money(emergencyTarget(profile.living,n))}}</button>
        </div>
        <p>上方按月支出 × 月数试算。收入恢复需要更久时可比较 6 个月方案。达标仅指当前目标，缺口未自动扣除。</p>
        <details class="help"><summary>如何设置应急金目标？</summary>
          <p>可直接修改上方目标。收入不稳定时可试算 6 个月。新目标默认用约一年补足，可调整日期。</p>
        </details>
        <template v-if="Number.isSafeInteger(gap) && profile.required>0 && profile.reserve>=0">
          <b>已备 {{money(profile.reserve)}} · {{gap?'还差 '+money(gap):'已达标'}}</b>
          <label class="account"><input type="checkbox" v-model="deductEmergency"/>从可用余额扣除已备金额，若应急账户已排除请取消勾选</label>
          <button v-if="linked&&compareCoverage" @click="compareCoverage=false;delete values.required">恢复已关联目标</button>
          <p v-if="linked">已关联 {{emergencyGoals.length}} 个应急目标，合计 {{money(linkedTarget)}}。支出变化后，确认同步才会修改储蓄目标。</p>
          <p v-if="emergencyGoals.length>1">已合并计算进度，请在规划中心分别管理。</p>
          <template v-else-if="gap || linked">
            <label>预计存够日期<input type="date" v-model="deadline"/></label>
            <p v-if="profile.reserve>profile.required">目标低于已存金额，原记录会保留。</p>
            <p v-else-if="!(Date.parse(deadline)>Date.now())">请选择未来日期。</p>
            <p v-else>每月约存 <b>{{money(monthly)}}</b>，同步后计入每月储蓄目标。{{values.savings!=null||values.cash!=null?'手填的储蓄或闲钱将保留，恢复自动估算后才会联动。':''}}</p>
            <button type="button" :disabled="!canSave" @click="saveEmergency">{{linked?'更新应急金目标':'加入储蓄目标'}}</button>
          </template>
        </template>
        <p role="status" v-if="notice">{{notice}}</p>
        <router-link v-if="linked" :to="{path:'/planner',query:{tab:'goals'}}">登记储蓄进度 ↗</router-link>
      </aside>
      <details v-if="home" class="ledger">
        <summary>闲钱怎么算？计入 {{accounts.filter(a=>a.used).length}} 个账户，共 {{money(balance)}} · 核对账户</summary>
        <p v-if="estimate">可用余额 {{money(balance)}} − 预计剩余开销 {{money(estimate.remaining)}} − 本月储蓄 {{money(profile.savings)}} <span v-if="savedGoals && deductSaved">− 目标已存 {{money(savedGoals)}}</span> − 其他支出 {{money(profile.extra)}} − 已备应急金 {{money(deductEmergency?profile.reserve:0)}}，估算闲钱 <b>{{money(estimate.cash)}}</b>（最低为 0）。</p>
        <p>本期已花 {{money(spent)}}。月支出减去已花金额后，与待付 {{money(planned)}} 取较大值，假定待付已包含在月支出内。额外待付或还款请补到其他支出。未到账收入不计入余额。</p>
        <p>按账户名称初筛，已扣除豁免金额。请取消勾选不能动用的资金，负债账户不计入余额。应急金单独核算。</p>
        <label v-if="savedGoals" class="account"><input type="checkbox" v-model="deductSaved"/>扣除目标已存的 {{money(savedGoals)}}，若已单独排除请取消勾选</label>
        <label v-for="a in accounts" :key="a.id" class="account">
          <input type="checkbox" :checked="a.used" :disabled="!a.selectable"
            @change="include[a.id]=!a.used"/>
          {{a.name}} · {{a.selectable?money(a.amount):'不计入'}}
        </label>
        <p v-if="!accounts.length">未找到账户，可手填当前闲钱。</p>
      </details>
      </section>
      <section class="step">
      <h3><i>3</i>确认资金用途和风险承受能力</h3>
      <div class="grid">
        <label>是否有逾期或高息债务<select v-model="debt"><option value="">请选择</option><option value="priority">有或不确定</option><option value="clear">没有</option></select></label>
        <label>这笔闲钱多久不用<select v-model="horizon"><option value="">请选择</option><option value="soon">随时用或不确定</option><option value="short">不到一年</option><option value="medium">一年至不足五年</option><option value="long">至少五年</option></select></label>
        <label>能接受的本金波动<select v-model="risk"><option value="">请选择</option><option value="none">不能亏损</option><option value="small">只接受小幅波动</option><option value="moderate">接受一定亏损</option><option value="large">接受较大且持续的亏损</option></select></label>
      </div>
      <div class="stress">
        <button type="button" role="switch" :aria-checked="stressEnabled" @click="stressEnabled=!stressEnabled">
          <span aria-hidden="true"></span>启用收入压力测试
        </button>
        <small>仅作风险提示，不改变基金筛选结果。</small>
      </div>
      <p v-if="loading">正在核对收支和账户…</p>
      <p v-else-if="!result">请核实所有金额和选项。日常支出须大于 0，应急金可留空，其他金额非负，最多两位小数。</p>
      <button v-if="!ready" :disabled="!result||loading" @click="checked=true">已核对预留金额，开始评估</button>
      </section>
      <section v-if="ready" class="step">
        <h3><i>4</i>查看试算结果</h3>
        <div class="metrics" aria-live="polite">
          <div>预计月结余<b>{{money(ready.monthly)}}</b></div>
          <div>应急金缺口<b>{{profile.required?money(ready.gap):'未设目标'}}</b></div>
          <div>当前闲钱筛选参考额<b>{{money(ready.limit)}}</b></div>
        </div>
        <p>预计月结余 = 预计月收入 − 日常支出 − 储蓄 − 其他支出</p>
        <aside v-if="stressEnabled" aria-live="polite">
          <template v-if="stress!=null">
            <strong>极端情况下月结余　{{money(stress)}}</strong>
            <p>假设月收入降至近三个月记录中的最低值 {{money(low)}}，支出和储蓄保持不变。漏记收入可能使结果偏低。</p>
            <b v-if="stress<=0">这种情况下没有额外结余，请留意收入波动。</b>
          </template>
          <span v-else>{{ low==null?'历史收入记录不足，暂时无法做压力测试。':'历史最低月收入不低于预计月收入，暂无更低的收入情景。' }}</span>
        </aside>
        <aside v-if="ready.gap">
          <strong>应急金还差 {{money(ready.gap)}}</strong>
          <p>这里只提醒你留好备用金，不会把缺口再从当前闲钱里扣除，也不会因此停止筛选。</p>
        </aside>
        <template v-if="ready.reasons.length">
          <h3>为什么本次筛选参考额是 0 元？</h3>
          <ul><li v-for="why in ready.reasons" :key="why">{{why}}</li></ul>
          <div class="bar"><button @click="emit('plan')">调整月度规划</button>
          </div>
        </template>
        <template v-else>
          <div v-if="!ready.forecastOnly" class="bar">
            <button :aria-pressed="!forecast" @click="forecast=false">当前闲钱</button>
            <button :aria-pressed="forecast" @click="forecast=true">未来结余定投</button>
          </div>
          <aside v-if="forecast" class="recurring">
            <h3>未来月结余 · 定投方案预览</h3>
            <p v-if="ready.forecastOnly">当前闲钱为 0 元，已按预计月结余 {{money(ready.monthly)}} 预览未来方案。今天没有可投入的闲钱。</p>
            <p>先用预计月结余的 20% 举例，留出其余资金应对收支变化。可修改每月金额，基金排名会同步更新。</p>
            <div class="grid">
              <label>每月定投模拟金额（元）<input v-model="payment" inputmode="decimal" maxlength="14" aria-label="每月定投模拟金额"/></label>
              <label>模拟周期<select v-model.number="duration"><option :value="3">3 个月</option><option :value="6">6 个月</option><option v-if="horizon!=='short'" :value="12">12 个月</option></select></label>
            </div>
            <template v-if="recurring">
              <div class="metrics" aria-live="polite">
                <div>每月一次<b>{{money(recurring.payment)}}</b></div>
                <div>{{duration}} 个月累计本金<b>{{money(recurring.total)}}</b></div>
                <div>每月预计还剩<b>{{money(recurring.remaining)}}</b></div>
              </div>
              <p>从下次收入到账后开始模拟，每月先核对生活费、还款和储蓄。实际闲钱不足时跳过当月，不补扣。累计本金按每期足额计算，不含费用或收益。</p>
              <p>以下基金为备选，月金额是整份方案的总额。请核对平台是否支持定投、每期最低金额和赎回时间。此处不会发起扣款。</p>
            </template>
            <p v-else role="alert">请填写大于 0 且不超过月结余 {{money(ready.monthly)}} 的金额，最多两位小数。</p>
          </aside>
          <p v-else>筛选参考额取预计月结余与当前闲钱的较小值，用于核对起购门槛。</p>
          <template v-if="screeningLimit>0">
          <div class="bar"><button :aria-pressed="selected==='all'" @click="chosen=''">综合推荐</button><button v-for="k in ready.kinds" :key="k" :aria-pressed="selected===k" @click="chosen=k">{{funds[k].kind}}</button></div>
          <p v-if="fund">{{fund.why}} {{fund.risk}}</p>
          <FundMatches v-if="selected" :kinds="ready.kinds" :kind="selected" :risk="risk" :horizon="horizon"
            :limit="screeningLimit" :forecast="forecast" :monthly="ready.monthly" :cash="profile.cash"
            @choices="choices=$event" @replay="showReplay" @change="candidates=$event" @compare="compare"/>
          <div ref="replayBox" style="scroll-margin-top:85px">
            <FundReplay :choices="choices" :initial="replayId" :limit="forecast?0:ready.limit"
              :payment="forecast?recurring?.payment:0" :duration="duration"/>
          </div>
          </template>
          <p>在基金管理人或有资质的销售平台完成风险测评，按代码核对全称与份额。阅读产品资料，比较费用、最低申购额、赎回限制和到账日。风险不匹配或资金用途改变时暂停。</p>
          <button @click="openNews(true)">分析与该类基金相关的资讯 →</button>
          <p>自动匹配与{{focus}}相关的资讯，并将选中文章和分析问题发送给 AI，不发送账本或模拟金额。</p>
        </template>
        <div class="bar"><button v-if="!busy" @click="explain">请 AI 复核风险</button><button v-else @click="stop">停止</button></div>
        <p>仅发送结余、缺口、试算数据、期限、风险偏好、限制因素及公开候选资料，不发送账单明细。</p>
        <article v-if="report||busy" class="report" role="status"><CoachText :text="report||'正在分析…'"/></article>
      </section>
    </div>
    <FundCompare v-if="section===2" :initial="selected" :preselected="comparison"/>
    <InvestmentNews v-if="section===1" :focus="focus" :kinds="newsKinds" :auto="autoNews"/>
  </section>
</template>
<style scoped>
.invest{line-height:1.7;overflow-wrap:anywhere}
.bar,.metrics{display:flex;flex-wrap:wrap;gap:9px;align-items:center;margin:12px 0}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(190px,100%),1fr));gap:10px}
button,input,select{font:inherit;color:inherit;background:var(--color-bg-container,#fff);border:1px solid var(--color-border,#ddd);border-radius:10px;padding:9px 11px;box-sizing:border-box}
input,select{display:block;width:100%;margin-top:4px;min-width:0;font-size:16px}
button{font-weight:600;cursor:pointer}
button[aria-pressed=true],button:not([aria-pressed]){color:white;background:var(--theme-primary,#5455c9);border-color:transparent}
button:disabled{opacity:.55}
article,.metrics{padding:14px;border-radius:12px;background:var(--color-bg-container,#fff)}
.metrics div{flex:1;min-width:100px}.metrics b{display:block;font-size:18px;font-variant-numeric:tabular-nums}
p{color:var(--color-text-secondary);margin:8px 0 12px}b{color:var(--color-text-primary)}
h3{font-size:16px;margin:10px 0 5px}
a{color:var(--theme-primary,#5455c9)}
.report{white-space:pre-wrap}
.stress{display:flex;align-items:center;gap:6px 12px;flex-wrap:wrap;margin:14px 0}
.stress small{color:var(--color-text-secondary);font-size:12px}
.stress button[role=switch]{display:flex;align-items:center;gap:8px;color:inherit;background:transparent;border:0;padding:5px 0}
.stress span{display:flex;align-items:center;width:34px;height:20px;background:#848b9a;border-radius:12px}
.stress span:before{content:'';width:14px;height:14px;border-radius:50%;background:white;margin-left:3px}
.stress [aria-checked=true] span{background:var(--theme-primary,#5455c9)}
.stress [aria-checked=true] span:before{margin-left:17px}
aside{padding:12px 14px;border-left:3px solid var(--theme-primary,#5455c9);background:var(--color-bg-container,#fff);border-radius:8px;margin-bottom:10px}
aside p{margin:4px 0}
.invest button.clear{background:transparent;color:var(--color-text-secondary);font-size:12px;padding:4px 8px;border:1px solid var(--color-border,#ddd)}
.grid small{font-size:12px;color:var(--color-text-secondary)}
.invest button.revert{margin-top:4px;color:var(--theme-primary,#5455c9)}
.ledger{margin:14px 0;padding:12px;border-radius:12px;background:var(--color-bg-container,#fff)}
.ledger summary{cursor:pointer;color:var(--theme-primary,#5455c9);font-weight:600}
.account{display:flex;align-items:center;gap:8px;padding:5px 0}
.account input{width:17px;height:17px;margin:0;flex-shrink:0}
.emergency{margin-top:16px}
.emergency input[type=date]{width:fit-content;max-width:100%}
.emergency a{display:block;margin-top:8px}
.step,.tools,.invest>section{padding:clamp(12px,2cqi,22px);margin:12px 0;border:1px solid var(--color-border,#ddd);border-radius:18px;background:var(--color-bg-card,#fff)}
.step h3{display:flex;align-items:center;gap:10px;margin:0 0 12px;font-size:17px}
.step h3 i{font-style:normal;font-size:15px;color:white;background:var(--tint,#8263c9);border-radius:10px;width:30px;height:30px;line-height:30px;text-align:center;flex-shrink:0}
.tools{padding:6px;gap:5px}
.tools button{flex:1;min-height:46px;border:none;background:none;font-size:14px;padding:8px 4px}
.tools button[aria-pressed=true]{background:var(--theme-primary,#625cc4)}
.reserve{display:flex;align-items:center;gap:12px;color:var(--theme-primary-text)}
progress{flex:1;width:100%;height:12px;accent-color:#24a890}
.step .grid>*,.metrics>div{min-width:0;border-radius:12px;padding:12px;background:color-mix(in srgb,var(--tint,#8263c9) 6%,transparent)}
.step .grid>*,.step p,.step label{font-size:14px}
.step .grid small{display:block;line-height:1.6;margin-top:5px}
.step .metrics{padding:0;align-items:stretch}
.metrics>div{min-width:min(154px,100%);font-size:14px}
.step .emergency{margin:0;padding:0;border:none;background:none}
.help,.ledger{background:var(--theme-primary-soft,#eef3ff);padding:10px 12px;border-radius:12px;font-size:14px;margin-top:10px}
.help summary{cursor:pointer;color:var(--theme-primary-text)}
@container(max-width:520px){.tools button{font-size:clamp(12px,3.6cqi,14px);line-height:1.4;text-wrap:balance}.step h3{font-size:16px}.step .grid>*{padding:9px}.metrics>div{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:6px}}
@container (min-width:310px) and (max-width:520px){
 .step .amounts{grid-template-columns:repeat(2,minmax(0,1fr));gap:7px}
 .step .amounts>div{padding:8px;display:flex;flex-direction:column}
 .amounts label{display:flex;flex-direction:column;justify-content:space-between;flex:1;font-size:13px}
 .amounts>div:last-child:nth-child(odd){grid-column:1/-1}
 .amounts input{padding:9px 6px}
 .amounts small{line-height:1.5}
}
</style>
