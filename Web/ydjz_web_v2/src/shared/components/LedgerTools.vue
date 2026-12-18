<script setup lang="ts">
import { auditOpen } from '../stores/pulse'
defineProps<{mobile?:boolean}>()
function goToPlans(){
  document.getElementById('payables')?.scrollIntoView({block:'start'})
}
</script>
<template>
<nav aria-label="账本工具">
  <router-link to="/flow">流水明细</router-link>
  <router-link :to="mobile?'/setting/account':'/setting?panel=account'">账户管理</router-link>
  <button @click="goToPlans">待付计划</button>
  <button @click="auditOpen=true">账单核对</button>
  <router-link to="/ai?tool=plan">月度规划</router-link>
  <router-link to="/analysis">统计复盘</router-link>
</nav>
</template>
<style scoped>
nav{display:grid;grid-template-columns:repeat(auto-fit,minmax(120px,1fr));gap:6px;margin:12px 0}
a,button{font:inherit;font-size:14px;text-decoration:none;text-align:center;cursor:pointer;padding:10px 2px;color:var(--theme-primary-text,#3654ae);background:var(--theme-primary-soft,#eef3ff);border:0;border-radius:10px}
@media(max-width:540px){nav{grid-template-columns:repeat(3,1fr)}}
</style>