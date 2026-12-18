import type {Fund} from './funds'

export function replay(fund:Fund,total:number,count:number,months:number){
  if(!Number.isSafeInteger(total)||total<count||![1,3,6,12].includes(count)||months<count)return
  const points=fund.points
  const end=points[points.length-1]?.[0]
  if(!end||!Number.isFinite(Date.parse(end)))return
  const anchor=new Date(end)
  function offset(n:number){
    const y=anchor.getUTCFullYear(),m=anchor.getUTCMonth()-n
    const d=Math.min(anchor.getUTCDate(),new Date(Date.UTC(y,m+1,0)).getUTCDate())
    return new Date(Date.UTC(y,m,d)).toISOString().slice(0,10)
  }
  const start=offset(months)
  if(!points.length||points[0][0]>start)return
  const rows=points.filter(p=>p[0]>=start)
  let paid=0,value=0,next=0,prev=''
  const series=[]
  for(const [date,nav,change] of rows){
    const days=(Date.parse(date)-Date.parse(prev||start))/86400000
    if(!Number.isFinite(days)||days<0||(prev&&days===0)||days>(fund.money?10:14)||!Number.isFinite(nav)||(!fund.money&&nav<=0))return
    if(prev){
      if(!fund.money&&(change==null||!Number.isFinite(change)||change<=-100))return
      // 部分货基将休息日收益合并披露。每条记录仅计一次，不把它乘以间隔天数。
      value*=1+(fund.money?nav/10000:change/100)
    }
    let deposit=0
    if(next<count&&date>=offset(months-next)&&(!fund.money||![0,6].includes(new Date(date).getUTCDay()))){
      deposit=next===count-1?total-paid:Math.floor(total/count)
      paid+=deposit
      value+=deposit
      next++
    }
    if(!Number.isSafeInteger(Math.round(value))||value<0)return
    series.push({date,deposit,nav,paid,value:Math.round(value),profit:Math.round(value)-paid})
    prev=date
  }
  if(next!==count||series.length<2)return
  return {start:series[0].date,series,trades:series.filter(r=>r.deposit),last:series[series.length-1]}
}

export function forecastPlan(base:number,spent:number,pending:number,income:number,extra:number,cut:number,budget:number,days:number){
  if(![base,spent,pending,income,extra,cut,budget,days].every(n=>Number.isSafeInteger(n)&&n>=0)||cut>100)return
  const flexible=Math.max(0,base-spent-pending)
  const saved=Math.round(flexible*cut/100)
  const projected=spent+pending+flexible-saved+extra
  const room=budget-spent-pending-extra
  return {projected,saved,flexible,change:income+base-projected,room,left:budget-projected,
    daily:days?Math.max(0,Math.floor(room/days)):0}
}

export function distribute(income:number,living:number,extra:number,savings:number,embedded:number,need:number,share:number){
  if(![income,living,extra,savings,embedded,need,share].every(n=>Number.isSafeInteger(n)&&n>=0)||share>100)return
  const fixed=living+extra,available=Math.max(0,income-fixed)
  const other=Math.max(0,savings-embedded)
  const reserve=Math.min(available,need)
  const goals=Math.min(available-reserve,other)
  const rest=available-goals-reserve
  const long=Math.floor(rest*share/100)
  return {reserve,goals,long,buffer:rest-long,shortfall:Math.max(0,fixed+need+other-income),available}
}
