import {test} from 'node:test'
import assert from 'node:assert/strict'
import {distribute,forecastPlan,replay} from '../src/shared/utils/financialModels.ts'

const points=Array.from({length:91},(_,i)=>[new Date(Date.UTC(2026,0,i+1)).toISOString().slice(0,10),1,i===31?10:i===59?-10:0])
test('分批按各自投入日计算收益，最后一期补齐分币',()=>{
 const lump=replay({points},30001,1,3)
 const staged=replay({points},30001,3,3)
 assert.equal(lump.last.profit,-300)
 assert.deepEqual(staged.trades.map(r=>r.deposit),[10000,10000,10001])
 assert.equal(staged.last.profit,-1100)
 assert.equal(staged.last.paid,30001)
})
test('货基只用万份收益，不将七日年化当日收益',()=>{
 const fund={money:true,points:points.map(([d])=>[d,1,80])}
 const r=replay(fund,1000000,1,3)
 assert.equal(r.last.value,Math.round(1000000*1.0001**90))
})
test('拒绝不完整区间、无效涨跌和超出区间的计划',()=>{
 assert.equal(replay({points},100,6,3),undefined)
 assert.equal(replay({points:points.slice(10)},100,3,3),undefined)
 assert.equal(replay({points:points.map(([date])=>[date,1,null])},100,3,3),undefined)
})
test('扣除已关联应急目标后再分配，收入不超分',()=>{
 const a=distribute(500000,200000,10000,80000,30000,30000,40)
 assert.deepEqual(a,{reserve:30000,goals:50000,long:84000,buffer:126000,shortfall:0,available:290000})
 const b=distribute(100000,110000,0,20000,0,50000,90)
 assert.equal(b.shortfall,80000)
 assert.equal(b.reserve+b.goals+b.long+b.buffer,0)
})
test('额外收入只改变结余，缩减不影响已花和待付',()=>{
 const a=forecastPlan(500000,300000,100000,10000,30000,20,600000,10)
 assert.equal(a.projected,510000)
 assert.equal(a.daily,17000)
 assert.equal(a.change,0)
 assert.equal(forecastPlan(500,200,100,0,-10,10,200,2),undefined)
})
