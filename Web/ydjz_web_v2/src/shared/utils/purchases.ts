import { cents } from './coach.ts'
import { contributionDate } from './goalImpact.ts'

export type PurchaseMode = 'full' | 'monthly' | 'save'
export const purchaseDefaults = () => ({ months: '6', fee: '', savingDays: '30', useDays: '365' })
export type PurchaseSettings = ReturnType<typeof purchaseDefaults>
type Payment = { date: string; amount: number }
export type PurchasePlan = {
  payments: Payment[]
  total: number
  todayCost: number
  monthCost: number
  cycleCost: number
  monthReserve: number
  dailyUse: number | null
}
export type PurchaseChoice = {
  mode: PurchaseMode
  label: string
  plan: PurchasePlan | null
  error?: string
}

function count(text: string, min: number, max: number) {
  const n = Number(text)
  return /^\d+$/.test(text) && n >= min && n <= max ? n : 0
}

// 金额均为分。月结余看自然月，预算看账本周期，使用成本仅用于比较。
export function comparePurchases(price: number, settings: PurchaseSettings, today: string, cycleEnd: string): PurchaseChoice[] {
  if (!Number.isSafeInteger(price) || price <= 0) return []
  const months = count(settings.months, 2, 120)
  const fee = cents(settings.fee)
  const savingDays = count(settings.savingDays, 2, 3650)
  const useDays = count(settings.useDays, 1, 3650)
  const month = today.slice(0, 7)
  function plan(payments: Payment[], monthReserve = 0): PurchasePlan {
    const sum = (include: (date: string) => boolean) =>
      payments.reduce((n, p) => include(p.date) ? n + p.amount : n, 0)
    const total = sum(() => true)
    return {
      payments, total, monthReserve,
      todayCost: sum(date => date === today),
      monthCost: sum(date => date.startsWith(month)),
      cycleCost: sum(date => date <= cycleEnd),
      dailyUse: useDays ? Math.round(total / useDays) : null,
    }
  }
  const full: PurchaseChoice = { mode: 'full', label: '一次付清', plan: plan([{ date: today, amount: price }]) }
  const monthly: PurchaseChoice = { mode: 'monthly', label: '按月分期', plan: null }
  const total = price + fee
  if (!months) monthly.error = '请输入 2 至 120 的整数月数。'
  else if (!Number.isSafeInteger(fee) || fee < 0) monthly.error = '总手续费须为非负金额，最多两位小数。'
  else if (total < months) monthly.error = '每期至少 0.01 元，请减少期数。'
  else {
    // 和待付计划保持一致，余下的分依次补在前几期。始终以首期日为锚点。
    monthly.plan = plan(Array.from({ length: months }, (_, i) => ({
      date: contributionDate(today, i)!,
      amount: Math.floor(total / months) + (i < total % months ? 1 : 0),
    })))
  }
  const save: PurchaseChoice = { mode: 'save', label: '先攒再买', plan: null }
  if (!savingDays) save.error = '请输入 2 至 3650 的整数天数。'
  else {
    const start = Date.parse(today)
    const date = new Date(start + (savingDays - 1) * 86400000).toISOString().slice(0, 10)
    const daysLeft = (Date.parse(contributionDate(month + '-01', 1)!) - start) / 86400000
    // 当月买入时，存下的钱已用于付款，不能再扣一次。
    const reserve = date.startsWith(month) ? 0 : Math.ceil(price * daysLeft / savingDays)
    save.plan = plan([{ date, amount: price }], reserve)
  }
  return [full, monthly, save]
}
