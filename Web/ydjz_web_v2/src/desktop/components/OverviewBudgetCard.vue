<script setup lang="ts">
import PurchaseEntry from '@shared/components/PurchaseEntry.vue'
import { tr } from '@shared/stores/preferences' 
import { computed, onActivated, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { FLOW_CHANGED_EVENT } from '@shared/utils/flow-details'
import { ElMessage, ElMessageBox } from 'element-plus'
import { budgetApi, type BudgetCategory, type BudgetMode, type BudgetPlan, type BudgetPeriodSnapshot, type BudgetSummary } from '@shared/api/budget'
import { typeApi, type TypeWithChildren } from '@shared/api/type'
import { ActionHandle } from '@shared/api/action'

const router = useRouter()
const summary = ref<BudgetSummary | null>(null)
const loading = ref(false)
const saving = ref(false)
const mode = ref<BudgetMode>('BUDGET')
const amount = ref(0)
const startDay = ref(1)
const categoryIndependent = ref(false)
const editing = ref(false)
const categoryDraft = ref<BudgetCategory[]>([])
const expenseTypes = ref<Array<{ id: number; name: string }>>([])
const plans = ref<BudgetPlan[]>([])
const history = ref<BudgetPeriodSnapshot[]>([])
const newCategoryId = ref<number | null>(null)
const newCategoryAmount = ref(0)
const planForm = ref<BudgetPlan>({ name: '', amount: 0, dueDate: '', completed: false })

const configured = computed(() => Boolean(summary.value?.configured))
const remaining = computed(() => Number(summary.value?.remaining || 0))
const projectedRemaining = computed(() => Number(summary.value?.projectedRemaining || 0))
const budget = computed(() => Number(summary.value?.budget || 0))
const spent = computed(() => Number(summary.value?.spent || 0))
const planned = computed(() => Number(summary.value?.planned || 0))
const usedPercent = computed(() => budget.value > 0 ? Math.min(100, Math.max(0, spent.value / budget.value * 100)) : 0)
const todayAvailable = computed(() => Number(summary.value?.dailyAvailable || 0))
const availableTypes = computed(() => expenseTypes.value.filter(item => !categoryDraft.value.some(category => category.typeId === item.id)))

async function load() {
  loading.value = true
  try {
    const res = await budgetApi.getSummary({ mode: mode.value })
    if (res.data.code !== 0) throw new Error(res.data.msg || '获取预算失败')
    summary.value = res.data.data
    amount.value = Number(res.data.data.budget)
    startDay.value = res.data.data.startDay
    categoryDraft.value = (res.data.data.categories || []).map(item => ({ ...item, amount: Number(item.amount) }))
    const planRes = await budgetApi.getPlans({ start: res.data.data.cycleStart, end: res.data.data.cycleEnd })
    plans.value = planRes.data.data || []
  } catch (error: any) {
    ElMessage.error(error?.message || '获取预算失败')
  } finally { loading.value = false }
}

async function loadEditorData() {
  if (!expenseTypes.value.length) {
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
  }
  const [configRes, categoryRes, historyRes] = await Promise.all([
    budgetApi.getConfig(), budgetApi.getCategories(), budgetApi.getHistory(12),
  ])
  const cfg = configRes.data.data
  amount.value = Number(cfg.amount)
  startDay.value = cfg.startDay
  categoryIndependent.value = Boolean(cfg.categoryIndependent)
  categoryDraft.value = (categoryRes.data.data || []).map(item => ({ ...item, amount: Number(item.amount) }))
  history.value = historyRes.data.data || []
}

async function toggleEditor() {
  editing.value = !editing.value
  if (editing.value) {
    try { await loadEditorData() } catch { ElMessage.error('预算设置加载失败') }
  }
}

async function switchMode(value: BudgetMode) {
  if (mode.value === value) return
  mode.value = value
  await load()
}

async function save() {
  if (!Number.isFinite(amount.value) || amount.value < 0 || startDay.value < 1 || startDay.value > 28) {
    ElMessage.warning('请输入有效的预算金额和周期起始日'); return
  }
  saving.value = true
  try {
    const result = await budgetApi.updateSettings({
      config: { amount: amount.value.toFixed(2), startDay: startDay.value, configured: true, categoryIndependent: categoryIndependent.value },
      categories: categoryDraft.value.map(item => ({ typeId: item.typeId, amount: Number(item.amount).toFixed(2) })),
    })
    if (result.data.code !== 0) throw new Error(result.data.msg || '保存预算设置失败')
    editing.value = false
    await load()
    ElMessage.success('预算设置已保存')
  } catch (error: any) { ElMessage.error(error?.response?.data?.msg || error?.message || '保存预算失败') }
  finally { saving.value = false }
}

async function disableBudget() {
  try {
    await ElMessageBox.confirm('停用后会显示“尚未设置预算”，历史周期快照仍会保留。', '停用预算', { type: 'warning' })
    await budgetApi.updateConfig({ amount: amount.value.toFixed(2), startDay: startDay.value, configured: false, categoryIndependent: categoryIndependent.value })
    editing.value = false
    await load()
  } catch (error: any) { if (error !== 'cancel') ElMessage.error('停用预算失败') }
}

function addCategory() {
  if (!newCategoryId.value || newCategoryAmount.value < 0) { ElMessage.warning('请选择分类并填写预算'); return }
  const type = expenseTypes.value.find(item => item.id === newCategoryId.value)
  categoryDraft.value.push({ typeId: newCategoryId.value, typeName: type?.name, amount: newCategoryAmount.value })
  newCategoryId.value = null; newCategoryAmount.value = 0
}

function removeCategory(typeId: number) { categoryDraft.value = categoryDraft.value.filter(item => item.typeId !== typeId) }

async function addPlan() {
  if (!planForm.value.name.trim() || Number(planForm.value.amount) <= 0 || !planForm.value.dueDate) {
    ElMessage.warning('请填写计划名称、金额和日期'); return
  }
  try {
    await budgetApi.savePlan({ ...planForm.value, amount: Number(planForm.value.amount).toFixed(2) })
    planForm.value = { name: '', amount: 0, dueDate: '', completed: false }
    await load(); ElMessage.success('计划支出已添加')
  } catch { ElMessage.error('添加计划支出失败') }
}

async function togglePlan(plan: BudgetPlan) {
  try { await budgetApi.savePlan({ ...plan, completed: !plan.completed }); await load() }
  catch { ElMessage.error('更新计划支出失败') }
}

async function removePlan(plan: BudgetPlan) {
  if (!plan.id) return
  try { await budgetApi.deletePlan(plan.id); await load() }
  catch { ElMessage.error('删除计划支出失败') }
}

function openCategory(category: BudgetCategory) {
  if (!summary.value) return
  router.push({ name: 'Analysis', query: { typeId: String(category.typeId), start: summary.value.cycleStart, end: summary.value.cycleEnd } })
}

onMounted(() => { load(); window.addEventListener(FLOW_CHANGED_EVENT, load) })
onUnmounted(() => window.removeEventListener(FLOW_CHANGED_EVENT, load))
onActivated(load)
</script>

<template>
  <section class="overview-budget" v-loading="loading || saving">
    <div class="budget-toolbar">
      <div class="budget-heading"><span class="accent"></span><span>{{ tr('周期预算', 'Budget') }}</span><span v-if="summary" class="cycle">{{ summary.cycleStart }}—{{ summary.cycleEnd }}</span></div>
      <div class="mode-switch"><button :class="{ active: mode === 'BUDGET' }" @click="switchMode('BUDGET')">{{ tr('预算周期', 'Cycle') }}</button><button :class="{ active: mode === 'CALENDAR' }" @click="switchMode('CALENDAR')">{{ tr('自然月', 'Month') }}</button></div>
    </div>

    <div v-if="summary && !configured" class="budget-empty">
      <div><strong>{{ tr('尚未设置预算', 'No budget yet') }}</strong><span>{{ tr('设置总预算后，将计算剩余金额、计划支出和每日可用额度。', 'Set a budget to see planned spending and daily limits.') }}</span></div>
      <el-button type="primary" @click="toggleEditor">{{ tr('立即设置', 'Set up') }}</el-button>
    </div>

    <template v-else-if="summary">
      <div class="budget-main">
        <div class="budget-copy">
          <div class="budget-remaining">¥ {{ Math.abs(remaining).toFixed(2) }} <span class="remaining-label">{{ remaining < 0 ? tr('已超预算','Over budget') : tr('预算剩余','Budget left') }}</span></div>
          <div class="budget-progress"><div class="budget-progress-bar" :class="{ warn: usedPercent >= 80, over: spent > budget }" :style="{ width: `${usedPercent}%` }"></div></div>
          <div class="budget-foot"><span>{{ tr('已用', 'Spent') }} ¥{{ spent.toFixed(2) }}</span><span>{{ tr('计划', 'Planned') }} ¥{{ planned.toFixed(2) }}</span><span>{{ tr('总预算', 'Budget') }} ¥{{ budget.toFixed(2) }}</span><span :class="{danger:projectedRemaining<0}">{{ tr('预留待付后','After plans') }} ¥{{ projectedRemaining.toFixed(2) }}</span></div>
        </div>
        <div class="today-ring" :class="{ over: projectedRemaining < 0 }"><div><small>{{ tr('每日可用', 'Daily limit') }}</small><strong>¥{{ todayAvailable.toFixed(2) }}</strong><em>剩余 {{ summary.remainingDays }} 天</em></div></div>
      </div>

      <div class="budget-divider"></div>
      <div class="budget-bottom"><span class="category-icon">◔</span><strong>{{ tr('分类预算', 'Categories') }}</strong><span class="category-count">共 {{ summary.categories?.length || 0 }} 项</span><button class="expand-btn" @click="toggleEditor">{{ editing ? '收起' : '设置' }}⌄</button></div>
      <div v-if="summary.categories?.length" class="category-grid">
        <button v-for="item in summary.categories" :key="item.typeId" class="category-card" :class="item.status?.toLowerCase()" @click="openCategory(item)">
          <span class="category-name">{{ item.typeName }}</span><strong>¥{{ Number(item.spent || 0).toFixed(2) }} / {{ Number(item.amount).toFixed(2) }}</strong>
          <span class="mini-progress"><i :style="{ width: `${Math.min(100, Number(item.usedPercent || 0))}%` }"></i></span><small>{{ item.status === 'OVER' ? '已超支' : item.status === 'WARNING' ? '即将用尽' : `剩余 ¥${Number(item.remaining || 0).toFixed(2)}` }} · 点击看明细</small>
        </button>
      </div>

    </template>
      <div v-if="summary" id="payables" class="plan-section">
        <div class="subheading"><strong>{{ tr('计划支出', 'Planned expenses') }}</strong><span>未完成项目将从预计可用金额中扣除</span></div>
        <div v-if="plans.length" class="plan-list"><div v-for="plan in plans" :key="plan.id" class="plan-item" :class="{ done: plan.completed }"><button class="check" :disabled="!!plan.flowId" @click="togglePlan(plan)">{{ plan.completed ? '✓' : '' }}</button><span>{{ plan.name }}</span><small>{{ plan.dueDate }}</small><strong>¥{{ Number(plan.amount).toFixed(2) }}</strong><PurchaseEntry v-if="!plan.completed" :price="Math.round(Number(plan.amount)*100)" :plan="plan" @saved="load()"/>
          <small v-if="plan.flowId">已记账 #{{plan.flowId}}</small><button v-else class="text-danger" @click="removePlan(plan)">删除</button></div></div>
        <div class="plan-add"><el-input v-model="planForm.name" placeholder="如：房租"/><el-input-number v-model="planForm.amount" :min="0" :precision="2"/><el-date-picker v-model="planForm.dueDate" type="date" value-format="YYYY-MM-DD" placeholder="计划日期"/><el-button @click="addPlan">添加</el-button></div>
      </div>

    <div v-if="editing" class="budget-editor">
      <div class="editor-row"><label>总预算</label><el-input-number v-model="amount" :min="0" :precision="2" :step="100"/><label>每月起始日</label><el-select v-model="startDay" style="width:100px"><el-option v-for="day in 28" :key="day" :label="`${day}日`" :value="day"/></el-select><el-checkbox v-model="categoryIndependent">分类额度独立于总预算</el-checkbox></div>
      <div class="category-editor"><div v-for="item in categoryDraft" :key="item.typeId" class="category-edit-row"><span>{{ item.typeName }}</span><el-input-number v-model="item.amount" :min="0" :precision="2"/><button @click="removeCategory(item.typeId)">移除</button></div><div class="category-add"><el-select v-model="newCategoryId" filterable placeholder="选择支出分类"><el-option v-for="item in availableTypes" :key="item.id" :label="item.name" :value="item.id"/></el-select><el-input-number v-model="newCategoryAmount" :min="0" :precision="2"/><el-button @click="addCategory">添加分类</el-button></div></div>
      <div v-if="history.length" class="history"><strong>{{ tr('历史周期快照', 'History') }}</strong><span v-for="item in history.slice(0, 4)" :key="item.id">{{ item.cycleStart }}—{{ item.cycleEnd }} · {{ item.configured ? `¥${Number(item.budget).toFixed(2)}` : '未设置' }}</span></div>
      <div class="editor-actions"><el-button v-if="configured" text type="danger" @click="disableBudget">停用预算</el-button><el-button @click="editing = false">{{ tr('取消', 'Cancel') }}</el-button><el-button type="primary" @click="save">{{ tr('保存全部设置', 'Save changes') }}</el-button></div>
    </div>
  </section>
</template>

<style scoped>
.overview-budget{padding:24px 28px;background:var(--color-bg-card);border:1px solid var(--color-border);border-radius:18px;box-shadow:var(--theme-shadow)}.budget-toolbar,.budget-main,.budget-bottom,.editor-row,.plan-item,.subheading{display:flex;align-items:center}.budget-toolbar{justify-content:space-between;gap:16px}.budget-heading{display:flex;align-items:center;gap:8px;color:var(--color-text-primary);font-size:18px;font-weight:600}.accent{width:5px;height:25px;border-radius:4px;background:var(--theme-primary)}.cycle{font-size:13px;font-weight:400;color:var(--color-text-tertiary);margin-left:8px}.mode-switch{display:flex;padding:3px;background:var(--color-bg-page);border-radius:10px}.mode-switch button{border:0;background:transparent;color:var(--color-text-secondary);padding:6px 12px;border-radius:8px;cursor:pointer}.mode-switch button.active{background:var(--color-bg-card);color:var(--theme-primary);box-shadow:var(--theme-shadow)}.budget-main{justify-content:space-between;gap:28px;margin-top:15px}.budget-copy{flex:1;min-width:0}.budget-remaining{font-size:34px;font-weight:700;color:var(--color-text-primary)}.remaining-label{font-size:14px;font-weight:400;color:var(--color-text-tertiary);margin-left:8px}.budget-progress{height:11px;margin-top:14px;background:var(--color-bg-page);border-radius:8px;overflow:hidden}.budget-progress-bar{height:100%;background:var(--color-income);border-radius:8px;transition:width .3s}.budget-progress-bar.warn{background:#f0b44d}.budget-progress-bar.over{background:var(--color-expense)}.budget-foot{display:flex;gap:18px;flex-wrap:wrap;margin-top:9px;color:var(--color-text-secondary);font-size:14px}.danger,.text-danger{color:var(--color-expense)!important}.today-ring{width:138px;height:138px;flex:0 0 138px;border:10px solid #71b8ed;border-left-color:var(--theme-primary);border-radius:50%;display:flex;align-items:center;justify-content:center;text-align:center}.today-ring.over{border-color:var(--color-expense)}.today-ring small,.today-ring em{display:block;color:var(--color-text-tertiary);font-size:12px;font-style:normal}.today-ring strong{display:block;margin:4px 0;font-size:22px;color:var(--color-text-primary)}.budget-divider{height:1px;margin:20px 0 14px;background:var(--color-border-light)}.budget-bottom{gap:8px;color:var(--color-text-primary);font-size:16px}.category-icon{color:var(--theme-primary);font-size:26px}.category-count{color:var(--color-text-secondary);font-size:14px}.expand-btn{margin-left:auto;border:0;background:transparent;color:var(--theme-primary);font-size:15px;cursor:pointer}.category-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(190px,1fr));gap:10px;margin-top:13px}.category-card{display:flex;flex-direction:column;gap:7px;text-align:left;border:1px solid var(--color-border-light);background:var(--color-bg-page);color:var(--color-text-primary);border-radius:12px;padding:12px;cursor:pointer}.category-card.warning{border-color:#f0b44d}.category-card.over{border-color:var(--color-expense)}.category-name,.category-card small{color:var(--color-text-secondary)}.mini-progress{height:6px;background:var(--color-border);border-radius:4px;overflow:hidden}.mini-progress i{display:block;height:100%;background:var(--color-income)}.warning .mini-progress i{background:#f0b44d}.over .mini-progress i{background:var(--color-expense)}.plan-section{margin-top:18px;padding-top:15px;border-top:1px dashed var(--color-border)}.subheading{gap:10px}.subheading span{font-size:12px;color:var(--color-text-tertiary)}.plan-list{margin-top:8px}.plan-item{gap:10px;padding:8px 0;border-bottom:1px solid var(--color-border-light)}.plan-item span{flex:1}.plan-item small{color:var(--color-text-tertiary)}.plan-item.done{text-decoration:line-through;opacity:.55}.check{width:20px;height:20px;border:1px solid var(--color-border);background:var(--color-bg-card);border-radius:50%;cursor:pointer}.text-danger{border:0;background:none;cursor:pointer}.plan-add,.category-add{display:grid;grid-template-columns:1fr 150px 190px auto;gap:8px;margin-top:10px}.budget-empty{display:flex;align-items:center;justify-content:space-between;margin-top:18px;padding:22px;background:var(--color-bg-page);border-radius:14px}.budget-empty strong,.budget-empty span{display:block}.budget-empty span{margin-top:5px;color:var(--color-text-secondary);font-size:13px}.budget-editor{margin-top:18px;padding-top:16px;border-top:1px dashed var(--color-border);color:var(--color-text-secondary)}.editor-row{gap:10px;flex-wrap:wrap}.category-editor{margin-top:14px}.category-edit-row{display:grid;grid-template-columns:1fr 180px auto;gap:10px;align-items:center;margin-top:8px}.category-edit-row button{border:0;background:none;color:var(--color-expense);cursor:pointer}.history{display:flex;gap:8px;flex-wrap:wrap;margin-top:16px;font-size:12px}.history strong{width:100%;font-size:13px}.history span{padding:5px 8px;background:var(--color-bg-page);border-radius:7px}.editor-actions{display:flex;justify-content:flex-end;gap:8px;margin-top:16px}@media(max-width:800px){.plan-add,.category-add{grid-template-columns:1fr}.budget-main{align-items:flex-start}.today-ring{width:110px;height:110px;flex-basis:110px}.cycle{display:none}}

.plan-row,.plan-item{flex-wrap:wrap;overflow-wrap:anywhere}
</style>
