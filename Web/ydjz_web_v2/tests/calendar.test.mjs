import assert from 'node:assert/strict'
import test from 'node:test'
import { calendarMonth, monthKey, flowMaxDate, trendLastDay } from '../src/shared/utils/calendarMonth.ts'

test('周一为首列，闰年和跨年按本地日期计算', () => {
  assert.equal(monthKey(new Date(2026, 12, 1)), '2027-01')
  assert.equal(calendarMonth('2024-01', []).offset, 0)
  assert.equal(calendarMonth('2026-02', []).offset, 6)
  assert.equal(calendarMonth('2024-02', []).days.length, 29)
  assert.equal(calendarMonth('2026-02', []).days.length, 28)
  assert.equal(calendarMonth('2026-12', []).days.length, 31)
})

test('按日汇总到分，排除转账、免统计和其他月份', () => {
  const row = { fdate: '2024-02-29', handle: 0, money: '0.10' }
  const { days } = calendarMonth('2024-02', [
    row, { ...row, money: '0.20' }, { ...row, handle: 1, money: '12.34', excludeFromBudget: true },
    { ...row, handle: 2 }, { ...row, exempt: true }, { ...row, excludeFromStatistics: true },
    { ...row, fdate: '2024-03-01' },
  ])
  assert.deepEqual(days[28], { day: 29, income: 30, expense: 1234 })
  assert.deepEqual(days[0], { day: 1, income: 0, expense: 0 })
})

test('提前记录的支出显示到用餐日，跨年仍可选', () => {
  const today = new Date(2026, 11, 13)
  assert.ok(flowMaxDate(today) >= new Date(2027, 0, 1))
  assert.equal(trendLastDay('2026-12', [], today), 13)
  assert.equal(trendLastDay('2026-12', ['2026-12-15', '2027-01-25'], today), 15)
  assert.equal(trendLastDay('2027-01', [], today), 31)
})
