export function cents(value: unknown) {
  const text = String(value ?? '').trim()
  if (!text) return 0
  if (!/^-?\d{1,11}(\.\d{1,2})?$/.test(text)) return NaN
  return Math.round(Number(text) * 100)
}

export function simulate(limit:number, spent:number, planned:number, days:number, buy:number) {
  if (![limit,spent,planned,days,buy].every(Number.isSafeInteger)
    || limit < 0 || days < 1 || buy < 0) return null
  const before = limit - spent - planned
  const after = before - buy
  const daily = (amount:number) => Math.max(0,Math.floor(amount / days))
  return {before,after,dailyBefore:daily(before),dailyAfter:daily(after)}
}

type Entry = {fdate?:string;handle:number;money:string;exempt?:boolean;excludeFromStatistics?:boolean;excludeFromBudget?:boolean;tname?:string}
export function diagnose(months:{month:string;flows:Entry[]}[]) {
  const rows = months.map(({month,flows}) => {
    let income = 0, expense = 0, count = 0
    const bills = new Map<string,{day:string;amount:number}[]>()
    const budgetSpending = new Map<string,number>()
    const categories = new Map<string,number>()
    for (const entry of flows) {
      if (entry.exempt || entry.excludeFromStatistics || ![0,1].includes(entry.handle)) continue
      const amount = cents(entry.money)
      if (!Number.isSafeInteger(amount)) throw new Error('账单金额异常')
      count++
      if (entry.handle === 0) income += amount
      else {
        expense += amount
        const key = entry.tname || '未分类'
        const list = bills.get(key) || []
        list.push({day:entry.fdate?.slice(0,10) || month,amount})
        bills.set(key,list)
        if(!entry.excludeFromBudget)budgetSpending.set(key,(budgetSpending.get(key)||0)+amount)
        categories.set(key,(categories.get(key) || 0) + amount)
      }
    }
    return {month,income,expense,count,categories,bills,budgetSpending}
  })
  const active = rows.filter(row => row.count)
  const mean = (key:'income'|'expense') => active.length
    ? Math.round(active.reduce((sum,row) => sum + row[key],0) / active.length) : null
  const latest = rows[rows.length-1], previous = rows[rows.length-2]
  const comparison = latest?.count && previous?.count ? {
    income:latest.income-previous.income,expense:latest.expense-previous.expense,
    balance:(latest.income-latest.expense)-(previous.income-previous.expense)
  } : null
  const changes = comparison ? [...new Set([...latest.categories.keys(),...previous.categories.keys()])].map(name=>{
    const after = latest.bills.get(name) || [], before = previous.bills.get(name) || []
    const value = latest.categories.get(name) || 0, base = previous.categories.get(name) || 0
    const delta = value-base
    // 先固定前月单笔均价，剩余差额归于单笔金额变化。
    const frequency = before.length && after.length ? Math.round((after.length-before.length)*base/before.length) : null
    const largest = after.reduce((max,bill)=>Math.max(max,bill.amount),0)
    return {name,value,base,delta,after,before,frequency,price:frequency==null?null:delta-frequency,largest}
  }).filter(c=>c.delta!==0).sort((a,b)=>Math.abs(b.delta)-Math.abs(a.delta)) : []
  const increase = changes.find(c=>c.delta>0)
  const stressIncome = active.length>=2 && active.every(row=>row.income>0)
    ? Math.min(...active.map(row=>row.income)) : null
  const habits = new Map<string,{total:number;months:number}>()
  for (const row of active) {
    for (const [name,value] of row.categories) {
      const stats = habits.get(name) || {total:0,months:0}
      stats.total += value
      if (value>0) stats.months++
      habits.set(name,stats)
    }
  }
  const frequent = [...habits].filter(([,stats])=>stats.months===3)
    .map(([name,stats])=>({name,average:Math.round(stats.total/3)}))
    .sort((a,b)=>b.average-a.average).slice(0,3)
  return {rows,frequent,months:active.length,income:mean('income'),expense:mean('expense'),
    deficits:active.filter(row => row.expense>row.income).length,increase,comparison,changes,stressIncome}
}

// 金额均为分。必要开销包含在生活预算内，储蓄只约束可用收入。
export function monthlyPlan(income:number, reserve:number, floor:number, average:number|null,
  budget:number|null, days:number) {
  if (![income,reserve,floor].every(n=>Number.isSafeInteger(n) && n>=0) || !income ||
      (budget!=null && (!Number.isSafeInteger(budget) || budget<=0)) ||
      !Number.isInteger(days) || days<28 || days>31) return null
  const room = income - reserve - floor
  const limit = Math.min(income - reserve, budget ?? income)
  const flexible = Math.max(0,limit-floor)
  const weekly = Math.floor(flexible*7/days)
  const weeks = Math.floor(days/7)
  const spending = floor + flexible
  return {
    room, flexible, weekly, weeks, lastDays:days%7, lastAmount:flexible-weeks*weekly,
    spending, balance:income-spending, buffer:income-spending-reserve,
    budgetGap:budget==null ? 0 : Math.max(0,floor-budget),
    savingsGap:Math.max(0,-room), maxSaving:Math.max(0,income-floor),
    reduction:average==null ? null : Math.max(0,average-spending)
  }
}

export function comparePurchases(before:number|null,price:number,days:number) {
  return [price,Math.floor(price/2),0].map((cost,i)=>{
    const left = before == null ? null : before-cost
    return {label:['按原价买','改选半价款','本期不买'][i],cost,left,daily:left == null ? null : Math.max(0,Math.floor(left/days))}
  })
}


