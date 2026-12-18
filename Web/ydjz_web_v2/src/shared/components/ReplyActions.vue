<script setup lang="ts">
import {ledger,scan,checked,busy} from '../stores/pulse'
import {focusMonth,focusNames} from '../utils/categoryFocus'
import {computed,onMounted,ref,watch} from 'vue'
import type {Shortcut} from '@shared/services/chat/ledgerAdvice'
import {monthKey} from '@shared/utils/calendarMonth'
import {goals} from '@shared/stores/planning'
const props=defineProps<{item?:Shortcut;text:string;question?:string}>()
const emit=defineEmits<{open:[Shortcut];draft:[string]}>()
// Free text may select a destination, never an amount or a write operation.
const kind=computed(()=>props.item?.kind || (/购买|买入|待付|值得买/.test(props.text)?'purchase':
  /储蓄|存钱|攒钱/.test(props.text)?'savings':/预算/.test(props.text)?'budget':
  /异常|健康/.test(props.text)?'health':/流水|账单|消费|支出|收入/.test(props.text)?'review':null))
const month=computed(()=>props.item?.month||focusMonth(props.question||'',monthKey(new Date())))
const names=computed(()=>focusNames(props.question||'',props.text,ledger.value.filter(f=>f.handle===1).map(f=>f.tname)))
const category=ref('')
watch(names,list=>{if(!list.includes(category.value))category.value=list[0]||''},{immediate:true})
const actions=[['bills','流水'],['trend','趋势'],['budget','预算'],['unusual','异常'],['save','节省计划']]
onMounted(()=>{if(!checked.value&&!busy.value&&localStorage.getItem('token'))void scan()})
</script>
<template>
  <div v-if="category&&kind!=='savings'&&kind!=='purchase'" class="shortcuts">
    <select aria-label="选择支出分类" v-if="names.length>1" v-model="category"><option v-for="n in names" :key="n">{{n}}</option></select>
    <router-link v-for="[view,label] in actions" :key="view" :to="{path:'/category-focus',query:{month,category,view}}">{{category}}{{label}}</router-link>
  </div>
  <div v-if="kind" class="shortcuts">
    <router-link v-if="kind!=='savings'" :to="{path:'/flow',query:{month}}">查看 {{month}} 流水</router-link>
    <router-link v-if="kind==='review'&&!category" to="/analysis">查看分类趋势</router-link>
    <button v-if="kind==='review'||kind==='health'" @click="emit('open',{kind:'review'})">财务诊断</button>
    <router-link v-if="kind==='status'||kind==='health'" to="/financial-health">完整健康报告</router-link>
    <button v-if="kind==='purchase'" @click="emit('open',{kind:'purchase'})">消费试算与记账</button>
    <router-link v-if="kind==='savings'" :to="{path:'/planner',query:{tab:'goals'},state:goals.some(g=>g.current<g.target)?{}:{coachMonthly:item?.amount,coachName:item?.goal}}">
      {{goals.some(g=>g.current<g.target)?'管理储蓄目标':'创建储蓄目标'}}
    </router-link>
    <button @click="emit('open',item?.amount?item:{kind:'budget'})">{{item?.amount?(kind==='savings'?'带入储蓄目标':'带入建议预算'):'制定月度规划'}}</button>
    <button @click="emit('draft','请结合我的实际收支进一步分析：'+text.slice(0,100))">继续分析</button>
  </div>
</template>
<style scoped>
.shortcuts{display:flex;flex-wrap:wrap;gap:8px;margin-top:10px}
.shortcuts select,.shortcuts a,.shortcuts button{font:inherit;font-size:14px;padding:7px 10px;background:var(--theme-primary-soft);border:0;border-radius:9px;color:var(--theme-primary-text);cursor:pointer;text-decoration:none}
</style>
