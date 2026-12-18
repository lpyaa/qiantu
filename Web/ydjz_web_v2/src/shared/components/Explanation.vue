<script setup lang="ts">
import {ref,onBeforeUnmount,watch} from 'vue'
import {reportQuestion} from '../services/monthReview'
import {askCoach} from '../api/financeReaderAI'
const props=defineProps<{summary:string;report?:boolean;adjust?:boolean;category?:boolean}>()
const emit=defineEmits<{complete:[string,string]}>()
const answer=ref(''),error=ref(''),loading=ref(false)
let job:AbortController|undefined
function reset(){job?.abort();job=undefined;loading.value=false;answer.value=error.value=''}
watch(()=>props.summary,reset);onBeforeUnmount(reset)
async function ask(){
  reset();const controller=job=new AbortController()
  loading.value=true
  try{
    const source=props.summary
    await askCoach(source,props.report?reportQuestion:props.category?
      '仅围绕选定分类，区分消费频次和单次金额的影响，提出一个可量化的节省方案和每周执行步骤。缺少数据不要编造。':props.adjust?
      '根据本月偏差建议可执行的分类压缩额和剩余日均安排，比较保持预算与调整预算的取舍，不将未实现收入计为到账。':
      '解释这项提醒的依据、可能的其他原因，给出两步核对建议。不要把疑似情况说成事实。',
      controller.signal,t=>{if(job===controller)answer.value+=t})
    if(job!==controller)return
    if(answer.value.trim())emit('complete',answer.value,source)
    if(!answer.value)throw Error('未收到解读，请重试。')
  }catch(e){if(job===controller)error.value=e instanceof Error?e.message:'解读中断，请重试。'}
  finally{if(job===controller)loading.value=false}
}
</script>
<template>
  <button v-if="!loading" @click="ask">{{answer?'重新生成':report?'生成 AI 月度复盘':category?'生成分类节省计划':adjust?'AI 分析剩余开支':'AI 解读'}}</button>
  <button v-else @click="reset">分析中 · 停止</button>
  <p v-if="error" role="alert">{{error}}</p>
  <div v-if="answer" class="explanation">{{answer}}</div>
</template>
<style scoped>
button{background:var(--theme-primary,#4b63d3);color:white;font:inherit;font-size:14px;border:0;border-radius:9px;padding:8px 12px;cursor:pointer}
.explanation{white-space:pre-wrap;line-height:1.8;margin:10px 0;overflow-wrap:anywhere}
</style>