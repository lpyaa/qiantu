import { spendingQuery as ask, summarize } from '../src/shared/services/chat/spending.ts'
import assert from 'node:assert/strict'
import test from 'node:test'

test('记账、预算及复杂分析不被快速查询截获', () => {
  for (const input of ['午饭花了20元','工资收入5000元','预算还能花多少','为什么本月结余少了','分析一下最近的收入情况']) {
    assert.equal(ask(input),undefined)
  }
  for (const input of ['收入多少','最近赚了多少钱','上周进账多少']) assert.equal(ask(input).metric,'income')
  for (const input of ['最近花了多少','找一下最近超过100元的消费','打印本周账单']) assert.equal(ask(input).metric,'expense')
  for (const input of ['本月结余多少','收支情况','最近收入和支出各多少']) assert.equal(ask(input).metric,'balance')
})

test('结余小票的正负号、明细与汇总一致', () => {
  const current = { start:'2026-01-01',end:'2026-01-02',income:1000,expense:2030,balance:-1030,
    items:[{amount:1000,handle:0},{amount:2030,handle:1}],groups:[{工资:1000},{餐饮:2030}] }
  const bill = summarize(ask('打印本月结余账单'),{current})
  assert.match(bill.answer,/-¥10.30/)
  assert.equal(bill.items.reduce((n,r)=>n+r.amount,0),bill.total)
  assert.equal(bill.print,true)
  assert.deepEqual(summarize(ask('收入多少'),{current}).groups,[['工资',1000]])
  assert.equal(summarize(ask('最近花了多少'),{current}).items.length,1)
})

import { budgetAdvice, nextBudgetQuery } from '../src/shared/services/chat/spending.ts'
import { diagnose } from '../src/shared/utils/coach.ts'

test('下月预算快捷提问与普通查询、写入指令分流', () => {
  for (const q of ['请根据我最近的消费习惯，列出下个月各类支出的预算建议，区分固定开销和可调整的支出。','安排下月预算','Suggest a budget for next month based on my spending, separating fixed and flexible costs.']) {
    assert.ok(nextBudgetQuery(q))
  }
  for (const q of ['查询下月预算','帮我设置下月预算','下月预算还能花多少','下月预算3000怎么分配','本月预算建议']) assert.ok(!nextBudgetQuery(q))
})

test('预算按有支出的月份统计，固定项按最近金额，忽略转账和排除项', () => {
  const entry = (tname,money,other={}) => ({tname,money,handle:1,...other})
  const {rows} = diagnose([
    {month:'2026-09',flows:[]},
    {month:'2026-10',flows:[entry('房租','900'),entry('餐饮','100'),entry('收入','5000',{handle:0})]},
    {month:'2026-11',flows:[entry('房租','1000'),entry('餐饮','200'),entry('转账','50',{handle:2}),
      entry('忽略','200',{excludeFromBudget:true}),entry('忽略','300',{excludeFromStatistics:true}),entry('忽略','400',{exempt:true})]}
  ])
  const answer = budgetAdvice('2027-01',rows)
  assert.match(answer,/2027-01 建议总预算 ¥1135\.00/)
  assert.match(answer,/固定开销 · ¥1000\.00/)
  assert.match(answer,/可调整支出 · ¥135\.00/)
  assert.doesNotMatch(answer,/2026-09|忽略|转账|收入|flows/)
  assert.match(budgetAdvice('2027-01',rows.slice(-1),true),/临时参考/)
  assert.match(budgetAdvice('2027-01',[]),/暂无可计入预算的支出/)
})
