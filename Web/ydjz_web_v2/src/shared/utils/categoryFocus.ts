import {shift} from './audit.ts'
export function focusMonth(question:string,current:string){
  const absolute=question.match(/(20\d\d)[年/-](1[0-2]|0?[1-9])(?:月|\b)/)
  if(absolute)return absolute[1]+'-'+absolute[2].padStart(2,'0')
  if(/上上(?:个)?月/.test(question))return shift(current,-2)
  if(/上(?:个)?月/.test(question)&&!/本月|这(?:个)?月/.test(question))return shift(current,-1)
  const m=question.match(/(?:^|[^\d])(1[0-2]|0?[1-9])月/)
  return m?current.slice(0,5)+m[1].padStart(2,'0'):current
}
export function focusNames(question:string,answer:string,paths:string[]){
  const names=new Set<string>()
  for(const path of paths.filter(Boolean)){names.add(path);names.add(path.split('/')[0])}
  function find(text:string){
    const list=[...names].filter(n=>text.includes(n)||(n.includes('/')&&text.includes(n.split('/').pop()!)))
    return list.filter(n=>!list.some(other=>other!==n&&other.startsWith(n+'/')&&text.includes(other)))
      .sort((a,b)=>Number(text.includes(b))-Number(text.includes(a))||b.length-a.length)
  }
  const direct=find(question)
  return (direct.length?direct:find(answer)).slice(0,5)
}
export function matchesCategory(path:string,category:string){
  return path===category||path?.startsWith(category+'/')
}