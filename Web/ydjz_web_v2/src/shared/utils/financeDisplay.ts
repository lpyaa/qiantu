// 保留段落归属，兼容标题单独一行、加粗和编号列表。
export function sections(text:string, labels:string[], filterMoney=false){
  const parts=new Map<string,string[]>()
  let title=''
  for(const raw of text.replace(/\*\*/g,'').split(/\n+/)){
    let line=raw.trim().replace(/^(?:#{1,6}|[-•>]|[一二三四\d]+[、.．)])\s*/,'')
    if(/^建议下一步[：:]/.test(line))break
    const label=labels.find(k=>line===k||line.startsWith('【'+k+'】')||
      (line.startsWith(k)&&/^[：:，\s]/.test(line.slice(k.length))))
    if(label){
      title=label
      line=line.slice(label.length+(line.startsWith('【')?2:0)).replace(/^[：:，\s]+/,'')
    }
    if(filterMoney)line=line.split(/(?<=[。！？；])/).filter(t=>!/[¥￥]|[0-9零一二三四五六七八九十百千万]\s*元/.test(t)).join('').trim()
    if(line)parts.set(title,[...(parts.get(title)||[]),line])
  }
  return parts
}

const keywords:Record<string,string[]>={
  money:['货币市场基金','货币基金','货基','货币市场','同业存单','银行间','逆回购','资金面','短期利率','利率'],
  bond:['超短债','短债','债券基金','债基','债市','国债','信用债','债券','利率'],
  index:['宽基','指数基金','沪深300','中证500','中证1000','上证50','A500','指数联接','股票指数','A股']
}
export function matchArticle<T extends {title:string;summary:string;publishedAt:string|null}>(articles:T[],kinds:string[]){
  const terms=kinds.flatMap(k=>keywords[k]||[])
  return articles.map(article=>{
    const term=terms.find(t=>article.title.includes(t))||terms.find(t=>article.summary?.includes(t))
    const score=term?(article.title.includes(term)?4:1)+(term.includes('基金')||term==='超短债'||term==='宽基'?5:0):0
    return {article,term,score,date:Date.parse(article.publishedAt||'')||0}
  }).filter(v=>v.score).sort((a,b)=>b.score-a.score||b.date-a.date)[0]
}
