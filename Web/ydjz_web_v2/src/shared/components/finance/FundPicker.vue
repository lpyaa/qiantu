<script setup lang="ts">
import {computed,ref,watch,onBeforeUnmount,onDeactivated,nextTick} from 'vue'
import {getAiRequest} from '@shared/api/ai-request'

type Match={code:string;name:string;category:string}
type Page={items:Match[];total:number;checked:string;stale:boolean}
const emit=defineEmits<{compare:[codes:string[]];clear:[]}>()
const query=ref(''), input=ref<HTMLInputElement>(), selected=ref<Match[]>([])
const hits=ref<Match[]>([]), total=ref(0), loading=ref(false), error=ref(''), checked=ref(''), stale=ref(false)
const same=ref(true), searched=ref(false)
const filter=computed(()=>same.value && selected.value.length===1 ? selected.value[0].category : '')
const term=computed(()=>query.value.trim())
const direct=computed(()=>/^\d{6}$/.test(term.value)&&!selected.value.some(f=>f.code===term.value))
let timer:ReturnType<typeof setTimeout>|undefined
let active:AbortController|undefined
function cancel(){
  clearTimeout(timer)
  active?.abort()
  active=undefined
  loading.value=false
}
function reset(){
  cancel()
  query.value=''
  selected.value=[]
  same.value=true
}
function setFunds(items:Match[]){
  reset()
  selected.value=items.map(({name,code,category})=>({name,code,category}))
}
defineExpose({reset,setFunds})
onBeforeUnmount(cancel)
onDeactivated(cancel)
watch([term,filter],()=>{
  cancel()
  hits.value=[]
  total.value=0
  error.value=checked.value=''
  searched.value=false
  if(term.value && selected.value.length<2)timer=setTimeout(()=>search(),300)
},{flush:'sync'})
async function search(more=false){
  cancel()
  if(!term.value||selected.value.length>=2)return
  const req=active=new AbortController()
  loading.value=true
  error.value=''
  try {
    const {data}=await getAiRequest().get<Page>('/api/v1/funds/search',{
      signal:req.signal,timeout:24000,params:{q:term.value,category:filter.value,offset:more?hits.value.length:0}
    })
    if(active!==req)return
    if(!Array.isArray(data?.items))throw new Error()
    hits.value=more?[...hits.value,...data.items]:data.items
    total.value=data.total
    checked.value=data.checked.slice(0,10)
    stale.value=data.stale
    searched.value=true
  }catch{
    if(active===req)error.value='基金目录暂时无法读取。请重试，或从下方示例开始。'
  }finally{if(active===req)loading.value=false}
}
function choose(item:Match){
  if(selected.value.length>=2 || selected.value.some(f=>f.code===item.code))return
  selected.value=[...selected.value,item]
  if(selected.value.length===2)query.value=''
  same.value=true
  emit('clear')
  if(selected.value.length===1)nextTick(()=>input.value?.select())
}
function remove(code:string){
  selected.value=selected.value.filter(s=>s.code!==code)
  same.value=true
  emit('clear')
  nextTick(()=>input.value?.focus())
}
function submit(){
  const list=selected.value.map(f=>f.code)
  if(list.length){query.value='';emit('compare',list)}
}
</script>
<template>
  <div class="picker">
    <h3>搜索基金</h3>
    <div v-for="s in selected" :key="s.code" class="picked">
      <div><b>{{s.name}}</b><small>{{s.category}} · {{s.code}}</small></div>
      <button :aria-label="'移除'+s.name" @click="remove(s.code)">移除</button>
    </div>
    <template v-if="selected.length<2">
      <form @submit.prevent="search()">
        <input ref="input" v-model="query" type="search" maxlength="64" aria-label="搜索基金名称或关键词" :placeholder="selected.length?'再搜一只基金':'例如 华夏、沪深300、红利'" @keydown.esc="query=''"/>
        <button class="main" :disabled="!term||loading">搜索</button>
      </form>
      <label v-if="selected.length && selected[0].category"><input type="checkbox" v-model="same"/> 只看同类 · {{selected[0].category}}</label>
      <small v-else>输入名称、拼音首字母或代码。多个关键词用空格隔开，如“易方达 沪深300”。</small>
      <div role="status">
        <small v-if="loading">正在搜索基金目录…</small>
        <p v-else-if="error">{{error}} <button @click="search()">重试</button></p>
        <small v-else-if="searched && total">找到 {{total}} 条 · 天天基金{{stale?'旧缓存':'目录'}} {{checked}} · 点击名称选择</small>
        <p v-else-if="searched">{{filter?'没找到同类基金，请换个关键词或取消同类筛选。':'没有匹配结果，试试缩短名称或用空格拆分关键词。'}}</p>
      </div>
      <div v-if="hits.length" class="matches" :key="term+filter">
        <button v-for="item in hits" :key="item.code" :disabled="selected.some(s=>s.code===item.code)" @click="choose(item)">
          <span><b>{{item.name}}</b><small>{{item.category}} · {{item.code}}</small></span>
          <span>{{selected.some(s=>s.code===item.code)?'已选':'＋ 选择'}}</span>
        </button>
        <button v-if="hits.length<total" :disabled="loading" @click="search(true)">显示更多结果（{{hits.length}} / {{total}}）</button>
      </div>
      <button v-if="direct && !loading && (error || (searched&&!total&&!filter))" @click="choose({name:'基金 '+term,code:term,category:''})">直接使用代码 {{term}}</button>
    </template>
    <template v-if="selected.length">
      <p v-if="selected.length===2 && selected[0].category && selected[1].category && selected[0].category!==selected[1].category">类别不同，请移除一只，换成同类基金后再比较。</p>
      <button v-else class="main go" @click="submit">{{selected.length===1?'单独查看这只基金':'开始对比这两只基金'}}</button>
    </template>
  </div>
</template>
<style scoped>
.picker{margin-bottom:16px}
form,.picked,.matches button{display:flex;align-items:center;gap:10px;justify-content:space-between}
form{margin-bottom:6px}
input[type=search],button,.picked{border:1px solid var(--color-border,#ddd);border-radius:10px;color:inherit;background:var(--color-bg-container,#fff);padding:10px;font:inherit}
input[type=search]{min-width:0;flex:1;font-size:16px}
button{cursor:pointer;font-weight:600}
button:disabled{opacity:.55;cursor:default}
.main{background:var(--theme-primary,#5455c9);border:0;color:white;padding:11px 17px}
.go{width:100%;margin-top:10px}
small{display:block;font-size:12px;color:var(--color-text-secondary);font-weight:400}
.matches{max-height: min(320px,40vh);overflow:auto;border-radius:10px;border:1px solid var(--color-border,#ddd);margin-top:8px;overscroll-behavior:contain}
.matches button{width:100%;text-align:left;border:none;border-radius:0;border-bottom:1px solid var(--color-border,#ddd)}
.matches button:hover,.picked{background:var(--theme-primary-soft,#eef3ff)}
.picked{margin:8px 0}
.picked button,.matches button span+span{flex:none;color:var(--theme-primary-text,#465baa)}
label{display:flex;align-items:center;gap:5px;font-size:13px}
.picked div,.matches span:first-child{min-width:0;overflow-wrap:anywhere}
</style>
