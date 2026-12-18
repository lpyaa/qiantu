<script setup lang="ts">
import {ref,computed,watch} from 'vue'
import {nanoid} from 'nanoid'
import {typeApi} from '@shared/api/type'
import {accountApi,type Account} from '@shared/api/account'
import {flowApi,type Flow} from '@shared/api/flow'
import type {BudgetPlan} from '@shared/api/budget'
import {cents} from '@shared/utils/coach'
import {monthKey} from '@shared/utils/calendarMonth'
import {notifyFlowChanged} from '@shared/utils/flow-details'
import {posted} from '../stores/pulse'
import {planningApi} from '@shared/stores/planning'

const props=defineProps<{price:number;plan?:BudgetPlan}>()
const emit=defineEmits<{saved:[string]}>()
const open=ref(false),busy=ref(false),error=ref('')
const now=new Date()
const today=monthKey(now)+'-'+String(now.getDate()).padStart(2,'0')
const date=ref(today),name=ref(''),account=ref(0),type=ref(0),existing=ref(0)
const accounts=ref<Account[]>([]),matches=ref<Flow[]>([])
const types=ref<{id:number;actionId:number;label:string}[]>([])
const category=computed(()=>types.value.find(t=>t.id===type.value))
let key=nanoid(),revision=0
watch(()=>[props.price,props.plan?.id],()=>{open.value=false;key=nanoid()})
watch([account,type,date,name,existing],()=>{key=nanoid()})
async function candidates(){
  existing.value=0;matches.value=[]
  const id=++revision
  if(!props.plan || !date.value)return
  try{
    const {data}=await flowApi.getMonthList(3,0,date.value.slice(0,7))
    if(id===revision)matches.value=data.data.flows.filter(r=>r.handle===1 && cents(r.money)===props.price)
  }catch{if(id===revision)error.value='无法核对已有流水，请确认未重复记账。'}
}
watch(date,candidates)
async function begin(){
  name.value=props.plan?.name||'日常消费'
  date.value=today
  existing.value=type.value=account.value=0
  open.value=true;error.value='';busy.value=true
  try{
    const [tree,list]=await Promise.all([typeApi.getAll(),accountApi.getAll(),candidates()])
    accounts.value=list.data.data
    types.value=tree.data.data.filter(t=>t.action?.handle===1 && !t.archive && !t.disable)
      .flatMap(t=>[t,...(t.childrenTypes||[])].filter(n=>!n.archive&&!n.disable)
      .map(n=>({id:n.id,actionId:n.actionId||t.actionId||t.action.id,label:n===t?t.tname:t.tname+'/'+n.tname})))
    if(!types.value.length)error.value='没有可用的支出分类，请先添加分类。'
  }catch{error.value='请检查账户与分类是否可用。'}
  finally{busy.value=false}
}
async function submit(){
  if(busy.value)return
  if(!existing.value && (!category.value||!name.value.trim()||!date.value||date.value>today)){error.value='请选择支出分类并核对名称、日期';return}
  busy.value=true;error.value=''
  try{
    const {data}=await planningApi.purchase({requestId:key,planId:props.plan?.id,existingId:existing.value||null,
      name:name.value.trim(),amount:(props.price/100).toFixed(2),date:date.value,typeId:type.value,
      actionId:category.value?.actionId,accountId:account.value||null})
    if(data.code!==0 || !(data.data>0))throw Error(data.msg||'保存失败')
    open.value=false;key=nanoid()
    emit('saved',(existing.value?'已关联已有流水':'已记录支出')+' #'+data.data+(props.plan?'，待付计划已完成。':'。'))
    if(!existing.value)void posted({typeId:type.value,money:(props.price/100).toFixed(2),fDate:date.value},1,category.value?.label||name.value,data.data)
    notifyFlowChanged()
  }catch(e){error.value=e instanceof Error?e.message:'请核对账本后重试'}
  finally{busy.value=false}
}
</script>
<template>
  <button class="pay-link" @click="begin">{{plan?'付款记账':'购买并记账'}}</button>
  <Teleport to="body">
    <div v-if="open" class="pay-mask" @click.self="!busy && (open=false)">
      <form class="pay-box" role="dialog" aria-modal="true" aria-label="确认付款记账" @submit.prevent="submit">
        <strong>{{plan?.name || '确认已付款'}} · ¥{{(price/100).toFixed(2)}}</strong>
        <p>仅记录已经发生的支出，不会发起支付。{{plan?'确认后同步完成此待付计划。':''}}</p>
        <fieldset :disabled="busy">
          <label>付款日期<input v-model="date" type="date" :max="today" required/></label>
          <label v-if="plan">同月同金额支出
            <select v-model="existing">
              <option :value="0">新记一笔支出</option>
              <option v-for="m in matches" :key="m.id" :value="m.id">{{m.fdate}} · {{m.tname}} · {{m.note||m.aname}} #{{m.id}}</option>
            </select>
          </label>
          <p v-if="existing">只关联已有流水，不会再次扣款。</p>
          <template v-else>
            <p v-if="matches.length">发现同金额流水，请核对是否已经记账。</p>
            <label>消费名称<input v-model="name" maxlength="80" required/></label>
            <label>支出分类<select v-model="type"><option :value="0">请选择</option><option v-for="t in types" :key="t.id" :value="t.id">{{t.label}}</option></select></label>
            <label>付款账户<select v-model="account"><option :value="0">不关联账户</option><option v-for="a in accounts" :key="a.id" :value="a.id">{{a.name}}</option></select></label>
          </template>
        </fieldset>
        <p role="alert">{{error}}</p>
        <button type="button" :disabled="busy" @click="open=false">取消</button>
        <button :disabled="busy">{{busy?'处理中…':existing?'确认关联并完成':'确认记账'}}</button>
      </form>
    </div>
  </Teleport>
</template>
<style scoped>
.pay-link,.pay-box button{border:0;border-radius:9px;cursor:pointer;padding:9px 12px;background:var(--theme-primary,#617def);color:white;font:inherit}
.pay-mask{position:fixed;inset:0;background:#10173366;display:grid;place-items:center;z-index:10000}
.pay-box{background:var(--color-bg-card,#fff);color:var(--color-text-primary);width:min(420px,92vw);max-height:86dvh;overflow:auto;box-sizing:border-box;border-radius:16px;padding:20px;font:15px/1.6 system-ui}
.pay-box fieldset{border:0;padding:0;min-width:0}
.pay-box input,.pay-box select{display:block;width:100%;box-sizing:border-box;min-height:40px;margin:4px 0 10px;padding:8px;border:1px solid var(--color-border,#ddd);border-radius:8px;background:var(--color-bg-container,#fff);color:inherit}
.pay-box button{margin-right:8px}.pay-box [role=alert]{color:var(--color-expense,#b33)}
</style>
