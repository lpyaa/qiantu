import type { Flow } from '../api/flow'

/** 明细的月度和自定义日期范围共用同一排序规则。 */
export function orderFlows(flows: Flow[], order: number) {
  return [...flows].sort((left, right) => {
    if (order === 1) return Number(right.money || 0) - Number(left.money || 0)
    const a = left.occurredAt || left.fdate + ' 00:00:00'
    const b = right.occurredAt || right.fdate + ' 00:00:00'
    return b.localeCompare(a) || right.id - left.id
  })
}
