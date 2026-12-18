<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount, onDeactivated, watch } from 'vue'
import FundReplay from './FundReplay.vue'
import FundPicker from './FundPicker.vue'
import { getAiRequest } from '@shared/api/ai-request'
import { askReaderAI } from '@shared/api/financeReaderAI'
import { period, stats, type Fund } from '@shared/utils/funds'

const props=defineProps<{initial?:string;preselected?:Fund[]}>()
const presets=[
  {kind:'money',name:'货币基金',hint:'看每天的收益',pair:'易方达易理财 A · 天弘余额宝',codes:['000359','000198']},
  {kind:'bond',name:'超短债 A / C',hint:'看同一基金怎么收费',pair:'易方达安悦超短债 A · C',codes:['006662','006663']},
  {kind:'index',name:'沪深300联接',hint:'看市场下跌时的表现',pair:'易方达 · 广发沪深300联接 A',codes:['110020','270010']}
]
const picker=ref<InstanceType<typeof FundPicker>>()
const codes=ref<string[]>([])
function compareSelected(list:string[]){
  codes.value=list
  load()
}
const active=computed(()=>presets.find(p=>p.codes.join()===codes.value.join()))
function compare(p:typeof presets[number]){
  picker.value?.reset()
  codes.value=[...p.codes]
  load()
}
const principal=ref(10000)
const showAmount=(n:number)=>Math.abs(n).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})+' 元'
const delta=(n:number)=>Math.abs(n)<0.005?'基本持平':(n>0?'增加 ':'减少 ')+showAmount(n)
const days=ref(90), loading=ref(false), error=ref(''), funds=ref<Fund[]>([])
const answer=ref(''), analysing=ref(false)
let request:AbortController|undefined, ai:AbortController|undefined
function resetAI(){ai?.abort();ai=undefined;answer.value='';analysing.value=false}
function cancel(){request?.abort();request=undefined;loading.value=false;resetAI()}
onBeforeUnmount(cancel)
onDeactivated(cancel)
watch(codes,()=>{cancel();funds.value=[];error.value=''},{deep:true,flush:'sync'})
watch(days,resetAI,{flush:'sync'})
async function load(){
  cancel()
  error.value=''
  funds.value=[]
  const list=codes.value
  if(!list.length||list.some(c=>!/^\d{6}$/.test(c))||new Set(list).size!==list.length){
    error.value='请选择一只或两只不同的基金。'
    return
  }
  const controller=request=new AbortController()
  loading.value=true
  try{
    const fetched=await Promise.allSettled(list.map(async code=>{
      const {data}=await getAiRequest().get<Fund>('/api/v1/funds/'+code,{signal:controller.signal,timeout:22000})
      if (data?.code!==code||!data.points?.length) throw Error()
      return data
    }))
    if(request!==controller)return
    const valid:Fund[]=[]
    fetched.forEach((r,i)=>{
      if(r.status==='fulfilled')valid.push(r.value)
      else error.value+=list[i]+' 暂无可验证数据，请核对代码或稍后重试。'
    })
    if(valid.length===2 && (valid[0].category!==valid[1].category||valid[0].money!==valid[1].money)){
      error.value='类别不同（'+valid.map(f=>f.category).join('、')+'），请改用同类基金或只查询一只。'
      return
    }
    funds.value=valid
  }finally{if(controller===request)loading.value=false}
}
const details=ref<HTMLDetailsElement>()
function showDetails(){
  if(!details.value)return
  details.value.open=true
  details.value.scrollIntoView({block:'nearest'})
}
onMounted(()=>{
  if(props.preselected?.length){
    picker.value?.setFunds(props.preselected)
    compareSelected(props.preselected.map(f=>f.code))
  }
})
const ranges=[30,90,180,365]
const cash=computed(()=>funds.value[0]?.money)
const series=computed(()=>period(funds.value,days.value).map((points,i)=>({
  ...funds.value[i],points,last:points[points.length-1],metric:stats(points,cash.value)
})))
const start=computed(()=>series.value[0]?.points[0][0])
const end=computed(()=>series.value[0]?.last[0])
const pct=(v:number|null|undefined)=>v==null?'暂无':v.toFixed(2)+'%'
const staleDate=computed(()=>Date.now()-Date.parse(end.value)>7*86400000)
const chart=computed(()=>{
  const vals=series.value.flatMap(s=>s.metric?.curve||[])
  if(!vals.length)return null
  const max=Math.max(...vals),min=Math.min(...vals)
  const paths=series.value.map(s=>s.metric?.curve.map((v,i)=>{
    const x=(Date.parse(s.points[i][0])-Date.parse(start.value))/(Date.parse(end.value)-Date.parse(start.value))*600
    const y=max===min?90:170-160*(v-min)/(max-min)
    return x.toFixed(2)+','+y.toFixed(2)
  }).join(' '))
  return {paths,max,min}
})
const insight=computed(()=>{
  const [a,b]=series.value
  if (!a) return ''
  if (!b) return cash.value?'下面按每天每万份的收益展示，可再添加一只货币基金比较。':'下面展示这一只基金的表现，可再添加同类基金比较。'
  if (cash.value) {
    const diff=(a.last[1]-b.last[1])*principal.value/10000
    return (Math.abs(diff)<0.005?'两只在最后一个披露日的收益相差不到 1 分钱。':
      (diff>0?a.name:b.name)+'在最后一个披露日的收益多 '+showAmount(diff)+'。')+'这只是一天的差别，请结合下方整段走势看。'
  }
  const x=a.metric,y=b.metric
  if (!x||!y) return '部分日期缺少涨跌幅，无法可靠比较区间表现。'
  const diff=(x.growth-y.growth)*principal.value/100
  const fall=x.drawdown-y.drawdown
  return (Math.abs(diff)<0.005?'两只期末金额基本相同。':(diff>0?a.name:b.name)+'的期末金额多 '+showAmount(diff)+'。')+
    (Math.abs(fall)<0.005?'两只从高点跌下来的最大幅度接近。':(fall<0?a.name:b.name)+'从高点跌下来的最大幅度较小，相差 '+Math.abs(fall).toFixed(2)+' 个百分点。')
})
const labels=['管理费率','托管费率','销售服务费率','最高申购费率','最高赎回费率']
const feeKey=ref('销售服务费率')
const feeNotes:Record<string,string>={
  '销售服务费率':'用于销售和持有人服务。同一只基金的不同份额，这项费率可能不同。',
  '管理费率':'支付给管理人。联接基金等产品的实际计费基数可能低于持有金额。',
  '托管费率':'支付给保管基金资产的托管机构，具体计费基数以产品文件为准。'
}
const summary=computed(()=>series.value.map(s=>({
  基金:s.name,代码:s.code,类别:s.category,区间:[start.value,end.value],交易状态:s.status,
  缓存回退:s.stale,披露条数:s.points.length,
  ...(s.money?{期末每万份收益元:s.last[1],期末七日年化:pct(s.last[2])}:
    {区间变化:pct(s.metric?.growth),最大回撤:pct(s.metric?.drawdown),年化波动率:pct(s.metric?.vol)}),
  费率百分数:s.fees
})))
async function analyse(topic:string){
  resetAI()
  const controller=ai=new AbortController()
  analysing.value=true
  try{
    await askReaderAI({article:{key:'fund-comparison',title:'基金历史区间与费率',source:'天天基金公开资料及本地计算',truncated:false,
      text:summary.value.map((s,i)=>'【段落'+(i+1)+'】'+JSON.stringify(s)).join('\n')},
      question:topic+'。用不超过180字的口语回答，先讲结论再用表内数字举例，遇到专业词就解释含义。先提醒暂停申购、过期或样本不足等限制，再比较同区间的风险和持有费用，说明适合继续核查的事项。有一只就单独解释。最高费率不是实付，不能重复扣除运作费，不把七日年化当预期收益，不给出买卖指令。',history:[],selection:''},
      controller.signal,t=>{if(ai===controller)answer.value+=t})
  }catch{if(ai===controller)answer.value='AI 解读未完成，可直接查阅上方数据。'}
  finally{if(ai===controller)analysing.value=false}
}
</script>

