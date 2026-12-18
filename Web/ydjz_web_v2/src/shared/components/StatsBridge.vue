<script setup lang="ts">
import {useRouter} from 'vue-router'
import {budget} from '../stores/pulse'
import ReviewReport from './ReviewReport.vue'
import {reviewDraft,type ReviewDraft} from '../stores/reviewDraft'
const router=useRouter()
function plan(base:ReviewDraft){
  reviewDraft.value=base
  void router.push('/ai?tool=plan')
}
</script>
<template>
<section class="stats-bridge">
  <div v-if="budget?.configured">预算执行 · {{budget.cycleStart}} 至 {{budget.cycleEnd}}
    <br>已用 ¥{{budget.spent}} / ¥{{budget.budget}} · {{Number(budget.remaining)<0?'超出':'剩余'}} ¥{{Math.abs(Number(budget.remaining)).toFixed(2)}}
  </div>
  <nav>
    <router-link to="/budget">{{budget?.configured?'预算与待付':'设置预算'}}</router-link>
    <router-link to="/financial-health">财务健康</router-link>
    <router-link to="/ai?tool=plan">月度规划</router-link>
  </nav>
  <ReviewReport @plan="plan"/>
</section>
</template>
<style scoped>
.stats-bridge{padding:12px;margin-bottom:12px;background:var(--color-bg-card,#fff);border-radius:14px;font-size:14px;line-height:1.7;color:var(--color-text-primary);overflow-wrap:anywhere}
nav{display:flex;gap:6px 16px;flex-wrap:wrap}
nav a,nav button{background:none;border:none;color:var(--theme-primary,#4564ce);font:inherit;text-decoration:none;cursor:pointer;padding:5px 0}
</style>