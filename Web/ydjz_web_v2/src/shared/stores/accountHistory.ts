import {computed,ref} from 'vue'
import {getRequest} from '../api/request'
import {accountStorageKey} from '../utils/storage'
import type {ApiResponse} from '../types'

export type HealthRecord={id:string;generatedAt:string;score:number;cycleStart:string;cycleEnd:string;spent:string|number;budget:string|number}
export type AlertSummary={key:string;title:string;detail:string}
export type Snapshot={id:number;lines:string[];created?:string}
type State={hours:number;last:number;auto:boolean;seen:string[];hidden:string[];alerts:AlertSummary[];health:HealthRecord[]}
type Patch={hours?:number;auto?:boolean;seen?:string[];unseen?:string[];hide?:string[];restore?:string[];health?:HealthRecord[];alerts?:AlertSummary[];claim?:boolean;seed?:boolean}
type Result={state:State;notifyNow:boolean;version:number}
export const historyApi={
  sync:(body:Patch)=>getRequest().post<ApiResponse<Result>>('/planning/sync',body),
  get:(id?:number)=>getRequest().get<ApiResponse<Snapshot[]>>('/planning/snapshots',{params:{id}}),
  save:(item:Snapshot)=>getRequest().put<ApiResponse<Snapshot>>('/planning/snapshots',item)
}
const owner=()=>localStorage.getItem('easyaccounts.userId')||''
let user=owner(),epoch=0
const key=(kind:string)=>'ea.history.'+kind+':'+user
function read<T>(name:string,empty:T):T{
  try{return JSON.parse(localStorage.getItem(name)||'null')??empty}catch{return empty}
}
const healthKey=()=>accountStorageKey('easyaccounts.financial-health.history')
const autoKey=()=>accountStorageKey('ea.reports.auto')
function initial():State{
  const old=read<Partial<State>>('ea.audit.v1:'+user,{})
  return read<State>(key('state'),{hours:old.hours??24,hidden:old.hidden||[],last:old.last||0,auto:localStorage.getItem(autoKey())!=='off',
    health:read(healthKey(),[]),seen:[],alerts:[]})
}
export const settings=ref(initial())
export const autoEnabled=computed(()=>settings.value.auto)
export const historyError=ref(''),snapshotError=ref('')
export const snapshots=ref<Snapshot[]>([])
const hasSession=()=>!!user&&user===owner()&&!!localStorage.getItem('token')
let queue=Promise.resolve(),seeded=false
let changes:Patch[]=read(key("pending"),[])
export function resetHistory(){
  epoch++;pending.clear();user=owner();seeded=false;settings.value=initial();changes=read(key("pending"),[])
  historyError.value=snapshotError.value='';snapshots.value=[]
}
function keep(){
  try{
    localStorage.setItem(key('state'),JSON.stringify(settings.value))
    localStorage.setItem(autoKey(),autoEnabled.value?'on':'off')
    localStorage.setItem(healthKey(),JSON.stringify(settings.value.health))
  }catch{}
}
function apply(p:Patch){
  const s=settings.value
  if(p.hours!=null){s.hours=p.hours;s.last=0}
  if(p.auto!=null)s.auto=p.auto
  const merge=(arr:string[],add:string[]=[],remove:string[]=[])=>[...new Set([...arr,...add])].filter(k=>!remove.includes(k)).slice(-200)
  s.seen=merge(s.seen,p.seen,p.unseen)
  s.hidden=merge(s.hidden,p.hide,p.restore)
  if(p.health)s.health=[...p.health,...s.health.filter(h=>!p.health.some(n=>n.id===h.id))].slice(0,12)
  keep()
}
// 设备仅上送操作增量。失败的操作保留在本账号本机，下一次联网按序重试。
export function syncHistory(p:Patch={}):Promise<boolean>{
  if(user!==owner())resetHistory()
  const generation=epoch
  const edit=Object.keys(p).some(k=>!['alerts','claim'].includes(k))
  const persistQueue=()=>{
    try{localStorage.setItem(key('pending'),JSON.stringify(changes))}catch{}
  }
  if(edit){
    apply(p)
    if(user){changes.push(p);persistQueue()}
  }
  if(!hasSession())return Promise.resolve(false)
  let notified=false
  const run=async()=>{
    if(generation!==epoch||!hasSession())return
    const count=changes.length
    const request=async(body:Patch)=>{
      if(generation!==epoch||!hasSession())throw Error()
      const {data}=await historyApi.sync(body)
      if(generation!==epoch||!hasSession()||data.code!==0||!data.data?.state)throw Error()
      return data.data
    }
    try{
      let result:Result|undefined
      if(!seeded){
        const s=settings.value
        result=await request({seed:true,hours:s.hours,auto:s.auto,hide:s.hidden,seen:s.seen,health:s.health})
        // 后加入的设备只补入历史健康报告，不覆盖已同步的提醒偏好。
        if(s.health.length&&s.health.some(h=>!result.state.health.some(r=>r.id===h.id&&r.generatedAt>=h.generatedAt)))
          result=await request({health:s.health})
        seeded=true
      }
      for(let i=0;i<count;i++){
        result=await request(changes[0])
        if(generation!==epoch)return
        changes.shift();persistQueue()
      }
      if(!edit||!result)result=await request(p)
      if(generation!==epoch||!hasSession())return
      settings.value=result.state;notified=result.notifyNow;historyError.value='';keep()
      changes.forEach(apply)
    }catch{
      if(generation!==epoch)return
      historyError.value='同步暂不可用，显示本机数据，联网后自动重试。'
      changes.forEach(apply)
    }
  }
  queue=queue.then(run,run)
  return queue.then(()=>notified)
}
export function saveHealth(item:HealthRecord){return syncHistory({health:[item]})}
export async function fetchSnapshots(id?:number){
  if(!hasSession())return []
  const generation=epoch
  try{
    const {data}=await historyApi.get(id)
    if(generation!==epoch||!hasSession())return []
    if(data.code!==0||!Array.isArray(data.data))throw Error()
    if(id==null)snapshots.value=data.data
    snapshotError.value=''
    return data.data
  }catch{if(generation===epoch)snapshotError.value='暂时无法读取账号快照';return []}
}
const pending=new Map<number,Promise<Snapshot|undefined>>()
export async function archiveReceipt(id:number,lines:string[]){
  if(!hasSession()||!Number.isSafeInteger(id)||id<=0||!lines?.length)return
  const generation=epoch
  if(pending.has(id))return pending.get(id)
  const job=async()=>{
    try{
      const {data}=await historyApi.save({id,lines})
      if(generation!==epoch||!hasSession())return
      if(data.code!==0||!data.data?.lines)throw Error()
      forget(id)
      snapshots.value=[data.data,...snapshots.value.filter(s=>s.id!==id)].slice(0,100)
      return data.data
    }catch{
      if(generation!==epoch)return
      const list=read<Snapshot[]>(key('unsent'),[])
      if(!list.some(s=>s.id===id))try{localStorage.setItem(key('unsent'),JSON.stringify([...list,{id,lines}].slice(-100)))}catch{}
      snapshotError.value='快照未同步，将在联网后重试'
    }
  }
  const task=job();pending.set(id,task)
  try{return await task}finally{if(pending.get(id)===task)pending.delete(id)}
}
function forget(id:number){
  const list=read<Snapshot[]>(key('unsent'),[])
  if(list.length)try{localStorage.setItem(key('unsent'),JSON.stringify(list.filter(i=>i.id!==id)))}catch{}
}
export async function retrySnapshots(){
  if(!hasSession())return
  const generation=epoch
  for(const item of read<Snapshot[]>(key('unsent'),[]).slice(0,10)){
    if(generation!==epoch||!hasSession())return
    await archiveReceipt(item.id,item.lines)
  }
}