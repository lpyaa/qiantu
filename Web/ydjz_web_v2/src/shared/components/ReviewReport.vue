<script setup lang="ts">
import {ref,computed,watch,onUnmounted} from 'vue'
import {Capacitor,registerPlugin} from '@capacitor/core'
import {flowApi,type Flow} from '../api/flow'
import {budgetApi,type BudgetPeriodSnapshot} from '../api/budget'
import {buildReview,autoEnabled,autoStatus,setAuto} from '../services/monthReview'
import {scan} from '../stores/pulse'
import {archives,savedIn,saveArchive,refreshPlanning,syncError} from '../stores/planning'
import {cash,shift,dateKey} from '../utils/audit'
import {FLOW_CHANGED_EVENT} from '../utils/flow-details'
import Explanation from './Explanation.vue'
const emit=defineEmits<{plan:[{income:number;budget?:number;saving?:number;floor?:number;advice?:string;month:string}]}>()
const today=dateKey(new Date()),current=today.slice(0,7)
const selected=ref(shift(current,-1)),open=ref(false),loading=ref(false),failed=ref(false),compare=ref(false)
const printError=ref(''),content=ref<HTMLElement>()
const rows=ref<Flow[]>([]),periods=ref<BudgetPeriodSnapshot[]>([])
const choices=computed(()=>[...new Set([...Array.from({length:12},(_,n)=>shift(current,-n)),...archives.value.map(a=>a.month)])].sort().reverse())
const archive=computed(()=>archives.value.find(a=>a.month===selected.value))
const archiveStatus=ref('')
function toggleAuto(){
  setAuto(!autoEnabled.value)
  if(autoEnabled.value)void scan()
}
async function archiveAnswer(answer:string,source:string){
  if(source!==summary.value)return
  const m=selected.value
  if(archive.value&&!window.confirm('用此次复盘替换该月已归档报告？'))return
  try{await saveArchive(m,source,answer,archive.value?.version||0);archiveStatus.value=m+' 已归档到账号'}
  catch{archiveStatus.value='归档失败，请刷新后核对。'}
}
let revision=0
async function load(){
  const id=++revision
  if(!open.value)return
  const m=selected.value
  loading.value=true;failed.value=false;printError.value=''
  try{
    const [a,b,d,history]=await Promise.all([flowApi.getMonthList(3,0,m),flowApi.getMonthList(3,0,shift(m,-1)),
      flowApi.getMonthList(3,0,shift(m,-2)),budgetApi.getHistory(24).catch(()=>null),refreshPlanning()])
    if(id!==revision)return
    if([a,b,d].some(x=>x.data.code!==0||!Array.isArray(x.data.data?.flows)))throw Error()
    rows.value=[...a.data.data.flows,...b.data.data.flows,...d.data.data.flows].filter(f=>f.fdate.slice(0,10)<=today)
    periods.value=history?.data?.data||[]
  }catch{if(id===revision)failed.value=true}
  finally{if(id===revision)loading.value=false}
}
watch([open,selected],load)
window.addEventListener(FLOW_CHANGED_EVENT,load)
onUnmounted(()=>{revision++;window.removeEventListener(FLOW_CHANGED_EVENT,load)})
const bundle=computed(()=>buildReview(selected.value,rows.value,periods.value,today))
const report=computed(()=>bundle.value.report)
const stats=computed(()=>bundle.value.stats)
const summary=computed(()=>bundle.value.summary)
const ratio=(x:number,y:number)=>y>0?' · '+Number((x/y*100).toFixed(2))+'%':''
const diff=(x:number)=>(x>0?'+':'')+cash(x)
function planNext(){
  const {now,limit,plan}=report.value
  const complete=bundle.value.trend.filter(r=>r.month<current&&r.income>0)
  const fallback=complete.length?Math.round(complete.reduce((s,r)=>s+r.income,0)/complete.length):0
  emit('plan',{month:now.month,income:now.month===current?plan?.income||fallback:now.income,
    floor:plan?.floor,budget:limit,saving:plan?.saving??(savedIn(now.month)||undefined),advice:archive.value?.answer})
}
const printer=registerPlugin<{print(options:{text:string}):Promise<void>}>('CoursePrint')
async function print(){
  if(!content.value)return
  printError.value=''
  const copy=content.value.cloneNode(true) as HTMLElement
  copy.querySelectorAll('button,select,small').forEach(el=>el.remove())
  copy.id='ea-review-print'
  document.body.appendChild(copy)
  try{
    if(Capacitor.isNativePlatform()){
      copy.querySelectorAll('div,p,span,h4,strong').forEach(el=>el.append('\n'))
      await printer.print({text:copy.textContent||''})
    }
    else window.print()
  }catch{printError.value='无法打开打印服务，请使用网页版导出。'}
  finally{copy.remove()}
}
</script>
<template>
  <section class="monthly-review">
    <button class="toggle" :aria-expanded="open" @click="open=!open"><b>AI 月度复盘报告</b><span>{{open?'收起':'查看复盘 ›'}}</span></button>
    <div v-if="open" class="inside">
      <label><input type="checkbox" :checked="autoEnabled" @change="toggleAuto"/> 自动生成并归档上月复盘</label>
      <small>每月首次在线使用时自动发送近三月收支、分类汇总与建议摘要给已配置的 AI，不发送逐笔流水。此开关随账号同步。</small>
      <p role="status">{{autoStatus||archiveStatus}}</p>
      <div class="controls"><select aria-label="复盘月份" v-model="selected"><option v-for="m in choices" :key="m">{{m}}</option></select><button @click="load">刷新</button></div>
      <details v-if="archive" :key="archive.month" class="archive">
        <summary>{{archive.month}} 已归档 · {{new Date(archive.created).toLocaleDateString()}} · 查看原报告</summary>
        <div style="white-space:pre-wrap;overflow-wrap:anywhere">{{archive.answer}}</div>
        <small>归档时的数据可能与补记后的最新汇总不同。</small>
      </details>
      <p v-if="loading">正在汇总自然月流水…</p>
      <p v-else-if="failed" role="alert">读取失败，请稍后刷新。</p>
      <p v-else-if="!report.now.count">该月没有可统计的收支，暂不评分。</p>
      <template v-else>
        <div ref="content" class="report-body">
          <strong>{{selected}} 财务复盘{{selected===current?' · 截至 '+today+'，非完整月':''}}</strong>
          <p v-if="syncError">{{syncError}}</p>
          <div class="totals">
            <span>收入<b>{{cash(report.now.income)}}</b></span>
            <span>支出<b>{{cash(report.now.expense)}}</b></span>
            <span>实际结余<b>{{cash(report.now.income-report.now.expense)}}</b></span>
          </div>
          <p>预算内消费 {{cash(report.spent)}}{{report.limit==null?' · 无同自然月的预算或计划额度':' / '+cash(report.limit)+ratio(report.spent,report.limit)}}</p>
          <p v-if="report.plan">已确认储蓄 {{cash(report.plan.confirmed)}} / {{cash(report.plan.saving)}}{{ratio(report.plan.confirmed,report.plan.saving)}}</p>
          <p v-else>已确认储蓄 {{cash(savedIn(selected))}} · 无月目标，结余不计入已存金额。</p>
          <h4>三个月趋势 · 收入 / 支出 / 已存</h4>
          <div v-for="r in bundle.trend" :key="r.month" class="pair"><span>{{r.month}}</span><span>{{r.count?cash(r.income)+' / '+cash(r.expense):'无收支'}} / {{cash(savedIn(r.month))}}</span></div>
          <p>自然月健康参考分 <b>{{stats.score}}</b> · 大额消费 {{stats.large}} 笔</p>
          <small>起始 80 分，超预算减 25 分。单笔达 {{cash(stats.threshold)}} 减 5 分，最多减 20 分。完整月预算内消费环比增长超 20% 减 10 分，下降超 10% 加 5 分。与跨月预算周期评分可能不同。</small>
          <h4>主要支出</h4>
          <div v-for="[name,n] in report.top" :key="name" class="pair"><span>{{name}}</span><b>{{cash(n)}}</b></div>
          <h4 v-if="report.categories.length">分类计划执行</h4>
          <div class="pair" v-for="c in report.categories" :key="c.name"><span>{{c.name}}</span><span>{{cash(c.actual)}} / {{cash(c.target)}} <b v-if="c.actual>c.target">超出 {{cash(c.actual-c.target)}}</b></span></div>
          <button @click="compare=!compare">{{compare?'收起对比':'对比上月'}}</button>
          <div v-if="compare">
            <p v-if="!report.before.count">上月缺少记录，无法比较。</p>
            <template v-else>
              <p>相较 {{report.before.month}} 整月{{selected===current?'，当月尚未结束，仅供参考':''}}</p>
              <p>收入 {{diff(report.now.income-report.before.income)}} · 支出 {{diff(report.now.expense-report.before.expense)}}</p>
              <div v-for="v in report.changes" :key="v.name" class="pair"><span>{{v.name}}</span><span>{{diff(v.delta)}}</span></div>
            </template>
          </div>
          <Explanation report :summary="summary" @complete="archiveAnswer"/>
          <small>手动生成完成后归档。已归档月份重新生成时将询问是否替换。</small>
        </div>
        <p>下月草案沿用复盘月的生活额度、必要支出和储蓄目标。未结束月份的收入优先取计划值，缺失时参考已到账的完整月份均值。带入后可编辑。</p>
        <button @click="planNext">带入下月规划</button><button @click="print">打印 / 导出 PDF</button>
        <p v-if="printError">{{printError}}</p>
      </template>
    </div>
  </section>
