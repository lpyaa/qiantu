<script setup lang="ts">
import { computed, watch } from 'vue'
import { financialDetails, type FinancialDetails, type FlowDetailsState } from '@shared/utils/flow-details'
const props = defineProps<{ modelValue: FlowDetailsState; money?: string; expense?: boolean }>()
const finance = computed(() => financialDetails(props.modelValue.financialDetails))
const paid = computed(() => Number(props.money || 0))
const net = computed(() => Math.max(0, paid.value - Number(finance.value.refund || 0)))
function setFinance(key: keyof FinancialDetails, value: string | number) {
  set('financialDetails', JSON.stringify({ ...finance.value, [key]: value }))
}
const emit = defineEmits<{ 'update:modelValue': [value: FlowDetailsState] }>()
// Changing a bill to income or transfer removes expense-only adjustments.
watch(() => props.expense, (current, previous) => {
  if (previous === true && current === false) {
    set('financialDetails', JSON.stringify({ ...finance.value, discount: '0', refund: '0', refundNote: '', installmentMonths: 1 }))
  }
})
const tags = computed(() => props.modelValue.tags.split(/[,，、]/).map(item => item.trim()).filter(Boolean))
const options = [
  { key: 'reimbursable', label: '是否报销', description: '标记这笔账单需要报销，方便后续核对', icon: '🧾' },
  { key: 'excludeFromStatistics', label: '不计收支', description: '不计入收支合计和图表，保留流水及账户变动', icon: '📊' },
  { key: 'excludeFromBudget', label: '不计预算', description: '不占用当月总预算和分类预算，仍保留支出记录', icon: '🪙' },
] as const
function set(key: keyof FlowDetailsState, value: string | boolean) {
  emit('update:modelValue', { ...props.modelValue, [key]: value })
}
</script>

