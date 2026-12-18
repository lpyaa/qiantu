<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onDeactivated, ref, watch } from 'vue'
import { ArrowUp, BookOpen, MessageCircle, RefreshCw, Square, X } from 'lucide-vue-next'
import MarkdownIt from 'markdown-it'
import { askReaderAI, readerAIStatus, type ReaderAIContext, type ReaderAIHistory } from '@shared/api/financeReaderAI'

const props=defineProps<{article:ReaderAIContext;selection?:{text:string;id:number}}>()
type Message={id:number;role:'user'|'assistant';content:string;status:'done'|'streaming'|'stopped'|'error'}
const panel=ref<HTMLElement>(),list=ref<HTMLElement>(),input=ref<HTMLTextAreaElement>()
const messages=ref<Message[]>([]),question=ref(''),quote=ref(''),error=ref('')
const configured=ref(false),checking=ref(false),sending=ref(false),model=ref('')
let controller:AbortController|undefined,serial=0,messageId=0
const md=new MarkdownIt({html:false,breaks:true,linkify:false})
// 模型输出中的图片只显示替代文字，避免回答触发任意外部图片请求。
md.renderer.rules.image=(tokens,index)=>md.utils.escapeHtml(tokens[index].content || '图片')
const previousLink=md.renderer.rules.link_open
md.renderer.rules.link_open=(tokens,index,options,env,self)=>{
  tokens[index].attrSet('target','_blank');tokens[index].attrSet('rel','noopener noreferrer')
  return previousLink?previousLink(tokens,index,options,env,self):self.renderToken(tokens,index,options)
}
const suggestions=['用通俗的话总结这篇文章','解释文章中的关键金融术语','这篇文章中有哪些观点值得核实？']
const contextHint=computed(()=>!props.article.text.trim()?'本文主要为图片，AI 仅参考标题和你提供的文字。':props.article.truncated?'文章较长，AI 当前参考前部分正文。':'回答将结合当前文章的文字正文。')

async function check() {
  if(checking.value)return
  checking.value=true;error.value=''
  try{const response=await readerAIStatus();configured.value=response.data.configured;model.value=response.data.model || '';if(!configured.value)error.value='AI 模型尚未配置，请先配置现有 AI 服务。'}
  catch{configured.value=false;error.value='AI 服务暂时未连接，启动后点击重新连接。'}
  finally{checking.value=false}
}
function stop(){controller?.abort()}
function reset(){stop();serial++;sending.value=false;messages.value=[];question.value='';quote.value='';error.value=''}
watch(()=>props.article.key,()=>{reset();check()},{immediate:true})
watch(()=>props.selection,async value=>{
  if(!value)return
  quote.value=value.text.slice(0,2000)
  if(value.text)question.value='请结合这篇文章，解释我选中的这段话。'
  await nextTick();panel.value?.scrollIntoView({behavior:'smooth',block:'nearest'});input.value?.focus()
})
function history():ReaderAIHistory[]{
  const result:ReaderAIHistory[]=[]
  for(let i=0;i<messages.value.length-1;i++){
    const user=messages.value[i],answer=messages.value[i+1]
    if(user.role==='user' && answer.role==='assistant' && answer.status==='done'){
      result.push({role:'user',content:user.content.slice(0,4000)},{role:'assistant',content:answer.content.slice(0,4000)})
    }
  }
  while(result.length>12 || result.reduce((sum,m)=>sum+m.content.length,0)>14000)result.splice(0,2)
  return result
}
async function send(value?:string){
  const text=(value ?? question.value).trim()
  if(!text || sending.value || !configured.value)return
  const current=++serial,article=props.article,selected=quote.value
  const previous=history()
  messages.value.push({id:++messageId,role:'user',content:selected?`${text}\n\n摘录：${selected}`:text,status:'done'})
  const answer=ref<Message>({id:++messageId,role:'assistant',content:'',status:'streaming'})
  messages.value.push(answer.value)
  const target=messages.value[messages.value.length-1]
  question.value='';quote.value='';error.value='';sending.value=true
  const requestController=new AbortController()
  controller=requestController
  nextTick(()=>{if(list.value)list.value.scrollTop=list.value.scrollHeight})
  const timer=setTimeout(()=>requestController.abort(),125000)
  try{
    await askReaderAI({article,question:text,selection:selected,history:previous},requestController.signal,chunk=>{
      if(current!==serial)return
      target.content+=chunk
      nextTick(()=>{if(list.value && list.value.scrollHeight-list.value.scrollTop-list.value.clientHeight<240)list.value.scrollTop=list.value.scrollHeight})
    })
    if(current===serial)target.status='done'
  }catch(e){
    if(current!==serial)return
    if(requestController.signal.aborted){target.status='stopped';error.value='已停止回答。'}
    else{target.status='error';error.value=e instanceof Error?e.message:'回答失败，请重试。';if(!question.value)question.value=text}
  }finally{
    clearTimeout(timer)
    if(current===serial){sending.value=false;controller=undefined}
  }
}
function keydown(event:KeyboardEvent){if(event.key==='Enter'&&!event.shiftKey&&!event.isComposing){event.preventDefault();send()}}
onBeforeUnmount(stop)
onDeactivated(stop)
</script>

