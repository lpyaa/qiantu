<script setup lang="ts">
import {computed,ref,watch,onBeforeUnmount,onDeactivated,onActivated} from 'vue'
import {getAiRequest} from '@shared/api/ai-request'
import {rankFunds,type Candidate,type ScreenedFund} from '@shared/utils/funds'
import {cents} from '@shared/utils/coach'

type Scan={items:ScreenedFund[];directorySize:number;total:number;examined:number;verified:number;errors:number;complete:boolean;stale:boolean;checked:string}
const props=defineProps<{kind:string;kinds:string[];risk:string;horizon:string;limit:number;monthly:number;cash:number;forecast:boolean}>()
const emit=defineEmits<{replay:[code:string];choices:[items:Candidate[]];compare:[items:Candidate[]];change:[facts:object[]]}>()
const scan=ref<Scan>(),error=ref(''),maxLoss=ref(''),preference=ref('auto')
const picks=ref<string[]>([])
const labels:Record<string,string>={money:'货币基金',bond:'超短债基金',index:'宽基指数联接基金'}
const risks:Record<string,string>={money:'赎回到账时间可能变化，仍有亏损风险。',bond:'利率上升或信用恶化可能引起净值下跌。',index:'股票市场波动可能造成较大且持续的亏损。'}
const money=(n:number)=>(n/100).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})+' 元'
const riskLabel=computed(()=>({small:'只接受小幅波动',moderate:'可接受一定亏损',large:'能承受较大且持续的亏损'})[props.risk])
const term=computed(()=>({short:'不到一年',medium:'一年至不足五年',long:'至少五年'})[props.horizon])
const cap=computed(()=>!maxLoss.value.trim()?null:cents(maxLoss.value))
const invalid=computed(()=>cap.value!=null && !(cap.value>0))
const ranked=computed(()=>rankFunds(scan.value?.items||[],{kinds:props.kinds,risk:props.risk,horizon:props.horizon,
  limit:props.limit,cap:cap.value,preference:preference.value}))
const filtered=computed(()=>ranked.value.filter(c=>props.kind==='all'||c.kind===props.kind))
const matches=computed(()=>filtered.value.slice(0,5))
const options=computed(()=>matches.value.filter(c=>picks.value.includes(c.item.code)))
function explainPosition(index:number){
  const entry=matches.value[index]
  const other=matches.value[index+1] ?? filtered.value[index+1]
  if(!other)return ''
  const strengths=[
    {label:'用途更贴近你的选择',gap:entry.purpose-other.purpose},
    {label:'风险项得分更高',gap:entry.riskPoints-other.riskPoints},
    {label:'标示年费率合计更低',gap:entry.cost-other.cost},
    {label:'起购门槛更低',gap:entry.headroom-other.headroom}
  ].sort((a,b)=>b.gap-a.gap)
  if(entry.score===other.score)return '与下一只同分，依次按较低风险等级、较低年费率和代码顺序展示。'
  return '比下一只高 '+(entry.score-other.score).toFixed(1)+' 分，主要优势是'+strengths[0].label+'。'
}
const facts=computed(()=>matches.value.map((c,index)=>({名次:index+1,名称:c.item.name,代码:c.item.code,平台风险:c.item.rating,
  起购元:c.item.minimum,年运作费率合计:c.annual.toFixed(2)+'%',数据日期:c.last,历史最大回撤:c.decline==null?'不适用':c.decline.toFixed(2)+'%',
  匹配分:c.score,用途:c.purpose,风险:c.riskPoints,费用:c.cost,门槛:c.headroom})))
