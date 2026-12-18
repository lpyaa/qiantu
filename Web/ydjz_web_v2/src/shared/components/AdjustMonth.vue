<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {months,saveMonth,savedIn,ready,savingPlanning,type MonthlyRecord} from '../stores/planning'
import {month,today,ledger,budget,due,scan,checked,busy,error} from '../stores/pulse'
import {cash} from '../utils/audit'
import {cents} from '../utils/coach'
import {rebalance} from '../utils/rebalance'
import Explanation from './Explanation.vue'
const emit=defineEmits<{saved:[]}>()
const plan=computed(()=>months.value.find(p=>p.month===month.value))
const base=computed(()=>plan.value?.budget??(budget.value?.configured&&budget.value.cycleStart===month.value+'-01'?cents(budget.value.budget):null))
const open=ref(false),status=ref(''),cap=ref(''),income=ref(''),saving=ref(''),version=ref(0)
const edits=ref<Record<string,string>>({})
const categoryLimits=computed(()=>{
  if(plan.value&&Object.keys(plan.value.categories).length)return plan.value.categories
  const limits:Record<string,number>={}
  if(budget.value?.cycleStart===month.value+'-01'){
    for(const c of budget.value.categories||[]){
      if(!c.typeName)continue
      const paths=[...new Set(ledger.value.filter(f=>f.handle===1&&f.tname?.endsWith('/'+c.typeName)).map(f=>f.tname))]
      if(paths.length<=1)limits[paths[0]||c.typeName]=cents(c.amount)
    }
  }
  return limits
})
const amount=computed(()=>open.value?cents(cap.value):base.value)
const metrics=computed(()=>rebalance(today.value,ledger.value,due.value,categoryLimits.value,amount.value||0))
const draft=computed(()=>Object.fromEntries(metrics.value.categories.map(c=>[c.name,edits.value[c.name]==null?c.target:cents(edits.value[c.name])])))
const sum=computed(()=>Object.values(draft.value).reduce((s,n)=>s+n,0))
const summary=computed(()=>JSON.stringify({任务:'本月剩余天数规划',本月收入:cash(metrics.value.row.income),实际支出:cash(metrics.value.row.expense),
  生活预算:cash(amount.value),预算内已用:cash(metrics.value.spent),待付:cash(metrics.value.pending),剩余天数含今日:metrics.value.days,
  储蓄目标:cash(cents(saving.value)),已确认存入:cash(savedIn(month.value)),分类原额度与已用:metrics.value.categories.slice(0,12).map(c=>[c.name.slice(0,40),cash(c.limit),cash(c.used)])}))
