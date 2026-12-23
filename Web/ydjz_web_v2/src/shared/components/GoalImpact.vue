<script setup lang="ts">
import {ref,computed,watch} from 'vue'
import {goals,deposits} from '../stores/planning'
import {cash,dateKey,shift} from '../utils/audit'
import {cents} from '../utils/coach'
import {isEmergencyGoal} from '../utils/investment'
import {goalImpact} from '../utils/goalImpact'
const props=defineProps<{options:{label:string;cost:number;active:boolean}[]}>()
const selected=ref(''),custom=ref(''),amount=ref(''),source=ref('other')
const goal=computed(()=>goals.value.find(g=>g.id===selected.value)||goals.value[0])
const today=dateKey(new Date())
const price=computed(()=>props.options.find(o=>o.active)?.cost||0)
const saved=computed(()=>cents(goal.value?.current))
const target=computed(()=>cents(goal.value?.target))
const baseline=computed(()=>goal.value&&goalImpact(today,goal.value.deadline,target.value,saved.value,0,0,0))
const history=computed(()=>[-1,-2,-3].map(n=>deposits.value.find(d=>d.month===shift(today.slice(0,7),n))?.amounts[goal.value?.id]||0))
const hasHistory=computed(()=>history.value.some(n=>n>0))
const suggested=computed(()=>hasHistory.value?Math.round(history.value.reduce((s,n)=>s+n,0)/3):baseline.value?.required||0)
const pace=computed(()=>custom.value.trim()?cents(custom.value):suggested.value)
const reduced=computed(()=>source.value==='reduce'?cents(amount.value):0)
const draw=computed(()=>source.value==='other'||source.value==='reduce'?0:source.value==='all'?Math.min(price.value,saved.value):cents(amount.value))
const rows=computed(()=>{
  const g=goal.value
  if(!g||!price.value||!(draw.value>=0&&draw.value<=price.value&&draw.value<=saved.value&&pace.value>=0&&reduced.value>=0&&reduced.value<=pace.value&&reduced.value<=price.value&&(!reduced.value||saved.value<target.value)))return []
  return props.options.map(o=>({label:o.label,active:o.active,...goalImpact(today,g.deadline,target.value,saved.value,pace.value,o.cost,Math.min(source.value==='all'?saved.value:draw.value,o.cost),Math.min(reduced.value,o.cost))!}))
})
const chosen=computed(()=>rows.value.find(r=>r.active))
const facts=computed(()=>rows.value.length?{试算目标:goal.value.name.slice(0,40),目标截止日:goal.value.deadline,每月存入假设:cash(pace.value),
  假设来源:custom.value.trim()?'手填':hasHistory.value?'近三个完整月分配均值':'按期限倒推或未设置',
  范围:'只模拟今天的付款，假设以后各期使用其他资金',
  影响:rows.value.map(r=>[r.label,'假设动用'+cash(r.draw),'下次少存'+cash(r.skipped),r.date||'无法预测',r.delay==null?'延迟未知':'较原计划推迟'+r.delay+'个月','截止日缺口'+cash(r.shortfall)])}:undefined)
defineExpose({facts})
watch(source,()=>{amount.value=''})
watch(()=>goal.value?.id,()=>{custom.value=amount.value='';source.value='other'})
</script>
<template>
<section v-if="goal&&price" class="impact">
  <strong>今天的付款会让目标推迟多久？</strong>
  <p v-if="source==='other'">当前假设购买不占用储蓄，且之后照常存钱。如需使用目标资金或少存一次，请切换付款来源。</p>
  <label>选择储蓄目标<select :value="goal.id" @change="selected=($event.target as HTMLSelectElement).value"><option v-for="g in goals" :key="g.id" :value="g.id">{{g.name}}</option></select></label>
  <p>已存 {{cash(saved)}} / {{cash(target)}} · 截止 {{goal.deadline}}</p>
  <label>付款来源<select v-model="source"><option value="other">不动用目标存款</option><option value="all">优先使用已存金额</option><option v-if="saved<target" value="reduce">减少下一次存入</option><option value="part">指定动用金额</option></select></label>
  <label v-if="source==='reduce'">下次少存（元）<input v-model="amount" inputmode="decimal" placeholder="0.00"></label>
  <label v-if="source==='part'">从目标中取用（元）<input v-model="amount" inputmode="decimal" placeholder="0.00"></label>
  <label>以后每月存入（元）<input v-model="custom" inputmode="decimal" :placeholder="(suggested/100).toFixed(2)"/></label>
  <small>默认{{hasHistory?'取近三个完整月该目标新增分配的平均值，无记录月份按 0 计':'按目标缺口和截止前可存次数倒推，无法倒推时请手填'}}。假设从下月同日开始存入，短月按月末，不计利息。</small>
  <p v-if="!chosen" class="warn">动用额不能超过存款，少存额不能超过月存入额，两者均不能超过今天的付款额 {{cash(price)}}。</p>
  <template v-else>
    <p v-if="isEmergencyGoal(goal)&&draw>0" class="warn">动用应急金会减少突发支出保障，请先核对其他资金来源。</p>
    <p v-if="chosen.original">按原计划预计 {{chosen.original}} 达标。</p>
    <p>{{chosen.label}}付款后目标剩余 {{cash(chosen.left)}}，另需其他资金 {{cash(chosen.other)}}。</p>
    <div v-for="r in rows" :key="r.label" class="option">
      <span>{{r.label}} · {{source==='reduce'?'下次少存 '+cash(r.skipped):'动用 '+cash(r.draw)}}</span>
      <b>{{r.date||'暂无法估算完成日'}}{{r.delay==null?'':r.delay?' · 推迟 '+r.delay+' 个月':' · 不推迟'}}</b>
    </div>
    <p v-if="!pace&&chosen.left<target">请填写预计月存入额以估算完成时间。</p>
    <p v-if="chosen.shortfall" class="warn">按{{chosen.label}}测算，截止日还差 {{cash(chosen.shortfall)}}。{{chosen.slots?'为按期完成，剩余 '+chosen.slots+' 次的月存基数需达到 '+cash(chosen.required)+'。':'截止前已无完整存入周期，请调整期限或一次性补足。'}}</p>
    <p v-else>按当前假设，目标仍可按期达成。</p>
    <small>只比较今天的付款。假设后续分期用其他资金支付，除指定的下次少存额外，每月存入不变。记账不会自动提取目标存款。</small>
  </template>
</section>
</template>
<style scoped>
.impact{border:1px solid var(--color-border,#ddd);border-radius:14px;padding:15px;margin:12px 0;line-height:1.65;overflow-wrap:anywhere}
label,.option{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:6px;margin:9px 0}
input,select{font:inherit;background:var(--color-bg-card,#fff);color:inherit;max-width:100%;box-sizing:border-box;border:1px solid var(--color-border,#ddd);border-radius:9px;padding:8px}input{width:150px}
.option{background:var(--theme-primary-soft,#eef3ff);padding:10px;border-radius:10px}.warn{color:var(--color-expense,#be4937)}small{display:block;opacity:.82}
</style>
