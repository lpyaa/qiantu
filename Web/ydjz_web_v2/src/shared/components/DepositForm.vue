<script setup lang="ts">
import {ref,computed} from 'vue'
import {goals,goalVersion,savingPlanning,ready,distribute,savedIn,deposits,syncError} from '../stores/planning'
import {monthKey} from '../utils/calendarMonth'
import {cents} from '../utils/coach'
import {cash} from '../utils/audit'
const month=monthKey(new Date())
const open=ref(false),message=ref(''),version=ref(0),values=ref<Record<string,string>>({})
const available=computed(()=>goals.value.filter(g=>g.current<g.target))
const assigned=computed(()=>deposits.value.find(d=>d.month===month)?.amounts||{})
const total=computed(()=>Object.values(values.value).reduce((a,v)=>a+cents(v),0))
function start(){
  version.value=goalVersion.value;values.value={};message.value='';open.value=true
}
async function confirm(){
  const allocations:Record<string,number>={}
  if(version.value!==goalVersion.value){message.value='目标有变化，请关闭后重新分配';return}
  for(const g of available.value){
    const amount=cents(values.value[g.id])
    if(!(amount>=0&&amount<=cents(g.target)-cents(g.current))){message.value='请核对「'+g.name+'」的金额，不能超过目标缺口';return}
    if(amount>0)allocations[g.id]=amount
  }
  if(!Object.keys(allocations).length){message.value='请至少填写一笔存入金额';return}
  const value=total.value
  try{
    await distribute(month,allocations,version.value)
    open.value=false;message.value='已存入 '+cash(value)+(syncError.value?'，请刷新核对':'，本月和各目标已同步')
  }catch(e){message.value=e instanceof Error?e.message:'请刷新后核对'}
}
</script>
<template>
  <section v-if="goals.length||savedIn(month)" class="deposits">
    <b>本月已确认储蓄 {{cash(savedIn(month))}}</b>
    <button v-if="!open&&available.length" :disabled="!ready" @click="start">新增存入并分配</button>
    <template v-if="open">
      <p>仅记录新存入的钱。已计入本月的存款请勿重复填写，不改变账户余额或消费预算。</p>
      <label v-for="g in available" :key="g.id">
        <span>{{g.name}} · 还差 {{cash(cents(g.target)-cents(g.current))}}<small v-if="assigned[g.id]"> 本月已分配 {{cash(assigned[g.id])}}</small></span>
        <input inputmode="decimal" placeholder="本次存入（元）" v-model="values[g.id]"/>
      </label>
      <p v-if="total>0">本次合计 {{cash(total)}} · 存入后本月累计 {{cash(savedIn(month)+total)}}</p>
      <button :disabled="savingPlanning" @click="confirm">确认存入</button>
      <button :disabled="savingPlanning" @click="open=false;message=''">取消</button>
    </template>
    <p role="status" v-if="message">{{message}}</p>
  </section>
</template>
<style scoped>
.deposits{padding:14px;border-radius:14px;background:var(--theme-primary-soft,#eef3ff);margin:10px 0;font-size:15px;line-height:1.6;overflow-wrap:anywhere}
label{display:flex;justify-content:space-between;gap:6px;align-items:center;flex-wrap:wrap;margin:8px 0}input,button{font:inherit;border:1px solid var(--color-border,#ddd);background:var(--color-bg-card,#fff);color:inherit;border-radius:9px;padding:7px 10px;max-width:100%;box-sizing:border-box}button{color:var(--theme-primary-text,#405ec2);cursor:pointer;margin:5px}input{width:150px}
</style>