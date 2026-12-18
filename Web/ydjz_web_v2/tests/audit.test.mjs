import {test} from 'node:test'
import assert from 'node:assert/strict'
import {todayBudgetLeft,inspect,reviewMonth,shift} from '../src/shared/utils/audit.ts'
const bill=(id,fdate,money,other={})=>({id,fdate,money:String(money),tname:'餐饮',handle:1,aname:'钱包',...other})
const check=(flows,day='2026-12-26',b,p=[],plan)=>inspect(day,flows,b,p,plan)
test('跨年和各月天数',()=>{
 assert.equal(shift('2026-01',-1),'2025-12')
 assert.equal(shift('2026-12',1),'2027-01')
})
test('工资连续两月同日才提示，补记后消失',()=>{
 const salary={tname:'工资',handle:0}
 const flows=[bill(1,'2026-11-10',8000,salary),bill(2,'2026-10-10',8000,salary),bill(3,'2026-12-05',116,{handle:0,tname:'利息'})]
 assert.equal(check(flows)[0].title,'工资可能漏记')
 assert.equal(check(flows,'2026-12-08').length,0)
 assert.equal(check([...flows,bill(4,'2026-12-12',8000,salary)]).length,0)
})
test('固定支出前3天和过期提示不同，不确认扣款',()=>{
 const flows=[bill(1,'2026-11-20',28),bill(2,'2026-10-20',28)]
 assert.match(check(flows,'2026-12-17')[0].title,/即将/)
 assert.match(check(flows)[0].title,/漏记/)
 assert.equal(check([...flows,bill(3,'2026-12-20',28)]).length,0)
})
test('跨来源重复与普通同额消费区分',()=>{
 const one=bill(1,'2026-12-17',35,{occurredAt:'2026-12-17 12:00:00'})
 const two={...one,id:2,from:'导入',occurredAt:'2026-12-17 12:02:00'}
 assert.match(check([one,two])[0].title,/来源/)
 assert.equal(check([one,{...two,occurredAt:'2026-12-17 13:02:00'}]).length,0)
 assert.equal(check([one,{...two,excludeFromStatistics:true}]).length,0)
})
test('分类及大额异常依据历史中位数和交易对象',()=>{
 const past=Array.from({length:5},(_,i)=>bill(i,'2026-11-01',25,{counterparty:'甲'}))
 const items=check([...past,bill(7,'2026-12-15',150),bill(8,'2026-12-16',20,{tname:'其他',counterparty:'甲'})])
 assert.deepEqual(items.map(i=>i.title),['单笔金额偏高','分类可能有误'])
})
test('待付不匹配已关联流水或转账',()=>{
 const p={id:1,amount:123,dueDate:'2026-12-22'}
 const f=bill(1,'2026-12-20',123)
 assert.equal(check([f],undefined,undefined,[p])[0].plan,p)
 assert.equal(check([f],undefined,undefined,[p,{...p,id:2,flowId:1,completed:true}]).length,0)
 assert.equal(check([{...f,handle:2}],undefined,undefined,[p]).length,0)
})
test('预算跨自然月，储蓄仅取已确认额',()=>{
 const b={cycleStart:'2026-12-15',cycleEnd:'2027-01-14',budget:'4000',spent:'3400',configured:true}
 const items=check([],undefined,b,[],{month:'2026-12',saving:300000,confirmed:250000})
 assert.match(items[0].detail,/第 12 天/)
 assert.match(items[1].detail,/500.00/)
})
test('复盘保留独立预算，排除转账，分类按完整路径汇总',()=>{
 const r=reviewMonth('2026-12',[bill(1,'2026-12-01',8000,{handle:0}),bill(2,'2026-12-02',150,{tname:'餐饮/早餐'}),bill(3,'2026-12-03',500,{excludeFromBudget:true}),bill(4,'2026-12-04',100,{handle:2})],{budget:400000,confirmed:0,categories:{餐饮:20000}})
 assert.deepEqual([r.now.income,r.now.expense,r.spent,r.limit,r.plan.confirmed,r.categories[0].actual],[800000,65000,15000,400000,0,15000])
})
test('无月计划时，长期目标按实际已存差额提醒，完成后消失',()=>{
 const goal={id:'one',deadline:'2026-12-31',target:10000,current:9300,name:'旅行'}
 const reminders=()=>inspect('2026-12-26',[],undefined,[],undefined,[goal])
 assert.match(reminders()[0].detail,/700.00/)
 goal.current=10000
 assert.equal(reminders().length,0)
})

test('今日额度预留待付，连续消费按实际金额递减，最后一天不重复扣款',()=>{
 assert.equal(todayBudgetLeft(16500,3500,4),1500)
 assert.equal(todayBudgetLeft(14000,6000,4),-1000)
 assert.equal(todayBudgetLeft(14000,6000,1),14000)
 assert.equal(todayBudgetLeft(10000,0,3),3333)
 assert.equal(todayBudgetLeft(-6000,1000,2),-1000)
 assert.equal(todayBudgetLeft(10000,0,0),null)
})