<template>
  <section>
    <FundPicker ref="picker" @compare="compareSelected" @clear="codes=[]"/>
    <h4>也可以试试这些组合</h4>
    <div class="choices">
      <button v-for="p in presets" :key="p.kind" :aria-pressed="active===p" @click="compare(p)">
        <b>{{p.hint}}</b><span>{{p.name}}</span>
        <small>{{p.pair}}</small>
        <small v-if="initial===p.kind">来自刚才的筛选</small>
      </button>
    </div>
    <p v-if="loading" role="status">正在读取 {{codes.filter(Boolean).join(' 和 ')}} 的历史记录…</p>
    <div v-if="error" role="alert">{{error}} <button @click="load">重试</button></div>
    <template v-if="funds.length">
      <div v-for="s in funds" :key="s.code" class="notices">
        <p class="warn" v-if="!s.status.startsWith('开放申购')">{{s.name}} · {{s.status}}。请先向销售平台核实能否买入。</p>
        <p class="warn" v-if="s.stale">{{s.name}} 暂未更新，以下使用 {{s.checked.slice(0,10)}} 的缓存。</p>
      </div>
      <FundReplay :choices="funds" loaded/>
      <div class="line"><button v-for="n in ranges" :key="n" :aria-pressed="days===n" @click="days=n">近{{n}}天</button></div>
      <p v-if="!series.length">该时段共同披露日不足两天，请扩大区间。</p>
      <template v-else>
        <div class="line"><strong>{{cash?'假设持有':'假设期初投入'}}</strong><select v-model="principal" aria-label="模拟本金">
          <option v-for="n in [1000,5000,10000,50000]" :key="n" :value="n">{{n.toLocaleString('zh-CN')}} 元</option>
        </select></div>
        <p>{{start}} 至 {{end}} · 按实际共同披露日期计算，仅回看历史，无法预测未来。</p>
        <p class="warn" v-if="staleDate">最近一条共同记录已超过七天，请核实披露时间。</p>
        <div class="cards">
          <article v-for="(s,i) in series" :key="s.code">
            <strong><i :class="{second:i}"></i>{{s.name}}</strong>
            <small>{{s.code}} · {{s.status}}</small>
            <template v-if="cash">
              <small>{{end}} 当日收益估算</small>
              <b class="big">{{s.last[1]<0?'−':''}}{{showAmount(s.last[1]*principal/10000)}}</b>
              <span>每万份当天收益 {{s.last[1].toFixed(4)}} 元</span>
            </template>
            <template v-else-if="s.metric">
              <small>到期末约有</small>
              <b class="big">{{showAmount(principal*(1+s.metric.growth/100))}}</b>
              <span>{{delta(principal*s.metric.growth/100)}} · {{pct(s.metric.growth)}}</span>
              <p>从高点最多跌了 <strong>{{pct(s.metric.drawdown)}}</strong></p>
              <small v-if="s.metric.drawdown">假如高点持有 {{principal.toLocaleString('zh-CN')}} 元，到低点会少约 {{showAmount(principal*s.metric.drawdown/100)}}。</small>
            </template>
            <p v-else>缺少涨跌数据，无法换算金额。</p>
          </article>
        </div>
        <div class="takeaway" aria-live="polite">{{insight}}</div>
        <p>{{cash?'假设每份 1 元，按最新共同披露日的每万份收益换算。七日年化不能当作未来一年的实际收益。':'期末金额按每日涨跌幅连乘估算，未计个人申购和赎回费。高点跌幅是另一种情景，不能再从期末金额里扣一次。'}}</p>
        <h4>持有时怎么收费？</h4>
        <p v-if="active?.kind==='bond'">A 和 C 是同一只基金的两种收费方式。先看买入时收多少，再看持有期间的销售服务费。</p>
        <div class="line"><button v-for="key in labels.slice(0,3)" :key="key" :aria-pressed="feeKey===key" @click="feeKey=key">{{key.slice(0,-1)}}</button></div>
        <p>{{feeNotes[feeKey]}} 下面假设计费基数全年保持 {{principal.toLocaleString('zh-CN')}} 元。</p>
        <div v-for="s in series" :key="s.code" class="fee"><span>{{s.name}}</span><b>{{s.fees[feeKey]==null?'暂无费率':'约 '+showAmount(principal*s.fees[feeKey]/100)+'/年'}}</b></div>
        <p>每次只估算一项费用。运作费已反映在净值中，买入和卖出还要另查交易费。<button class="textbtn" @click="showDetails">查看完整费率 ↓</button></p>
        <h4>想进一步了解？</h4>
        <div class="line" v-if="!analysing">
          <button v-for="q in [cash?'每天收益为什么会变？':'中途跌得多吗？','哪些费用影响更大？','这些数据有什么局限？']" :key="q" @click="analyse(q)">问 AI · {{q}}</button>
        </div>
        <button v-else @click="resetAI">停止分析</button>
        <p>仅发送公开基金数据和所选问题，不发送模拟本金或个人账本。</p>
        <article v-if="answer||analysing" role="status">{{answer||'正在分析…'}}</article>
        <h4>{{cash?'每天每万份赚了多少（元）':'从第一天算起，涨跌了多少（%）'}}</h4>
        <div class="legend"><span v-for="(s,i) in series" :key="s.code"><i :class="{second:i}"></i>{{s.name}} · {{i?'虚线':'实线'}}</span></div>
        <div class="plot" v-if="chart">
          <div><span>{{chart.max.toFixed(4)}}</span><span>{{chart.min.toFixed(4)}}</span></div>
          <svg viewBox="0 0 600 180" preserveAspectRatio="none" role="img" :aria-label="cash?'万份收益走势':'累计涨跌走势'">
            <path d="M0 10H600 M0 90H600 M0 170H600" stroke="currentColor" opacity=".12"/>
            <polyline v-for="(path,i) in chart.paths" :key="i" :points="path" fill="none" :stroke="i?'#cc751f':'#3976d4'" stroke-width="2.3" :stroke-dasharray="i?'6 3':undefined" vector-effect="non-scaling-stroke"/>
          </svg>
        </div>
        <div class="ends" v-if="chart"><span>{{start}}</span><span>{{end}}</span></div>
        <details ref="details">
          <summary>完整费率和专业指标</summary>
          <p v-if="!cash">最大回撤看的是从高点到后续低点最多跌了多少。年化波动率描述日常涨跌的幅度，越大通常起伏越明显，不代表一定会亏这么多。</p>
          <p>申购就是买入，赎回就是卖出。最高费率是上限，实际收费请查看销售平台。</p>
        <table>
          <thead><tr><th>指标</th><th v-for="s in series" :key="s.code">{{s.name}}<small>{{s.code}}</small></th></tr></thead>
          <tbody>
            <tr><td>披露条数</td><td v-for="s in series" :key="s.code">{{s.points.length}}</td></tr>
            <tr><td>{{cash?'期末万份收益':'期末单位净值'}}</td><td v-for="s in series" :key="s.code">{{s.last[1].toFixed(4)}} 元</td></tr>
            <tr><td>{{cash?'七日年化':'区间涨跌'}}</td><td v-for="s in series" :key="s.code">{{pct(cash?s.last[2]:s.metric?.growth)}}</td></tr>
            <template v-if="!cash">
              <tr><td>最大回撤</td><td v-for="s in series" :key="s.code">{{pct(s.metric?.drawdown)}}<small v-if="s.metric?.high">{{s.metric.high}} 至 {{s.metric.low}}</small></td></tr>
              <tr><td>年化波动率</td><td v-for="s in series" :key="s.code">{{pct(s.metric?.vol)}}</td></tr>
            </template>
            <tr v-for="label in labels" :key="label"><td>{{label}}</td><td v-for="s in series" :key="s.code">{{pct(s.fees[label])}}</td></tr>
          </tbody>
        </table>
        <p v-if="cash">货币基金用每万份收益和七日年化展示，不按单位净值推算回撤或波动。七日年化不代表未来收益。</p>
        <p v-else>按披露日涨跌幅连乘，首日为基准。最大回撤取先峰后谷的最大跌幅，年化波动率取日收益样本标准差 × √252。缺少涨跌幅时不估算，低频披露或短区间结果仅供参考。</p>
        <p>前三项为年运作费率，已反映在净值中。最高申购、赎回费率并非实付费用，具体取决于金额、渠道和持有时间。暂无不等于免费。</p>
        </details>
        <details v-for="s in series" :key="s.code">
          <summary>{{s.name}} · {{cash?'历史万份收益':'历史单位净值'}}</summary>
          <div class="scroll"><table><thead><tr><th>日期</th><th>{{cash?'万份收益':'净值'}}</th><th>{{cash?'七日年化':'日涨跌'}}</th></tr></thead>
          <tbody><tr v-for="p in [...s.points].reverse()" :key="p[0]"><td>{{p[0]}}</td><td>{{p[1].toFixed(4)}}</td><td>{{pct(p[2])}}</td></tr></tbody></table></div>
        </details>
        <details>
          <summary>数据来源与更新时间</summary>
          <p>天天基金公开数据，服务端缓存 15 分钟。交易状态可能变化。</p>
          <p v-for="s in funds" :key="s.code">{{s.name}} · {{s.category}} · {{s.checked.slice(0,16).replace('T',' ')}}（北京时间）<br/>
            <a :href="'https://fund.eastmoney.com/'+s.code+'.html'" target="_blank" rel="noopener noreferrer">净值来源 ↗</a>　<a :href="'https://fundf10.eastmoney.com/jbgk_'+s.code+'.html'" target="_blank" rel="noopener noreferrer">费率来源 ↗</a>
          </p>
        </details>
      </template>
    </template>
  </section>
