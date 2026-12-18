<script setup lang="ts">
import {sections} from '@shared/utils/financeDisplay'
import CoachText from './CoachText.vue'
import { computed, ref, watch, onBeforeUnmount, onDeactivated } from 'vue'
import { Sparkles } from 'lucide-vue-next'
import { askCoach } from '@shared/api/financeReaderAI'
import { cents, planScenario, suggestedStep, type monthlyPlan } from '@shared/utils/coach'

const props = defineProps<{
  plan:ReturnType<typeof monthlyPlan>; summary:string; income:number; floor:number; saving:number; budget:number|null
  low?:number; lowMonth?:string; steps:string[]; categories:string[]
}>()
const emit = defineEmits<{step:[name:string]; applyIncome:[amount:number]}>()
const report=ref(''), question=ref(''), followup=ref(''), asked=ref('')
const error=ref(''), busy=ref<'plan'|'follow'|'scenario'|''>('')
const simulated=ref(''), extra=ref(''), scenarioReply=ref(''), scenarioError=ref('')
const scenarioOpen=ref(false)
const amount=(n:number)=>(n/100).toFixed(2)
const money=(n:number)=>(n<0?'−¥':'¥')+amount(Math.abs(n))
const scenarioIncome=computed(()=>simulated.value.trim()?cents(simulated.value):props.income)
const scenario=computed(()=>planScenario(scenarioIncome.value,props.floor,props.saving,props.budget,cents(extra.value)))
const recommended=computed(()=>suggestedStep(followup.value||report.value,props.steps))
const clean=(text:string)=>text.replace(/^#{1,6}\s*/gm,'').replace(/\*\*/g,'')
// 主报告的金额只显示账本与规划函数核算的值，避免模型另算出不一致的周额度。
const labels=['消费习惯','优先调整','储蓄与执行','备选方案']
const parsed=computed(()=>sections(report.value,labels,true))
const actions=computed(()=>[...parsed.value.values()].flat().join('\n'))
const currentRows=computed(()=>{
  if(!props.summary)return []
  const data=JSON.parse(props.summary).消费习惯
  return data.分类.flatMap(item=>{
    const v=item.本月至今
    return v?.[1]?[{name:item.名称,sum:v[0],count:v[1]}]:[]
  }).sort((a,b)=>b.sum-a.sum).slice(0,3)
})
const cards=computed(()=>{
  const {plan,saving,summary}=props
  if(!summary||!plan)return []
  const rows=currentRows.value
  const top=rows[0]
  const gap=plan.savingsGap||plan.budgetGap
  const fallback=[
    top?'本月至今，所列分类中支出最多的是'+top.name+'，共 '+top.count+' 笔，合计 '+money(Math.round(top.sum*100))+'。':'本月还没有分类支出记录。先记录一周的消费金额和用途。',
    top?'下周先核对“'+top.name+'”的明细，区分必要和可延后的支出。周末再核对实际笔数。':'下周给每笔非必要支出加上分类，周末按总额排序，选一项尝试减少。',
    plan.savingsGap?'扣除必要开销后，储蓄目标还差 '+money(plan.savingsGap)+'。先核对必要开销，再调整目标。':saving?'发薪日预留 '+money(saving)+' 用于储蓄，周末核对是否动用了这笔钱。':'目前没有预留储蓄。周末核对收入与必要开销，再确定可留存的金额。',
    gap?'暂缓可延后的消费。'+(plan.budgetGap?'必要开销已超出预算 '+money(plan.budgetGap)+'，请核对预算。':'若仍有缺口，可延长储蓄期限。'):'如果某周超出 '+money(plan.weekly)+'，先从下周可推迟的开销中抵扣差额，避免动用必要生活费。'
  ]
  return labels.map((title,i)=>({title,body:parsed.value.get(title)?.join('\n')||fallback[i],local:!parsed.value.has(title)}))
})
const evidence=computed(()=>{
  if(!props.summary)return []
  const data=JSON.parse(props.summary).消费习惯
  return data.分类.slice(0,3).map(item=>{
    const history=item.各月.flatMap((v,i)=>v?.[1]?[data.历史月份[i]+' '+v[1]+' 笔、'+money(Math.round(v[0]*100))+'（次均 '+money(Math.round(v[2]*100))+'）']:[])
    if(item.本月至今?.[1])history.push('本月至今 '+item.本月至今[1]+' 笔、'+money(Math.round(item.本月至今[0]*100)))
    return item.名称+' · '+history.join(' / ')
  })
})
const suggestions=['哪些消费最值得调整？','按周安排可调整开销','目标太紧时怎么改？']
let controller:AbortController|undefined
function stop(){
  controller?.abort()
  controller=undefined
  if(busy.value==='plan')report.value=''
  if(busy.value==='follow')followup.value=asked.value=''
  if(busy.value==='scenario')scenarioReply.value=''
  busy.value=''
}
function clearScenario(){
  if(busy.value==='scenario')stop()
  scenarioReply.value=scenarioError.value=''
}
function reset(){
  stop()
  report.value=followup.value=question.value=asked.value=error.value=''
  simulated.value=extra.value=''
  scenarioOpen.value=false
  clearScenario()
}
defineExpose({reset,actions,busy})
watch(()=>props.summary,reset,{flush:'sync'})
watch([simulated,extra],clearScenario,{flush:'sync'})
onBeforeUnmount(stop)
onDeactivated(stop)
function toggleScenario(event:Event){
  scenarioOpen.value=(event.target as HTMLDetailsElement).open
  if(!scenarioOpen.value) {
    simulated.value=extra.value=''
    clearScenario()
  }
}
async function generate(kind:'plan'|'follow'|'scenario'){
  if(busy.value || !props.summary) return
  const scenarioMode=kind==='scenario'
  const data=JSON.parse(props.summary)
  let prompt='请生成下月个性化规划。依次以“消费习惯：”“优先调整：”“储蓄与执行：”“备选方案：”开头，每段标题后紧接具体建议。结合真实分类金额和频次指出优先调整项，解释储蓄目标可行性，给出具体行动、备选方案和风险提醒。请引用真实分类名和消费笔数，所有金额由页面展示，正文不写金额或推算节省数。'
  if(scenarioMode){
    const s=scenario.value
    if(!s || !scenarioOpen.value)return
    scenarioError.value=scenarioReply.value=''
    data.可选模拟={模拟收入:money(scenarioIncome.value),额外必要支出:money(cents(extra.value)),扣除必要支出及储蓄后:money(s.afterSaving),弹性额度:money(s.flexible)}
    prompt='只分析我选择的可选模拟，与原规划对比，给出两条具体调整建议。模拟不替代原计划。'
  }else{
    error.value=''
    if(kind==='follow'){
      if(!question.value.trim())return
      asked.value=question.value.trim()
      followup.value=''
      prompt='根据账本及原方案回答追问：'+asked.value
      data.追问=true
      if(actions.value)data.原方案摘要=actions.value.slice(0,1000)
    }else{
      report.value=followup.value=asked.value=question.value=''
    }
    prompt+=' 最后一行写“建议下一步：操作名”，可选操作为'+props.steps.join('、')+'。'
  }
  // 超长分类名或模型文本不得挤掉本次测算和消费记录。
  if(JSON.stringify(data).length>6000)delete data.原方案摘要
  const request=controller=new AbortController()
  busy.value=kind
  const output=scenarioMode?scenarioReply:kind==='follow'?followup:report
  try{
    await askCoach(JSON.stringify(data),prompt,request.signal,part=>{
      if(request===controller)output.value+=part
    })
    if(request===controller && kind==='follow')question.value=''
  }catch(e){
    if(request===controller){
      output.value=''
      const message=e instanceof Error?e.message:'生成失败，请重试'
      if(scenarioMode)scenarioError.value=message
      else error.value=message+' 基础测算仍可使用。'
    }
  }finally{
    if(request===controller){controller=undefined;busy.value=''}
  }
}
</script>

<template>
  <section class="monthly-ai">
    <button class="generate" :disabled="!!busy || !summary" @click="generate('plan')">
      <Sparkles :size="18"/>{{busy==='plan'?'正在生成月度规划…':report?'重新生成方案':'AI 智能生成月度规划'}}
    </button>
    <small v-if="!summary">正在核对账本记录…</small>
    <small v-else>点击后向模型发送规划数字、收支汇总和分类统计，不含逐笔流水。{{ categories.length?'主要分类包括 '+categories.join('、')+'。':'暂无分类记录，将按已填数字分析。' }}</small>
    <div v-if="report" class="report"><strong>AI 个性化规划报告</strong><p v-if="!plan.savingsGap && !plan.budgetGap">按基础测算，每周弹性消费不超过 {{money(plan.weekly)}}，共 {{plan.weeks}} 周。<template v-if="plan.lastDays">最后 {{plan.lastDays}} 天合计 {{money(plan.lastAmount)}}。</template></p>
      <p v-else>请先解决上方测算中的缺口，暂不分配弹性消费。</p>
      <div v-if="currentRows.length" class="ranking">
        <b>本月至今 · 主要分类支出</b>
        <div v-for="row in currentRows" :key="row.name">
          <span>{{row.name}} · {{row.count}} 笔</span>
          <span>{{money(Math.round(row.sum*100))}} · 次均 {{money(Math.round(row.sum*100/row.count))}}</span>
          <progress aria-hidden="true" :value="row.sum" :max="currentRows[0].sum||1"/>
        </div>
      </div>
      <details v-if="evidence.length"><summary>核对主要分类的消费记录</summary>
        <small v-for="line in evidence" :key="line">{{line}}</small>
      </details>
      <div v-if="busy==='plan'" role="status">正在整理分类记录和执行建议…</div>
      <template v-else>
        <CoachText v-if="parsed.get('')" :text="parsed.get('').join('\n')"/>
        <div class="plan-cards">
          <section v-for="card in cards" :key="card.title">
            <b>{{card.title}}</b><span v-if="card.local">按账本与规划补充</span>
            <div>{{card.body}}</div>
          </section>
        </div>
      </template>
      <small>AI 建议供参考。金额和可用额度请以基础测算与账本为准。</small></div>
    <div v-if="asked"><strong>{{asked}}</strong><div class="report" role="status"><CoachText :text="clean(followup) || '正在分析…'"/></div></div>
    <p v-if="error" role="alert">{{error}}</p>
    <div v-if="!busy && (report || followup)" class="actions">
      <button v-for="step in (recommended?[recommended]:steps)" :key="step" @click="emit('step',step)">{{step}} →</button>
    </div>
    <div class="actions">
      <button v-for="q in suggestions" :key="q" @click="question=q">{{q}}</button>
    </div>
    <form @submit.prevent="generate('follow')">
      <input v-model="question" aria-label="向财务管家提问" placeholder="进一步提问，例如哪类消费增长最快？" maxlength="350"/>
      <button v-if="busy && busy!=='scenario'" type="button" @click="stop">停止</button>
      <button v-else :disabled="!!busy || !summary || !question.trim()">进一步提问</button>
    </form>
    <details class="scenario" :open="scenarioOpen" @toggle="toggleScenario">
      <summary>情景模拟（可选）</summary>
      <p>仅在这里试算，不影响正常规划。额外支出按预算内必要开销计算。</p>
      <div class="actions">
        <button v-for="rate in [10,20]" :key="rate" @click="simulated=amount(Math.round(income*(100-rate)/100))">收入减少 {{rate}}%</button>
        <button v-if="low!=null && low<income" @click="simulated=amount(low)">试用历史低点 {{money(low)}}</button>
      </div>
      <small v-if="low!=null && low<income">历史低点取自 {{lowMonth}} 的已记收入，可能存在漏记，仅供比较。</small>
      <div class="inputs">
        <label>模拟收入（元）<input v-model="simulated" inputmode="decimal" :placeholder="amount(income)" /></label>
        <label>突发支出（元）<input v-model="extra" inputmode="decimal" placeholder="0.00" /></label>
      </div>
      <template v-if="scenario">
        <p>扣除必要开销、突发支出和目标储蓄后，{{scenario.afterSaving<0?'还差':'尚余'}} {{money(Math.abs(scenario.afterSaving))}}。可安排弹性消费 {{money(scenario.flexible)}}。</p>
        <p v-if="scenario.budgetLeft!=null && scenario.budgetLeft<0">必要开销已超预算 {{money(-scenario.budgetLeft)}}。</p>
        <div class="actions">
          <button v-if="busy==='scenario'" @click="stop">停止模拟分析</button>
          <button v-else :disabled="!!busy || !summary" @click="generate('scenario')">请 AI 分析此情景</button>
          <button v-if="scenarioIncome>0 && simulated.trim() && scenarioIncome!==income" @click="emit('applyIncome',scenarioIncome)">仅将此收入带入主规划</button>
          <button @click="simulated=extra=''">重置模拟</button>
        </div>
        <div v-if="scenarioReply" class="report"><CoachText :text="clean(scenarioReply)"/></div>
        <p v-if="scenarioError" role="alert">{{scenarioError}}</p>
      </template>
      <p v-else role="alert">请输入非负金额，最多两位小数。</p>
    </details>
  </section>
</template>

<style scoped>
.monthly-ai{margin:16px 0;overflow-wrap:anywhere}
button,input{font:inherit;border-radius:10px;min-height:42px;box-sizing:border-box;padding:8px 12px}
button{background:var(--accent);color:white;border:0;cursor:pointer;font-weight:600}
button:disabled{opacity:.6;cursor:default}
.generate{display:flex;align-items:center;justify-content:center;gap:8px;width:100%;padding:13px}
small,p{display:block;margin:8px 0;color:var(--color-text-secondary)}
.report{white-space:pre-wrap;padding:14px;margin:12px 0;background:var(--color-bg-container);border-radius:12px;line-height:1.85}
strong{display:block;margin:10px 0;color:var(--theme-primary-text)}
.actions,form,.inputs{display:flex;flex-wrap:wrap;gap:8px;margin:12px 0}
.actions button{background:var(--theme-primary-soft);color:var(--theme-primary-text);font-size:14px}
input{min-width:0;width:100%;border:1px solid var(--color-border);color:inherit;background:var(--color-bg-card)}
form input,label{flex:1 1 190px}
form button{flex:1 0 auto}
details{border-top:1px solid var(--color-border);padding-top:12px}
summary{cursor:pointer;font-weight:600}
[role=alert]{color:var(--color-expense)}
.ranking{margin:12px 0}.ranking div{display:flex;justify-content:space-between;flex-wrap:wrap;gap:2px 8px;margin:8px 0}.ranking progress{width:100%;height:8px;accent-color:var(--theme-primary)}
.plan-cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,320px),1fr));gap:10px;margin-top:12px}
.plan-cards section{background:var(--color-bg-card);border-radius:10px;padding:12px;line-height:1.7}
.plan-cards b{color:var(--theme-primary-text)}
.plan-cards span{font-size:12px;margin-left:8px;color:var(--color-text-secondary)}
</style>
