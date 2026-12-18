import {budgetApi,type BudgetSummary} from '../api/budget'
import {todayBudgetLeft} from '../utils/audit'
import {cents} from '../utils/coach'
export async function getTodayAllowance(b:BudgetSummary){
  try{
    if(!Number.isInteger(b.remainingDays)||b.remainingDays<1||b.projectedRemaining==null)return null
    // 与服务端预算周期使用同一天，避免客户端跨时区时取错流水。
    const day=new Date(Date.parse(b.cycleEnd)-(b.remainingDays-1)*86400000).toISOString().slice(0,10)
    const {data}=await budgetApi.getTrend({start:day,end:day})
    const point=data.data?.find(row=>row.date===day)
    if(data.code!==0||point?.spent==null)return null
    const n=todayBudgetLeft(cents(b.projectedRemaining),cents(point.spent),b.remainingDays)
    return n==null?null:{n,day}
  }catch{return null}
}
