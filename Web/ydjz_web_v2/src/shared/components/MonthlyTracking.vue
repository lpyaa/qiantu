<script setup lang="ts">
import {computed,ref,watch,onActivated,onMounted,onUnmounted} from 'vue'
import DepositForm from './DepositForm.vue'
import AdjustMonth from './AdjustMonth.vue'
import {savedIn,goals,months,saveMonth,ready,refreshPlanning,usePlanning,syncError,legacyGoals,type MonthlyRecord} from '@shared/stores/planning'
import {flowApi} from '@shared/api/flow'
import {cents,diagnose} from '@shared/utils/coach'
import {monthKey} from '@shared/utils/calendarMonth'
import {FLOW_CHANGED_EVENT} from '@shared/utils/flow-details'
import {yuan} from '@shared/services/chat/spending'

const props=defineProps<{draft?:MonthlyRecord; board?:boolean; generating?:boolean}>()
const emit=defineEmits<{restore:[MonthlyRecord]}>()
if(props.board)usePlanning()
const selected=ref('')
const today=monthKey(new Date())
const stored=computed(()=>months.value.find(m=>m.month===selected.value) || months.value.find(m=>m.month===today) || months.value[0])
const editing=ref<MonthlyRecord>()
const updating=ref<MonthlyRecord>()
const progress=ref('')
const status=ref('')
const pending=ref(false)
const actual=ref<ReturnType<typeof diagnose>['rows'][number]>()
const failed=ref(false)
let revision=0
async function load(){
  const id=++revision
  actual.value=undefined;failed.value=false
  const month=stored.value?.month
  if(!month || month>today)return
  try{
    const {data}=await flowApi.getMonthList(3,0,month)
    if(data.code!==0 || !Array.isArray(data.data?.flows))throw Error()
    const now=new Date()
    const end=monthKey(now)+'-'+String(now.getDate()).padStart(2,'0')
    const flows=data.data.flows.filter(f=>f.fdate?.slice(0,10)<=end)
    if(id===revision)actual.value=diagnose([{month,flows}]).rows[0]
  }catch{if(id===revision)failed.value=true}
}
watch(()=>stored.value?.month,()=>{updating.value=undefined;load()},{immediate:true})
onMounted(()=>window.addEventListener(FLOW_CHANGED_EVENT,load))
onActivated(load)
onUnmounted(()=>window.removeEventListener(FLOW_CHANGED_EVENT,load))
const counted=computed(()=>actual.value?[...actual.value.budgetSpending.values()].reduce((s,v)=>s+v,0):0)
const rows=computed(()=>{
  const p=stored.value, r=actual.value
  if(!p||!r)return []
  const result=[{name:'收入',target:p.income,amount:r.income,limit:false}]
  if(p.budget!=null)result.push({name:'预算内消费',target:p.budget,amount:counted.value,limit:true})
  for(const [name,target] of Object.entries(p.categories)){
    let amount=0
    for(const [path,value] of r.budgetSpending)if(path===name||path.startsWith(name+'/'))amount+=value
    result.push({name,target,amount,limit:true})
  }
  result.push({name:'已确认储蓄',target:p.saving,amount:p.confirmed,limit:false})
  return result
})
const original=computed(()=>months.value.find(m=>m.month===props.draft?.month))
function review(){
  if(!props.draft)return
  status.value=''
  editing.value={...props.draft,version:original.value?.version||0,confirmed:savedIn(props.draft.month),categories:{...props.draft.categories}}
}
async function persist(record:MonthlyRecord){
  if(pending.value)return
  pending.value=true
  try{
    await saveMonth(record)
    selected.value=record.month
    editing.value=updating.value=undefined
    status.value='已同步到账号，未修改账本预算或余额。'
  }catch(e){status.value=e instanceof Error?e.message:'保存失败，请刷新后重试'}
  finally{pending.value=false}
}
function confirmProgress(){
  const value=cents(progress.value)
  if(!progress.value.trim() || !(value>=0)) {status.value='请填写有效的累计储蓄金额';return}
  persist({...updating.value,confirmed:value})
}
watch(()=>JSON.stringify(props.draft),()=>{editing.value=undefined})
</script>
<template>
  <AdjustMonth v-if="board" @saved="selected=today;load()"/>
  <section class="tracking" v-if="!board || months.length || goals.length || legacyGoals.length || syncError">
    <template v-if="board">
      <div class="line"><strong>储蓄目标</strong><router-link to="/planner?tab=goals">管理目标 ↗</router-link></div>
      <p v-if="legacyGoals.length">有本机旧目标，请在管理目标中核对并合并。</p>
      <p v-if="syncError">{{syncError}}</p>
      <div v-for="g in goals" :key="g.id">
        <div class="line"><span>{{g.name}} · {{g.deadline}}</span><span>{{yuan(cents(g.current))}} / {{yuan(cents(g.target))}}</span></div>
        <progress :value="g.current" :max="g.target"></progress>
      </div>
    </template>
    <button v-if="draft && !editing" :disabled="!ready||generating" @click="review">{{original?'调整已保存的下月计划':'采纳并保存为下月计划'}}</button>
    <div v-if="editing" class="snapshot">
      <strong>{{editing.month}} · 确认保存</strong>
      <p>收入 {{yuan(editing.income)}} · 必要开销 {{yuan(editing.floor)}} · 储蓄目标 {{yuan(editing.saving)}} · 生活预算 {{editing.budget==null?'未设':yuan(editing.budget)}}</p>
      <p v-for="(n,key) in editing.categories" :key="key">{{key}} {{yuan(n)}}</p>
      <p>{{editing.advice?'包含当前 AI 报告。':'仅保存数字计划。'}}{{editing.version?'将替换该月原方案，已确认的储蓄进度保留。':''}}不会改动本期预算。</p>
      <button @click="persist(editing)" :disabled="pending">确认保存计划</button>
      <button @click="editing=undefined" :disabled="pending">取消</button>
    </div>
    <p role="status">{{status}}</p>
    <DepositForm v-if="goals.length"/>
    <AdjustMonth v-if="!board" @saved="selected=today;load()"/>

    <div v-if="stored">
      <div class="line"><strong>我的月度计划</strong>
        <select aria-label="计划月份" :value="stored.month" @change="selected=($event.target as HTMLSelectElement).value">
          <option v-for="p in months" :key="p.month">{{p.month}}</option>
        </select>
      </div>
      <p>按自然月跟踪 · 收入 {{yuan(stored.income)}} · 必要支出 {{yuan(stored.floor)}} · 生活预算 {{stored.budget==null?'未设':yuan(stored.budget)}} · 储蓄目标 {{yuan(stored.saving)}}</p>
      <p v-if="stored.month>today">尚未开始，到该月后按实际流水跟踪。</p>
      <p v-else-if="failed">流水读取失败，无法核对执行进度。</p>
      <template v-else-if="actual">
        <p>实际支出 {{yuan(actual.expense)}} · 实际结余 {{yuan(actual.income-actual.expense)}}</p>
        <div v-for="r in rows" :key="r.name">
          <div class="line"><span>{{r.name}}</span><span>{{yuan(r.amount)}} / {{yuan(r.target)}}
            <b v-if="r.limit && r.amount>r.target">超出 {{yuan(r.amount-r.target)}}</b>
            <span v-else-if="r.target"> · {{Math.floor(r.amount/r.target*100)}}%</span></span></div>
          <progress v-if="r.target" :value="r.amount" :max="r.target"></progress>
        </div>
        <p>累计已存包含分配到目标的存入和手动确认的其他储蓄，不含未确认的账面结余。</p>
        <button v-if="!updating" @click="updating=stored;progress=(stored.confirmed/100).toFixed(2)">确认本月已存金额</button>
        <div v-else><input v-model="progress" aria-label="本月累计已存" inputmode="decimal"/><button :disabled="pending" @click="confirmProgress">保存进度</button><button @click="updating=undefined">取消</button></div>
      </template>
      <details v-if="stored.advice"><summary>查看已采纳的 AI 报告</summary><div class="text">{{stored.advice}}</div></details>
      <button v-if="!board" @click="emit('restore',stored)">带入下月试算</button>
      <button @click="refreshPlanning();load()">刷新进度</button>
    </div>
  </section>
</template>
<style scoped>
.tracking{margin:14px 0;border:1px solid var(--color-border);background:var(--color-bg-card);border-radius:14px;padding:16px;color:var(--color-text-primary);font-size:14px;line-height:1.65;overflow-wrap:anywhere}
.line{display:flex;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-top:8px}
progress{width:100%;height:10px;accent-color:var(--theme-primary)}
button,select,input{font:inherit;color:var(--theme-primary-text);border:0;padding:8px 10px;background:var(--theme-primary-soft);border-radius:8px;cursor:pointer;max-width:100%;margin:4px}
b{color:var(--color-expense)}p{margin:6px 0;color:var(--color-text-secondary)}.text{white-space:pre-wrap}summary,a{cursor:pointer;color:var(--theme-primary-text)}
</style>
