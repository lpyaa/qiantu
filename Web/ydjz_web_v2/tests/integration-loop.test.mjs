import {test} from 'node:test'
import assert from 'node:assert/strict'
import {rebalance} from '../src/shared/utils/rebalance.ts'
import {focusMonth,focusNames,matchesCategory} from '../src/shared/utils/categoryFocus.ts'
test('调整计划只统计本月预算内实际消费，待付预留一次，分类精确到分',()=>{
 const row={fdate:'2026-12-02',money:'100.01',handle:1,tname:'餐饮/早餐'}
 const r=rebalance('2026-12-15',[row,{...row,handle:2},{...row,excludeFromBudget:true},{...row,fdate:'2026-12-28'}],
 [{amount:50,dueDate:'2026-12-31'},{amount:20,completed:true,dueDate:'2026-12-12'}],{餐饮:20000,交通:10000},30000)
 assert.equal(r.spent,10001);assert.equal(r.pending,5000)
 assert.equal(r.remaining,14999);assert.equal(r.daily,882)
 assert.equal(r.categories.reduce((a,c)=>a+c.target,0),25000)
 assert.equal(r.days,17)
})
test('月末超支不产生负的可用金额',()=>{
 const r=rebalance('2024-02-29',[{fdate:'2024-02-27',money:120,handle:1,tname:'购物'}],[],{购物:10000},10000)
 assert.equal(r.remaining,-2000);assert.equal(r.days,1);assert.equal(r.daily,0)
})
test('跳转识别上月、指定月份，保留父子类别及同名歧义',()=>{
 assert.equal(focusMonth('上个月餐饮','2026-01'),'2025-12')
 assert.equal(focusMonth('2025年5月消费','2026-01'),'2025-05')
 assert.equal(focusMonth('本月和上月相比','2026-01'),'2026-01')
 assert.deepEqual(focusNames('这个月餐饮为什么花了这么多','交通',['餐饮/早饭','交通']),['餐饮'])
 assert.deepEqual(focusNames('地铁','交通',['交通/地铁','差旅/地铁']).sort(),['交通/地铁','差旅/地铁'].sort())
 assert.equal(matchesCategory('餐饮/早餐','餐饮'),true)
 assert.equal(matchesCategory('餐饮器具','餐饮'),false)
})