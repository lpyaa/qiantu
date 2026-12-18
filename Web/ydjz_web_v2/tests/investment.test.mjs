import {test} from 'node:test'
import assert from 'node:assert/strict'
import {emergencyTarget,monthlyNeed,estimateCash,recurringPlan,assess,instalments,stressBalance} from '../src/shared/utils/investment.ts'
const profile={income:500000,living:200000,savings:70000,extra:30000,cash:150000,reserve:800000,required:600000,debt:'clear',horizon:'long',risk:'large'}
test('低收入情景不影响试算上限和基金筛选',()=>{
 assert.equal(stressBalance(profile,400000),100000)
 assert.equal(stressBalance(profile,11600),-288400)
 assert.equal(stressBalance(profile),null)
 assert.equal(stressBalance(profile,profile.income),null)
 assert.equal(assess(profile).limit,150000)
 assert.equal(assess({...profile,cash:400000}).limit,200000)
 assert.deepEqual(assess(profile).kinds,['index','bond','money'])
})
test('截图中的预计结余与压力情景分开计算',()=>{
 const p={...profile,income:88888800,living:100,savings:100,extra:0,reserve:0,required:6000000,cash:0}
 const result=assess(p)
 assert.deepEqual([result.monthly,stressBalance(p,11600),result.gap,result.limit],[88888600,11400,6000000,0])
})
test('有债务、用款不确定或无法承受风险时不展示产品',()=>{
 for(const key of [{debt:'priority'},{risk:'none'},{income:300000},{horizon:'soon'}]){
  assert.deepEqual(assess({...profile,...key}).kinds,[])
  assert.deepEqual(assess({...profile,cash:0,...key}).kinds,[])
 }
 assert.equal(assess({...profile,extra:NaN}),null)
 assert.equal(assess({...profile,required:0}).limit,150000)
 assert.equal(assess({...profile,risk:''}),null)
})
test('期限和波动承受能力同时限制筛选范围',()=>{
 assert.deepEqual(assess({...profile,horizon:'short'}).kinds,['money'])
 assert.deepEqual(assess({...profile,risk:'moderate'}).kinds,['bond','money'])
 assert.deepEqual(assess({...profile,risk:'small'}).kinds,['money'])
})
test('分批模拟以分计算，尾差在最后一次处理',()=>{
 assert.deepEqual(instalments(10000,3),{regular:3333,last:3334})
 assert.equal(instalments(2,3),null)
})

test('应急金只作提醒，只有随时用的选择触发截图中的零上限',()=>{
 const p={...profile,income:4564500,living:453300,savings:333300,extra:22200,reserve:1111100,required:2222200,cash:23400,risk:'moderate',horizon:'soon'}
 const now=assess(p)
 assert.deepEqual([now.monthly,now.gap,now.limit,now.reasons.length],[3755700,1111100,0,1])
 assert.match(now.reasons[0],/随时用/)
 const later=assess({...p,horizon:'short'})
 assert.equal(later.limit,23400)
 assert.deepEqual(later.kinds,['money'])
 assert.equal(assess({...p,required:0,reserve:0,horizon:'short'}).limit,23400)
})

test('闲钱只扣本期剩余开销，待付超过剩余时按待付预留',()=>{
 assert.deepEqual(estimateCash(800000,230000,100000,10000,50000,20000,30000),{remaining:130000,cash:570000})
 assert.deepEqual(estimateCash(800000,230000,240000,10000,0,0,0),{remaining:10000,cash:790000})
 assert.equal(estimateCash(5000,23000,0,0,0,0,0).cash,0)
 assert.equal(estimateCash(NaN,23000,0,0,0,0,0),null)
})

test('应急金随支出调整，已存部分不计入每月缺口',()=>{
 assert.equal(emergencyTarget(200000,3),600000)
 assert.equal(emergencyTarget(200000,6),1200000)
 assert.equal(emergencyTarget(NaN,6),0)
 assert.equal(monthlyNeed(600000,120000,'2026-03-02',Date.parse('2026-01-01')),240000)
 assert.equal(monthlyNeed(600000,620000,'2026-03-02'),0)
})

test('当前没有闲钱时仍按预测结余筛选，单月额度不等于累计本金',()=>{
 const r=assess({...profile,income:860000,cash:0,horizon:'short',risk:'moderate'})
 assert.deepEqual([r.limit,r.monthly,r.forecastOnly,r.kinds],[0,560000,true,['money']])
 assert.deepEqual(recurringPlan(r.monthly,112000,3),{payment:112000,months:3,total:336000,remaining:448000})
 for(const payment of [0,NaN,-1,560001,0.3])assert.equal(recurringPlan(r.monthly,payment,3),null)
 assert.equal(recurringPlan(560000,112000,0),null)
})
