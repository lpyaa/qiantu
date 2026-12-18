import {archiveReceipt,settings,syncHistory,resetHistory,historyError,retrySnapshots} from './accountHistory'
export {settings} from './accountHistory'
import {automaticReview} from '../services/monthReview'
import {computed,ref,shallowRef} from 'vue'
import {typeApi} from '../api/type'
import {flowApi,type Flow,type FlowParams} from '../api/flow'
import {budgetApi,type BudgetSummary,type BudgetPlan} from '../api/budget'
import {goals,months,refreshPlanning,syncError} from './planning'
import {cash,dateKey,inspect,shift} from '../utils/audit'
import {getTodayAllowance} from '../services/todayAllowance'
import {cents} from '../utils/coach'

const owner=()=>localStorage.getItem('easyaccounts.userId')||'legacy'
let user=owner(),seq=0,receipt=0
export const checked=ref(''),error=ref(''),busy=ref(false),banner=ref(false),feedback=ref<string[]>([])
export const today=ref(dateKey(new Date()))
export const ledger=shallowRef<Flow[]>([]),budget=shallowRef<BudgetSummary>(),due=shallowRef<BudgetPlan[]>([])
export const month=computed(()=>today.value.slice(0,7))
export const findings=computed(()=>inspect(today.value,ledger.value,budget.value,due.value,months.value.find(p=>p.month===month.value),goals.value))
export const active=computed(()=>findings.value.filter(f=>!settings.value.hidden.includes(f.key)))
export const unread=computed(()=>active.value.filter(f=>!settings.value.seen.includes(f.key)))
export const financialUnread=computed(()=>settings.value.hours?unread.value.length:0)
export function changeHours(hours:number){
  if(!hours)banner.value=false
  void syncHistory({hours})
}
export function dismiss(id:string){
  void syncHistory({hide:[id]})
}
export function clearPulse(){
  seq++;receipt++;user=owner();resetHistory()
  ledger.value=[];due.value=[];budget.value=undefined;checked.value=error.value=''
  banner.value=busy.value=false;feedback.value=[]
}
export async function scan(proactive=false){
  if(!localStorage.getItem('token')){clearPulse();return}
  if(owner()!==user)clearPulse()
  const id=++seq
  const date=dateKey(new Date()),m=date.slice(0,7)
  busy.value=true;error.value=''
  try{
    const [lists,b,p]=await Promise.all([
      Promise.all([0,-1,-2].map(async n=>{
        const {data}=await flowApi.getMonthList(3,0,shift(m,n))
        if(data.code!==0||!Array.isArray(data.data?.flows))throw Error()
        return data.data.flows
      })),
      budgetApi.getSummary({mode:'BUDGET'}).catch(()=>null),
      budgetApi.getPlans({start:shift(m,-1)+'-01',end:shift(m,1)+'-03'}).catch(()=>null),
      refreshPlanning()
    ])
    if(seq!==id||owner()!==user||!localStorage.getItem('token'))return
    today.value=date;ledger.value=lists.flat().filter(f=>f.fdate.slice(0,10)<=date)
    budget.value=b?.data.code===0?b.data.data:undefined
    due.value=p?.data.code===0?p.data.data||[]:[]
    if(!budget.value||p?.data.code!==0||syncError.value)error.value='部分预算、待付或计划暂不可用，结果可能不完整。'
    checked.value=new Date().toLocaleTimeString()
    const notify=await syncHistory({claim:proactive,alerts:findings.value.slice(0,80).map(({key,title,detail})=>({key,title:title.slice(0,140),detail:detail.slice(0,350)}))})
    if(seq!==id||owner()!==user)return
    if(!error.value&&!historyError.value)void automaticReview(date,ledger.value)
    if(!historyError.value)void retrySnapshots()
    if(notify&&unread.value.length)banner.value=true
  }catch{if(id===seq)error.value='账单读取失败，请刷新重试。'}
  finally{if(id===seq)busy.value=false}
}
type PostedParams=Pick<FlowParams,'money'|'fDate'|'typeId'|'excludeFromStatistics'|'excludeFromBudget'>
function heading(params:PostedParams,handle:number,name:string){
  return '已记'+(['收入','支出','转账'][handle]||'账')+' · '+name+' '+cash(cents(params.money))
}

async function todayLine(b:BudgetSummary){
  const result=await getTodayAllowance(b)
  if(!result)return '今日预算暂不可用'
  const {n,day}=result
  return '今日预算'+(n<0?'超出 ':'剩余 ')+cash(Math.abs(n))+' · '+day.slice(5)
}

export async function budgetFeedback(params:PostedParams,handle:number,name:string,parentId?:number){
  const head=heading(params,handle,name)
  if(handle!==1)return [head,handle===0?'收入不增加生活预算':'转账不占用生活预算']
  if(params.excludeFromBudget||params.excludeFromStatistics)return [head,'本笔不计入预算']
  // 服务端汇总已包含新流水，不能再扣一次。
  const {data}=await budgetApi.getSummary({mode:'BUDGET'})
  if(data.code!==0||!data.data)throw Error()
  const b=data.data
  if(params.fDate<b.cycleStart||params.fDate>b.cycleEnd)return [head,'本笔不在当前预算周期']
  const left=(n:number)=>n<0?'超出 '+cash(-n):'剩余 '+cash(n)
  const today=b.configured?todayLine(b):null
  let cat=b.categories?.find(c=>c.typeId===params.typeId)
  if(!cat&&b.categories?.length){
    if(parentId==null){
      const tree=await typeApi.getAll().catch(()=>null)
      parentId=tree?.data.data?.find(t=>t.childrenTypes?.some(c=>c.id===params.typeId))?.id
    }
    if(parentId>0)cat=b.categories.find(c=>c.typeId===parentId)
  }
  const lines=[head]
  if(cat)lines.push(cat.typeName+'预算'+left(cents(cat.remaining)))
  else lines.push('该分类未设预算')
  if(today)lines.push(await today)
  lines.push(b.configured?'本期生活预算'+left(cents(b.remaining)):'未设生活预算')
  return lines
}

export async function posted(params:PostedParams,handle:number,name:string,flowId?:number){
  const id=++receipt,who=owner()
  const head=heading(params,handle,name)
  feedback.value=[head]
  setTimeout(()=>{if(receipt===id)feedback.value=[]},8500)
  try{
    const lines=await budgetFeedback(params,handle,name)
    if(who!==owner())return
    if(id===receipt&&feedback.value.length)feedback.value=lines
    if(flowId)void archiveReceipt(flowId,lines)
  }catch{if(receipt===id&&feedback.value.length)feedback.value=[head,'预算暂未刷新，请稍后查看']}
}
export const auditOpen=ref(false)
