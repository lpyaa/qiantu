import type { Flow } from '../api/flow'

export function monthKey(date: Date) {
  return date.getFullYear() + '-' + String(date.getMonth() + 1).padStart(2, '0')
}

export function calendarMonth(month: string, flows: Flow[]) {
  const [year, number] = month.split('-').map(Number)
  const offset = (new Date(year, number - 1, 1).getDay() + 6) % 7
  const days = Array.from({ length: new Date(year, number, 0).getDate() }, (_, index) => ({
    day: index + 1, income: 0, expense: 0,
  }))
  // Accumulate in cents, following the daily totals on the flow page.
  for (const flow of flows) {
    if (flow.exempt || flow.excludeFromStatistics || !flow.fdate.startsWith(month + '-')) continue
    const day = days[Number(flow.fdate.slice(8)) - 1]
    const cents = Math.round(Number(flow.money) * 100)
    if (!day || !Number.isFinite(cents)) continue
    if (flow.handle === 0) day.income += cents
    if (flow.handle === 1) day.expense += cents
  }
  return { offset, days }
}

// Vant 按月渲染日历，记账和查询使用相同的可选范围。
export function flowMaxDate(now = new Date()) {
  return new Date(now.getFullYear() + 5, 11, 31)
}

export function trendLastDay(month: string, dates: Iterable<string>, now = new Date()) {
  if (month !== monthKey(now)) {
    const [year, number] = month.split('-').map(Number)
    return new Date(year, number, 0).getDate()
  }
  let last = now.getDate()
  for (const date of dates) {
    if (date.startsWith(month + '-')) last = Math.max(last, Number(date.slice(8)))
  }
  return last
}
