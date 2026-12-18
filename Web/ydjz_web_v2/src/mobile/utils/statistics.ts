import type { Flow } from '@shared/api/flow'

export function formatDate(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

/** 金额统一按分聚合，避免小数累加误差。 */
export function cents(value: string): number {
  const amount = Number(value)
  return Number.isFinite(amount) ? Math.round(amount * 100) : 0
}

export function money(value: number): string {
  return (value / 100).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

export function buildStatistics(flows: Flow[], start: string, end: string, mergeSubtypes = false) {
  type Day = { date: string; income: number; expense: number; balance: number; cumulative: number; flows: Flow[] }
  type Category = { name: string; icon?: string; handle: number; amount: number; flows: Flow[] }
  const byDate = new Map<string, Day>()
  const byCategory = new Map<string, Category>()
  const cursor = new Date(`${start}T00:00:00`)
  while (Number.isFinite(cursor.getTime()) && formatDate(cursor) <= end) {
    const date = formatDate(cursor)
    byDate.set(date, { date, income: 0, expense: 0, balance: 0, cumulative: 0, flows: [] })
    cursor.setDate(cursor.getDate() + 1)
  }
  let income = 0
  let expense = 0
  for (const flow of flows) {
    const day = byDate.get(flow.fdate.slice(0, 10))
    if (flow.excludeFromStatistics) continue
    if (!day || (flow.handle !== 0 && flow.handle !== 1)) continue
    const amount = cents(flow.money)
    if (flow.handle === 0) { income += amount; day.income += amount }
    else { expense += amount; day.expense += amount }
    day.flows.push(flow)
    const fullName = flow.tname || '未分类'
    const name = mergeSubtypes ? fullName.split('/')[0]! : fullName
    const key = `${flow.handle}:${name}`
    const category = byCategory.get(key) || { name, icon: mergeSubtypes && fullName.includes('/') ? flow.parentIcon : flow.icon, handle: flow.handle, amount: 0, flows: [] }
    category.amount += amount
    category.flows.push(flow)
    byCategory.set(key, category)
  }
  let cumulative = 0
  const days = [...byDate.values()].map(day => {
    day.balance = day.income - day.expense
    cumulative += day.balance
    day.cumulative = cumulative
    return day
  })
  return { income, expense, balance: income - expense, days, categories: [...byCategory.values()].sort((a, b) => b.amount - a.amount) }
}
