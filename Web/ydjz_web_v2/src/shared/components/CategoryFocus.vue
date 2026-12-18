<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {flowApi,type Flow} from '../api/flow'
import {typeApi} from '../api/type'
import {budgetApi,type BudgetCategory} from '../api/budget'
import {shift,dateKey,cash} from '../utils/audit'
import {matchesCategory} from '../utils/categoryFocus'
import {cents} from '../utils/coach'
import {notifyFlowChanged} from '../utils/flow-details'
import Explanation from './Explanation.vue'
defineProps<{mobile:boolean}>()
const route=useRoute(),router=useRouter()
const today=dateKey(new Date())
const month=computed(()=>/^20\d\d-(0[1-9]|1[012])$/.test(String(route.query.month))?String(route.query.month):today.slice(0,7))
const name=computed(()=>String(route.query.category||'').slice(0,160))
const tabs=[['bills','流水'],['trend','趋势'],['budget','预算'],['unusual','异常'],['save','节省计划']]
const view=computed(()=>String(route.query.view||'bills'))
const loading=ref(false),failed=ref(false),pending=ref(false),status=ref(''),edit=ref(''),preview=ref(false)
const rows=ref<{month:string;flows:Flow[];amount:number}[]>([])
const id=ref(0),initial=ref<BudgetCategory[]>([])
const valid=computed(()=>cents(edit.value)>0)
const current=computed(()=>rows.value[rows.value.length-1])
const past=computed(()=>rows.value.slice(0,-1).flatMap(r=>r.flows).map(f=>cents(f.money)).sort((a,b)=>a-b))
const threshold=computed(()=>past.value.length>=5?Math.max(10000,past.value[Math.floor(past.value.length/2)]*3):null)
const shown=computed(()=>current.value?.flows.filter(f=>view.value!=='unusual'||threshold.value!=null&&cents(f.money)>=threshold.value)||[])
const maximum=computed(()=>Math.max(1,...rows.value.map(r=>r.amount)))
const summary=computed(()=>JSON.stringify({分类:name.value,截至:today,各月支出与次数:rows.value.map(r=>[r.month,cash(r.amount),r.flows.length]),当前分类预算:initial.value.find(c=>c.typeId===id.value)?.amount??'未设置'}))
let revision=0
async function load(){
  const seq=++revision,m=month.value,category=name.value
  loading.value=true;failed.value=false;preview.value=false;status.value='';id.value=0;initial.value=[];edit.value=''
  try{
    const [list,tree,caps]=await Promise.all([Promise.all([-2,-1,0].map(async n=>{
      const key=shift(m,n)
      const {data}=await flowApi.getMonthList(3,0,key)
      if(data.code!==0||!Array.isArray(data.data?.flows))throw Error()
      const flows=data.data.flows.filter(f=>f.handle===1&&!f.exempt&&!f.excludeFromStatistics&&f.fdate.slice(0,10)<=today&&matchesCategory(f.tname,category))
      return {month:key,flows,amount:flows.reduce((s,f)=>s+cents(f.money),0)}
    })),typeApi.getAll().catch(()=>null),budgetApi.getCategories().catch(()=>null)])
    if(seq!==revision)return
    rows.value=list
    const ids:number[]=[]
    for(const root of tree?.data.data||[]){
      if(root.action?.handle!==1||root.archive||root.disable)continue
      if(root.tname===category)ids.push(root.id)
      for(const child of root.childrenTypes||[])if(!child.archive&&!child.disable&&root.tname+'/'+child.tname===category)ids.push(child.id)
    }
    if(ids.length===1&&caps?.data.code===0&&Array.isArray(caps.data.data)){
      id.value=ids[0];initial.value=caps.data.data
      const old=initial.value.find(v=>v.typeId===id.value)
      edit.value=old?String(old.amount):''
    }
  }catch{if(seq===revision)failed.value=true}
  finally{if(seq===revision)loading.value=false}
}
watch([month,name],load,{immediate:true})
watch([view,edit],()=>{preview.value=false})
async function apply(){
  if(!id.value||pending.value||!preview.value||!valid.value)return
  const seq=revision
  pending.value=true;status.value=''
  try{
    const {data}=await budgetApi.getCategories()
    if(seq!==revision||!preview.value)return
    if(data.code!==0||JSON.stringify(data.data)!==JSON.stringify(initial.value))throw Error('额度已变化，请刷新后重新核对')
    const list=initial.value.filter(c=>c.typeId!==id.value).map(c=>({typeId:c.typeId,amount:c.amount}))
    list.push({typeId:id.value,amount:(cents(edit.value)/100).toFixed(2)})
    const result=await budgetApi.updateCategories(list)
    if(result.data.code!==0)throw Error(result.data.msg)
    notifyFlowChanged()
    if(seq===revision){await load();status.value='已更新分类预算，生活总预算未改动。'}
  }catch(e){status.value=e instanceof Error?e.message:'请核对分类和预算上限'}
  finally{pending.value=false;preview.value=false}
}
</script>
<template>
<main class="focus">
  <button @click="router.back()">‹ 返回</button>
  <h2>{{name}} · {{month}}</h2>
  <nav><router-link v-for="[key,label] in tabs" :key="key" :class="{selected:view===key}" :to="{query:{...route.query,view:key}}" replace>{{label}}</router-link></nav>
  <p v-if="loading">核对分类…</p>
  <p v-else-if="failed">分类读取失败 <button @click="load">重试</button></p>
  <template v-else-if="current">
    <p>{{current.flows.length}} 笔支出 · 合计 <b>{{cash(current.amount)}}</b> · 含子分类</p>
    <template v-if="view==='trend'||view==='save'">
      <div class="bar" v-for="r in rows" :key="r.month">
        <span>{{r.month}} {{r.month===today.slice(0,7)?'（截至今天）':''}} · {{r.flows.length?cash(r.amount):'无支出记录'}}</span>
        <progress :max="maximum" :value="r.amount"></progress>
      </div>
      <template v-if="view==='save'">
        <p>仅发送该分类的月支出、次数和当前分类额度，生成具体可执行的节省建议。</p>
        <Explanation category :summary="summary"/>
      </template>
    </template>
    <template v-else-if="view==='budget'">
      <p>调整当前账本的分类额度，不修改历史月计划或其他分类。</p>
      <template v-if="id">
        <label>{{name}} 每期预算（元） <input inputmode="decimal" v-model="edit"/></label>
        <button v-if="!preview" :disabled="!valid" @click="preview=true">预览调整</button>
        <div v-else>确认调整为 {{cash(cents(edit))}}？ <button :disabled="pending" @click="apply">确认修改</button><button :disabled="pending" @click="preview=false">取消</button></div>
      </template>
      <p v-else>无法唯一匹配可用分类，请在预算管理中核对。</p>
      <p role="status">{{status}}</p>
      <button @click="load">刷新</button>
    </template>
    <template v-else>
      <p v-if="view==='unusual'">{{threshold==null?'前两个月不足 5 笔，暂不判断异常。':'筛选达到同类历史单笔中位数三倍且至少 100 元的支出，阈值 '+cash(threshold)+'，共 '+shown.length+' 笔。'}}</p>
      <router-link class="bill" v-for="f in shown" :key="f.id" :to="mobile?'/flow/edit/'+f.id:{path:'/flow',query:{month,auditId:f.id}}">
        <span>{{f.fdate}} · {{f.tname}} {{f.note}}</span><b>{{cash(cents(f.money))}} ›</b>
      </router-link>
    </template>
  </template>
</main>
</template>
<style scoped>
.focus{max-width:880px;margin:0 auto;padding:20px 15px 110px;font-size:16px;line-height:1.65;color:var(--color-text-primary,#273450);overflow-wrap:anywhere}
h2{font-size:21px}nav{display:flex;flex-wrap:wrap}button,a,input{border:0;font:inherit;color:var(--theme-primary-text,#405ec2);background:var(--theme-primary-soft,#eef3ff);border-radius:10px;padding:8px 12px;text-decoration:none;margin:4px;cursor:pointer;max-width:100%;box-sizing:border-box}.selected{color:white;background:var(--theme-primary,#405ec2)}
.bill,.bar{display:flex;justify-content:space-between;flex-wrap:wrap;align-items:center;padding:14px;background:var(--color-bg-card,#fff);border-bottom:1px solid var(--color-border,#ddd)}
progress{width:100%;accent-color:var(--theme-primary,#405ec2)}
</style>