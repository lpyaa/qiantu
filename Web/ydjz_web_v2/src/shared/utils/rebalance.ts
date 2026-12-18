import {cents,diagnose} from './coach.ts'
import type {Flow} from '../api/flow'
import type {BudgetPlan} from '../api/budget'

// 按剩余额度比例重新分配，累计取整保证总额精确到分。
export function rebalance(today:string,flows:Flow[],due:BudgetPlan[],limits:Record<string,number>,budget:number){
  const month=today.slice(0,7),day=+today.slice(8),days=new Date(+month.slice(0,4),+month.slice(5),0).getDate()
  const row=diagnose([{month,flows:flows.filter(f=>f.fdate.startsWith(month)&&f.fdate.slice(0,10)<=today)}]).rows[0]
  const spent=[...row.budgetSpending.values()].reduce((a,b)=>a+b,0)
  const pending=due.filter(p=>!p.completed&&!p.flowId&&p.dueDate.startsWith(month)).reduce((a,p)=>a+cents(p.amount),0)
  const remaining=budget-spent-pending
  const forecast=Math.round(spent*days/day)+pending
  const items=Object.entries(limits).map(([name,limit])=>{
    let used=0
    for(const [k,v] of row.budgetSpending)if(k===name||k.startsWith(name+'/'))used+=v
    return {name,limit,used,weight:Math.max(0,limit-used)}
  })
  const weights=items.reduce((s,i)=>s+i.weight,0)
  const pool=Math.min(weights,Math.max(0,remaining))
  let sum=0,allocated=0
  const categories=items.map(i=>{
    sum+=i.weight
    const next=weights?Math.round(pool*sum/weights):0
    const target=i.used+next-allocated
    allocated=next
    return {...i,target}
  })
  return {spent,pending,remaining,forecast,days:days-day+1,daily:Math.floor(Math.max(0,remaining)/(days-day+1)),categories,row}
}