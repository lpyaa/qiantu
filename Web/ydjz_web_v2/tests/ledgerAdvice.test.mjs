import test from 'node:test'
import assert from 'node:assert/strict'
import { ledgerQuestion, ledgerAnswer, reviewPrompt, savingsPrompt, goalPrompt } from '../src/shared/services/chat/ledgerAdvice.ts'

const flow = (fdate,tname,money,extra={}) => ({fdate,tname,money:String(money),handle:1,...extra})
const read = data => async month => data.filter(row => row.fdate.startsWith(month))
const now = new Date(2027,0,17)

test('欢迎页两种语言、两种储蓄入口和下月预算均进入账本分析',()=>{
  for (const text of reviewPrompt) assert.equal(ledgerQuestion(text).kind,'review')
  for (const text of savingsPrompt) assert.equal(ledgerQuestion(text).kind,'savings')
  for (const text of goalPrompt('安排下月预算并存5000元')) {
    assert.deepEqual(ledgerQuestion(text),{kind:'savings',goal:'安排下月预算并存5000元'})
  }
  assert.equal(ledgerQuestion('安排下月预算').kind,'budget')
  for (const text of ['把储蓄计划改成每月500','记一笔餐饮20元','复盘本月支出并比较去年']) assert.equal(ledgerQuestion(text),undefined)
})

test('跨年同期仅截至同日，排名以全部消费为分母，保留不计预算的消费',async()=>{
  const result = await ledgerAnswer(ledgerQuestion(reviewPrompt[0]),read([
    flow('2026-12-17','餐饮',20),flow('2026-12-18','餐饮',1000),
    flow('2027-01-01','餐饮',40),flow('2027-01-17','出行',30,{excludeFromBudget:true}),
    flow('2027-01-09','购物',20),flow('2027-01-04','其他',10),
    flow('2027-01-18','未来',100),flow('2027-01-01','转账',100,{handle:2}),
    flow('2027-01-01','不统计',100,{excludeFromStatistics:true})
  ]),now)
  assert.match(result,/本月支出 ¥100\.00/)
  assert.match(result,/餐饮.*40\.0%.*增加 ¥20\.00（100\.0%）/)
  assert.match(result,/出行.*30\.0%.*上月同期无记录/)
  assert.match(result,/购物/)
  assert.doesNotMatch(result,/其他|未来|转账|不统计|NaN|Infinity/)
})

test('月末按上月最后一天截止，零基数不生成虚假比例',async()=>{
  const result = await ledgerAnswer({kind:'review'},read([flow('2024-02-29','餐饮',0),flow('2024-03-31','餐饮',10)]),new Date(2024,2,31))
  assert.match(result,/2024-02-29/)
  assert.doesNotMatch(result,/NaN|Infinity/)
  assert.match(await ledgerAnswer({kind:'review'},read([]),now),/暂无正支出/)
})

test('储蓄按有记录的完整月算，周计划向下取整，不计本月和转账',async()=>{
  const result = await ledgerAnswer(ledgerQuestion(goalPrompt('新电脑')[0]),read([
    flow('2026-10-01','工资',3000,{handle:0}),flow('2026-10-02','消费',2000),
    flow('2026-12-01','工资',4000,{handle:0}),flow('2026-12-02','消费',1000),
    flow('2026-12-03','转账',5000,{handle:2}),flow('2027-01-01','消费',8000)
  ]),now)
  assert.match(result,/新电脑/)
  assert.match(result,/月均结余 \*\*¥2000\.00/)
  assert.match(result,/每月试存 ¥1600\.00，折合每周 ¥369\.23/)
  assert.doesNotMatch(result,/2026-11|2027-01/)
})

test('空账本、单侧流水、负结余和读取失败不会生成正储蓄建议',async()=>{
  const ask = data => ledgerAnswer({kind:'savings'},read(data),now)
  const pay = flow('2026-12-01','收入',100,{handle:0}), bill = flow('2026-12-02','支出',200)
  assert.match(await ask([]),/没有可统计/)
  assert.match(await ask([pay]),/缺少有效的支出/)
  assert.match(await ask([bill]),/缺少有效的收入/)
  assert.match(await ask([pay,bill]),/还差 ¥100\.00/)
  await assert.rejects(ledgerAnswer({kind:'savings'},async key => {
    if(key==='2026-11') throw Error('读取失败')
    return []
  },now),/读取失败/)
})

test('预算保留本月回退逻辑且不计算未来流水',async()=>{
  const result = await ledgerAnswer({kind:'budget'},read([flow('2027-01-15','餐饮',100),flow('2027-01-18','餐饮',200)]),now)
  assert.match(result,/2027-02 建议总预算 ¥90\.00/)
})

test('预算问答分列本月实际结余、本期预算剩余及预留待付后额度',async()=>{
  const data=read([flow('2027-01-02','工资',8000,{handle:0}),flow('2027-01-03','餐饮',4500)])
  const b={configured:true,cycleStart:'2027-01-01',cycleEnd:'2027-01-31',budget:4000,spent:4500,planned:300,dailyAvailable:0}
  for(const text of ['预算还剩多少','本月预算和结余各是多少？','这个月每天还能花多少钱','我超预算了吗']){
    const reply=await ledgerAnswer(ledgerQuestion(text),data,now,async()=>b)
    assert.match(reply,/实际结余 ¥3500.00/)
    assert.match(reply,/已超预算 ¥500.00/)
    assert.match(reply,/预算余量为 -¥800.00/)
  }
  const reply=await ledgerAnswer(ledgerQuestion('预算剩余多少'),data,now,async()=>({...b,configured:false}))
  assert.match(reply,/未设置生活预算/)
  assert.doesNotMatch(reply,/已超预算/)
  assert.equal(ledgerQuestion('请设置预算为4000元'),undefined)
})
