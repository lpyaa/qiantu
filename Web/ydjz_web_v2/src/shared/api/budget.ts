import { getRequest } from './request'
import type { ApiResponse } from '../types'

export type BudgetMode = 'BUDGET' | 'CALENDAR'
export interface BudgetConfig {
  amount: string | number
  startDay: number
  configured?: boolean
  categoryIndependent?: boolean
}
export interface BudgetCategory {
  typeId: number
  typeName?: string
  amount: string | number
  spent?: string | number
  remaining?: string | number
  usedPercent?: string | number
  status?: 'NORMAL' | 'WARNING' | 'OVER'
}
export interface BudgetPlan {
  flowId?: number
  id?: number
  name: string
  amount: string | number
  dueDate: string
  completed?: boolean
}
export interface BudgetPeriodSnapshot {
  id: number
  cycleStart: string
  cycleEnd: string
  budget: string | number
  configured: boolean
  startDay: number
}
export interface BudgetSummary extends BudgetConfig {
  budget: string; spent: string; remaining: string; dailyAvailable: string; remainingDays: number; cycleStart: string; cycleEnd: string
  mode: BudgetMode; planned: string; projectedRemaining: string; categories: BudgetCategory[]
}
export interface BudgetTrendPoint { date: string; spent: string | number; dailyBudget: string | number }
export interface BudgetInsight {
  cycleStart: string; cycleEnd: string; budget: string | number; spent: string | number
  forecast: string | number; remaining: string | number; dailyAverage: string | number
  previousSpent: string | number; monthOverMonthRate: string | number
  overBudget: boolean; anomalyCount: number
  categories: Array<{ name: string; amount: string | number; share: string | number }>
  insights: Array<{ type: string; title: string; detail: string; severity: string; evidence: string }>
}

export const BUDGET_CHANGED_EVENT='easyaccounts:budget-changed'
function onBudgetSaved<T extends {data:{code:number}}>(response:T){
  if(response.data.code===0)window.dispatchEvent(new Event(BUDGET_CHANGED_EVENT))
  return response
}
export const budgetApi = {
  getConfig() { return getRequest().get<ApiResponse<BudgetConfig>>('/budget/config') },
  updateConfig(data: BudgetConfig) { return getRequest().put<ApiResponse<BudgetConfig>>('/budget/config', data).then(onBudgetSaved) },
  getSummary(params?: { mode?: BudgetMode; date?: string }) { return getRequest().get<ApiResponse<BudgetSummary>>('/budget/summary', { params }) },
  getTrend(params?: { start?: string; end?: string }) { return getRequest().get<ApiResponse<BudgetTrendPoint[]>>('/budget/trend', { params }) },
  getInsights() { return getRequest().get<ApiResponse<BudgetInsight>>('/budget/insights') },
  getCategories() { return getRequest().get<ApiResponse<BudgetCategory[]>>('/budget/categories') },
  updateCategories(data: BudgetCategory[]) { return getRequest().put<ApiResponse<BudgetCategory[]>>('/budget/categories', data).then(onBudgetSaved) },
  updateSettings(data: { config: BudgetConfig; categories: BudgetCategory[] }) { return getRequest().put<ApiResponse<{ config: BudgetConfig; categories: BudgetCategory[] }>>('/budget/settings', data).then(onBudgetSaved) },
  getPlans(params?: { start?: string; end?: string }) { return getRequest().get<ApiResponse<BudgetPlan[]>>('/budget/plans', { params }) },
  savePlan(data: BudgetPlan) { return getRequest().post<ApiResponse<BudgetPlan>>('/budget/plans', data).then(onBudgetSaved) },
  saveInstallments(data: {name:string; total:string; firstDate:string; months:number}) {
    return getRequest().post<ApiResponse<void>>('/budget/plans/installments', data).then(onBudgetSaved)
  },
  deletePlan(id: number) { return getRequest().delete<ApiResponse<void>>(`/budget/plans/${id}`).then(onBudgetSaved) },
  getHistory(limit = 12) { return getRequest().get<ApiResponse<BudgetPeriodSnapshot[]>>('/budget/history', { params: { limit } }) },
}
