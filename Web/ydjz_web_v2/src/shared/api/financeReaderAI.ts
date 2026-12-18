import { getAiRequest } from './ai-request'

export interface ReaderAIContext { key: string; title: string; source: string; text: string; truncated: boolean }
export interface ReaderAIHistory { role: 'user' | 'assistant'; content: string }
export const readerAIStatus = () => getAiRequest().get<{configured:boolean;model:string|null}>('/api/v1/finance-reader/status')

export async function askReaderAI(body: {article:ReaderAIContext;question:string;selection:string;history:ReaderAIHistory[]}, signal:AbortSignal, delta:(text:string)=>void) {
  return streamFinance('chat',body,signal,delta)
}

export function askCoach(summary:string,question:string,signal:AbortSignal,delta:(text:string)=>void) {
  return streamFinance('coach',{summary,question},signal,delta)
}

async function streamFinance(path:'chat'|'coach',body:unknown,signal:AbortSignal,delta:(text:string)=>void) {
  const base=String(getAiRequest().defaults.baseURL || '/ai').replace(/\/$/,'')
  const response=await fetch(`${base}/api/v1/finance-reader/${path}`,{
    method:'POST',signal,
    headers:{'Content-Type':'application/json','Accept':'text/event-stream','user_id':(localStorage.getItem('easyaccounts.userId') || 'user_67ce21d6-a11c-4340-851b-7a8949906aa3'),Authorization:localStorage.getItem('token') || ''},
    body:JSON.stringify(body),
  })
  if (!response.ok) {
    if (response.status===503) throw new Error('AI 服务或模型尚未就绪，请稍后重试。')
    if (response.status===401) throw new Error('AI 身份验证失败，请重新连接 AI 服务。')
    if (response.status===422) throw new Error('请求内容过长或格式有误，请调整后重试。')
    throw new Error('暂时无法连接 AI 服务，请稍后重试。')
  }
  if (!response.body || !response.headers.get('content-type')?.includes('text/event-stream')) throw new Error('AI 服务未返回有效的流式回答。')
  const reader=response.body.getReader(),decoder=new TextDecoder()
  let buffer='',done=false
  function consume(frame:string) {
    const data=frame.split(/\r?\n/).filter(line=>line.startsWith('data:')).map(line=>line.slice(5).trimStart()).join('\n')
    if (!data) return
    const item=JSON.parse(data)
    if (item.type==='delta' && typeof item.text==='string') delta(item.text)
    if (item.type==='error') throw new Error(typeof item.message==='string'?item.message:'回答中断，请重试。')
    if (item.type==='done') done=true
  }
  try {
    while (!done) {
      const chunk=await reader.read()
      buffer+=decoder.decode(chunk.value,{stream:!chunk.done})
      const frames=buffer.split(/\r?\n\r?\n/)
      buffer=frames.pop() || ''
      frames.forEach(consume)
      if (buffer.length>100000) throw new Error('AI 返回数据异常，已停止接收。')
      if (chunk.done) {if (buffer.trim()) consume(buffer);break}
    }
    if (!done) throw new Error('连接提前结束，回答可能不完整，请重试。')
  } finally {await reader.cancel().catch(()=>{});reader.releaseLock()}
}