watch(facts,list=>{
  const first=matches.value[0]
  picks.value=matches.value.filter(c=>c.kind===first.kind).slice(0,2).map(c=>c.item.code)
  emit('change',list)
  emit('choices',matches.value.map(c=>c.item))
},{immediate:true})
let controller:AbortController|undefined
let timer:ReturnType<typeof setTimeout>|undefined
function stop(){clearTimeout(timer);controller?.abort();controller=undefined}
onBeforeUnmount(stop)
onDeactivated(stop)
onActivated(()=>{if(!controller&&!scan.value?.complete)load()})
async function load(){
  stop()
  error.value=''
  const req=controller=new AbortController()
  try{
    const {data}=await getAiRequest().get<Scan>('/api/v1/funds/candidates',{
      params:{kind:'all',progress:true},signal:req.signal,timeout:30000
    })
    if(req!==controller)return
    if(!Array.isArray(data?.items)||typeof data.complete!=='boolean')throw Error()
    scan.value=data
    if(!data.complete)timer=setTimeout(load,4000)
  }catch{
    if(req===controller)error.value='暂时无法核验基金资料，请重试。'
  }finally{if(req===controller)controller=undefined}
}
load()
function toggle(c:typeof matches.value[number]){
  const code=c.item.code
  if(picks.value.includes(code))picks.value=picks.value.filter(s=>s!==code)
  else if(options.value.some(o=>o.kind!==c.kind))picks.value=[code]
  else if(picks.value.length<2)picks.value=[...picks.value,code]
}
</script>
<template>
  <section class="recommend">
    <h3>{{forecast?'按每月定投预算推荐基金':'按你的情况排序'}}</h3>
    <p v-if="forecast">每月模拟 {{money(limit)}}，按单期金额核对普通起购门槛。你选择的期限为{{term}}，{{riskLabel}}。普通起购门槛和定投门槛可能不同。</p>
    <p v-else>预计月结余 {{money(monthly)}}，当前闲钱 {{money(cash)}}。以较小的 {{money(limit)}} 核对起购门槛。资金可放{{term}}，你{{riskLabel}}。</p>
    <div v-if="kinds.length>1" class="row">
      <b>更看重什么？</b>
      <button :aria-pressed="preference==='auto'" @click="preference='auto'">按期限和风险</button>
      <button :aria-pressed="preference==='liquid'" @click="preference='liquid'">方便用钱</button>
      <button :aria-pressed="preference==='steady'" @click="preference='steady'">偏好短债</button>
      <button v-if="kinds.includes('index')" :aria-pressed="preference==='growth'" @click="preference='growth'">长期跟踪指数</button>
    </div>
    <template v-if="kinds.length>1">
      <label class="tolerance">历史下跌情景中，最多能接受少多少钱？（选填）
        <input v-model="maxLoss" inputmode="decimal" maxlength="14" placeholder="输入金额，单位元" />
      </label>
      <small>按高点持有 {{money(limit)}} 换算，排除历史跌幅超过该金额的债券和指数基金。货币基金没有可比回撤，不做这项过滤。未来损失可能更大。</small>
    </template>
    <p v-if="invalid" role="alert">请填写正数，最多两位小数。若不能接受亏损，请返回上方修改风险选择。</p>
    <div v-if="error" role="alert">{{error}} <button @click="load">重试</button></div>
    <p v-else-if="!scan" role="status">正在获取全目录筛选结果…</p>
    <template v-else>
      <p v-if="scan.stale" role="alert">目录更新失败，使用旧缓存。</p>
      <small>目录更新于 {{scan.checked.slice(0,16).replace('T',' ')}} · 扫描 {{scan.directorySize.toLocaleString()}} 条份额，{{scan.total}} 条进入核验。</small>
      <div v-if="!scan.complete" role="status">
        <progress :value="scan.examined" :max="scan.total||1"></progress>
        正在核验 {{scan.examined}} / {{scan.total}}，全部完成后自动排序。可离开页面，后台会继续。
      </div>
      <template v-else-if="!invalid">
        <p role="status">通过资料核验 {{scan.verified}} 条，按你的条件筛选并合并同名份额后，符合条件的产品共 {{ranked.length}} 只。{{kind==='all'?'综合':labels[kind]}}显示前 {{matches.length}} 只。</p>
        <p v-if="scan.errors">其中 {{scan.errors}} 条查询或解析失败，未计入排名。</p>
        <details>
          <summary>覆盖哪些基金？分数怎么算？</summary>
          <p>全目录先按产品范围过滤，覆盖普通货币基金中名称不以 B、D、E、F、I、R、Y 结尾的份额、名称含超短债的中短债基金，以及沪深300、中证500、中证A500和上证50的 ETF 联接 A/C 份额。排除名称含持有期、封闭、增强等标记的产品。其他类别未评分。</p>
          <p>仅保留平台标明开放申购和赎回、近 90 天有足够记录、费率和风险资料可核实的份额。每个份额独立算分后，同类名称仅差 A/C 后缀的产品保留较高分。</p>
          <p>用途 35 分，优先与你选择的用途和期限一致的类型。风险 35 分，平台等级越低、同类中历史最大回撤越小，得分越高。货币基金回撤项取中间分，不视为零风险。</p>
          <p>费用 20 分，按 20 ÷（1 + 三项年费率之和的百分数值）估算。门槛 10 分，按起购后剩余额度占筛选金额的比例给分。权重是本工具的比较规则，分数不代表收益率、安全概率或正式风险测评结果。</p>
        </details>
        <p v-if="!matches.length">没有满足当前条件且资料完整的候选。可查看其他可选类型或核对输入。</p>
        <article v-for="(c,i) in matches" :key="c.item.code" :class="{picked:picks.includes(c.item.code)}">
          <div class="row"><strong>{{i+1}}. {{c.item.name}}</strong><b>匹配 {{c.score.toFixed(1)}} 分</b></div>
          <small>{{c.item.code}} · {{labels[c.kind]}} · {{c.item.rating}} · {{c.item.status}} · 截至 {{c.last}}</small>
          <p><b>为什么入选</b>　{{c.kind===c.preferred?'符合当前优先考虑的资金用途。':'在你可接受的期限和风险范围内，可作其他选择。'}}起购 {{c.item.minimum}} 元，{{forecast?'在每月模拟额度内。':'未超过当前筛选参考额。'}}</p>
          <p v-if="forecast">{{c.kind==='money'?(horizon==='short'?'资金不到一年可能要用，优先比较流动性和赎回到账时间。':'按你的风险偏好，可比较流动性和费用。'):c.kind==='bond'?'资金至少一年不用，且能接受一定亏损，可比较短债波动。':'资金至少五年不用，且能承受较大亏损，可比较长期指数跟踪表现。'}}</p>
          <p v-if="c.decline!=null">从 {{c.item.points[0][0]}} 起最大回撤 {{c.decline.toFixed(2)}}%，若在高点持有 {{money(limit)}}，低点约少 {{money(c.loss)}}。</p>
          <p v-else>货币基金以万份收益披露，不能据此认定本金没有风险。</p>
          <p>管理、托管和销售服务年费率合计 {{c.annual.toFixed(2)}}%，{{c.item.fees['最高申购费率']==null?'申购费待核实':'最高申购费率 '+c.item.fees['最高申购费率']+'%'}}。{{risks[c.kind]}}</p>
          <p v-if="explainPosition(i)">{{explainPosition(i)}}</p>
          <small>用途 {{c.purpose}}/35　风险 {{c.riskPoints}}/35　费用 {{c.cost}}/20　门槛 {{c.headroom}}/10</small>
          <div class="row">
            <a :href="'https://fund.eastmoney.com/'+c.item.code+'.html'" target="_blank" rel="noopener noreferrer">核对天天基金资料 ↗</a>
            <button @click="emit('replay',c.item.code)">回测这只基金</button>
            <button :aria-pressed="picks.includes(c.item.code)" :disabled="picks.length===2 && !picks.includes(c.item.code) && options[0]?.kind===c.kind" @click="toggle(c)">{{picks.includes(c.item.code)?'已选 · 移除':options.length&&options[0].kind!==c.kind?'改选这一类':'加入对比'}}</button>
          </div>
        </article>
        <small v-if="matches.length">可选择最多两只同类基金。费率标示值不等于实际费用，交易前请核对最新产品文件与销售平台风险测评。</small>
        <button v-if="options.length" class="primary" @click="emit('compare',options.map(o=>o.item))">{{options.length===2?'对比已选两只':'查看已选基金'}}</button>
      </template>
    </template>
  </section>
</template>
<style scoped>
.recommend{margin:14px 0;line-height:1.65}
.row{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin:8px 0}
article{padding:12px 14px;margin:10px 0;border:1px solid var(--color-border,#ddd);border-radius:12px;background:var(--color-bg-container,#fff)}
.picked{border-color:var(--theme-primary,#5455c9)}
button,input{font:inherit;padding:8px 11px;color:inherit;border:1px solid var(--color-border,#ddd);border-radius:9px;background:var(--color-bg-container,#fff)}
input{display:block;box-sizing:border-box;width:100%;margin:5px 0;font-size:16px}
button,summary{cursor:pointer}button:disabled{opacity:.55;cursor:default}
progress{width:100%}button[aria-pressed=true],.primary{background:var(--theme-primary,#5455c9);color:white}
small{display:block;color:var(--color-text-secondary);font-size:12px}
a{color:var(--theme-primary-text,#415ca9)}
[role=alert]{color:var(--color-expense,#bb521b)}
</style>
