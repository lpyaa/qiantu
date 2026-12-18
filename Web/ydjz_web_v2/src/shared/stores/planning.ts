import { ref, computed, onMounted, onActivated, onUnmounted, onDeactivated } from 'vue'
import { getRequest } from '../api/request'
import type { ApiResponse } from '../types'
import type { SavingsGoal } from '../utils/investment'
import { accountStorageKey } from '../utils/storage'

export interface MonthlyRecord {
  version:number; month:string; income:number; floor:number; saving:number; budget:number|null
  confirmed:number; categories:Record<string,number>; advice:string
}
export interface Deposits {month:string;total:number;amounts:Record<string,number>}
export interface Archive {month:string;summary:string;answer:string;created:string;version:number}
interface Document {key:string; version:number; value:MonthlyRecord|SavingsGoal[]|Deposits|Archive}
export const deposits=ref<Deposits[]>([])
export const archives=ref<Archive[]>([])
export function savedIn(month:string){
  return months.value.find(m=>m.month===month)?.confirmed??deposits.value.find(d=>d.month===month)?.total??0
}
export const planningApi={
  list:()=>getRequest().get<ApiResponse<Document[]>>('/planning',{params:{extended:true}}),
  save:(name:'month'|'goals'|'report'|'deposit',body:unknown)=>name==='deposit'
    ?getRequest().post<ApiResponse<number>>('/planning/deposit',body):getRequest().put<ApiResponse<number>>('/planning/'+name,body),
  purchase:(body:unknown)=>getRequest().post<ApiResponse<number>>('/planning/purchase',body)
}
export const goals=ref<SavingsGoal[]>([])
export const months=ref<MonthlyRecord[]>([])
export const syncError=ref('')
export const ready=ref(false)
export const savingPlanning=ref(false)
export const goalVersion=ref(0)
const account=()=>accountStorageKey('easyaccounts.goals')
let owner=account()
let pending:Promise<void>|undefined
let generation=0
function legacy():SavingsGoal[]{
  try{
    const list=JSON.parse(localStorage.getItem(account())||'[]')
    return Array.isArray(list)?list:[]
  }catch{return []}
}
export const legacyGoals=ref(legacy())
export const importable=computed(()=>legacyGoals.value.filter(g=>!goals.value.some(r=>r.id===g.id)))
export function refreshPlanning(){
  if(owner!==account()){
    generation++
    owner=account()
    deposits.value=[];archives.value=[];goals.value=[];months.value=[];ready.value=false;pending=undefined;goalVersion.value=0
    legacyGoals.value=legacy()
  }
  if(pending)return pending
  if(savingPlanning.value)return Promise.resolve()
  const id=++generation
  pending=planningApi.list().then(({data})=>{
    if(id!==generation || owner!==account())return
    if(data.code!==0 || !Array.isArray(data.data))throw Error()
    const list=data.data
    const doc=list.find(d=>d.key==='goals')
    goals.value=doc ? doc.value as SavingsGoal[] : []
    goalVersion.value=doc?.version || 0
    deposits.value=list.filter(d=>d.key.startsWith('deposit:')&&d.version>0).map(d=>d.value as Deposits)
    archives.value=list.filter(d=>d.key.startsWith('report:')).map(d=>({...d.value as Archive,version:d.version}))
    months.value=list.filter(d=>d.key!=='goals'&&!d.key.startsWith('deposit:')&&!d.key.startsWith('report:')).map(d=>({...d.value as MonthlyRecord,version:d.version}))
    syncError.value='';ready.value=true
  }).catch(()=>{
    if(id===generation)syncError.value='规划同步失败，当前显示上次加载的数据。请检查服务器后重试。'
  }).finally(()=>{if(id===generation)pending=undefined})
  return pending
}
export function usePlanning(){
  let timer:ReturnType<typeof setInterval>
  function start(){
    stop()
    refreshPlanning()
    window.addEventListener('focus',refreshPlanning)
    timer=setInterval(()=>{if(!document.hidden)refreshPlanning()},30000)
  }
  function stop(){
    clearInterval(timer)
    window.removeEventListener('focus',refreshPlanning)
  }
  onMounted(start);onActivated(start);onUnmounted(stop);onDeactivated(stop)
}
async function persist(name:'month'|'goals'|'deposit'|'report',body:unknown){
  if(!ready.value || owner!==account())throw Error('请先同步规划数据')
  if(savingPlanning.value)throw Error('正在保存，请稍候')
  savingPlanning.value=true
  generation++;pending=undefined
  try{
    const {data}=await planningApi.save(name,body)
    if(owner!==account() || data.code!==0 || !(data.data>0))throw Error(data.msg||'保存失败')
    syncError.value=''
    return data.data
  }catch(e){
    syncError.value=e instanceof Error?e.message:'保存失败，请同步后重试'
    throw e
  }finally{savingPlanning.value=false}
}
export async function saveGoals(list:SavingsGoal[],version=goalVersion.value){
  const next=await persist('goals',{version,goals:list})
  goalVersion.value=next;goals.value=list
}
export async function importGoals(){
  const additions=importable.value
  if(additions.length)await saveGoals([...goals.value,...additions])
  localStorage.setItem(account()+'.backup',JSON.stringify(legacyGoals.value))
  localStorage.removeItem(account())
  legacyGoals.value=[]
}
export async function saveMonth(plan:MonthlyRecord){
  const version=await persist('month',plan)
  months.value=[{...plan,version},...months.value.filter(m=>m.month!==plan.month)].sort((a,b)=>b.month.localeCompare(a.month))
}

export async function distribute(month:string,allocations:Record<string,number>,version:number){
  if(goalVersion.value!==version)throw Error('目标有变化，请重新核对')
  await persist('deposit',{month,allocations,version})
  await refreshPlanning()
}
export async function saveArchive(month:string,summary:string,answer:string,version:number){
  const next=await persist('report',{month,summary,answer,version})
  archives.value=[{month,summary,answer,created:new Date().toISOString(),version:next},...archives.value.filter(a=>a.month!==month)]
}
