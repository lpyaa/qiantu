<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { budgetApi, type BudgetInsight } from '@shared/api/budget'

const loading = ref(false)
const data = ref<BudgetInsight | null>(null)
const expanded = ref(false)
const topInsight = computed(() => data.value?.insights?.[0])

const money = (value: string | number | undefined) => Number(value || 0).toFixed(2)
const rate = computed(() => Number(data.value?.monthOverMonthRate || 0))
const rateText = computed(() => `${rate.value >= 0 ? '+' : ''}${rate.value.toFixed(1)}%`)

async function load() {
  loading.value = true
  try {
    const res = await budgetApi.getInsights()
    if (res.data.code !== 0) throw new Error(res.data.msg || '获取财务洞察失败')
    data.value = res.data.data
  } catch (error: any) {
    ElMessage.warning(error?.message || '财务洞察暂时不可用')
  } finally { loading.value = false }
}

onMounted(load)
</script>

<template>
  <section class="ai-insight-card" v-loading="loading" v-if="data">
    <div class="insight-header">
      <div><span class="sparkle">✦</span><strong>AI 财务洞察</strong><span class="readonly">基于账本规则计算</span></div>
      <button class="expand" @click="expanded = !expanded">{{ expanded ? '收起' : '查看详情' }}⌄</button>
    </div>
    <div class="insight-main">
      <div class="insight-message">
        <span class="severity" :class="topInsight?.severity?.toLowerCase()">{{ topInsight?.severity === 'HIGH' ? '需关注' : topInsight?.severity === 'MEDIUM' ? '提醒' : '平稳' }}</span>
        <strong>{{ topInsight?.title }}</strong>
        <p>{{ topInsight?.detail }}</p>
        <small>依据：{{ topInsight?.evidence }}</small>
      </div>
      <div class="insight-metrics">
        <div><small>预计周期支出</small><b>¥{{ money(data.forecast) }}</b></div>
        <div><small>较上周期</small><b :class="{ up: rate > 0 }">{{ rateText }}</b></div>
        <div><small>异常消费</small><b>{{ data.anomalyCount }} 笔</b></div>
      </div>
    </div>
    <div v-if="expanded" class="insight-details">
      <div class="detail-title">主要支出分类</div>
      <div v-for="category in data.categories" :key="category.name" class="category-row">
        <span>{{ category.name }}</span><span>¥{{ money(category.amount) }} · {{ Number(category.share).toFixed(1) }}%</span>
      </div>
      <div class="detail-title">全部建议</div>
      <div v-for="item in data.insights" :key="item.title" class="suggestion"><b>{{ item.title }}</b><span>{{ item.detail }}</span></div>
    </div>
  </section>
</template>

<style scoped>
.ai-insight-card{padding:18px 22px;background:linear-gradient(135deg,#f7f5ff,#fff);border:1px solid #e6e0ff;border-radius:18px;box-shadow:0 4px 18px rgba(81,68,160,.07);margin-bottom:18px}.insight-header,.insight-header>div,.insight-main{display:flex;align-items:center}.insight-header{justify-content:space-between}.sparkle{color:#8068e8;font-size:20px;margin-right:8px}.readonly{font-size:12px;color:var(--color-text-tertiary);margin-left:10px}.expand{border:0;background:transparent;color:#6654c7;cursor:pointer}.insight-main{justify-content:space-between;gap:24px;margin-top:14px}.insight-message{flex:1;min-width:0}.severity{display:inline-block;padding:3px 8px;border-radius:10px;font-size:12px;margin-right:8px;background:#e9e5ff;color:#6654c7}.severity.high{background:#ffe4e4;color:#d44b4b}.severity.medium{background:#fff0d5;color:#ae7114}.insight-message strong{font-size:16px;color:var(--color-text-primary)}.insight-message p{margin:8px 0 4px;color:var(--color-text-secondary);font-size:14px}.insight-message small{color:var(--color-text-tertiary)}.insight-metrics{display:flex;gap:18px}.insight-metrics div{min-width:82px}.insight-metrics small{display:block;color:var(--color-text-tertiary);font-size:12px}.insight-metrics b{display:block;margin-top:5px;color:var(--color-text-primary)}.insight-metrics b.up{color:#d46b5d}.insight-details{margin-top:16px;padding-top:14px;border-top:1px dashed #ddd6ff}.detail-title{font-size:13px;font-weight:600;color:var(--color-text-primary);margin:9px 0}.category-row,.suggestion{display:flex;justify-content:space-between;padding:6px 0;color:var(--color-text-secondary);font-size:13px}.suggestion{display:block}.suggestion b{margin-right:8px;color:var(--color-text-primary)}
</style>
