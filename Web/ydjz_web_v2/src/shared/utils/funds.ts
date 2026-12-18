export type Point = [string, number, number|null]
export type Fund = {
  name:string; category:string; code:string; money:boolean; checked:string; stale:boolean
  fees:Record<string,number|null>; status:string; points:Point[]
}

export function period(funds:Fund[], days:number) {
  if (!funds.length || funds.some(f=>!f.points.length)) return []
  const dates=funds.map(f=>new Set(f.points.map(p=>p[0])))
  const common=[...dates[0]].filter(d=>dates.every(set=>set.has(d))).sort()
  if (common.length<2) return []
  const end=common[common.length-1]
  const min=new Date(Date.parse(end)-days*86400000).toISOString().slice(0,10)
  const start=common.find(d=>d>=min)
  if (!start || start===end) return []
  return funds.map(f=>f.points.filter(([date])=>date>=start&&date<=end))
}

export function stats(points:Point[],money:boolean) {
  const curve:number[]=[]
  let peak=1,peakDate=points[0][0],high='',low='',drawdown=0,nav=1
  const returns:number[]=[]
  for (const [i,[date,value,change]] of points.entries()) {
    if (money) {curve.push(value);continue}
    if (i>0) {
      if (change==null || !Number.isFinite(change) || change<=-100) return null
      const daily=change/100
      nav*=1+daily
      returns.push(daily)
      if (nav>peak) {peak=nav;peakDate=date}
      if (1-nav/peak>drawdown) {drawdown=1-nav/peak;high=peakDate;low=date}
    }
    curve.push((nav-1)*100)
  }
  const n=returns.length
  const mean=n?returns.reduce((sum,v)=>sum+v,0)/n:0
  const vol=n>=2?Math.sqrt(252*returns.reduce((total,v)=>total+(v-mean)**2,0)/(n-1))*100:null
  return {curve,drawdown:money?null:drawdown*100,high,low,vol,growth:money?null:(nav-1)*100}
}

export type Candidate=Fund & {rating:string; minimum:number}
const grades=['低风险','中低风险','中风险','中高风险','高风险']
export function matchFunds(items:Candidate[],kind:string,risk:string,limit:number,lossCap:number|null=null){
  const maxGrade=({small:0,moderate:2,large:3} as Record<string,number>)[risk]
  const category=({money:'货币型-普通货币',bond:'债券型-中短债',index:'指数型-股票'} as Record<string,string>)[kind]
  if(maxGrade==null||!category||!Number.isSafeInteger(limit)||limit<=0)return []
  const ceiling=Math.min(maxGrade,kind==='money'?0:kind==='bond'?1:3)
  return items.flatMap(item=>{
    const grade=grades.indexOf(item.rating)
    const fee=item.fees['销售服务费率']
    if(item.category!==category||grade<0||grade>ceiling||item.stale||item.status!=='开放申购 开放赎回'
      || !(item.minimum>0) || Math.round(item.minimum*100)>limit || item.money!==(kind==='money')
      || fee==null||!Number.isFinite(fee)||item.points.length<40)return []
    const metric=stats(item.points,item.money)
    if(!metric)return []
    const decline=metric.drawdown
    const loss=decline==null?null:Math.round(limit*decline/100)
    if(lossCap!=null && loss!=null && loss>lossCap)return []
    return [{item,grade,fee,loss,decline,last:item.points[item.points.length-1][0]}]
  }).sort((a,b)=>a.grade-b.grade || (a.decline??0)-(b.decline??0) || a.fee-b.fee || a.item.minimum-b.item.minimum)
}

export type ScreenedFund=Candidate & {kind:string}
export function rankFunds(items:ScreenedFund[], profile:{
  kinds:string[]; risk:string; horizon:string; limit:number; cap:number|null; preference:string
}){
  const {kinds,risk,horizon,limit,cap,preference}=profile
  if (!limit||!kinds.length||horizon==='soon'||risk==='none'||(cap!=null&&!(cap>0)))return []
  const score=(n:number)=>Math.round(n*10)/10
  const preferred=preference==='liquid'?'money':preference==='growth'?'index':preference==='steady'?'bond':
    horizon==='short'||risk==='small'?'money':horizon==='long'&&risk==='large'?'index':'bond'
  const priority=['money','bond','index']
  const rows=kinds.flatMap(kind=>{
    if(kind==='index'&&(risk!=='large'||horizon!=='long'))return []
    if(kind==='bond'&&(risk==='small'||horizon==='short'))return []
    const matches=matchFunds(items.filter(s=>s.kind===kind),kind,risk,limit,cap)
    return matches.flatMap(c=>{
      const rates=['管理费率','托管费率','销售服务费率'].map(k=>c.item.fees[k])
      if(!rates.every(v=>v!=null&&Number.isFinite(v)&&v>=0))return []
      const annual=rates.reduce((a,b)=>a+b,0)
      const distance=Math.abs(priority.indexOf(kind)-priority.indexOf(preferred))
      const purpose=[35,22,10][distance]
      // 只在同类产品中比较历史下跌幅度。货币基金没有相同口径，不用零回撤替代。
      const poorer=c.decline==null?0:matches.filter(m=>m.decline<c.decline).length
      const dropScore=c.decline==null?7.5:15*(1-poorer/Math.max(1,matches.length-1))
      const riskPoints=score(20-2*c.grade+dropScore)
      const cost=score(20/(1+annual))
      const headroom=score(10*(1-Math.round(c.item.minimum*100)/limit))
      return [{...c,kind,annual,preferred,purpose,riskPoints,cost,headroom,
        score:score(purpose+riskPoints+cost+headroom)}]
    })
  }).sort((a,b)=>b.score-a.score || a.grade-b.grade || a.annual-b.annual || a.item.code.localeCompare(b.item.code))
  const seen=new Set<string>()
  return rows.filter(c=>{
    const id=c.kind+'-'+c.item.name.replace(/\s/g,'').replace(/[AC]$/,'')
    if(seen.has(id))return false
    seen.add(id)
    return true
  })
}
