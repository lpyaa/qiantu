import type { FlowDetails } from '@shared/api/flow'

export const FLOW_CHANGED_EVENT = 'easyaccounts:flow-changed'
export function notifyFlowChanged() {
  window.dispatchEvent(new Event(FLOW_CHANGED_EVENT))
}

export interface FlowDetailsState {
  financialDetails: string
  counterparty: string
  tags: string
  reimbursable: boolean
  excludeFromStatistics: boolean
  excludeFromBudget: boolean
}

export function flowDetailsState(data: FlowDetails = {}): FlowDetailsState {
  return {
    financialDetails: data.financialDetails || '',
    counterparty: data.counterparty || '',
    tags: data.tags || '',
    reimbursable: data.reimbursable === true,
    excludeFromStatistics: data.excludeFromStatistics === true,
    excludeFromBudget: data.excludeFromBudget === true,
  }
}

export interface FinancialDetails {
  discount: string
  refund: string
  refundNote: string
  installmentMonths: number
  cycle: number
  nextDate: string
  endDate: string
  runTime: string
  ruleId?: number
}
export function financialDetails(value = ''): FinancialDetails {
  let saved = {}
  try { saved = value ? JSON.parse(value) : {} } catch { /* legacy empty fields */ }
  const tomorrow = new Date(); tomorrow.setDate(tomorrow.getDate() + 1)
  const date = `${tomorrow.getFullYear()}-${String(tomorrow.getMonth()+1).padStart(2,'0')}-${String(tomorrow.getDate()).padStart(2,'0')}`
  const merged = { discount: '0', refund: '0', refundNote: '', installmentMonths: 1, cycle: 0, nextDate: date, endDate: '', runTime: '09:00', ...saved }
  if (!merged.nextDate) merged.nextDate = date
  return merged
}

export function financialBadges(value?: string): string[] {
  if (!value) return []
  const d = financialDetails(value), badges: string[] = []
  if (Number(d.discount) > 0) badges.push(`优惠 ¥${Number(d.discount).toFixed(2)}`)
  if (Number(d.refund) > 0) badges.push(`已退 ¥${Number(d.refund).toFixed(2)}`)
  if (d.installmentMonths > 1) badges.push(`${d.installmentMonths}期`)
  if (d.cycle > 0) badges.push('自动记账')
  return badges
}
