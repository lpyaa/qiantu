import {test} from 'node:test'
import assert from 'node:assert/strict'
import {categoryPlan,cents, simulate} from '../src/shared/utils/coach.ts'
test('预留计划后只扣消费，日均向下取整',()=>{
  assert.deepEqual(simulate(200000,70000,10000,7,20000),
    {before:120000,after:100000,dailyBefore:17142,dailyAfter:14285})
})
test('缺口不显示成负的可花金额',()=>{
  assert.equal(simulate(100,90,0,1,11).after,-1)
  assert.equal(simulate(100,90,0,1,11).dailyAfter,0)
})
test('金额精度与无效输入',()=>{
  assert.equal(cents('0.29'),29)
  for(const value of ['-1','0.001','1e3','abc']) assert.equal(simulate(500,0,0,2,cents(value)),null)
  assert.equal(simulate(500,0,0,0,0),null)
})
import {diagnose,monthlyPlan} from '../src/shared/utils/coach.ts'
import {comparePurchases,purchaseDefaults} from '../src/shared/utils/purchases.ts'
test('跨月分析剔除转账与不统计项目，空月不拉低均值',()=>{
 const bill = (money,handle=1)=>({money,handle,tname:'餐饮'})
 const d = diagnose([{month:'12',flows:[]},{month:'01',flows:[bill('100'),bill('200',0)]},
 {month:'02',flows:[bill('125'),bill('100',2),{...bill('300'),exempt:true},{...bill('300'),excludeFromStatistics:true}]}])
 assert.deepEqual([d.months,d.income,d.expense,d.deficits,d.increase.delta],[2,10000,11250,1,2500])
 assert.equal(diagnose([{month:'01',flows:[]}]).income,null)
})
test('下月规划按生活预算和储蓄要求中的较紧约束安排弹性消费',()=>{
 const p=monthlyPlan(800000,300000,250000,450000,400000,31)
 assert.deepEqual([p.spending,p.flexible,p.weekly,p.lastDays,p.lastAmount],[400000,150000,33870,3,14520])
 assert.deepEqual([p.balance,p.buffer,p.reduction],[400000,100000,50000])
 const tight=monthlyPlan(800000,500000,250000,null,400000,30)
 assert.deepEqual([tight.spending,tight.balance,tight.flexible],[300000,500000,50000])
})
test('必要支出与储蓄、生活预算分别判断缺口，未设预算也能规划',()=>{
 const p=monthlyPlan(800000,600000,250000,null,200000,28)
 assert.deepEqual([p.savingsGap,p.maxSaving,p.budgetGap,p.weekly],[50000,550000,50000,0])
 for(const days of [28,29,30,31]){
   const plan=monthlyPlan(260000,50000,140000,240000,null,days)
   assert.equal(plan.weekly*plan.weeks+plan.lastAmount,70000)
   assert.equal(plan.reduction,30000)
 }
 assert.equal(monthlyPlan(0,80,60,null,null,30),null)
 assert.equal(monthlyPlan(100,80,60,null,-1,30),null)
})
const compare=(opts={},price=120000)=>comparePurchases(price,{...purchaseDefaults(),...opts},'2028-01-31','2028-02-09')
test('分期从今天开始，含手续费分到分，闰年短月后恢复首期日',()=>{
 const [full,monthly,save]=compare({months:'3',fee:'10.01',useDays:'100'}).map(o=>o.plan)
 assert.deepEqual(monthly.payments,[
   {date:'2028-01-31',amount:40334},{date:'2028-02-29',amount:40334},{date:'2028-03-31',amount:40333}
 ])
 assert.deepEqual([full.total,monthly.total,save.total],[120000,121001,120000])
 assert.deepEqual([full.dailyUse,monthly.dailyUse,save.dailyUse],[1200,1210,1200])
 assert.deepEqual([monthly.todayCost,monthly.monthCost,monthly.cycleCost],[40334,40334,40334])
 assert.equal(simulate(100000,0,10000,10,monthly.cycleCost).after,49666)
 for(let n=2;n<=120;n++){
   const p=compare({months:String(n)},1234567)[1].plan
   assert.equal(p.total,1234567)
   assert.equal(p.payments.length,n)
   assert.ok(p.payments.every(({amount})=>amount>0 && Math.abs(amount-1234567/n)<1))
 }
})
test('先攒再买在预计付款日才占预算，跨月且同预算周期时区分存款与付款',()=>{
 const p=compare({savingDays:'10'})[2].plan
 assert.deepEqual([p.payments[0].date,p.todayCost,p.monthCost,p.monthReserve,p.cycleCost],['2028-02-09',0,0,12000,120000])
 const position=spendingPosition(200000,50000,160000,50000,p.monthCost,p.monthReserve,p.cycleCost)
 assert.deepEqual([position.afterPurchase,position.afterSaving,position.afterBudget],[150000,138000,-10000])
 assert.equal(compare({savingDays:'11'})[2].plan.cycleCost,0)
 const same=comparePurchases(120000,{...purchaseDefaults(),savingDays:'10'},'2028-01-01','2028-01-06')[2].plan
 assert.deepEqual([same.monthCost,same.monthReserve,same.cycleCost],[120000,0,0])
})
test('试算拒绝无效期限及金额，按天分摊不改变实际付款',()=>{
 for(const months of ['','1','1.5','121','1e2','-3'])assert.equal(compare({months})[1].plan,null)
 for(const fee of ['-1','x','1.001'])assert.equal(compare({fee})[1].plan,null)
 for(const savingDays of ['','-5','1','2.1','3651'])assert.equal(compare({savingDays})[2].plan,null)
 assert.equal(compare({},5)[1].plan,null)
 assert.equal(compare({},0).length,0)
 const p=compare({useDays:'0'})[1].plan
 assert.equal(p.dailyUse,null)
 assert.deepEqual(p.payments,compare({useDays:'15'})[1].plan.payments)
})
test('连续有支出的分类按月均金额排序，不把偶发大额当成习惯',()=>{
 const months = [1,2,3].map(n=>({month:String(n),flows:[{handle:1,money:String(n*100),tname:'餐饮'}]}))
 months[1].flows.push({handle:1,money:'9000',tname:'电脑'})
 assert.deepEqual(diagnose(months).frequent,[{name:'餐饮',average:20000}])
})
test('结余变化拆为收支变化，分类差额拆为次数与单笔变化',()=>{
 const flows=(values)=>values.map(money=>({handle:1,tname:'咖啡',money}))
 const d=diagnose([{month:'09',flows:[...flows(['10','20']),{handle:0,money:'100'}]},
 {month:'10',flows:[...flows(['18','19','23']),{handle:0,money:'80'}]}])
 assert.deepEqual(d.comparison,{income:-2000,expense:3000,balance:-5000})
 assert.equal(d.stressIncome,8000)
 assert.deepEqual([d.increase.frequency,d.increase.price,d.increase.largest],[1500,1500,2300])
})
test('缺月不作归因，新出现或消失的分类不拆分次数贡献',()=>{
 const first={month:'01',flows:[{handle:1,tname:'书',money:'10'}]}
 assert.equal(diagnose([first,{month:'02',flows:[]}]).comparison,null)
 const d=diagnose([first,{month:'02',flows:[{handle:1,tname:'餐饮',money:'20'}]}])
 assert.equal(d.stressIncome,null)
 assert.deepEqual(d.changes.map(c=>c.frequency),[null,null])
})
import {suggestedStep} from '../src/shared/utils/coach.ts'
test('模型只可推荐当前可用步骤，不能自动提交或传入金额',()=>{
 const choices=['预览总预算','试算本期消费']
 assert.equal(suggestedStep('说明\n建议下一步：预览总预算。',choices),'预览总预算')
 assert.equal(suggestedStep('建议下一步：预览总预算\n先核对必要开支。',choices),'预览总预算')
 assert.equal(suggestedStep('选择按低收入重算可以调整预算。',['按低收入重算']),'按低收入重算')
 for (const text of ['建议下一步：确认保存','建议下一步：预览总预算 999','建议下一步：预览总预算\n建议下一步：试算本期消费']) assert.equal(suggestedStep(text,choices),undefined)
})

