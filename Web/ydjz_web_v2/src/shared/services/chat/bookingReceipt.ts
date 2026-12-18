import type {UnifiedMessage} from './UnifiedMessage'
import {parseToolData} from './toolHelper'
import {archiveReceipt,fetchSnapshots} from '../../stores/accountHistory'
import {flowApi} from '../../api/flow'
import {budgetFeedback} from '../../stores/pulse'
import {notifyFlowChanged} from '../../utils/flow-details'

export type Booking={lines:string[];state:'pending'|'snapshot'|'current'|'error'}
export function bookingId(msg?:UnifiedMessage){
  if(msg?.role!=='tool'||msg.tool.name!=='add_flow'||msg.tool.status!=='success')return 0
  const value=parseToolData(msg.tool.result)
  const id=Number(value?.flowId)
  return value?.duplicate!==true&&value?.success!==false&&Number.isSafeInteger(id)&&id>0?id:0
}

const account=()=>localStorage.getItem('easyaccounts.userId')
const inFlight=new Map<string,Promise<Booking>>()
type Snapshots=Record<string,string[]>
function read(key:string):Snapshots{
  try{return JSON.parse(sessionStorage.getItem(key)||'{}')||{}}catch{return {}}
}
async function describe(id:number,live:boolean,force:boolean):Promise<Booking>{
  const owner=account()
  if(!live&&!force){
    const snapshot=(await fetchSnapshots(id))[0]
    if(snapshot?.id===id)return {lines:snapshot.lines,state:'snapshot'}
  }
  if(owner!==account())throw Error()
  const {data}=await flowApi.getById(id)
  const f=data.data
  if(data.code!==0||!f?.action||!f.type||f.id!==id)throw Error()
  const lines=await budgetFeedback({...f,typeId:f.type.id,fDate:f.fdate},f.action.handle,
    f.type.tname.replace(/——/g,' / '),f.type.parent)
  if(live&&owner===account())void archiveReceipt(id,lines)
  return {lines,state:live?'snapshot':'current'}
}

// 每条工具消息单独保存反馈。旧会话缺少快照时只能显示查询时的预算。
export async function loadBooking(msg:UnifiedMessage,live=false,force=false){
  const id=bookingId(msg)
  if(!id)return
  const user=account()
  const storageKey='ea.chat.receipt:'+user
  const key=id+':'+msg.tool.callId
  const requestKey=storageKey+':'+key
  const saved=user&&read(storageKey)[key]
  const missingDaily=Array.isArray(saved)&&saved.some(line=>line.startsWith('本期生活预算'))
    && !saved.some(line=>/^今日预算(剩余|超出)/.test(line))
  if(!force&&Array.isArray(saved)&&!missingDaily){
    msg.booking={lines:saved,state:'snapshot'}
    if(localStorage.getItem('token'))void archiveReceipt(id,saved)
    return
  }
  msg.booking={lines:[],state:'pending'}
  let task=inFlight.get(requestKey)
  if(!task){
    task=describe(id,live,force)
    inFlight.set(requestKey,task)
  }
  try{
    const result=await task
    if(user!==account()||bookingId(msg)!==id)return
    msg.booking=result
    if(result.state==='snapshot'&&user){
      const saved=read(storageKey)
      saved[key]=result.lines
      try{sessionStorage.setItem(storageKey,JSON.stringify(Object.fromEntries(Object.entries(saved).slice(-100))))}catch{}
    }
  }catch{
    if(user===account())msg.booking={state:'error',lines:['暂时无法核对流水或预算，请刷新查看。']}
  }finally{if(inFlight.get(requestKey)===task)inFlight.delete(requestKey)}
}

export function receiptFor(message:UnifiedMessage){
  const {name,status,result}=message.tool
  if(status!=='success'||!['add_flow','update_flow','delete_flow'].includes(name))return
  const value=parseToolData(result)
  if(value?.duplicate===true||value?.success===false)return
  notifyFlowChanged()
  if(bookingId(message))void loadBooking(message,true)
}
