<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {getAiRequest} from '@shared/api/ai-request'
import {cents} from '@shared/utils/coach'
import {replay} from '@shared/utils/financialModels'
import type {Fund} from '@shared/utils/funds'

const props=defineProps<{choices:Fund[];limit?:number;initial?:string;payment?:number;duration?:number;loaded?:boolean}>()
const selected=ref(''),amount=ref(''),count=ref(3),months=ref(6),retry=ref(0)
const code=computed(()=>props.choices.find(c=>c.code===selected.value)?.code||props.choices[0]?.code)
watch(()=>props.initial,id=>selected.value=id||'',{immediate:true})
watch(()=>[props.payment,props.duration],()=>{
  if(props.payment){amount.value=(props.payment*props.duration/100).toFixed(2);count.value=months.value=props.duration}
},{immediate:true})
const cached=ref(false)
const fund=ref<Fund>(),loading=ref(false)
watch([code,retry],async ([id],_,cleanup)=>{
  fund.value=undefined
  cached.value=false
  loading.value=!!id
  if(!id)return
  if(props.loaded){
    fund.value=props.choices.find(c=>c.code===id)
    loading.value=false
    return
  }
  const request=new AbortController()
  cleanup(()=>request.abort())
  try{
    const {data}=await getAiRequest().get<Fund>('/api/v1/funds/'+id,{signal:request.signal,timeout:22000})
    if(!request.signal.aborted&&data.code===id&&data.points?.length)fund.value=data
  }catch{ /* 显示重试按钮 */ }
  finally{
    if(!request.signal.aborted){
      const shorter=props.choices.find(c=>c.code===id)
      if(!fund.value&&shorter?.points?.length){
        fund.value=shorter
        cached.value=true
      }
      loading.value=false
    }
  }
},{immediate:true})
const total=computed(()=>cents(amount.value))
const result=computed(()=>fund.value&&replay(fund.value,total.value,count.value,months.value))
const money=(v:number)=>'¥'+(v/100).toFixed(2)
const plot=computed(()=>{
  const rows=result.value?.series
  if(!rows)return
  const low=Math.min(0,...rows.map(r=>r.profit)),high=Math.max(0,...rows.map(r=>r.profit))
  const y=(v:number)=>high===low?70:8+(high-v)/(high-low)*124
  const first=Date.parse(rows[0].date),span=Date.parse(rows[rows.length-1].date)-first
  const dots=rows.map(r=>({...r,x:(Date.parse(r.date)-first)*600/span,y:y(r.profit)}))
  return {low,high,zero:y(0),line:dots.map(r=>r.x+','+r.y).join(' '),dots:dots.filter(r=>r.deposit)}
})
</script>
<template>
<section v-if="code" class="replay">
  <h3>历史回测 · 到最近披露日盈亏多少？</h3>
  <label>回测基金<select :value="code" @change="selected=($event.target as HTMLSelectElement).value">
    <option v-for="c in choices" :value="c.code" :key="c.code">{{c.name}} · {{c.code}}</option>
  </select></label>
  <div class="inputs">
    <label>投入总额（元）<input v-model="amount" placeholder="自行填写" inputmode="decimal"/></label>
    <label>投入节奏<select v-model.number="count" @change="months=Math.max(months,count)">
      <option v-for="n in [1,3,6,12]" :key="n" :value="n">{{n===1?'一次投入':'连续 '+n+' 个月等额投入'}}</option>
    </select></label>
    <label>回看区间<select v-model.number="months"><option v-for="n in [1,3,6,12]" :key="n" :disabled="n<count" :value="n">近 {{n}} 个月</option></select></label>
  </div>
  <p v-if="limit&&total>limit">比筛选参考额多 {{money(total-limit)}}，仅作历史比较。<button @click="amount=(limit/100).toFixed(2)">按参考额重算</button></p>
  <p v-if="loading">正在读取 {{code}} 的历史披露…</p>
  <p v-else-if="!fund">未获取到这只基金的历史记录。<button @click="retry++">重新读取</button></p>
  <template v-else>
    <p v-if="cached">完整历史暂不可用，已使用列表中的披露记录。<button @click="retry++">重试完整历史</button></p>
    <p>{{fund.name}} · {{fund.code}} · {{fund.status}} · {{fund.stale?'缓存可能过期 · ':''}}最新披露 {{fund.points[fund.points.length-1][0]}}</p>
    <p v-if="!Number.isSafeInteger(total)||total<count">请填写投入总额，最多两位小数，每期至少 0.01 元。</p>
    <p v-else-if="!result">历史未覆盖所选区间或披露数据不完整，请缩短区间或换一只基金。</p>
    <template v-else-if="plot">
      <div class="stats" aria-live="polite">
        <div>累计投入<b>{{money(total)}}</b></div><div>期末市值<b>{{money(result.last.value)}}</b></div>
        <div>模拟盈亏<b>{{result.last.profit>0?'+':''}}{{money(result.last.profit)}}</b>{{(result.last.profit/total*100).toFixed(2)}}% · 占本金</div>
      </div>
      <strong>累计盈亏走势</strong> · 圆点为投入日
      <div class="axis"><span>最高 {{money(plot.high)}}</span><span>最低 {{money(plot.low)}}</span></div>
      <svg viewBox="-6 0 612 140" role="img" aria-label="历史市值减去累计本金，虚线为零盈亏">
        <path :d="'M0 '+plot.zero+' h600'" stroke="currentColor" stroke-dasharray="5 6" opacity=".5"/>
        <polyline :points="plot.line" fill="none" stroke="var(--theme-primary,#5466de)" stroke-width="3"/>
        <circle v-for="r in plot.dots" :key="r.date" :cx="r.x" :cy="r.y" r="5" fill="#dd8926"/>
      </svg>
      <div class="axis"><span>{{result.series[0].date}}</span><span>{{result.last.date}}</span></div>
      <details open><summary>投入明细 · 共 {{count}} 次</summary>
        <div class="row" v-for="r in result.trades" :key="r.date"><span>{{r.date}}</span><b>{{money(r.deposit)}}</b><span>{{fund.money?'万份收益':'单位净值'}} {{r.nav.toFixed(4)}}</span></div>
      </details>
      <p>从区间起点开始，每月同日投入，遇缺日顺延至下一披露日。{{fund.money?'货币基金投入避开周末，每条万份收益只计一次并再投入，合并披露日不补算':'按披露的日涨跌幅逐日复合计算'}}，投入从下一条记录起计收益。未模拟实际申赎限制、确认延迟和申赎费。历史回测不预测未来。</p>
    </template>
  </template>
</section>
</template>
<style scoped>
.replay{margin:16px 0;padding:14px;background:var(--color-bg-container,#f6f8ff);border-radius:14px;line-height:1.6;overflow-wrap:anywhere;font-variant-numeric:tabular-nums;scroll-margin-top:80px}
h3{margin:0 0 10px}.inputs,.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(142px,100%),1fr));gap:10px;margin:12px 0}
input,select,button,.stats div{box-sizing:border-box;background:var(--color-bg-card,white);border:1px solid var(--color-border);border-radius:10px;padding:10px;color:inherit;font:inherit;min-width:0}
input,select{display:block;width:100%}label{min-width:0}.stats b{display:block;font-size:18px;color:var(--theme-primary-text)}
.axis,.row{display:flex;justify-content:space-between;gap:6px;flex-wrap:wrap;font-size:13px}.row{padding:8px 0;border-bottom:1px solid var(--color-border)}
p,.axis{font-size:13px;color:var(--color-text-secondary)}svg{width:100%;display:block}summary{cursor:pointer;margin-top:14px}
</style>