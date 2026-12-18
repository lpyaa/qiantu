<script setup lang="ts">
import {ref,computed,onUnmounted} from 'vue'
import {active,auditOpen,settings,busy,scan,error,checked,changeHours,unread,dismiss,month,findings} from '../stores/pulse'
import {syncHistory,historyError,snapshots,snapshotError,fetchSnapshots} from '../stores/accountHistory'
import {cash,type Finding} from '../utils/audit'
import {cents} from '../utils/coach'
import {flowApi,type Flow} from '../api/flow'
import {planningApi} from '../stores/planning'
import {notifyFlowChanged} from '../utils/flow-details'
import {nanoid} from 'nanoid'
import Explanation from './Explanation.vue'
defineProps<{mobile?:boolean}>()
const opened=ref(false)
function toggleSnapshots(event:Event){
  opened.value=(event.target as HTMLDetailsElement).open
  if(opened.value)void fetchSnapshots()
}
const poll=window.setInterval(()=>{if(opened.value&&!document.hidden)void fetchSnapshots()},30000)
onUnmounted(()=>clearInterval(poll))
const pending=ref(false),notice=ref(''),showAll=ref(false),count=ref(10)
const group=ref('全部')
function classify(item:Finding){
  if(item.goal||item.key.endsWith(':saving'))return '储蓄目标'
  if(item.duplicate||item.missing||item.plan)return '账单核对'
  if(/:(cap|reserved)/.test(item.key))return '预算'
  return '消费异常'
}
const shown=computed(()=>(showAll.value?findings.value:active.value).filter(item=>group.value==='全部'||classify(item)===group.value))
const decision=ref<{item:Finding;flow:Flow}>()
const same=(a:Flow,b:Flow)=>a.id===b.id&&a.money===b.money&&a.tname===b.tname&&a.fdate===b.fdate&&a.occurredAt===b.occurredAt&&a.aname===b.aname&&a.note===b.note&&a.handle===b.handle
async function resolve(){
  if(!decision.value||pending.value)return
  const {item,flow}=decision.value
  pending.value=true;notice.value=''
  try{
    if(item.plan){
      const {data}=await planningApi.purchase({requestId:nanoid(),planId:item.plan.id,existingId:flow.id,
        amount:item.plan.amount,name:item.plan.name,date:flow.fdate.slice(0,10),typeId:0,actionId:0,accountId:null})
      if(data.code!==0)throw Error()
      notice.value='已关联已有支出，待付已完成。'
    }else if(item.duplicate&&item.items.length===2){
      const {data}=await flowApi.getMonthList(3,0,month.value)
      if(!item.items.every(a=>data.data.flows.some(b=>same(a,b))))throw Error()
      const result=await flowApi.delete(flow.id)
      if(result.data.code!==0)throw Error()
      notice.value='已删除选定的重复流水。'
    }
    if(item.plan)notifyFlowChanged()
  }catch{notice.value='未能确认处理结果，请刷新并重新核对。'}
  finally{decision.value=undefined;pending.value=false;await scan()}
}
</script>
<template>
<section>
  <div class="bar"><label>账号主动提醒
    <select :value="settings.hours" @change="changeHours(Number(($event.target as HTMLSelectElement).value))">
      <option :value="1">每小时最多一次</option><option :value="24">每天最多一次</option><option :value="168">每周最多一次</option><option :value="0">关闭</option>
    </select></label><button :disabled="busy||pending" @click="scan()">重新检查</button></div>
  <small>应用使用期间自动检查。核对本月流水，参考前两月记录。提醒仅供核对。频率、已读和忽略状态在同账号设备间同步。</small>
  <p v-if="historyError" role="alert">{{historyError}}</p>
  <details>
    <summary>提醒历史 · 最近 {{settings.alerts.length}} 项</summary>
    <div class="bill" v-for="a in settings.alerts" :key="a.key">
      <b>{{a.key.slice(0,7)}} · {{a.title}}</b>
      <small>{{settings.hidden.includes(a.key)?'已忽略':settings.seen.includes(a.key)?'已读':'未读'}}</small>
      <div>{{a.detail}}</div>
      <button v-if="settings.hidden.includes(a.key)" @click="syncHistory({restore:[a.key]})">取消忽略</button>
      <button v-if="!settings.seen.includes(a.key)" @click="syncHistory({seen:[a.key]})">标为已读</button>
    </div>
  </details>
  <details @toggle="toggleSnapshots">
    <summary>记账预算快照 · 最近 100 笔</summary>
    <button @click="fetchSnapshots()">刷新快照</button>
    <p v-if="snapshotError">{{snapshotError}}</p>
    <p v-else-if="!snapshots.length">暂无已同步的快照</p>
    <div v-for="s in snapshots" :key="s.id" class="bill">
      <b>#{{s.id}} · {{new Date(s.created).toLocaleString()}} 归档</b>
      <div v-for="line in s.lines" :key="line">{{line}}</div>
    </div>
  </details>
  <button v-if="unread.length" @click="syncHistory({seen:unread.slice(0,200).map(item=>item.key)})">标记当前已读（{{unread.length}}）</button>
  <p v-if="error" role="alert">{{error}}</p>
  <p v-if="busy">正在核对…</p>
  <div class="bar" v-else-if="checked"><b>{{active.length}} 项待核对 · {{checked}}</b><button v-if="findings.length>active.length" @click="showAll=!showAll">{{showAll?'隐藏已忽略':'查看已忽略'}}</button></div>
  <p v-if="notice" role="status">{{notice}}</p>
  <div v-if="findings.length" class="bar">
    <label>筛选提醒 <select v-model="group" @change="count=10">
      <option v-for="name in ['全部','预算','消费异常','账单核对','储蓄目标']" :key="name">{{name}}</option>
    </select></label>
    <small>共 {{shown.length}} 项</small>
  </div>
  <article v-for="item in shown.slice(0,count)" :key="item.key">
    <b>{{item.title}}</b>
    <button v-if="settings.seen.includes(item.key)" @click="syncHistory({unseen:[item.key]})">已读 · 标为未读</button>
    <button v-else @click="syncHistory({seen:[item.key]})">标为已读</button><p>{{item.detail}}</p>
    <div v-if="item.plan">待付 · {{item.plan.name}} · {{item.plan.dueDate}}</div>
    <details v-if="item.items.length" :open="!!decision&&decision.item.key===item.key">
      <summary>{{item.duplicate?'查看对比':'查看依据'}} · {{item.items.length}} 笔</summary>
      <div v-for="f in item.items" :key="f.id" class="bill">
        <div>#{{f.id}} · {{f.occurredAt||f.fdate}} · {{f.from||'未注明来源'}}</div>
        <div>{{f.aname}} · {{f.tname}} · {{cash(cents(f.money))}} {{f.note}}</div>
        <router-link :to="mobile?'/flow/edit/'+f.id:{path:'/flow',query:{month:f.fdate.slice(0,7),auditId:f.id}}" @click="auditOpen=false">核对原账单</router-link>
        <button v-if="item.duplicate||item.plan" :disabled="pending" @click="decision={item,flow:f}">{{item.plan?'选择关联此笔':'确认重复，选择删除此笔'}}</button>
      </div>
      <div v-if="decision?.item.key===item.key" class="confirm">
        {{item.plan?'只关联已有流水并完成待付，确认关联':'删除后无法恢复，关联待付将重新打开。确认删除'}} #{{decision.flow.id}} · {{decision.flow.tname}} {{cash(cents(decision.flow.money))}}？
        <button :disabled="pending" @click="resolve">{{item.plan?'确认关联':'永久删除'}}</button><button :disabled="pending" @click="decision=undefined">取消</button>
      </div>
    </details>
    <router-link v-if="item.goal" to="/planner?tab=goals" @click="auditOpen=false">核对目标进度</router-link>
    <router-link v-if="item.missing" :to="mobile?'/flow/add':'/flow?quickAdd=1'" @click="auditOpen=false">核实后补记</router-link>
    <button v-if="settings.hidden.includes(item.key)" @click="syncHistory({restore:[item.key]})">恢复提醒</button>
    <button v-else @click="dismiss(item.key);decision=undefined">{{item.duplicate?'保留两笔':'本月忽略'}}</button>
    <Explanation :summary="JSON.stringify({提醒:item.title,依据:item.detail})" />
  </article>
  <button v-if="shown.length>count" @click="count+=10">查看更多</button>
  <small>AI 解读仅发送提醒标题和依据（可能含分类及目标名称），不发送备注、账户或逐笔流水。</small>
</section>
</template>
<style scoped>
section{padding:14px 18px}article{padding:16px 0;border-top:1px solid var(--color-border,#ddd)}
.bar{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:6px;margin:6px 0}
button,a,select{display:inline-block;border:0;border-radius:8px;background:var(--theme-primary-soft,#eef3ff);color:var(--theme-primary-text,#405ec2);font:inherit;font-size:14px;padding:6px 10px;margin:4px 6px 4px 0;cursor:pointer;text-decoration:none}
small{display:block;opacity:.76}summary{cursor:pointer}p{margin:4px 0}.bill,.confirm{padding:9px;margin:6px 0;border:1px solid var(--color-border,#ddd);border-radius:10px;font-size:14px}.confirm{color:#bf551c}
</style>