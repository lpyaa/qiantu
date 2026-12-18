<script setup lang="ts">
import LedgerTools from '@shared/components/LedgerTools.vue' 
import PurchaseEntry from '@shared/components/PurchaseEntry.vue'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { closeToast, showConfirmDialog, showLoadingToast, showToast } from 'vant'
import { budgetApi, type BudgetCategory, type BudgetMode, type BudgetPeriodSnapshot, type BudgetPlan, type BudgetSummary } from '@shared/api/budget'
import { typeApi, type TypeWithChildren } from '@shared/api/type'
import { ActionHandle } from '@shared/api/action'

const router = useRouter()
const loading = ref(false)
const saving = ref(false)
const summary = ref<BudgetSummary | null>(null)
const mode = ref<BudgetMode>('BUDGET')
const amount = ref(0)
const startDay = ref(1)
const categoryIndependent = ref(false)
const categories = ref<BudgetCategory[]>([])
const plans = ref<BudgetPlan[]>([])
const history = ref<BudgetPeriodSnapshot[]>([])
const expenseTypes = ref<Array<{ id: number; name: string }>>([])
const newCategoryId = ref<number | null>(null)
const newCategoryAmount = ref(0)
const planForm = ref<BudgetPlan>({ name: '', amount: 0, dueDate: '', completed: false })

const configured = computed(() => Boolean(summary.value?.configured))
const budget = computed(() => Number(summary.value?.budget || 0))
const spent = computed(() => Number(summary.value?.spent || 0))
const remaining = computed(() => Number(summary.value?.remaining || 0))
const projectedRemaining = computed(() => Number(summary.value?.projectedRemaining || 0))
const usedPercent = computed(() => budget.value > 0 ? Math.min(100, spent.value / budget.value * 100) : 0)
const availableTypes = computed(() => expenseTypes.value.filter(item => !categories.value.some(category => category.typeId === item.id)))

async function load() {
  loading.value = true
  try {
    const res = await budgetApi.getSummary({ mode: mode.value })
    if (res.data.code !== 0) throw new Error(res.data.msg || '获取预算失败')
    summary.value = res.data.data
    amount.value = Number(res.data.data.budget || 0)
    startDay.value = res.data.data.startDay || 1
    categoryIndependent.value = Boolean(res.data.data.categoryIndependent)
    categories.value = (res.data.data.categories || []).map(item => ({ ...item, amount: Number(item.amount) }))
    const [planRes, historyRes] = await Promise.all([
      budgetApi.getPlans({ start: res.data.data.cycleStart, end: res.data.data.cycleEnd }),
      budgetApi.getHistory(12),
    ])
    plans.value = planRes.data.data || []
    history.value = historyRes.data.data || []
  } catch (error: any) {
    showToast(error?.message || '预算加载失败')
  } finally { loading.value = false }
}

async function loadExpenseTypes() {
  try {
    const res = await typeApi.getAll()
    const result: Array<{ id: number; name: string }> = []
    const walk = (items: TypeWithChildren[], prefix = '', inheritedHandle?: ActionHandle) => items.forEach(item => {
      const name = prefix ? `${prefix} / ${item.tname}` : item.tname
      const handle = item.action?.handle ?? inheritedHandle
      if (handle === ActionHandle.OUT) result.push({ id: item.id, name })
      if (item.childrenTypes?.length) walk(item.childrenTypes, name, handle)
    })
    walk(res.data.data || [])
    expenseTypes.value = result
  } catch { showToast('支出分类加载失败') }
}

async function switchMode(next: BudgetMode) {
  if (mode.value === next) return
  mode.value = next
  await load()
}

function addCategory() {
  if (!newCategoryId.value || newCategoryAmount.value < 0) return showToast('请选择分类并填写预算')
  const type = expenseTypes.value.find(item => item.id === newCategoryId.value)
  categories.value.push({ typeId: newCategoryId.value, typeName: type?.name, amount: newCategoryAmount.value })
  newCategoryId.value = null
  newCategoryAmount.value = 0
}

async function saveSettings() {
  if (!Number.isFinite(amount.value) || amount.value < 0 || startDay.value < 1 || startDay.value > 28) return showToast('请输入有效的预算金额和起始日')
  saving.value = true
  showLoadingToast({ message: '保存中…', forbidClick: true, duration: 0 })
  try {
    const res = await budgetApi.updateSettings({
      config: { amount: amount.value.toFixed(2), startDay: startDay.value, configured: true, categoryIndependent: categoryIndependent.value },
      categories: categories.value.map(item => ({ typeId: item.typeId, amount: Number(item.amount).toFixed(2) })),
    })
    if (res.data.code !== 0) throw new Error(res.data.msg || '保存失败')
    await load()
    closeToast()
    showToast('预算设置已保存')
  } catch (error: any) { closeToast(); showToast(error?.message || '保存预算失败') }
  finally { saving.value = false }
}

