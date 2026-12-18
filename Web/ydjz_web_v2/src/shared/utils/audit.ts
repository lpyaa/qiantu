import type {Flow} from '../api/flow'
import type {BudgetPlan,BudgetSummary} from '../api/budget'
import type {SavingsGoal} from './investment'
import type {MonthlyRecord} from '../stores/planning'
import {cents,diagnose} from './coach.ts'
import {monthKey} from './calendarMonth.ts'

export const cash=(n:number)=>'¥'+(n/100).toFixed(2)
export const dateKey=(d:Date)=>monthKey(d)+'-'+String(d.getDate()).padStart(2,'0')
// 以分计算。预留待付后的余额已经扣过今日支出，分摊前先加回。
export function todayBudgetLeft(projected:number,spent:number,days:number){
  if(![projected,spent,days].every(Number.isSafeInteger)||days<1||spent<0)return null
  return Math.floor(Math.max(0,projected+spent)/days)-spent
}
export const shift=(m:string,n:number)=>monthKey(new Date(+m.slice(0,4),+m.slice(5)-1+n,1))
const day=(s:string)=>Date.parse(s.slice(0,10))/86400000
const usable=(f:Flow)=>!f.exempt&&!f.excludeFromStatistics&&[0,1].includes(f.handle)&&cents(f.money)>0
export type Finding={key:string;title:string;detail:string;items:Flow[];plan?:BudgetPlan;duplicate?:boolean;missing?:boolean;goal?:boolean}
export function inspect(today:string,flows:Flow[],budget:BudgetSummary|undefined,payables:BudgetPlan[],plan?:MonthlyRecord,goals:SavingsGoal[]=[]){
  const m=today.slice(0,7),last=shift(m,-1),prior=shift(m,-2),end=day(shift(m,1)+'-01')-1
  const all=flows.filter(f=>usable(f)&&f.fdate.slice(0,10)<=today)
  const current=all.filter(f=>f.fdate.startsWith(m))
  const issues:Finding[]=[]
  function add(key:string,title:string,detail:string,items:Flow[]=[],extra:Partial<Finding>={}){
    issues.push({key:m+':'+key,title,detail,items,...extra})
  }
  if(budget){
    const duration=day(budget.cycleEnd)-day(budget.cycleStart)+1
    const elapsed=day(today)-day(budget.cycleStart)+1
    function limit(id:string,name:string,spent:number,total:number){
      if(!spent||spent<total*.8||elapsed<1)return
      const over=Math.round(spent*duration/elapsed)-total
      add('cap'+budget!.cycleStart+id,name+'预算提醒','本期第 '+elapsed+' 天，已用 '+cash(spent)+' / '+cash(total)+
        (spent>total?'，已超 '+cash(spent-total):elapsed>=5&&over>0?'，按当前日均预计期末超出 '+cash(over):'，剩余 '+cash(total-spent))+'。')
    }
    if(budget.configured)limit('total','生活',cents(budget.spent),cents(budget.budget))
    for(const c of budget.categories||[])limit(String(c.typeId),c.typeName||'分类',cents(c.spent),cents(c.amount))
    if(budget.configured&&cents(budget.remaining)>=0&&cents(budget.projectedRemaining)<0)
      add('reserved','待付可能超出预算','计入待付 '+cash(cents(budget.planned))+' 后，预计缺口 '+cash(-cents(budget.projectedRemaining))+'。')
  }
  if(plan&&plan.month===m&&plan.saving>plan.confirmed&&end-day(today)<7)
    add('saving','请核对储蓄进度','本月还剩 '+(end-day(today)+1)+' 天，已确认 '+cash(plan.confirmed)+'，距目标还差 '+cash(plan.saving-plan.confirmed)+'。')
  for(const goal of goals){
    const remaining=cents(goal.target)-cents(goal.current)
    if(!goal.deadline)continue
    const days=day(goal.deadline)-day(today)
    if(remaining>0&&days<=7)add('goal'+goal.id,days<0?'储蓄目标已到期':'储蓄目标即将到期',
      goal.name+' · 截止 '+goal.deadline+'，累计已存 '+cash(cents(goal.current))+'，距离目标还差 '+cash(remaining)+'。',[],{goal:true})
  }
  const seen=new Map<string,Flow>()
  const clock=(f:Flow)=>{
    const t=f.occurredAt||''
    return Date.parse(/^\d{2}:/.test(t)?f.fdate.slice(0,10)+'T'+t:t.replace(' ','T'))
  }
  for(const f of [...current].sort((a,b)=>(clock(a)||0)-(clock(b)||0))){
    const k=[f.fdate.slice(0,10),f.handle,f.tname,cents(f.money)].join('|')
    const a=seen.get(k)
    if(a&&a.id!==f.id){
      const delta=Math.abs(clock(a)-clock(f))/60000
      const cross=(a.from||'')!==(f.from||'')
      const sameParty=!!a.counterparty&&a.counterparty===f.counterparty
      if((delta<=5&&(a.aname===f.aname||cross||sameParty))||(!Number.isFinite(delta)&&(sameParty||cross))){
        add('dup'+[a.id,f.id].sort().join('-'),cross?'不同来源疑似重复':'疑似重复记账',
          f.tname+' 同日两笔 '+cash(cents(f.money))+(Number.isFinite(delta)?'，相隔约 '+Math.round(delta)+' 分钟。':'，缺少准确交易时间。'),[a,f],{duplicate:true})
      }
    }
    seen.set(k,f)
  }
  const salary=(f:Flow)=>f.handle===0&&/工资|薪资|薪酬|发薪|月薪/.test([f.tname,f.note,f.counterparty].join(' '))
  const recurring=(f:Flow)=>salary(f)?'工资':f.handle===1?[f.tname,cents(f.money),f.counterparty||''].join('|'):''
  const groups=new Map<string,Flow[]>()
  for(const f of all){
    const k=recurring(f)
    if(!k)continue
    if(!groups.has(k))groups.set(k,[])
    groups.get(k)!.push(f)
  }
  for(const [k,list] of groups){
    const a=list.filter(f=>f.fdate.startsWith(prior)),b=list.filter(f=>f.fdate.startsWith(last))
    if(a.length!==1||b.length!==1||list.some(f=>f.fdate.startsWith(m)))continue
    const d=+b[0].fdate.slice(8,10)
    if(Math.abs(d-Number(a[0].fdate.slice(8,10)))>3)continue
    const left=Math.min(end,day(m+'-01')+d-1)-day(today)
    if(left>3||k==='工资'&&left>=0)continue
    add('fixed'+b[0].id,k==='工资'?'工资可能漏记':left>=0?'可能即将扣款':'固定支出可能漏记',
      '前两月约 '+d+' 日均有'+(k==='工资'?'工资记录':b[0].tname+' '+cash(cents(b[0].money)))+'，本月暂未匹配。请先核对实际收付。',[a[0],b[0]],{missing:true})
  }
  const bases=new Map<string,number[]>(),parties=new Map<string,string[]>(),freq=new Map<string,number[]>()
  for(const f of all){
    if(f.handle!==1)continue
    const age=day(today)-day(f.fdate)
    if(age<35){
      const pair=freq.get(f.tname)||[0,0];pair[age<7?0:1]++;freq.set(f.tname,pair)
    }
    if(f.fdate.slice(0,7)>=m)continue
    if(!bases.has(f.tname))bases.set(f.tname,[])
    bases.get(f.tname)!.push(cents(f.money))
    if(f.counterparty){
      if(!parties.has(f.counterparty))parties.set(f.counterparty,[])
      parties.get(f.counterparty)!.push(f.tname)
    }
  }
  for(const [name,[recent,old]] of freq)if(old>=4&&recent>=4&&recent>=old/2)
    add('freq'+name,name+'消费频率上升','近 7 天 '+recent+' 笔，此前四周平均每周 '+old/4+' 笔。')
  for(const values of bases.values())values.sort((a,b)=>a-b)
  for(const f of current.filter(f=>f.handle===1)){
    const base=bases.get(f.tname)||[],median=base[Math.floor(base.length/2)]
    if(base.length>=5&&cents(f.money)>=Math.max(10000,median*3))
      add('big'+f.id,'单笔金额偏高',f.tname+' '+cash(cents(f.money))+'，前两月同类单笔中位数 '+cash(median)+'。',[f])
    const history=parties.get(f.counterparty||'')||[]
    if(history.length>=3&&history.every(t=>t===history[0])&&history[0]!==f.tname)
      add('type'+f.id,'分类可能有误','同一交易对象前两月 '+history.length+' 笔均为'+history[0]+'，本次为'+f.tname+'。',[f])
  }
  const linked=new Set(payables.map(p=>p.flowId))
  for(const p of payables.filter(p=>!p.completed&&!p.flowId)){
    const items=all.filter(f=>f.handle===1&&!linked.has(f.id)&&cents(f.money)===cents(p.amount)&&Math.abs(day(f.fdate)-day(p.dueDate))<=3)
    if(items.length)add('pay'+p.id,'待付可能已记账','到期日前后 3 天内有同额支出 '+cash(cents(p.amount))+'，请核对再关联。',items,{plan:p})
  }
  return issues
}

export function reviewMonth(month:string,flows:Flow[],plan?:MonthlyRecord,limit?:number){
  const result=diagnose([shift(month,-1),month].map(m=>({month:m,flows:flows.filter(f=>f.fdate.startsWith(m))})))
  const [before,now]=result.rows
  const spent=[...now.budgetSpending.values()].reduce((n,v)=>n+v,0)
  const categories=Object.entries(plan?.categories||{}).map(([name,target])=>{
    let actual=0
    for(const [key,n] of now.budgetSpending)if(key===name||key.startsWith(name+'/'))actual+=n
    return {name,target,actual}
  })
  const top=[...now.categories].sort((a,b)=>b[1]-a[1]).slice(0,6)
  return {now,before,spent,limit:plan?.budget??limit,plan,categories,top,changes:result.changes.slice(0,5)}
}