<template>
  <section class="detail-card finance-card">
    <h3>金额与记账计划</h3>
    <template v-if="expense !== false">
      <details :open="Number(finance.discount) > 0">
        <summary><span>🎟️ 优惠</span><b>{{ Number(finance.discount) ? `已优惠 ¥${Number(finance.discount).toFixed(2)}` : '添加优惠' }} <i>⌄</i></b></summary>
        <label class="detail-input-row"><span>优惠金额</span><input aria-label="优惠金额" type="number" inputmode="decimal" min="0" step="0.01" :value="finance.discount" @input="setFinance('discount', ($event.target as HTMLInputElement).value)" /></label>
        <p>原价 ¥{{ (paid + Number(finance.discount || 0)).toFixed(2) }} · 实付 ¥{{ paid.toFixed(2) }}。上方金额填写优惠后的实付金额。</p>
      </details>
      <details :open="Number(finance.refund) > 0">
        <summary><span>↩️ 退款 / 返现</span><b>{{ Number(finance.refund) ? `已退 ¥${Number(finance.refund).toFixed(2)}` : '添加退款 / 返现' }} <i>⌄</i></b></summary>
        <label class="detail-input-row"><span>累计退回</span><input aria-label="退款返现金额" type="number" inputmode="decimal" min="0" :max="paid" step="0.01" :value="finance.refund" @input="setFinance('refund', ($event.target as HTMLInputElement).value)" /></label>
        <label class="detail-input-row"><span>说明</span><input aria-label="退款说明" maxlength="200" placeholder="退货、平台返现等（选填）" :value="finance.refundNote" @input="setFinance('refundNote', ($event.target as HTMLInputElement).value)" /></label>
        <p :class="{ 'finance-error': Number(finance.refund) > paid }">{{ Number(finance.refund) > paid ? '退款 / 返现不能超过实付金额。' : `净支出 ¥${net.toFixed(2)}。保存后抵减原账单的收支与预算，并退回原付款账户；无账户时只调整账单。` }}</p>
      </details>
      <details :open="finance.installmentMonths > 1">
        <summary><span>🗓️ 分期</span><b>{{ finance.installmentMonths > 1 ? `${finance.installmentMonths} 个月` : '不分期' }} <i>⌄</i></b></summary>
        <label class="detail-input-row"><span>分摊月数</span><input aria-label="分摊月数" type="number" inputmode="numeric" min="1" max="120" step="1" :value="finance.installmentMonths" @input="setFinance('installmentMonths', Number(($event.target as HTMLInputElement).value))" /></label>
        <p>从账单所在月份起分摊预算，{{ finance.installmentMonths }} 个月共 ¥{{ net.toFixed(2) }}，每月约 ¥{{ (net / Math.max(1, finance.installmentMonths)).toFixed(2) }}，尾差计入最后一期。账户与收支图表保留整笔实际消费；不计预算开启时全部期数均不占预算。</p>
      </details>
    </template>
    <details :open="finance.cycle > 0">
      <summary><span>🔁 自动记一笔</span><b>{{ ['不自动生成','每天','每周','每月','每年'][finance.cycle] }} <i>⌄</i></b></summary>
      <label class="detail-input-row"><span>重复周期</span><select aria-label="自动记账周期" :value="finance.cycle" @change="setFinance('cycle', Number(($event.target as HTMLSelectElement).value))"><option :value="0">不自动生成</option><option :value="1">每天</option><option :value="2">每周</option><option :value="3">每月</option><option :value="4">每年</option></select></label>
      <template v-if="finance.cycle > 0">
        <label class="detail-input-row"><span>首次日期</span><input aria-label="首次自动记账日期" type="date" :value="finance.nextDate" @input="setFinance('nextDate', ($event.target as HTMLInputElement).value)" /></label>
        <label class="detail-input-row"><span>执行时间</span><input aria-label="自动记账时间" type="time" :value="finance.runTime" @input="setFinance('runTime', ($event.target as HTMLInputElement).value)" /></label>
        <label class="detail-input-row"><span>结束日期</span><input aria-label="自动记账结束日期" type="date" :value="finance.endDate" @input="setFinance('endDate', ($event.target as HTMLInputElement).value)" /></label>
        <p>结束日期留空则持续生成。按首次日期确定每周 / 月 / 年的记账日，每月无对应日期时在月末记账。以后沿用本账单的实付、分类、账户、标签和预算设置，不重复退款。修改本账单会同步规则，关闭后停止后续生成；删除本账单也会取消自动记账。</p>
      </template>
    </details>
  </section>
  <section class="detail-card">
    <h3>交易信息</h3>
    <label class="detail-input-row"><span>交易方</span><input :value="modelValue.counterparty" maxlength="100" placeholder="商家、个人或平台（选填）" @input="set('counterparty', ($event.target as HTMLInputElement).value)" /></label>
    <label class="detail-input-row tags-row"><span>标签</span><input :value="modelValue.tags" maxlength="255" placeholder="例如：工作餐、旅行，用逗号分隔" @input="set('tags', ($event.target as HTMLInputElement).value)" /></label>
    <div v-if="tags.length" class="detail-tags"><span v-for="(tag,index) in tags" :key="index"># {{ tag }}</span></div>
  </section>
  <section class="detail-card detail-options" aria-label="账单统计设置">
    <h3>账单设置</h3>
    <label v-for="option in options" :key="option.key" class="detail-option" :class="{ enabled: modelValue[option.key], 'budget-option': option.key === 'excludeFromBudget' }">
      <span class="option-icon" aria-hidden="true">{{ option.icon }}</span>
      <span class="option-copy"><strong>{{ option.label }}</strong><small>{{ option.description }}</small></span>
      <input type="checkbox" role="switch" :aria-label="option.label" :checked="modelValue[option.key]" @change="set(option.key, ($event.target as HTMLInputElement).checked)" />
      <span class="detail-switch" aria-hidden="true"></span>
    </label>
    <p v-if="modelValue.excludeFromBudget" class="budget-state">这笔账单不计入预算，保存后将重新计算预算余额。</p>
  </section>
</template>

