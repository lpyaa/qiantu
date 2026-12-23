<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { budgetApi, type BudgetSummary } from '@shared/api/budget'
import { notifyFlowChanged } from '@shared/utils/flow-details'
import { cents } from '@shared/utils/coach'
import type { PurchasePlan } from '../utils/purchases'

const props = defineProps<{budget: BudgetSummary; ceiling?: number; purchase?:PurchasePlan}>()
const installments = computed(()=>props.purchase?.payments.length > 1)
const emit = defineEmits<{saved:[message:string]}>()
const draft = ref<'limit'|'purchase'>()
const name = ref(''), date = ref(''), cost = ref(0), error = ref(''), pending = ref(false)
const amount = (n:number) => (n/100).toFixed(2)
const today = () => {
  const now = new Date()
  return [now.getFullYear(), String(now.getMonth()+1).padStart(2,'0'),String(now.getDate()).padStart(2,'0')].join('-')
}
const room = computed(()=>props.ceiling-cents(props.budget.spent)-cents(props.budget.planned))
watch(()=>[props.budget,props.ceiling,props.purchase],()=>{draft.value=undefined})
function begin(kind:'limit'|'purchase',value:number) {
  draft.value=kind
  error.value=''
  cost.value=value
  date.value=props.purchase?.payments[0].date ?? props.budget.cycleEnd
}
const confirmation=ref<HTMLElement>()
function preview() {
  if (pending.value) return
  if (props.ceiling!=null) begin('limit',props.ceiling)
  else if (props.purchase) begin('purchase',props.purchase.total)
  nextTick(()=>confirmation.value?.scrollIntoView({block:'center'}))
}
defineExpose({preview})
async function submit() {
  if (!draft.value || pending.value) return
  const kind=draft.value, b=props.budget, value=cost.value, dueDate=date.value, title=name.value.trim()
  if (!Number.isSafeInteger(value) || value<=0) return
  pending.value=true
  error.value=''
  try {
    if (kind==='limit') {
      const [settings,categories] = await Promise.all([budgetApi.getConfig(),budgetApi.getCategories()])
      const config=settings.data.data
      if (settings.data.code!==0 || categories.data.code!==0 || !Array.isArray(categories.data.data) || !config)
        throw new Error('无法核对当前预算，请重试。')
      if (b.mode!=='BUDGET' || config.configured!==b.configured || cents(config.amount)!==cents(b.budget) || config.startDay!==b.startDay)
        throw new Error('预算配置已变化，请刷新后重新预览。')
      const total=categories.data.data.reduce((sum,item)=>sum+cents(item.amount),0)
      if (!config.categoryIndependent && total>value)
        throw new Error('分类预算合计 ¥'+amount(total)+'，超过拟定上限。请先在周期预算中调整分类。')
      const res=await budgetApi.updateConfig({...config,amount:amount(value),configured:true})
      if (res.data.code!==0) throw new Error(res.data.msg || '预算未保存')
      emit('saved','总预算已更新为 ¥'+amount(value)+'，可在账本查看执行进度。')
    } else {
      if (!title || !dueDate || dueDate<today() || dueDate>b.cycleEnd || dueDate<b.cycleStart)
        throw new Error('请填写计划名称，并选择今天至本期结束之间的日期。')
      if (installments.value) {
        const payments=props.purchase.payments
        const res=await budgetApi.saveInstallments({name:title,total:amount(value),firstDate:dueDate,months:payments.length})
        if (res.data.code!==0) throw new Error(res.data.msg || '分期计划未保存，请核对服务版本。')
        emit('saved','已添加「'+title+'」'+payments.length+' 期待付计划，合计 ¥'+amount(value)+'。首期 ¥'+amount(payments[0].amount)+'，付款后请在预算中逐期记账。')
      } else {
        const plans=await budgetApi.getPlans({start:b.cycleStart,end:b.cycleEnd})
        if (plans.data.code!==0 || !Array.isArray(plans.data.data)) throw new Error('未能核对现有计划，请重试。')
        if (plans.data.data.some(p=>!p.completed && p.name===title && p.dueDate===dueDate && cents(p.amount)===value))
          throw new Error('已有同名、同日、同金额的待付计划，请勿重复添加。')
        const res=await budgetApi.savePlan({name:title,amount:amount(value),dueDate,completed:false})
        if (res.data.code!==0) throw new Error(res.data.msg || '未保存计划')
        emit('saved','已预留「'+title+'」¥'+amount(value)+'，未生成账单。付款时在预算中点「付款记账」，可新记或关联已有流水。')
      }
      name.value=''
    }
    draft.value=undefined
    notifyFlowChanged()
  } catch (e) { error.value=e instanceof Error ? e.message : '操作失败，请核对预算后重试。' }
  finally {pending.value=false}
}
</script>
<template>
  <div class="actions">
    <template v-if="ceiling!=null">
      <small v-if="budget.mode!=='BUDGET'">切回下方「预算周期」后可将上限应用到总预算。</small>
      <small v-else-if="budget.configured && cents(budget.budget)===ceiling">沿用当前总预算。</small>
      <button v-else-if="ceiling>0 && !draft" :disabled="pending" @click="begin('limit',ceiling)">可选 · 预览总预算调整</button>
    </template>
    <button v-else-if="purchase && !draft" :disabled="pending" @click="preview">{{installments?'预览分期待付计划':'计划一次付清'}}</button>
    <div class="confirm" ref="confirmation" v-if="draft">
      <template v-if="draft==='limit'">
        <b>总预算 {{ budget.configured ? '¥'+budget.budget : '未设置' }} → ¥{{ amount(cost) }}</b>
        <p>立即应用于本期（{{ budget.cycleStart }} 至 {{ budget.cycleEnd }}），后续周期沿用。保留原周期起始日和分类额度，不会替你转存资金。</p>
        <p>扣除已花和待付后，{{ room<0?'还差':'剩余' }} ¥{{ amount(Math.abs(room)) }}。</p>
      </template>
      <template v-else>
        <b>{{installments?purchase.payments.length+' 期合计':'预留'}} ¥{{ amount(cost) }} · 不生成账单</b>
        <p v-if="installments">首期 {{date}} 付 ¥{{amount(purchase.todayCost)}}，末期 {{purchase.payments[purchase.payments.length-1].date}}。将按上方明细逐月添加待付计划。</p>
        <label>计划名称<input v-model="name" maxlength="40" placeholder="例如：通勤耳机" :disabled="pending"/></label>
        <label v-if="!installments">预计付款日<input v-model="date" type="date" :min="today()" :max="budget.cycleEnd" :disabled="pending"/></label>
      </template>
      <p v-if="error" role="alert">{{ error }}</p>
      <button class="primary" :disabled="pending" @click="submit">{{ pending?'正在保存…':draft==='limit'?'确认修改总预算':'确认加入待付计划' }}</button>
      <button :disabled="pending" @click="draft=undefined">取消</button>
    </div>
  </div>
</template>
<style scoped>
.actions{margin:4px 0;min-width:0;max-width:100%}
.confirm{padding:14px;background:var(--color-bg-container,#fff);border:1px solid var(--color-border,#ddd);border-radius:12px}
button{cursor:pointer;color:var(--color-text-primary);font:inherit;font-weight:600;border:1px solid var(--color-border,#ddd);background:var(--color-bg-container,#fff);padding:8px 12px;border-radius:9px;margin:4px 6px 4px 0}
.primary{background:var(--theme-primary,#5455c9);color:white}
label,input{display:block;margin:6px 0}
input{width:100%;max-width:100%;min-width:0;padding:8px;box-sizing:border-box;background:transparent;color:inherit;border:1px solid var(--color-border,#ddd);border-radius:8px;font-size:16px}
[role=alert]{color:var(--color-expense,#b84829)}
</style>