</template>

<style scoped>
.line,form,.cards{display:flex;gap:8px;flex-wrap:wrap;align-items:end;margin:12px 0}
label{flex:1;min-width:110px}
button,input,article,.plot{background:var(--color-bg-container,#fff);color:inherit;border:1px solid var(--color-border,#ddd);padding:9px 11px;border-radius:10px;box-sizing:border-box;font:inherit}
button,summary{cursor:pointer}button:disabled{opacity:.55}
input{display:block;font-size:16px;margin-top:5px;width:100%}
button[aria-pressed=true],.primary{background:var(--theme-primary,#5455c9);color:white;font-weight:600}
.cards{align-items:stretch}article{flex:1;min-width:min(210px,100%);white-space:pre-wrap;line-height:1.85}
b,small{display:block}p,small{font-size:12px;color:var(--color-text-secondary)}a{color:var(--theme-primary)}
.warn,[role=alert]{color:var(--color-expense,#bb521b)}
i{display:inline-block;width:10px;height:10px;border-radius:50%;background:#3976d4;margin-right:6px}i.second{background:#cc751f}
.plot{display:flex;gap:8px;font-size:11px}.plot div{display:flex;flex-direction:column;justify-content:space-between}.plot svg{min-width:0;flex:1;height:172px}
table{width:100%;border-collapse:collapse;table-layout:fixed;font-variant-numeric:tabular-nums;font-size:13px}
td,th{text-align:right;border-bottom:1px solid var(--color-border,#ddd);padding:8px 2px;overflow-wrap:anywhere}
td:first-child,th:first-child{text-align:left}
details{margin-bottom:12px}.scroll{max-height:230px;overflow:auto}
@container(max-width:420px){td,th,td small{font-size:11px}.line button{padding:7px 8px}}
.hint{flex-basis:100%}.choices{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px}
.choices button{text-align:left;line-height:1.6;padding:12px}
.choices button[aria-pressed=true]{background:var(--theme-primary-soft,#edf3ff);border-color:var(--theme-primary,#5455c9);color:inherit}
.choices span{font-size:12px;color:var(--theme-primary-text,#415ca9)}
.textbtn{background:none;border:0;color:var(--theme-primary-text,#415ca9);padding:6px 0;text-decoration:underline}
select{font:inherit;font-weight:600;padding:6px;color:inherit;background:var(--color-bg-container,#fff);border:1px solid var(--color-border,#ddd);border-radius:8px}
.big{font-size:21px;font-variant-numeric:tabular-nums}
.cards article{white-space:normal;flex-basis:0}
.cards article p{margin:4px 0}
.takeaway{border-left:3px solid var(--theme-primary,#5455c9);padding:10px 14px;background:var(--theme-primary-soft,#edf3ff);font-size:14px}
h4{font-size:15px;margin:18px 0 6px}
.fee,.ends,.legend{display:flex;flex-wrap:wrap;gap:4px 12px;justify-content:space-between;margin:6px 0}
.ends,.legend{font-size:12px}
details{border-top:1px solid var(--color-border,#ddd);padding-top:10px}
summary{font-weight:600}
@container(max-width:600px){.choices{grid-template-columns:1fr}.choices button{padding:8px 10px}.choices b{display:inline;margin-right:8px}.line{gap:6px}.line button{padding:8px 6px}}
</style>
