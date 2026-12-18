// 所有金额均以分计算。假设每月同日存一次，短月按月末。
export function contributionDate(today:string,months:number){
  const [year,month,day]=today.split('-').map(Number)
  const last=new Date(Date.UTC(year,month+months,0))
  if(!Number.isFinite(last.getTime())||last.getUTCFullYear()>9999)return null
  last.setUTCDate(Math.min(day,last.getUTCDate()))
  return last.toISOString().slice(0,10)
}
export function goalImpact(today:string,deadline:string,target:number,current:number,pace:number,cost:number,draw:number,reduced=0){
  if(![target,current,pace,cost,draw,reduced].every(Number.isSafeInteger)||target<=0||current<0||current>target||
    pace<0||cost<0||draw<0||draw>current||draw>cost||reduced<0||reduced>pace||draw+reduced>cost)return null
  const [y,m]=today.split('-').map(Number),[dy,dm]=deadline.split('-').map(Number)
  let slots=Math.max(0,(dy-y)*12+dm-m)
  if(slots&&(contributionDate(today,slots)??"")>deadline)slots--
  const gap=target-current
  const duration=(n:number)=>!n?0:pace?Math.ceil(n/pace):null
  const skipped=gap+draw>0?reduced:0
  const before=duration(gap),after=duration(gap+draw+skipped)
  const date=after==null?null:contributionDate(today,after)
  const delay=after==null||before==null?null:after-before
  return {draw,skipped,other:cost-draw-skipped,left:current-draw,slots,before,after,delay,
    original:before==null?null:contributionDate(today,before),date,
    shortfall:Math.max(0,gap+draw+(slots?skipped:0)-pace*slots),required:slots?Math.ceil((gap+draw+skipped)/slots):null}
}