import {ref} from 'vue'
import {askCoach} from '../api/financeReaderAI'
import {budgetApi,type BudgetPeriodSnapshot} from '../api/budget'
import type {Flow} from '../api/flow'
import {archives,months,savedIn,saveArchive,ready,syncError,refreshPlanning} from '../stores/planning'
import {cash,shift,dateKey,reviewMonth} from '../utils/audit'
import {cents,diagnose} from '../utils/coach'
import {autoEnabled,syncHistory} from '../stores/accountHistory'
export {autoEnabled} from '../stores/accountHistory'
export const autoStatus=ref('')
export const reportQuestion='请写月度复盘。分析收入、支出和已确认储蓄的连续变化、分类超支、上次建议和本月执行效果，给出下月保留的习惯及预算调整金额。数据不足时明确说明。'
export function buildReview(m:string,flows:Flow[],periods:BudgetPeriodSnapshot[],today:string){
  const p=months.value.find(v=>v.month===m)
  const snap=periods.find(v=>v.configured&&v.cycleStart===m+'-01'&&v.cycleEnd===dateKey(new Date(+m.slice(0,4),+m.slice(5),0)))
  const report=reviewMonth(m,flows,p,snap?cents(snap.budget):undefined)
  const {now,before,limit,spent,categories,top,changes}=report
  const current=today.slice(0,7)
  const days=m===current?+today.slice(8):new Date(+m.slice(0,4),+m.slice(5),0).getDate()
  const threshold=Math.max(50000,Math.round(spent/days)*2.5)
  const large=flows.filter(f=>f.fdate.startsWith(m)&&f.handle===1&&!f.exempt&&!f.excludeFromStatistics&&!f.excludeFromBudget&&cents(f.money)>=threshold).length
  const prior=[...before.budgetSpending.values()].reduce((s,n)=>s+n,0)
  const rate=prior&&m!==current?(spent-prior)/prior*100:0
  const score=80-(limit!=null&&spent>limit?25:0)-Math.min(20,large*5)+(rate>20?-10:rate< -10?5:0)
  const trend=diagnose([-2,-1,0].map(n=>({month:shift(m,n),flows:flows.filter(f=>f.fdate.startsWith(shift(m,n)))}))).rows
  const previous=archives.value.find(a=>a.month===before.month)
  const summary=JSON.stringify({任务:'月度财务复盘',月份:m,未完月:m===current,
    近三月收入支出结余已确认储蓄:trend.map(r=>[r.month,...(r.count?[cash(r.income),cash(r.expense),cash(r.income-r.expense)]:['无流水']),cash(savedIn(r.month))]),
    计划收入:p?cash(p.income):null,预算:limit==null?'无可比额度':cash(limit),预算内消费:cash(spent),健康参考分:score,
    储蓄目标:p?cash(p.saving):null,本月已确认储蓄:cash(savedIn(m)),主要消费:top.map(([k,v])=>[k.slice(0,36),cash(v)]),
    分类计划与实际:categories.slice(0,10).map(c=>[c.name.slice(0,36),cash(c.target),cash(c.actual)]),
    较上月变化:changes.map(c=>[c.name.slice(0,36),cash(c.delta)]),
    上月复盘建议:previous?.answer.slice(-480)||'无记录',已采纳的本月建议:p?.advice?.slice(0,520)||'无记录'})
  return {report,stats:{score,large,threshold},trend,summary}
}
let job:AbortController|undefined,lastAttempt='',lastAt=0
export function setAuto(enabled:boolean){
  void syncHistory({auto:enabled})
  if(!enabled){job?.abort();autoStatus.value=''}
  lastAt=0
}
export async function automaticReview(today:string,flows:Flow[]){
  const user=localStorage.getItem('easyaccounts.userId'),m=shift(today.slice(0,7),-1)
  const existing=archives.value.find(a=>a.month===m)
  if(!user||!autoEnabled.value||job||!ready.value||syncError.value||!localStorage.getItem('token'))return
  if(existing&&JSON.parse(existing.summary).未完月!==true)return
  if(!flows.some(f=>f.fdate.startsWith(m))||lastAttempt===user+m&&Date.now()-lastAt<3600000)return
  const controller=job=new AbortController()
  const valid=()=>!controller.signal.aborted&&user===localStorage.getItem('easyaccounts.userId')&&!!localStorage.getItem('token')
  lastAttempt=user+m;lastAt=Date.now();autoStatus.value='正在生成 '+m+' 复盘…'
  try{
    const [history,older]=await Promise.all([budgetApi.getHistory(24),import('../api/flow').then(({flowApi})=>flowApi.getMonthList(3,0,shift(m,-2)))])
    if(!valid())return
    const {summary,report}=buildReview(m,[...flows,...older.data.data.flows],history.data.data||[],today)
    if(!report.now.count){autoStatus.value='';return}
    let text=''
    await askCoach(summary,reportQuestion,controller.signal,t=>text+=t)
    if(!valid()||!autoEnabled.value||!text.trim())throw Error()
    await saveArchive(m,summary,text,existing?.version||0)
    autoStatus.value=''
  }catch{
    if(valid()){
      await refreshPlanning()
      autoStatus.value=archives.value.some(a=>a.month===m)?'':'自动复盘未完成，可手动生成或等待重试。'
    }
  }finally{job=undefined}
}