<template>
  <aside ref="panel" class="finance-ai-sidebar" aria-label="AI 文章伴读">
    <header><div><MessageCircle :size="20" /><strong>AI 文章伴读</strong></div><button type="button" :disabled="sending || !messages.length" @click="reset" title="开始新对话">新对话</button></header>
    <div class="context-card"><span><BookOpen :size="13" />正在阅读</span><h3>{{ article.title }}</h3><p>{{ contextHint }}</p></div>
    <div class="model-status"><i :class="{connected:configured}" />{{ checking?'正在连接…':configured?`已连接 · ${model}`:'暂未连接' }}<button v-if="!configured && !checking" type="button" @click="check"><RefreshCw :size="13" />重新连接</button></div>
    <div ref="list" class="reader-chat-messages" aria-label="伴读对话">
      <div v-if="!messages.length" class="chat-welcome"><h3>读到哪里，都可以问。</h3><p>可以问概念、要一个例子，也可以选中正文后点击「问 AI」。</p><button v-for="item in suggestions" :key="item" type="button" :disabled="!configured || sending" @click="send(item)">{{ item }} <ArrowUp :size="13" /></button></div>
      <div v-for="item in messages" :key="item.id" :class="['reader-chat-message',item.role]"><span class="message-author">{{ item.role==='user'?'你':'AI 伴读' }}</span><div v-if="item.role==='assistant' && item.content" class="answer-markdown" v-html="md.render(item.content)" /><p v-else class="plain-message">{{ item.content || (item.status==='streaming'?'正在思考…':'未生成回答') }}</p><small v-if="item.status==='stopped'">回答已停止，内容可能不完整</small><small v-else-if="item.status==='error'">本次回答未完成</small></div>
    </div>
    <p v-if="error" class="chat-error" role="status">{{ error }}</p>
    <form class="reader-chat-composer" @submit.prevent="send()"><div v-if="quote" class="question-quote"><span>摘录：{{ quote }}</span><button type="button" aria-label="移除提问摘录" @click="quote='' "><X :size="13" /></button></div><textarea ref="input" v-model="question" aria-label="向 AI 提问" :disabled="sending" maxlength="2000" rows="3" placeholder="例如：这篇文章里的复利是什么意思？" @keydown="keydown" /><div class="composer-actions"><span>Enter 发送 · Shift+Enter 换行</span><button v-if="sending" type="button" @click="stop"><Square :size="13" />停止回答</button><button v-else type="submit" :disabled="!configured || !question.trim()"><ArrowUp :size="15" />发送</button></div></form>
    <p class="ai-reader-note">AI 用于知识学习，回答可能有误；涉及最新数据或具体投资决策时请核实。</p>
  </aside>
</template>