async function disableBudget() {
  try {
    await showConfirmDialog({ title: '停用预算', message: '停用后将显示“尚未设置预算”，历史周期仍会保留。' })
    await budgetApi.updateConfig({ amount: amount.value.toFixed(2), startDay: startDay.value, configured: false, categoryIndependent: categoryIndependent.value })
    await load()
  } catch { /* 用户取消 */ }
}

async function addPlan() {
  if (!planForm.value.name.trim() || Number(planForm.value.amount) <= 0 || !planForm.value.dueDate) return showToast('请填写计划名称、金额和日期')
  try {
    await budgetApi.savePlan({ ...planForm.value, amount: Number(planForm.value.amount).toFixed(2) })
    planForm.value = { name: '', amount: 0, dueDate: '', completed: false }
    await load()
    showToast('计划支出已添加')
  } catch { showToast('添加计划支出失败') }
}

async function togglePlan(plan: BudgetPlan) {
  try { await budgetApi.savePlan({ ...plan, completed: !plan.completed }); await load() }
  catch { showToast('更新计划支出失败') }
}

async function removePlan(plan: BudgetPlan) {
  if (!plan.id) return
  try {
    await showConfirmDialog({ title: '删除计划', message: `确定删除“${plan.name}”吗？` })
    await budgetApi.deletePlan(plan.id)
    await load()
  } catch { /* 用户取消 */ }
}

function openCategory(category: BudgetCategory) {
  if (!summary.value) return
  router.push({ path: '/analysis/type', query: { typeId: String(category.typeId), start: summary.value.cycleStart, end: summary.value.cycleEnd } })
}

onMounted(() => Promise.all([load(), loadExpenseTypes()]))
</script>

<template>
  <div class="budget-page">
    <van-nav-bar title="预算管理" left-arrow fixed placeholder @click-left="router.back()" />
    <main>
      <LedgerTools mobile />
      <div class="mode-switch"><button :class="{ active: mode === 'BUDGET' }" @click="switchMode('BUDGET')">预算周期</button><button :class="{ active: mode === 'CALENDAR' }" @click="switchMode('CALENDAR')">自然月</button></div>
      <van-skeleton v-if="loading && !summary" title :row="5" />
      <template v-else-if="summary">
        <section class="summary-card" :class="{ unconfigured: !configured }">
          <template v-if="configured">
            <small>{{ summary.cycleStart }}—{{ summary.cycleEnd }}</small>
            <div class="remaining"><span>{{ remaining < 0 ? '已超预算' : '预算剩余' }}</span><strong>¥{{ Math.abs(remaining).toFixed(2) }}</strong></div>
            <div class="progress"><i :class="{ warn: usedPercent >= 80, over: spent > budget }" :style="{ width: `${usedPercent}%` }"></i></div>
            <div class="summary-meta"><span>已用 ¥{{ spent.toFixed(2) }}</span><span>计划 ¥{{ Number(summary.planned || 0).toFixed(2) }}</span><span>预留待付后 ¥{{ projectedRemaining.toFixed(2) }}</span><span>总预算 ¥{{ budget.toFixed(2) }}</span><span>每日可用 ¥{{ Number(summary.dailyAvailable || 0).toFixed(2) }}</span></div>
          </template>
          <template v-else><strong>尚未设置预算</strong><p>完成下方设置后，将计算计划支出和每日可用额度。</p></template>
        </section>

        <section class="panel">
          <h2>预算设置</h2>
          <van-field v-model.number="amount" type="number" label="总预算" placeholder="请输入金额" />
          <van-field v-model.number="startDay" type="digit" label="周期起始日" placeholder="1—28" />
          <van-cell title="分类额度独立于总预算"><template #right-icon><van-switch v-model="categoryIndependent" size="22" /></template></van-cell>
          <h3>分类预算</h3>
          <div v-for="item in categories" :key="item.typeId" class="category-edit"><span>{{ item.typeName }}</span><input v-model.number="item.amount" type="number" min="0" /><button @click="categories = categories.filter(row => row.typeId !== item.typeId)">移除</button></div>
          <div class="category-add"><select v-model.number="newCategoryId"><option :value="null">选择支出分类</option><option v-for="item in availableTypes" :key="item.id" :value="item.id">{{ item.name }}</option></select><input v-model.number="newCategoryAmount" type="number" min="0" placeholder="额度"/><button @click="addCategory">添加</button></div>
          <div class="settings-actions"><van-button v-if="configured" plain type="danger" @click="disableBudget">停用</van-button><van-button type="primary" :loading="saving" @click="saveSettings">保存全部设置</van-button></div>
        </section>

        <section v-if="summary.categories?.length" class="panel">
          <h2>分类执行情况</h2>
          <button v-for="item in summary.categories" :key="item.typeId" class="category-result" :class="item.status?.toLowerCase()" @click="openCategory(item)"><span><strong>{{ item.typeName }}</strong><small>¥{{ Number(item.spent || 0).toFixed(2) }} / {{ Number(item.amount).toFixed(2) }}</small></span><span>{{ item.status === 'OVER' ? '已超支' : item.status === 'WARNING' ? '即将用尽' : `剩余 ¥${Number(item.remaining || 0).toFixed(2)}` }} ›</span></button>
        </section>

        <section class="panel">
          <h2 id="payables" style="scroll-margin-top:70px">计划支出</h2><p class="tip">未完成项目会从预计可用金额中扣除。</p>
          <div v-for="plan in plans" :key="plan.id" class="plan-row" :class="{ done: plan.completed }"><button class="check" :disabled="!!plan.flowId" @click="togglePlan(plan)">{{ plan.completed ? '✓' : '' }}</button><div><strong>{{ plan.name }}</strong><small>{{ plan.dueDate }}</small></div><span>¥{{ Number(plan.amount).toFixed(2) }}</span><PurchaseEntry v-if="!plan.completed" :price="Math.round(Number(plan.amount)*100)" :plan="plan" @saved="load()"/>
          <small v-if="plan.flowId">已记账 #{{plan.flowId}}</small><button v-else class="danger" @click="removePlan(plan)">删除</button></div>
          <van-field v-model="planForm.name" label="名称" placeholder="如：房租" />
          <van-field v-model.number="planForm.amount" type="number" label="金额" placeholder="计划金额" />
          <van-field v-model="planForm.dueDate" type="date" label="日期" />
          <van-button block plain type="primary" @click="addPlan">添加计划支出</van-button>
        </section>

        <section v-if="history.length" class="panel"><h2>历史周期快照</h2><div v-for="item in history" :key="item.id" class="history-row"><span>{{ item.cycleStart }}—{{ item.cycleEnd }}</span><strong>{{ item.configured ? `¥${Number(item.budget).toFixed(2)}` : '未设置' }}</strong></div></section>
      </template>
    </main>
  </div>