export function suggestedStep(text:string, choices:string[]) {
  const lines = text.trim().split(/\r?\n/).map(line=>line.replace(/\*/g,'').trim()).filter(Boolean)
  const labels = lines.filter(line=>/^建议下一步[：:]/.test(line))
  if (labels.length===1) {
    const name = labels[0].replace(/^建议下一步[：:]\s*/,'').replace(/。$/,'')
    return choices.find(choice=>choice===name)
  }
  if (!labels.length) {
    const tail = lines[lines.length-1] || ''
    const matches = choices.filter(choice=>['选择','建议选择','建议'].some(prefix=>tail.startsWith(prefix+choice)))
    if (matches.length===1) return matches[0]
  }
}


type ExpenseType={id:number;tname:string;action?:{handle:number};childrenTypes?:ExpenseType[];disable?:boolean;archive?:boolean}
type Existing={typeId:number;typeName?:string;amount:string|number}

// 流水提供完整分类路径。默认汇总到一级，已有子分类预算时按子分类分配。
export function categoryPlan(history:{count:number;budgetSpending:Map<string,number>}[],
  types:ExpenseType[], existing:Existing[], limit:number){
  const months=history.filter(m=>m.count)
  const old=new Map(existing.map(c=>[c.typeId,cents(c.amount)]))
  const names=new Map<number,string>()
  const paths=new Map<string,number|null>()
  for(const root of types){
    if(root.action?.handle!==1 || root.archive || root.disable)continue
    const children=root.childrenTypes||[]
    const split=children.some(c=>old.has(c.id))
    const conflict=split && old.has(root.id)
    for(const t of [root,...children]){
      const path=t===root?root.tname:root.tname+'/'+t.tname
      names.set(t.id,path)
      const blocked=conflict || (split && t===root) || t.archive || t.disable || (t.action?.handle??1)!==1
      paths.set(path,blocked||paths.has(path)?null:split?t.id:root.id)
    }
  }
  const weights=new Map<number,number>(), skipped=new Set<string>()
  for(const m of months)for(const [path,amount] of m.budgetSpending){
    const id=paths.get(path)
    if(!id){skipped.add(path);continue}
    weights.set(id,(weights.get(id)||0)+amount)
  }
  const ranked=[...weights].filter(([,n])=>n>0).sort((a,b)=>b[1]-a[1])
  const keep=existing.filter(c=>!(Number(weights.get(c.typeId))>0))
  const retained=keep.reduce((sum,c)=>sum+cents(c.amount),0)
  const total=ranked.reduce((sum,[,n])=>sum+n,0)
  const pool=Math.max(0,Math.min(limit-retained,months.length?Math.round(total/months.length):0))
  let cumulative=0,allocated=0
  const rows=ranked.map(([id,n])=>{
    cumulative+=n
    const next=Math.round(pool*(cumulative/total))
    const suggested=next-allocated
    allocated=next
    return {id,name:names.get(id)!,previous:old.get(id),average:Math.round(n/months.length),suggested,share:Math.round(n/total*100)}
  })
  return {rows,retained,keep,names,skipped:[...skipped],months:months.length}
}


export function spendingPosition(income:number, expense:number, budget:number|null, counted:number, purchase=0, saving=0) {
  const balance = income - expense
  return {
    balance,
    afterPurchase: balance - purchase,
    afterSaving: balance - purchase - saving,
    budgetLeft: budget == null ? null : budget - counted,
    afterBudget: budget == null ? null : budget - counted - purchase,
  }
}

export function forecastScenario(forecast:number, incomeChange:number, expenseChange:number) {
  return { expense: forecast + expenseChange, balanceChange: incomeChange - expenseChange }
}

type ReportRow = ReturnType<typeof diagnose>['rows'][number]

// 只提供分类汇总，保留缺失月份；本月尚未结束，单独展示。
export function planHabits(rows: ReportRow[], current?: ReportRow) {
  const value = (row: ReportRow, name: string) => {
    if (!row?.count) return null
    const amount = row.categories.get(name) ?? 0
    const count = row.bills.get(name)?.length ?? 0
    return [amount/100, count, count ? Math.round(amount/count)/100 : null]
  }
  const names = new Set(rows.concat(current || []).flatMap(row => [...row.categories.keys()]))
  const ranked = [...names].map(name => ({
    name, total: rows.reduce((sum,row) => sum+(row.categories.get(name) || 0),current?.categories.get(name) || 0)
  })).sort((a,b) => b.total-a.total)
  return {
    说明:'主要支出分类，单位元。每项按[总额,笔数,次均金额]排列，null表示缺少记录。本月至今不能直接和整月比较。',
    历史月份: rows.map(row => row.month),
    分类: ranked.slice(0,8).map(({name}) => ({
      名称:name.replace(/[\x00-\x1f]/g,' ').slice(0,32),
      各月:rows.map(row => value(row,name)),本月至今:value(current,name)
    }))
  }
}

export function planScenario(income:number, necessary:number, saving:number, budget:number|null, extra:number) {
  if (![income,necessary,saving,extra].every(n=>Number.isSafeInteger(n)&&n>=0)) return null
  const required = necessary + extra
  return {
    afterSaving: income-required-saving,
    budgetLeft: budget==null ? null : budget-required,
    flexible: Math.max(0, Math.min(income-saving,budget??income)-required)
  }
}
