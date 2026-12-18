import { test } from 'node:test'
import assert from 'node:assert/strict'
import { buildStatistics, cents, money } from '../src/mobile/utils/statistics.ts'

let nextId = 0
const flow = (fdate, handle, amount, tname = '餐饮') => ({ id: ++nextId, fdate, handle, money: amount, tname })

test('金额、分类和每日累计保持一致，排除转账与区间外记录', () => {
  const result = buildStatistics([
    flow('2026-11-30', 1, '0.10'), flow('2026-11-30', 1, '0.20'),
    flow('2026-12-02', 0, '53.00', '收入'), flow('2026-12-02', 1, '15.08'),
    flow('2026-12-01', 2, '9999.00'), flow('2026-12-03', 1, '100.00'),
  ], '2026-11-30', '2026-12-02')
  assert.equal(result.expense, 1538)
  assert.equal(result.income, 5300)
  assert.equal(result.balance, 3762)
  assert.equal(result.days.length, 3)
  assert.equal(result.days[1].expense, 0)
  assert.equal(result.days[2].cumulative, result.balance)
  assert.equal(result.categories.find(c => c.handle === 1).amount, result.expense)
  assert.equal(money(result.balance), '37.62')
})

test('闰年、空区间和同日收支', () => {
  assert.equal(buildStatistics([], '2024-02-01', '2024-02-29').days.length, 29)
  assert.equal(buildStatistics([], '', '').days.length, 0)
  const sameDay = buildStatistics([flow('2026-12-11', 0, '1.00'), flow('2026-12-11', 1, '2.00')], '2026-12-11', '2026-12-11')
  assert.equal(sameDay.balance, -100)
  assert.equal(sameDay.days.length, 1)
  assert.equal(sameDay.categories.length, 2)
  assert.equal(cents('invalid'), 0)
})

test('合并同一父分类时保持总金额和笔数不变', () => {
  const flows = [flow('2026-12-11', 1, '5.00', '餐饮/午餐'), flow('2026-12-11', 1, '3.00', '餐饮/晚餐')]
  const result = buildStatistics(flows, '2026-12-11', '2026-12-11', true)
  assert.equal(result.categories.length, 1)
  assert.equal(result.categories[0].name, '餐饮')
  assert.equal(result.categories[0].amount, 800)
  assert.equal(result.categories[0].flows.length, 2)
  assert.equal(result.expense, 800)
})


test('不计预算只影响预算，不计收支才排除收支统计', () => {
  const budgetExcluded = { ...flow('2026-12-11', 1, '30.00'), excludeFromBudget: true }
  const statsExcluded = { ...flow('2026-12-11', 1, '40.00'), excludeFromStatistics: true }
  const result = buildStatistics([flow('2026-12-11', 1, '20.00'), budgetExcluded, statsExcluded], '2026-12-11', '2026-12-11')
  assert.equal(result.expense, 5000)
  assert.equal(result.categories[0].flows.length, 2)
})
