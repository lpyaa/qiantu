<script setup lang="ts">
import {ref,onMounted,onUnmounted,computed} from 'vue'
import type {UnifiedMessage} from '../services/chat/UnifiedMessage'
import {loadBooking,bookingId} from '../services/chat/bookingReceipt'
const props=defineProps<{msg:UnifiedMessage;mobile?:boolean;recent?:boolean}>()
const card=ref<HTMLElement>()
const receipt=computed(()=>props.msg.booking)
let observer:IntersectionObserver|undefined
onMounted(()=>{
  if(receipt.value)return
  const load=()=>{if(!receipt.value)void loadBooking(props.msg)}
  if(props.recent||!window.IntersectionObserver){load();return}
  observer=new IntersectionObserver(entries=>{
    if(entries.some(entry=>entry.isIntersecting)){observer.disconnect();load()}
  },{rootMargin:'100px'})
  observer.observe(card.value!)
})
onUnmounted(()=>observer?.disconnect())
</script>
<template>
  <section ref="card" class="booking" role="status" aria-label="记账反馈">
    <header><b>记账成功 · #{{bookingId(msg)}}</b>
      <small v-if="receipt?.state==='snapshot'">记账后预算</small>
      <small v-else-if="receipt?.state==='current'">查询时预算</small>
    </header>
    <p v-if="!receipt||receipt.state==='pending'">正在核对本笔记账和预算…</p>
    <p v-for="(line,i) in receipt?.lines" :key="i" :class="{over:i>0&&line.includes('超出')}">{{line}}</p>
    <footer>
      <router-link :to="mobile?'/budget':'/board'">查看预算</router-link>
      <button v-if="receipt&&receipt.state!=='pending'" @click="loadBooking(msg,false,true)">{{receipt.state==='error'?'重试':'查看最新额度'}}</button>
    </footer>
  </section>
</template>
<style scoped>
.booking{box-sizing:border-box;min-width:0;width:min(348px,100%);max-width:100%;padding:12px 15px;margin-top:7px;color:var(--color-text-primary,#243454);background:var(--color-bg-card,#fff);border:1px solid var(--color-border,#dbe4ff);border-radius:14px;line-height:1.6;font-size:15px;overflow-wrap:anywhere}
header,footer{display:flex;align-items:center;flex-wrap:wrap;gap:4px 14px}
header{justify-content:space-between;margin-bottom:5px;color:var(--color-income,#178358)}
small{font-size:12px;color:var(--color-text-secondary,#617088)}
p{margin:2px 0}.over{color:var(--color-expense,#bb382f);font-weight:600}
footer{margin-top:8px;padding-top:6px;border-top:1px solid var(--color-border,#dde4f1)}
a,button{font:inherit;color:var(--theme-primary-text,#405ec2);background:none;border:none;padding:2px 0;text-decoration:none;cursor:pointer}
</style>