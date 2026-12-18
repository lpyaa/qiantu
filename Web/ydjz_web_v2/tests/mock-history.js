import {historyApi} from '../src/shared/stores/accountHistory'
export function mockHistory(){
 let state={hours:24,auto:true,seen:[],hidden:[],alerts:[],health:[]}
 let receipts=[]
 const ok=data=>({data:{code:0,data:JSON.parse(JSON.stringify(data))}})
 historyApi.sync=async p=>{
  for(const [field,add,remove] of [['hidden','hide','restore'],['seen','seen','unseen']])
    state[field]=[...new Set([...state[field],...(p[add]||[])])].filter(k=>!p[remove]?.includes(k))
  for(const field of ['hours','auto','health'])if(p[field]!=null)state[field]=p[field]
  if(p.alerts)state.alerts=p.alerts
  return ok({state,notifyNow:!!p.claim&&state.hours>0})
 }
 historyApi.save=async item=>{
  if(!receipts.some(r=>r.id===item.id))receipts.push(item)
  return ok(receipts.find(r=>r.id===item.id))
 }
 historyApi.get=async id=>ok(receipts.filter(r=>!id||r.id===id))
}
mockHistory()