<style scoped>
.finance-card details { border-bottom: 1px solid var(--color-border-light,#edf0f5); }
.finance-card details:last-child { border-bottom: 0; }
.finance-card summary { display:flex; align-items:center; justify-content:space-between; gap:10px; padding:20px 0; cursor:pointer; font-size:14px; list-style:none; }
.finance-card summary::-webkit-details-marker { display:none; }
.finance-card summary b { color:var(--color-text-secondary,#697386); font-size:13px; font-weight:500; text-align:right; }
.finance-card summary i { font-style:normal; margin-left:8px; }
.finance-card p { font-size:12px; line-height:1.8; color:var(--color-text-secondary,#697386); margin:12px 0 18px; }
.finance-card p.finance-error { color:#e45465; }
.finance-card select { max-width:65%; margin-left:auto; padding:7px 10px; border:1px solid var(--color-border-light,#edf0f5); border-radius:8px; color:inherit; background:var(--color-bg-card,#fff); font:inherit; }

.detail-card { background: var(--color-bg-card,#fff); color: var(--color-text-primary,#252b36); border: 1px solid var(--color-border-light,#edf0f5); border-radius: 18px; padding: 18px 20px; margin-bottom: 16px; }
h3 { font-size: 14px; letter-spacing: .5px; margin: 0 0 8px; font-weight: 650; color: var(--color-text-secondary,#697386); }
.detail-input-row { display: flex; align-items: center; gap: 14px; padding: 17px 0; font-size: 14px; border-bottom: 1px solid var(--color-border-light,#edf0f5); }
.detail-input-row > span { flex-shrink: 0; min-width: 48px; }
.detail-input-row input { width: 100%; min-width: 0; border: 0; outline: 0; background: transparent; color: inherit; font: inherit; text-align: right; padding: 4px 0; }
.detail-input-row input::placeholder { color: var(--color-text-tertiary,#a3aab7); font-size: 12px; }
.detail-input-row input:focus { box-shadow: 0 2px var(--theme-primary); }
.tags-row { border-bottom: 0; }.detail-tags { display: flex; flex-wrap: wrap; gap: 7px; margin: 0 0 5px; }.detail-tags span { background: #edf2ff; color: #5275bc; border-radius: 7px; padding: 5px 8px; font-size: 11px; }
.detail-option { display: flex; align-items: center; gap: 12px; padding: 20px 0; border-bottom: 1px solid var(--color-border-light,#edf0f5); cursor: pointer; position: relative; }
.detail-option:last-of-type { border-bottom: 0; }
.option-icon { display: grid; place-items: center; width: 33px; height: 33px; border-radius: 11px; font-size: 21px; background: var(--color-bg-page,#f5f7fc); flex-shrink: 0; }
.option-copy { flex: 1; min-width: 0; }.option-copy strong { font-size: 14px; font-weight: 500; }.option-copy small { display: block; font-size: 11px; line-height: 1.6; color: var(--color-text-tertiary,#929aaa); margin-top: 6px; }
.detail-option input { position: absolute; right: 0; opacity: 0; width: 44px; height: 28px; margin: 0; cursor: pointer; }
.detail-switch { width: 43px; height: 25px; flex-shrink: 0; border-radius: 18px; background: #e6ebf5; position: relative; transition: background .2s; }
.detail-switch::after { content: ''; position: absolute; top: 3px; left: 3px; width: 19px; height: 19px; background: #fff; box-shadow: 0 1px 5px #0002; border-radius: 50%; transition: transform .2s; }
input:checked + .detail-switch { background: var(--theme-primary); }input:checked + .detail-switch::after { transform: translateX(18px); }input:focus-visible + .detail-switch { outline: 2px solid var(--theme-primary); outline-offset: 3px; }
.budget-option.enabled .option-copy strong { color: var(--theme-primary); }.budget-state { background: var(--theme-primary-soft); color: #5275bc; border-radius: 10px; font-size: 11px; line-height: 1.6; padding: 10px 12px; margin: 4px 0 0; }
:global(html.dark .detail-tags span),:global(html.dark .budget-state) { background: #243650; color: #b0c9ff; }
@media(max-width:360px) { .detail-card { padding-left: 15px; padding-right: 15px; }.option-icon { display: none; }.option-copy small { font-size: 10px; } }
</style>
