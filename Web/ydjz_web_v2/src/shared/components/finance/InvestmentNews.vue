<script setup lang="ts">
import { FileText, TrendingUp, ShieldAlert, ListChecks } from 'lucide-vue-next'
import { matchArticle, sections } from '@shared/utils/financeDisplay'
import { computed, ref, watch, onMounted, onBeforeUnmount, onDeactivated } from 'vue'
import { financeLearningApi, type FinanceFeed, type FinanceNews } from '@shared/api/financeLearning'
import { askReaderAI } from '@shared/api/financeReaderAI'

const props=defineProps<{focus:string;kinds:string[];auto:boolean}>()
const panel=ref<HTMLElement>()
const matched=ref('')
const labels=['披露事实','可能影响','风险情景','核验清单']
const icons=[FileText,TrendingUp,ShieldAlert,ListChecks]
const prompt=computed(()=>'请结合'+props.focus+'，提取有原文依据的事实，说明影响如何传导到这类基金、哪些条件下结论会改变，以及需要核验的资料。')
const cards=computed(()=>Array.from(sections(answer.value.replace(/^(已披露事实|事实|影响路径|影响|风险与不确定性|风险|待核验|核验建议)[：:]/gm,
  (_,title)=>labels[/事实/.test(title)?0:/影响/.test(title)?1:/风险/.test(title)?2:3]+'：'),labels),([label,lines])=>({
  title:label||'文章解读',text:lines.join('\n'),icon:icons[labels.indexOf(label)]||FileText
})))
let version=0
onMounted(()=>{
  if(props.auto){
    panel.value?.scrollIntoView({block:'start'})
    refresh(true)
  }
})
const feed=ref<FinanceFeed>(), item=ref<FinanceNews>(), pasted=ref(''), keyword=ref('')
const error=ref(''), loading=ref(false), busy=ref(false), answer=ref(''), scope=ref('')
const available=computed(()=> (feed.value?.articles || []).filter(a=>!keyword.value.trim() ||
  (a.title+a.summary).includes(keyword.value.trim())).slice(0,8))