</template>
<style scoped>
.monthly-review{border:1px solid var(--color-border,#ddd);border-radius:14px;margin:10px 0;overflow:hidden}
.inside{padding:12px 15px}.pair,.controls,button.toggle{display:flex;align-items:center;justify-content:space-between;gap:8px}
button,select{font:inherit;font-size:14px;padding:8px 10px;margin:5px 5px 5px 0;border:0;border-radius:9px;background:var(--theme-primary-soft,#eef3ff);color:var(--theme-primary-text,#405ec2);cursor:pointer}
button.toggle{width:100%;padding:13px;margin:0;font-size:16px}
.report-body{line-height:1.7;overflow-wrap:anywhere}.totals{display:grid;grid-template-columns:repeat(auto-fit,minmax(110px,1fr));gap:7px;margin:10px 0}.totals span{padding:8px 10px;background:var(--theme-primary-soft,#eef3ff);border-radius:10px}.totals b,small{display:block}
p,h4{margin:8px 0}small{opacity:.8;line-height:1.6}.pair{border-bottom:1px solid var(--color-border,#ddd);padding:5px 0}
</style>
<style>
#ea-review-print{display:none}
@media print{
 body:has(#ea-review-print)>:not(#ea-review-print){display:none!important}
 html:has(#ea-review-print),body:has(#ea-review-print){height:auto!important;overflow:visible!important;background:white!important}
 #ea-review-print{display:block!important;color:black;background:white;font:12pt/1.7 sans-serif}
 #ea-review-print *{background:white!important;color:black!important}
}
</style>