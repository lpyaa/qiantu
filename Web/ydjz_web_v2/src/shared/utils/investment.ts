export type Profile = {
  income:number; living:number; savings:number; extra:number; cash:number
  reserve:number; required:number; debt:string; horizon:string; risk:string
}

// 历史情景只供用户对照，不参与评估与基金筛选。
export function stressBalance(p:Profile, lowIncome?:number|null) {
  if (lowIncome==null || !Number.isSafeInteger(lowIncome) || lowIncome<0 || lowIncome>=p.income) return null
  return lowIncome-p.living-p.savings-p.extra
}

export function assess(p:Profile) {
  if (![p.income,p.living,p.savings,p.extra,p.cash,p.reserve,p.required].every(n=>Number.isSafeInteger(n)&&n>=0)
    || !p.living || !['clear','priority'].includes(p.debt)
    || !['soon','short','medium','long'].includes(p.horizon)
    || !['none','small','moderate','large'].includes(p.risk)) return null
  const spending=p.living+p.savings+p.extra
  const monthly=p.income-spending
  const gap=Math.max(0,p.required-p.reserve)
  const reasons:string[]=[]
  if (monthly<=0) reasons.push('月收支没有正结余，先核对支出和储蓄计划。')
  if (p.debt==='priority') reasons.push('有逾期或高息债务，优先处理还款。')
  if (p.horizon==='soon') reasons.push('你选择了“随时用或不确定”，因此本次不把这笔钱计入可投资金额。')
  if (p.risk==='none') reasons.push('你不接受本金损失，基金无法保证本金安全。')
  const limit=reasons.length?0:Math.min(monthly,p.cash)
  const kinds:string[]=[]
  if (!reasons.length) {
    if (p.horizon==='long' && p.risk==='large') kinds.push('index')
    if (p.horizon!=='short' && p.risk!=='small') kinds.push('bond')
    kinds.push('money')
  }
  return {monthly,gap,reasons,limit,kinds,forecastOnly:!reasons.length&&!p.cash}
}

// 仅作等额定投情景，不能把未到账的结余加到当期可用余额。
export function recurringPlan(monthly:number,payment:number,months:number){
  if(!Number.isSafeInteger(monthly)||!Number.isSafeInteger(payment)||payment<=0||
    payment>monthly||![3,6,12].includes(months)||!Number.isSafeInteger(payment*months))return null
  return {payment,months,total:payment*months,remaining:monthly-payment}
}

export function instalments(total:number,count:number) {
  if (!Number.isSafeInteger(total)||total<=0||![1,3,6].includes(count)||total<count) return null
  const regular=Math.floor(total/count)
  return {regular,last:total-regular*(count-1)}
}

// 金额均为分。已发生支出已体现在余额里，待付视为本期支出的一部分。
export function estimateCash(balance:number, living:number, spent:number, planned:number,
  savings:number, extra:number, reserve:number) {
  if (![balance,living,spent,planned,savings,extra,reserve].every(n=>Number.isSafeInteger(n)&&n>=0)
      || living===0) return null
  const remaining=Math.max(living-spent,planned)
  return {remaining,cash:Math.max(0,balance-remaining-savings-extra-reserve)}
}

export type SavingsGoal={id:string;name:string;target:number;current:number;deadline:string;kind?:string}
export function isEmergencyGoal(g:SavingsGoal){
  return g.kind==='emergency'||/^(应急金|应急金补足|应急储备金|紧急备用金)$/.test(g.name.trim())
}
export function monthlyNeed(target:number,current:number,deadline:string,now=Date.now()){
  const months=Math.max(1,Math.ceil((Date.parse(deadline)-now)/2592000000))
  return Math.ceil(Math.max(0,target-current)/months)
}
export function emergencyTarget(living:number,months:number){
  const amount=living*months
  return [3,6].includes(months)&&Number.isSafeInteger(amount)&&amount>0?amount:0
}
