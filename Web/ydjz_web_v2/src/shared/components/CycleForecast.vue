<script setup lang="ts">
import {ref,computed} from 'vue'
import type {BudgetSummary,BudgetInsight} from '@shared/api/budget'
import {cents} from '@shared/utils/coach'
import {forecastPlan} from '@shared/utils/financialModels'
const props=defineProps<{budget:BudgetSummary;insight:BudgetInsight}>()
const income=ref(''),expense=ref(''),cut=ref(0)
const money=(n:number)=>'¥'+(n/100).toFixed(2)
const base=computed(()=>cents(props.insight.forecast))
const cap=computed(()=>props.budget.configured?cents(props.budget.budget):0)
const result=computed(()=>{
  const {budget:b,insight:i}=props
  if(i.cycleStart&&(i.cycleStart!==b.cycleStart||i.cycleEnd!==b.cycleEnd||cents(i.spent)!==cents(b.spent)))return
  return forecastPlan(base.value,cents(b.spent),cents(b.planned),cents(income.value),cents(expense.value),cut.value,cap.value,b.remainingDays)
})
const bars=computed(()=>[
  {title:'原有节奏',v:base.value},{title:'模拟结果',v:result.value?.projected||0},
  ...(props.budget.configured?[{title:'本期预算',v:cap.value}]:[])])
const peak=computed(()=>Math.max(1,...bars.value.map(r=>r.v)))
function reset(){income.value=expense.value='';cut.value=0}
</script>
<template>
<section class="cycle">
  <h2>月底预测 · 本期还能花多少？</h2>
  <p>{{budget.cycleStart}} 至 {{budget.cycleEnd}} · 含今天还剩 {{budget.remainingDays}} 天</p>
  <div class="controls">
    <div class="form">
      <label>额外收入（元）<input v-model="income" inputmode="decimal" placeholder="例如 100"/></label>
      <label>新增开销（元）<input v-model="expense" inputmode="decimal" placeholder="例如 300"/></label>
    </div>
    <p>将未来日常开销减少多少？已花和待付保持不变。</p>
    <div class="presets">
      <button v-for="v in [0,10,20,30,50]" :key="v" :aria-pressed="cut===v" @click="cut=v">{{v?v+'%':'保持原样'}}</button>
      <button @click="reset">重置全部</button>
    </div>
  </div>
  <template v-if="result">
    <div class="metrics">
      <div>预计周期支出<b>{{money(result.projected)}}</b></div>
      <div v-if="budget.configured">{{result.left<0?'预计超预算':'预算可余'}}<b>{{money(Math.abs(result.left))}}</b></div>
      <div>收支结余变化<b>{{result.change>0?'+':''}}{{money(result.change)}}</b></div>
    </div>
    <div class="bars">
      <div v-for="r in bars" :key="r.title"><span>{{r.title}}</span><span>{{money(r.v)}}</span>
        <div><i :style="{width:r.v/peak*100+'%'}"></i></div>
      </div>
    </div>
    <div class="advice" v-if="budget.configured">
      <b v-if="result.room<0">即使暂停日常消费，仍超预算 {{money(-result.room)}}。请核对待付和新增开销。</b>
      <b v-else-if="budget.remainingDays">扣除待付和新增开销后，每天最多可花 {{money(result.daily)}}，才能守住本期预算。</b>
      <p v-if="result.left<0&&result.room>=0">按模拟节奏还需压缩 {{money(-result.left)}}。</p>
    </div>
    <p v-else>尚未设置预算，仅比较支出和结余变化。</p>
    <p>已花 {{money(cents(budget.spent))}} ＋ 待付 {{money(cents(budget.planned))}} ＋ 未来日常 {{money(result.flexible-result.saved)}} ＋ 新增 {{money(cents(expense))}}。</p>
    <p>未来日常按已记日均支出推算，本次少花 {{money(result.saved)}}。额外收入只改变结余，不增加预算。模拟不会写入账本。</p>
  </template>
  <p v-else role="alert">请填写非负金额，最多两位小数。如金额正确，请刷新核对预算周期和账本。</p>
</section>
</template>
<style scoped>
.cycle{font-variant-numeric:tabular-nums;line-height:1.6;overflow-wrap:anywhere}
h2{font-size:18px;margin:12px 0 0}p{font-size:14px;color:var(--color-text-secondary);margin:8px 0}
.controls,.advice{border-radius:14px;background:var(--theme-primary-soft,#edf1ff);padding:14px}
.form,.metrics{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(150px,100%),1fr));gap:10px}
label{min-width:0}input,button{font:inherit;color:inherit;border:1px solid var(--color-border);background:var(--color-bg-card,#fff);border-radius:9px;padding:9px;box-sizing:border-box}
input{display:block;width:100%;margin-top:5px}
.presets{display:flex;flex-wrap:wrap;gap:6px}button{cursor:pointer}button[aria-pressed=true]{background:var(--theme-primary,#5568cd);color:white}
.metrics{margin:16px 0}.metrics div{padding:12px;border:1px solid var(--color-border);border-radius:12px}
.metrics b{display:block;font-size:21px;color:var(--theme-primary-text)}
.bars>div{display:flex;justify-content:space-between;flex-wrap:wrap;margin:14px 0}
.bars>div>div{width:100%;background:var(--color-border);border-radius:6px}
i{display:block;height:10px;border-radius:6px;background:#8a9ab5}
.bars>div:nth-child(2) i{background:#657ae9}.bars>div:nth-child(3) i{background:#229980}
</style>