let controller:AbortController|undefined
function stop(){
  controller?.abort()
  controller=undefined
  busy.value=false
  answer.value=scope.value=error.value=''
}
function cancel(){
  version++
  loading.value=false
  matched.value=''
  stop()
}
watch([item,pasted,()=>props.focus],cancel,{flush:'sync'})
onBeforeUnmount(cancel)
onDeactivated(cancel)
async function refresh(auto=false){
  if(loading.value)return
  stop()
  item.value=undefined
  feed.value=undefined
  const id=++version
  loading.value=true
  try{
    const {data}=await financeLearningApi.news()
    if(id!==version)return
    if(data.code!==0||!data.data?.articles?.length)throw new Error()
    feed.value=data.data
    if(auto){
      const result=matchArticle(feed.value.articles,props.kinds)
      if(!result){
        error.value='本批资讯没有匹配到'+props.focus+'。可换一篇资讯或粘贴公告后分析。'
        return
      }
      select(result.article)
      matched.value=result.term
      await analyse()
    }
  }catch{if(id===version)error.value='资讯暂不可用，可粘贴公告或新闻内容分析。'}
  finally{if(id===version)loading.value=false}
}
function select(a:FinanceNews){
  pasted.value=''
  item.value=a
}
async function analyse(){
  const a=item.value
  if(busy.value||(!a&&!pasted.value.trim()))return
  stop()
  const current=controller=new AbortController()
  busy.value=true
  try{
    let text=pasted.value.trim(), source='用户摘录', title='用户提供的理财信息'
    scope.value='仅分析粘贴文字，来源和日期未核实'
    if(a){
      source=a.source
      title=a.title
      text=a.summary || ''
      scope.value='仅分析标题与摘要，未获取完整正文'
      try{
        const {data}=await financeLearningApi.article(a.id)
        if(current!==controller)return
        if(data.code===0 && data.data?.article?.id===a.id){
          const body=data.data.blocks.filter(b=>b.type!=='image').map(b=>b.text).join('\n').trim()
          if(body){text=body;scope.value='分析文章文字，不含图片'}
        }
      }catch{if(current!==controller)return}
    }
    if(!text){error.value='仅有标题，缺少足够信息。请粘贴正文后分析。';return}
    if(text.length>10000)scope.value+=' · 已截取前 10000 字'
    if(text.split(/\n+/).length>90)scope.value+=' · 仅分析前 90 段'
    const content=text.slice(0,10000).split(/\n+/).filter(Boolean).slice(0,90).map((t,i)=>'【段落'+(i+1)+'】'+t).join('\n')
    const question=prompt.value+'资料日期为'+(a?.publishedAt||'未知')+'。'+scope.value+
      '。依次输出四个短段，每段以指定标题和冒号开头：披露事实、可能影响、风险情景、核验清单。事实标注【段落N】，影响用“事件 → 传导因素 → 可能结果”，风险写反向情景，核验清单列官方来源。缺乏关联就明确说，区分事实和观点，不杜撰行情或收益，不给买卖指令。'
    await askReaderAI({article:{key:'investment-review',title:title.slice(0,500),source:source.slice(0,90),text:content,
      truncated:text.length>10000||text.split(/\n+/).length>90||scope.value.includes('摘要')},question,selection:'',history:[]},
      current.signal,chunk=>{if(controller===current)answer.value+=chunk})
    if(controller===current&&!answer.value.trim())throw new Error()
  }catch{if(controller===current)error.value='解读未完成，请检查 AI 服务后重试。'}
  finally{if(controller===current)busy.value=false}
}
</script>
<template>
  <section ref="panel" class="reader">
    <div class="line"><b>理财信息分析</b><button :disabled="loading||busy" @click="refresh(auto&&!pasted.trim())">{{loading?'正在读取资讯…':feed?'刷新资讯':'读取财经资讯'}}</button><router-link to="/finance-learning">财经学堂 ↗</router-link></div>
    <p>{{prompt}}</p>
    <div v-if="item" class="source">
      <small>{{matched?'自动匹配「'+matched+'」':'已选择'}} · {{item.source}} · {{item.publishedAt||'日期未知'}}
        {{feed?.sources.find(s=>s.name===item.source)?.status==='stale'?' · 缓存可能过期':''}}</small>
      <b>{{item.title}}</b> <router-link :to="'/finance-learning/read/'+encodeURIComponent(item.id)">查看原文 ↗</router-link>
    </div>
    <p v-if="scope">{{scope}} · 非实时行情</p>
    <div v-if="busy||answer" role="status">
      <div class="cards">
        <article v-for="card in cards" :key="card.title">
          <b><component :is="card.icon" :size="19"/>{{card.title}}</b>
          <template v-if="card.title==='可能影响'&&card.text.includes('→')">
            <div v-for="(step,index) in card.text.split('→')" :key="index" class="path"><span v-if="index">↓ </span>{{step.trim()}}</div>
          </template>
          <div v-else>{{card.text}}</div>
        </article>
      </div>
      <p v-if="busy">正在核对资料并生成解读… <button @click="stop">停止分析</button></p>
    </div>
    <p v-if="error" role="alert">{{error}}</p>
    <button v-if="item&&!busy" @click="analyse">{{answer?'重新分析':'分析事实、影响与风险'}}</button>
    <details :open="!auto||!item">
      <summary>选择资讯或粘贴资料</summary>
    <template v-if="feed">
      <p>来源检查时间 {{ feed.checkedAt || '未知' }} · 非实时行情</p>
      <p v-for="s in feed.sources" :key="s.name">{{s.name}} · {{s.status==='ok'?'可用':s.status==='stale'?'缓存，可能过期':'不可用'}} · {{s.updatedAt || '更新时间未知'}}</p>
      <input v-model="keyword" type="search" placeholder="筛选标题或摘要，例如 利率" aria-label="筛选财经资讯"/>
      <p v-if="!available.length">没有匹配的资讯，可更换关键词。</p>
      <div class="news"><button v-for="a in available" :key="a.id" :aria-pressed="item?.id===a.id" @click="select(a)">{{ a.title }}<small>{{a.source}} · {{a.publishedAt || '日期未知'}}</small></button></div>
    </template>
    <label>也可粘贴基金公告、产品资料或财经新闻
      <textarea v-model="pasted" @input="item=undefined" maxlength="10000" rows="4" placeholder="建议保留标题、来源和日期。请勿粘贴账户、证件等敏感信息。"></textarea>
    </label>
    <p>关注 {{focus}}。点击分析会向模型发送所选资料、关注方向和分析问题，不附带个人账本。</p>
    <button v-if="!item&&!busy" :disabled="!pasted.trim()" @click="analyse">分析事实、影响与风险</button>
    </details>
  </section>
</template>
<style scoped>
.reader{scroll-margin-top:88px;overflow-wrap:anywhere}
.source,article{padding:14px;background:var(--color-bg-container,#f6f7fb);border-radius:12px}
.source small{margin-bottom:6px}
.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,320px),1fr));gap:10px;margin:10px 0}
article{white-space:pre-wrap;line-height:1.75}
article b{display:flex;align-items:center;gap:7px;margin-bottom:8px;color:var(--theme-primary-text)}
article:nth-child(3) b{color:#bb7217}
.path{padding:5px 10px;background:var(--theme-primary-soft);margin:4px 0;border-radius:8px}
summary{cursor:pointer;font-weight:600;margin:14px 0}

.line{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
b{font-size:16px}a{color:var(--theme-primary)}
button,input,textarea{border:1px solid var(--color-border,#ddd);font:inherit;padding:9px 12px;background:var(--color-bg-container,#fff);color:inherit;border-radius:10px;box-sizing:border-box}
button{cursor:pointer}button:disabled{opacity:.55}
input,textarea,.news button{display:block;width:100%;margin:7px 0;text-align:left}
.news{max-height:230px;overflow:auto}
small{display:block}
.news button[aria-pressed=true]{border-color:var(--theme-primary);background:var(--theme-primary-soft)}
p,small{font-size:12px;color:var(--color-text-secondary)}
label{display:block;margin-top:12px}

</style>