const types=[{id:1,tname:'餐饮',action:{handle:1},childrenTypes:[{id:2,tname:'外卖'}]},{id:3,tname:'交通',action:{handle:1}}]
const entries=diagnose([{month:'01',flows:[
 {handle:1,money:'10',tname:'餐饮/外卖'},{handle:1,money:'10',tname:'餐饮'},
 {handle:1,money:'10',tname:'交通'},{handle:1,money:'90',tname:'交通',excludeFromBudget:true},
 {handle:1,money:'110',tname:'交通',excludeFromStatistics:true},{handle:2,money:'100',tname:'交通'}
]},{month:'02',flows:[]}]).rows
test('分类按历史占比分配到分，父子合并并保留其余已有额度',()=>{
 const p=categoryPlan(entries,types,[{typeId:5,amount:'3'}],1300)
 assert.deepEqual(p.rows.map(r=>[r.id,r.average,r.suggested]),[[1,2000,667],[3,1000,333]])
 assert.equal(p.retained,300)
 assert.equal(categoryPlan(entries,types,[],5000).rows[0].suggested,2000)
})
test('保留已有子分类粒度，父子同时设预算或路径重名时跳过',()=>{
 const old=[{typeId:2,amount:5}]
 assert.deepEqual(categoryPlan(entries,types,old,2000).rows.map(r=>r.id),[2,3])
 assert.deepEqual(categoryPlan(entries,types,[...old,{typeId:1,amount:3}],2000).rows.map(r=>r.id),[3])
 assert.deepEqual(categoryPlan(entries,[...types,types[1]],[],2000).skipped,['交通'])
})