<style scoped>
.finance-ai-sidebar{position:sticky;top:96px;height:calc(100vh - 120px);max-height:900px;min-height:500px;box-sizing:border-box;display:flex;flex-direction:column;border:1px solid var(--color-border);border-radius:20px;background:var(--color-bg-card);color:var(--color-text-primary);overflow:hidden;scroll-margin-top:96px}
button,textarea{font:inherit}button{cursor:pointer;border:0;background:transparent;color:var(--theme-primary)}button:disabled{opacity:.45;cursor:default}button:focus-visible,textarea:focus-visible{outline:2px solid var(--theme-primary);outline-offset:2px}
header{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:19px 20px;border-bottom:1px solid var(--color-border-light)}header div{display:flex;align-items:center;gap:8px}header button{font-size:12px}
.context-card{margin:16px 16px 8px;padding:13px 14px;border-radius:12px;background:var(--theme-primary-soft)}.context-card>span{display:flex;align-items:center;gap:5px;color:var(--theme-primary);font-size:11px}.context-card h3{font-size:13px;line-height:1.65;margin:8px 0;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}.context-card p{font-size:11px;line-height:1.7;color:var(--color-text-secondary);margin:0}
.model-status{display:flex;align-items:center;gap:5px;font-size:10px;color:var(--color-text-tertiary);padding:4px 19px 10px}.model-status i{width:5px;height:5px;background:var(--color-text-tertiary);border-radius:50%}.model-status i.connected{background:var(--color-income)}.model-status button{margin-left:auto;display:flex;gap:4px;align-items:center}
.reader-chat-messages{flex:1;min-height:120px;overflow:auto;padding:10px 18px;overscroll-behavior:contain}.chat-welcome h3{font-size:17px;margin:16px 0 10px}.chat-welcome p{font-size:12px;line-height:1.9;color:var(--color-text-secondary)}.chat-welcome>button{display:flex;align-items:center;justify-content:space-between;gap:8px;width:100%;text-align:left;padding:12px;margin:10px 0;border:1px solid var(--color-border);border-radius:10px;font-size:12px;color:var(--color-text-secondary)}
.reader-chat-message{padding:13px 0;overflow-wrap:anywhere}.message-author{font-size:11px;color:var(--theme-primary);font-weight:600}.reader-chat-message.user{padding:12px;background:var(--color-bg-container);border-radius:12px;margin:12px 0}.plain-message{white-space:pre-wrap;font-size:13px;line-height:1.9;margin:7px 0}.reader-chat-message small{font-size:10px;color:var(--color-text-tertiary)}
.answer-markdown{font-size:13px;line-height:1.95}.answer-markdown :deep(p){margin:8px 0}.answer-markdown :deep(h1),.answer-markdown :deep(h2),.answer-markdown :deep(h3){font-size:15px;margin:12px 0 6px}.answer-markdown :deep(ul),.answer-markdown :deep(ol){padding-left:22px}.answer-markdown :deep(pre){white-space:pre-wrap;background:var(--color-bg-container);padding:10px;border-radius:8px}.answer-markdown :deep(a){color:var(--theme-primary)}
.chat-error{font-size:11px;line-height:1.7;padding:8px 16px;margin:0;color:var(--color-expense);background:var(--color-expense-bg)}.reader-chat-composer{margin:12px 14px 0;padding:10px;border:1px solid var(--color-border);border-radius:13px}.reader-chat-composer textarea{resize:none;box-sizing:border-box;width:100%;border:0;background:transparent;color:var(--color-text-primary);outline:0;line-height:1.8;font-size:12px}.composer-actions{display:flex;align-items:center;justify-content:space-between;gap:6px;margin-top:6px}.composer-actions span{font-size:9px;color:var(--color-text-tertiary)}.composer-actions button{display:flex;align-items:center;gap:4px;padding:7px 9px;background:var(--theme-primary-soft);border-radius:8px;font-size:11px}.ai-reader-note{font-size:10px;line-height:1.8;color:var(--color-text-tertiary);padding:0 16px;margin:10px 0 14px}.question-quote{display:flex;align-items:flex-start;gap:8px;padding:8px;background:var(--theme-primary-soft);border-radius:6px;margin-bottom:8px;font-size:11px;line-height:1.7}.question-quote span{max-height:74px;overflow:auto;flex:1}.question-quote button{padding:0}
@media(max-width:1000px){.finance-ai-sidebar{position:relative;top:auto;height:650px;max-height:none;margin:24px auto;max-width:800px;scroll-margin-top:90px}}
@media(max-width:600px){.finance-ai-sidebar{height:650px;min-height:450px;scroll-margin-top:20px}.composer-actions span{font-size:9px}}
</style>