const yuan=(n:number)=>(n/100).toFixed(2)
function begin(){
  version.value=plan.value?.version||0
  income.value=plan.value?yuan(plan.value.income):''
  cap.value=base.value==null?'':yuan(base.value)
  saving.value=plan.value?yuan(plan.value.saving):''
  edits.value={};open.value=true;status.value=''
  void scan()
}
watch(cap,()=>edits.value={})
async function apply(){
  if(!ready.value||busy.value||error.value||!checked.value)return
  const last=JSON.stringify(metrics.value)
  await scan()
  if(error.value||!ready.value||last!==JSON.stringify(metrics.value)){status.value='账单或待付已更新，请重新核对后确认';return}
  if((plan.value?.version||0)!==version.value){status.value='本月计划已变更，请取消后重新核对';return}
  if(!(amount.value>0&&cents(income.value)>0&&cents(saving.value)>=0)){status.value='请核对收入、生活预算和储蓄目标';return}
  if(!Object.values(draft.value).every(n=>n>=0)||sum.value>amount.value){status.value='请核对分类金额，合计不得超过生活预算';return}
  if(Object.keys(draft.value).some(k=>!k.trim())){status.value='请核对分类名称';return}
  const record:MonthlyRecord={month:month.value,version:version.value,income:cents(income.value),budget:amount.value,
    saving:cents(saving.value),confirmed:savedIn(month.value),floor:plan.value?.floor||0,categories:draft.value,advice:plan.value?.advice||''}
  try{await saveMonth(record);status.value='已更新本月执行计划。账本预算和账户余额未改动。';open.value=false;emit('saved')}
  catch(e){status.value=e instanceof Error?e.message:'请刷新后重试'}
}
</script>
<template>
<section class="adjust">
  <b>本月执行偏差 · {{month}}</b>
  <p v-if="error">{{error}}</p>
  <template v-if="checked&&amount>0">
    <p>预算内已用 {{cash(metrics.spent)}} · 本月未完成待付 {{cash(metrics.pending)}} · {{metrics.remaining<0?'缺口':'可安排'}} {{cash(Math.abs(metrics.remaining))}}</p>
    <p>按当前日均推算月底含待付 {{cash(metrics.forecast)}}，{{metrics.forecast>amount?'预计超出':'预计剩余'}} {{cash(Math.abs(metrics.forecast-amount))}}。含今天还剩 {{metrics.days}} 天，建议每天最多再花 {{cash(metrics.daily)}}。</p>
    <p v-if="metrics.remaining<0">暂停新增可选开支，先核实待付和可推迟项目。提高计划额度不会增加收入。</p>
  </template>
  <p v-else-if="!open">设置自然月生活预算后可查看偏差。跨月账本预算不直接套用。</p>
  <button v-if="!open" @click="begin">{{plan?'重新规划本月剩余开支':'制定本月执行计划'}}</button>
  <template v-else>
    <label>预计收入（元）<input v-model="income" inputmode="decimal"/></label>
    <label>生活预算（元）<input v-model="cap" inputmode="decimal"/></label>
    <label>储蓄目标（元）<input v-model="saving" inputmode="decimal"/></label>
    <p v-if="cents(income)>0&&amount+cents(saving)>cents(income)">若用满预算，收入可能不足以覆盖储蓄目标，请核对。</p>
    <p v-if="metrics.pending">待付核实后请及时关联流水，避免重复预留。</p>
    <template v-if="metrics.categories.length">
      <p>先预留待付，再按各分类剩余额度分摊。下方可调整整月额度，修改总预算会重新试算。</p>
      <label v-for="c in metrics.categories" :key="c.name">
        <span>{{c.name}} · 原 {{cash(c.limit)}} · 已用 {{cash(c.used)}}<b v-if="c.used>c.limit"> 超出 {{cash(c.used-c.limit)}}</b></span>
        <input :value="edits[c.name]??yuan(c.target)" inputmode="decimal" @input="edits[c.name]=($event.target as HTMLInputElement).value"/>
      </label>
      <p>分类计划合计 {{Number.isFinite(sum)?cash(sum):'请核对金额'}}</p>
    </template>
    <Explanation v-if="checked&&amount>0&&!error" :summary="summary" adjust/>
    <p>AI 仅接收本月收支与分类汇总。采纳只更新自然月计划，原 AI 建议保留备查，不修改账本预算。</p>
    <button :disabled="busy||savingPlanning||!!error||!ready||!checked" @click="apply">确认采纳本月调整</button>
    <button @click="open=false">取消</button>
  </template>
  <p role="status">{{status}}</p>
</section>
</template>
<style scoped>
.adjust{padding:14px;margin:12px 0;border:1px solid var(--color-border,#dde4ef);border-radius:14px;line-height:1.6;font-size:15px}
label{display:flex;justify-content:space-between;align-items:center;gap:6px;flex-wrap:wrap;margin:7px 0}input,button{font:inherit;max-width:100%;padding:7px;border:1px solid var(--color-border,#dde4ef);border-radius:8px;color:inherit;background:var(--color-bg-card,#fff)}input{width:115px}button{cursor:pointer;color:var(--theme-primary-text,#4258c8);margin:5px 6px 5px 0}
</style>