import {spendingPosition, forecastScenario} from '../src/shared/utils/coach.ts'
test('工资8000和生活预算4000独立衡量收支和超支',()=>{
  for(const [spent,left,net] of [[3000,1000,5000],[4500,-500,3500],[8500,-4500,-500]]){
    const p=spendingPosition(800000,spent*100,400000,spent*100)
    assert.deepEqual([p.budgetLeft,p.balance],[left*100,net*100])
  }
})
test('储蓄、预算外支出和待付均不扣减已设预算余额',()=>{
  const p=spendingPosition(800000,350000,400000,300000,150000,100000)
  assert.deepEqual(p,{budgetLeft:100000,afterBudget:-50000,balance:450000,afterPurchase:300000,afterSaving:200000})
  assert.equal(simulate(400000,300000,20000,10,150000).after,-70000)
})
test('未设预算可以分析结余和消费，不显示超支',()=>{
  const p=spendingPosition(800000,450000,null,450000,50000)
  assert.equal(p.afterPurchase,300000)
  assert.equal(p.afterBudget,null)
  assert.equal(compare({},50000)[0].plan.monthCost,50000)
})
test('额外收入只影响结余变化',()=>{
  assert.deepEqual(forecastScenario(200000,10000,30000),{expense:230000,balanceChange:-20000})
})

import {planHabits,planScenario} from '../src/shared/utils/coach.ts'
test('月度规划只提供分类汇总，区分整月、本月至今及缺失月份',()=>{
  const bill={money:'30',handle:1,tname:'外卖',note:'不得发送的备注',fdate:'2026-09-12'}
  const {rows}=diagnose([{month:'09',flows:[bill,bill]},{month:'10',flows:[]},{month:'11',flows:[{...bill,money:'200',excludeFromStatistics:true}]},{month:'12',flows:[bill]}])
  const h=planHabits(rows.slice(0,3),rows[3])
  assert.deepEqual(h.分类[0],{名称:'外卖',各月:[[60,2,30],null,null],本月至今:[30,1,30]})
  assert.doesNotMatch(JSON.stringify(h),/不得发送|2026-09-12/)
  assert.deepEqual(planHabits([]).分类,[])
})
test('低收入和突发支出单独测算，不改变主规划',()=>{
  const base=monthlyPlan(888800,300000,300000,null,400000,31)
  assert.equal(planScenario(11600,300000,300000,400000,0).afterSaving,-588400)
  assert.equal(planScenario(888800,300000,300000,400000,50000).flexible,50000)
  assert.equal(base.flexible,100000)
  assert.equal(planScenario(0,300000,300000,null,0).budgetLeft,null)
  assert.equal(planScenario(-1,0,0,null,0),null)
})
