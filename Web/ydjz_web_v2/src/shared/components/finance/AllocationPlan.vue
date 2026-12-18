<script setup lang="ts">
import {computed,ref,watch,onBeforeUnmount,onDeactivated} from 'vue'
import {askCoach} from '@shared/api/financeReaderAI'
import {distribute} from '@shared/utils/financialModels'
import {monthlyNeed,type Profile,type SavingsGoal} from '@shared/utils/investment'
import {cents} from '@shared/utils/coach'
const props=defineProps<{records?:{month:string;income:number;expense:number;count:number}[];profile:Profile;months:number;low?:number;need:number;goals:SavingsGoal[];source:string[]}>()
const money=(n:number)=>'¥'+(n/100).toFixed(2)
const ai=ref<{months:number;share:number;bucket:string;why:string;emergency:string}>()
const busy=ref(false),error=ref('')
const embedded=computed(()=>props.goals.reduce((sum,g)=>sum+monthlyNeed(cents(g.target),cents(g.current),g.deadline),0))
const data=computed(()=>{
  const p=props.profile
  if(!p.income||!p.living||![p.income,p.living,p.extra,p.savings,p.reserve,p.required,props.need,embedded.value].every(n=>Number.isSafeInteger(n)&&n>=0))return
  return {任务:'月收入分配',记账月份数:props.months,完整月记录:props.records?.filter(r=>r.count).map(r=>({月份:r.month,已记收入:money(r.income),已记支出:money(r.expense)})),收支来源:props.source,月收入:money(p.income),月支出:money(p.living),其他支出:money(p.extra),
    最低月收入:props.low==null?undefined:money(props.low),应急目标:money(p.required),已备:money(p.reserve),每月应急所需:money(props.need),
    其余储蓄:money(Math.max(0,p.savings-embedded.value)),债务状态:p.debt,用款期限:p.horizon,风险偏好:p.risk}
})
const plan=computed(()=>{
  if(!data.value)return
  const p=props.profile
  return distribute(p.income,p.living,p.extra,p.savings,embedded.value,props.need,ai.value?.share||0)
})
const rows=computed(()=>{
  const p=props.profile,a=plan.value
  if(!a)return []
  return [
    {name:'日常生活',v:p.living,why:'按核对后的整月开销，先保证吃住通勤。'},
    {name:'其他固定支出',v:p.extra,why:'留给未计入日常开销的还款等支出。'},
    {name:'应急金',v:a.reserve,why:'按目标缺口和期限补足，达标后停止。'},
    {name:'既定储蓄',v:a.goals,why:'用于应急金之外的储蓄计划。'},
    {name:ai.value?.bucket,v:a.long,why:'从完成上述安排后的余款中另存 '+ai.value?.share+'%。'},
    {name:'机动留存',v:a.buffer,why:'应对月内支出波动，月底再核对。'}
  ].filter(r=>r.v>0)
})
let controller:AbortController
function reset(){controller?.abort();busy.value=false;ai.value=undefined;error.value=''}
watch(()=>JSON.stringify(data.value),reset,{flush:'sync'})
onBeforeUnmount(reset)
onDeactivated(reset)
async function generate(){
  reset()
  const req=controller=new AbortController()
  busy.value=true
  let raw=''
  try{
    await askCoach(JSON.stringify(data.value),'请按收支和目标推荐分类、剩余资金比例与应急覆盖月数。只返回 JSON，字段为 months、share、bucket、why、emergency。',req.signal,t=>raw+=t)
    if(req.signal.aborted)return
    const r=JSON.parse(raw.slice(raw.indexOf('{'),raw.lastIndexOf('}')+1))
    if(![3,6].includes(r.months)||!Number.isInteger(r.share)||r.share<0||r.share>100||
      !['近期大额开销','长期储备','还款准备','机动留存'].includes(r.bucket)||
      ![r.why,r.emergency].every(v=>typeof v==='string'&&v.trim()))throw Error()
    if(r.bucket==='机动留存')r.share=0
    ai.value=r
  }catch{if(!req.signal.aborted)error.value='AI 未返回可核对的方案，当前保留基础测算，请稍后重试。'}
  finally{if(!req.signal.aborted)busy.value=false}
}
</script>
<template>
<div v-if="plan" class="income-plan">
  <strong>{{ai?'AI 建议':'基础测算'}} · 每月分 {{rows.length}} 类</strong>
  <p>月收入 {{money(profile.income)}}，扣除生活与其他支出后可安排 {{money(plan.available)}}。每月储蓄按包含已关联应急目标计算。</p>
  <div class="strip"><i v-for="r in rows" :key="r.name" :style="{flex:r.v}"></i></div>
  <div class="row" v-for="r in rows" :key="r.name"><b>{{r.name}}</b><span>{{r.why}}</span><strong>{{money(r.v)}} / 月</strong></div>
  <p v-if="plan.shortfall" role="alert">按当前计划每月仍缺 {{money(plan.shortfall)}}。先保留日常和固定支出，再补应急金，其余目标需延后或下调。</p>
  <p v-if="ai">{{ai.why}}</p>
  <p v-if="ai"><b>AI 建议比较 {{ai.months}} 个月 · {{money(profile.living*ai.months)}}</b><br/>{{ai.emergency}} 目前仍按你设置的目标分配，可在下方切换后重算。</p>
  <button :disabled="busy" @click="generate">{{busy?'正在分析收支…':ai?'重新推荐分配方案':'让 AI 推荐每月分配方案'}}</button>
  <small>只发送收支、目标与偏好汇总，不发送流水。金额由系统核算，不自动转账或修改目标。</small>
  <p v-if="error" role="alert">{{error}}</p>
</div>
<p v-else>请核对月收入、日常开销、储蓄金额和应急目标日期后生成分配方案。</p>
</template>
<style scoped>
.income-plan{line-height:1.65;margin-bottom:18px;container-type:inline-size}
.strip,.row{display:flex;gap:3px}.strip i,.row:before{background:var(--c);border-radius:6px;height:10px}
.row:before{content:'';width:10px;flex:none}
.row{align-items:center;gap:10px;flex-wrap:wrap;padding:10px 0;border-bottom:1px solid var(--color-border)}
.row span,p,small{color:var(--color-text-secondary);font-size:13px}.row strong{margin-left:auto}
.row,i{--c:#657ae9}.row:nth-child(6n+5),i:nth-child(2){--c:#ca832b}.row:nth-child(6n+6),i:nth-child(3){--c:#208e80}.row:nth-child(6n+1),i:nth-child(4){--c:#965ace}.row:nth-child(6n+2),i:nth-child(5){--c:#427ea3}.row:nth-child(6n+3),i:nth-child(6){--c:#ba5565}
button{border:0;background:var(--theme-primary,#5366dd);color:white;font:inherit;border-radius:10px;padding:10px;margin:10px 0;cursor:pointer}
small{display:block}@container(max-width:510px){.row span{order:3;width:100%}}
</style>