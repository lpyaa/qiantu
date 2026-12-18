import {test} from 'node:test'
import assert from 'node:assert/strict'
import {goalImpact,contributionDate} from '../src/shared/utils/goalImpact.ts'
const calc=(draw,reduce=0,rate=100000)=>goalImpact('2026-12-17','2027-07-17',1000000,300000,rate,300000,draw,reduce)
test('动用3000每月存1000，比不买推迟3个月，补差按分向上取整',()=>{
 const a=calc(300000)
 assert.deepEqual([a.original,a.date,a.delay,a.shortfall,a.required],['2027-07-17','2027-10-17',3,300000,142858])
 assert.equal(calc(0).delay,0)
 assert.equal(calc(150000).delay,2)
})
test('下次少存仅影响一次，不减少当前存款',()=>{
 const a=calc(0,50000)
 assert.equal(a.delay,1);assert.equal(a.left,300000);assert.equal(a.shortfall,50000)
 assert.equal(calc(0,100001),null)
 assert.equal(calc(300001),null)
 assert.equal(calc(0,0,0).delay,null)
})
test('短月、闰月及截止日早于存入日',()=>{
 assert.equal(contributionDate('2024-01-31',1),'2024-02-29')
 assert.equal(contributionDate('2026-01-31',1),'2026-02-28')
 assert.equal(goalImpact('2026-01-31','2026-02-27',5000,0,5000,200,0).slots,0)
})