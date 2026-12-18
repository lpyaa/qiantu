import {getTodayAllowance} from './todayAllowance'
import {onMounted,onActivated,onUnmounted} from 'vue'
import {FLOW_CHANGED_EVENT} from '../utils/flow-details'
import {BUDGET_CHANGED_EVENT} from '../api/budget'
import { flowApi } from '@shared/api/flow'
import { budgetApi } from '@shared/api/budget'

export interface DailySummary { date: string; income: number; expense: number; todayLeft:number|null; dailyBudget: number|null; remaining: number|null; budget: number|null; spent: number }

export async function getDailySummary(date = new Date()): Promise<DailySummary> {
  const y = date.getFullYear(); const m = String(date.getMonth() + 1).padStart(2, '0'); const d = String(date.getDate()).padStart(2, '0')
  const dateText = `${y}-${m}-${d}`
  const month = `${y}-${m}`
  const [flowRes, budgetRes] = await Promise.all([flowApi.getMonthList(3, 0, month), budgetApi.getSummary({mode:'BUDGET'})])
  const flows = flowRes.data.data?.flows || []
  const today = flows.filter(flow => flow.fdate === dateText && !flow.exempt && !flow.excludeFromStatistics)
  const income = today.filter(flow => flow.handle === 0).reduce((sum, flow) => sum + Number(flow.money || 0), 0)
  const expense = today.filter(flow => flow.handle === 1).reduce((sum, flow) => sum + Number(flow.money || 0), 0)
  const summary = budgetRes.data.data
  if(flowRes.data.code!==0||budgetRes.data.code!==0||!summary) throw Error()
  const allowance=summary.configured?await getTodayAllowance(summary):null
  return { todayLeft:allowance?.day===dateText?allowance.n/100:null, date: dateText, income, expense, dailyBudget: summary?.configured ? Number(summary.dailyAvailable) : null, remaining: summary?.configured ? Number(summary.remaining) : null, budget: summary?.configured ? Number(summary.budget) : null, spent: Number(summary?.spent || 0) }
}

export function useDailyRefresh(load:()=>void) {
  const events=[FLOW_CHANGED_EVENT,BUDGET_CHANGED_EVENT]
  let mounted=false
  onMounted(()=>{
    load()
    events.forEach(e=>window.addEventListener(e,load))
    queueMicrotask(()=>mounted=true)
  })
  onActivated(()=>{if(mounted)load()})
  onUnmounted(()=>events.forEach(e=>window.removeEventListener(e,load)))
}
