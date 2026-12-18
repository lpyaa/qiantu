import {flowApi,type Flow} from '../api/flow'
import {cents} from '../utils/coach'

type Candidate={date:string;time:string;handle:number;amount:number;category:string;note:string}
const category=(s:string)=>s.replace(/——/g,'/').split('/').pop()?.trim()
function minutes(s:string){
  const match=s.match(/(?:^|[ T])(\d{2}):(\d{2})/)
  return match?Number(match[1])*60+Number(match[2]):NaN
}
export function similarEntry(rows:Flow[],entry:Candidate){
  return rows.find(f=>f.fdate.slice(0,10)===entry.date && f.handle===entry.handle &&
    cents(f.money)===cents(entry.amount) && category(f.tname)===category(entry.category) &&
    (Math.abs(minutes(f.occurredAt||'')-minutes(entry.time))<=5 ||
      (!!entry.note.trim() && f.note?.trim()===entry.note.trim())))
}
export async function preflight(entry:Candidate){
  try{
    const {data}=await flowApi.getMonthList(3,0,entry.date.slice(0,7))
    if(data.code!==0||!data.data?.flows)throw Error()
    const row=similarEntry(data.data.flows,entry)
    if(!row)return null
    return {duplicate:true,message:'已有相似流水 #'+row.id+' · '+(row.occurredAt||row.fdate)+' · '+row.tname+' ¥'+row.money+'。请核对后再记。\n'}
  }catch{
    return {duplicate:false,message:'暂时无法检查重复流水，请自行核对。\n'}
  }
}