</template>

<style scoped>
.budget-page{min-height:100vh;background:var(--color-bg-page);color:var(--color-text-primary)}main{padding:14px 12px 36px}.mode-switch{display:flex;padding:4px;background:var(--color-bg-container);border-radius:12px;margin-bottom:14px}.mode-switch button{flex:1;border:0;padding:9px;background:transparent;color:var(--color-text-secondary);border-radius:9px}.mode-switch button.active{background:var(--color-bg-card);color:var(--theme-primary);font-weight:600;box-shadow:var(--theme-shadow)}.summary-card,.panel{margin-bottom:14px;padding:17px;background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:16px;box-shadow:var(--theme-shadow)}.summary-card>small{color:var(--color-text-tertiary)}.remaining{display:flex;align-items:end;justify-content:space-between;margin-top:13px}.remaining span{color:var(--color-text-secondary)}.remaining strong{font-size:25px}.progress{height:9px;margin-top:13px;background:var(--color-bg-page);border-radius:6px;overflow:hidden}.progress i{display:block;height:100%;background:var(--color-income)}.progress i.warn{background:var(--color-note)}.progress i.over{background:var(--color-expense)}.summary-meta{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-top:11px;color:var(--color-text-secondary);font-size:12px}.unconfigured p,.tip{color:var(--color-text-tertiary);font-size:12px}.panel h2{margin:0 0 12px;font-size:17px}.panel h3{margin:15px 0 8px;font-size:14px}.category-edit,.category-add,.plan-row,.history-row{display:flex;align-items:center;gap:8px;padding:9px 0;border-top:1px solid var(--color-border-light)}.category-edit span{flex:1;font-size:13px}.category-edit input,.category-add input,.category-add select{min-width:0;border:1px solid var(--color-border);border-radius:8px;padding:8px;background:var(--color-bg-card);color:var(--color-text-primary)}.category-edit input{width:90px}.category-edit button,.category-add button,.danger{border:0;background:transparent;color:var(--color-expense)}.category-add select{flex:1}.category-add input{width:75px}.category-add button{color:var(--theme-primary)}.settings-actions{display:flex;justify-content:flex-end;gap:9px;margin-top:15px}.category-result{display:flex;width:100%;align-items:center;justify-content:space-between;gap:8px;padding:12px 0;border:0;border-top:1px solid var(--color-border-light);background:transparent;color:var(--color-text-secondary);text-align:left}.category-result span:first-child{display:flex;flex-direction:column;gap:4px}.category-result strong{color:var(--color-text-primary)}.category-result small{color:var(--color-text-tertiary)}.category-result.warning>span:last-child{color:var(--color-note)}.category-result.over>span:last-child{color:var(--color-expense)}.plan-row>div{flex:1}.plan-row strong,.plan-row small{display:block}.plan-row small{margin-top:3px;color:var(--color-text-tertiary)}.plan-row.done{opacity:.55;text-decoration:line-through}.check{width:22px;height:22px;border:1px solid var(--color-border);border-radius:50%;background:var(--color-bg-card);color:var(--theme-primary)}.history-row{justify-content:space-between;color:var(--color-text-secondary);font-size:12px}.history-row strong{color:var(--color-text-primary)}

.plan-row,.plan-item{flex-wrap:wrap;overflow-wrap:anywhere}
</style>
