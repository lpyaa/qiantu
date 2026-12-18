<script setup lang="ts">
import {onMounted,onUnmounted,watch,ref} from 'vue'
import {syncHistory} from '../stores/accountHistory'
import {useRoute} from 'vue-router'
import {scan,unread,feedback,banner,clearPulse,settings,checked} from '../stores/pulse'
import {BUDGET_CHANGED_EVENT} from '../api/budget'
import {FLOW_CHANGED_EVENT} from '../utils/flow-details'
import AuditPanel from './AuditPanel.vue'
import {auditOpen} from '../stores/pulse'
defineProps<{mobile?:boolean}>()
const route=useRoute()
const dialog=ref<HTMLDialogElement>()
let timer:number,refresh:number,hide:number,last=0
function run(force=false){
  if(route.path==='/auth'||!localStorage.getItem('token')){
    clearPulse();auditOpen.value=false;last=0;return
  }
  if(document.hidden||(!force&&checked.value&&Date.now()-last<900000))return
  last=Date.now()
  void scan(!auditOpen.value)
}
function schedule(){clearTimeout(refresh);refresh=window.setTimeout(()=>run(true),400)}
function focus(){
  if(document.hidden||route.path==='/auth')return
  if(Date.now()-last>=900000)run()
  else void syncHistory()
}
watch(()=>route.path,()=>{auditOpen.value=false;banner.value=false;run()})
watch(banner,v=>{clearTimeout(hide);if(v)hide=window.setTimeout(()=>banner.value=false,11000)})
watch(auditOpen,v=>{
  if(v){banner.value=false;feedback.value=[];dialog.value?.showModal();run(true)}
  else dialog.value?.close()
})
onMounted(()=>{
  run()
  timer=window.setInterval(focus,30000)
  window.addEventListener('focus',focus)
  window.addEventListener('online',schedule)
  document.addEventListener('visibilitychange',focus)
  window.addEventListener(FLOW_CHANGED_EVENT,schedule)
  window.addEventListener(BUDGET_CHANGED_EVENT,schedule)
  window.addEventListener('storage',account)
})
function account(e:StorageEvent){
  if(['token','easyaccounts.userId'].includes(e.key||'')){clearPulse();auditOpen.value=false;schedule()}
}
onUnmounted(()=>{
  window.removeEventListener('focus',focus)
  window.removeEventListener('online',schedule)
  clearInterval(timer);clearTimeout(refresh);clearTimeout(hide)
  document.removeEventListener('visibilitychange',focus)
  window.removeEventListener(FLOW_CHANGED_EVENT,schedule)
  window.removeEventListener(BUDGET_CHANGED_EVENT,schedule)
  window.removeEventListener('storage',account)
})
</script>
<template>
  <Teleport to="body">
    <aside v-if="feedback.length" class="pulse-pop" role="status">
      <strong>{{feedback[0]}}</strong>
      <div v-for="line in feedback.slice(1)" :key="line">{{line}}</div>
      <router-link v-if="feedback.length>1" :to="mobile?'/budget':'/board'" @click="feedback=[]">查看预算</router-link>
      <button @click="feedback=[]">完成</button>
    </aside>
    <aside v-else-if="banner&&settings.hours&&unread.length&&!auditOpen" class="pulse-pop" role="status">
      <strong>{{unread[0].title}}</strong>
      <div>{{unread[0].detail}}</div>
      <button @click="auditOpen=true">核对 {{unread.length}} 项</button><button @click="banner=false">稍后</button>
    </aside>
    <dialog ref="dialog" @cancel="auditOpen=false" aria-label="账单核对与财务提醒">
      <header><strong>账单核对与财务提醒</strong><button @click="auditOpen=false">关闭</button></header>
      <AuditPanel v-if="auditOpen" :mobile="mobile"/>
    </dialog>
  </Teleport>
</template>
<style scoped>
.pulse-pop,dialog{background:var(--color-bg-card,#fff);color:var(--color-text-primary,#192639);box-shadow:0 10px 40px #192e5830;border:1px solid var(--color-border,#dae1ed);border-radius:18px;font-size:15px;line-height:1.65;overflow-wrap:anywhere}
.pulse-pop{position:fixed;bottom:calc(78px + env(safe-area-inset-bottom));right:14px;z-index:4500;width:min(338px,calc(100vw - 28px));padding:14px 18px;box-sizing:border-box;border-left:4px solid var(--theme-primary,#516de0)}
button,a{background:none;border:0;padding:5px 10px 3px 0;font:inherit;text-decoration:none;color:var(--theme-primary-text,#405ec2);cursor:pointer}
dialog{margin:auto;width:min(640px,94vw);max-height:84dvh;padding:0;overscroll-behavior:contain}
dialog::backdrop{background:#15233f66}
header{display:flex;justify-content:space-between;align-items:center;padding:12px 18px;background:var(--color-bg-card,#fff);position:sticky;top:0;border-bottom:1px solid var(--color-border,#ddd);z-index:1}
</style>