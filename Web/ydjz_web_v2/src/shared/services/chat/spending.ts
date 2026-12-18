export const yuan = (fen: number) => (fen < 0 ? '-' : '') + '¥' + (Math.abs(fen) / 100).toFixed(2)

interface Period {
  start: string
  end: string
  income: number
  expense: number
  balance: number
  groups: [Record<string,number>, Record<string,number>]
  items: {date:string; name:string; amount:number; handle:0|1}[]
}
export interface LedgerReport { scope:string; current:Period; previous:Period|null }

export function spendingQuery(input: string) {
  const text = input.replace(/\s/g,'')
  if (/记一笔|记下|帮我记|修改|删除|预算|转账|余额|还能花|预计|预测|下月|下周|账户|支付宝|微信|去年|季度|月\d+日|^\d+月|分析|总结|为什么|为何|怎么|如何|建议|习惯|合理|趋势|原因|异常|增长|减少|哪类|最多|排行|相比|对比|比较|比上个?月|平均|日均|省钱|入不敷出|是不是/.test(text)) return
  const income = /收入|赚|挣|进账|入账|工资|奖金|薪水/.test(text)
  const expense = /花|支出|消费|吃饭|餐饮|开销|开支|用掉/.test(text)
  const balance = /结余|盈余|净收入|净赚|净收支|收支|攒|存下|剩下|还剩|剩了/.test(text)
  if (!(income || expense || balance || /账单/.test(text)) ||
      !/多少|统计|查|找|几笔|哪些|打印|明细|比上|多钱|概览|情况|[?？]$/.test(text)) return
  const metric = balance || (income && expense) ? 'balance' : income ? 'income' : 'expense'
  return { text, metric } as const
}

export function summarize(q: NonNullable<ReturnType<typeof spendingQuery>>, report: LedgerReport) {
  const {current,previous,scope} = report
  const both = q.metric === 'balance'
  const label = {income:'收入',expense:'支出',balance:'结余'}[q.metric]
  const range = current.start === current.end ? current.start : current.start+' 至 '+current.end
  const total = current[q.metric]
  const items = current.items.filter(r=>both || r.handle === (q.metric==='income'?0:1))
    .map(r=>({...r,amount:both && r.handle===1 ? -r.amount : r.amount}))
  const groups: [string, number][] = []
  for (const h of [0,1] as const) {
    if (!both && (q.metric==='income') !== (h===0)) continue
    for (const [name,v] of Object.entries(current.groups[h]).sort((a,b)=>b[1]-a[1])) {
      groups.push([both ? (h===0?'收入 · ':'支出 · ')+name : name, both && h===1 ? -v : v])
    }
  }
  let answer = range + (scope?' · '+scope:'') + '\n\n'
  if (both) answer += '收入 '+yuan(current.income)+' − 支出 '+yuan(current.expense)+'\n'
  answer += label+' '+yuan(total)+'，共 '+items.length+' 笔。'
  if (!items.length) answer += '没有符合条件的记录。'
  if (!both && total>0) answer += '\n\n'+groups.slice(0,5).map(([name,v])=>name+' '+yuan(v)+'（'+Math.round(v/total*100)+'%）').join('\n')
  if (previous) {
    const diff = total-previous[q.metric]
    answer += '\n\n对比期（'+previous.start+' 至 '+previous.end+'）'+label+' '+yuan(previous[q.metric])+'，本期'+
      (diff===0?'持平':(diff>0?'增加':'减少')+yuan(Math.abs(diff)))+'。'
  }
  return { answer, label, range, scope, items, groups, total, print:q.text.includes('打印') }
}
export type Spending = ReturnType<typeof summarize>

export function nextBudgetQuery(input: string) {
  const text = input.replace(/\s/g, '')
  if (/^suggestabudgetfornextmonthbasedonmyspending,separatingfixedandflexiblecosts\.?$/i.test(text)) return true
  return /下个?月|下一个月/.test(text) && /预算/.test(text)
    && /建议|安排|规划|制定|分配|怎么定|多少合适|推荐|做个|做一份|固定开销/.test(text)
    && !/\d|设置|保存|修改|删除|调整为|设为|剩余|还剩|还能花|记一笔|转账|查询|查看/.test(text)
}

type BudgetMonth = { month: string; budgetSpending: Map<string, number> }

export function budgetAdvice(target: string, history: BudgetMonth[], partial = false, onTotal?:(amount:number)=>void) {
  const months = history.filter(row => [...row.budgetSpending.values()].some(v => v > 0))
  const names = new Set(months.flatMap(row => [...row.budgetSpending.keys()]))
  const rows = [...names].map(name => {
    const amounts = months.map(row => row.budgetSpending.get(name) ?? 0)
    const average = Math.round(amounts.reduce((sum, n) => sum + n, 0) / months.length)
    const fixed = /房租|租金|房贷|车贷|物业费|宽带|月租|订阅|保费|保险费|rent\b|mortgage|subscription/i.test(name)
    // 固定项目沿用最近一次月支出，避免漏记月份拉低预留金额。
    const latest = amounts.filter(n => n > 0).pop()
    return {name, fixed, average, amount: fixed ? latest : Math.round(average * 0.9)}
  }).filter(row => row.average > 0).sort((a, b) => b.amount - a.amount)
  if (!rows.length) return '最近三个完整月和本月暂无可计入预算的支出。可以先记录日常开销，或在「月度规划」填写收入、必要开销和储蓄目标进行试算。'

  const total = rows.reduce((sum, row) => sum + row.amount, 0)
  onTotal?.(total)
  const lines = [`**${target} 建议总预算 ${yuan(total)}**`,
    partial ? '仅有本月截至目前的支出，以下为临时参考，未推算整月。'
      : `依据 ${months.map(m => m.month).join('、')} 的预算内支出计算。`]
  for (const fixed of [true, false]) {
    const group = rows.filter(row => row.fixed === fixed)
    const title = fixed ? '固定开销' : '可调整支出'
    if (!group.length) {
      lines.push(`**${title}** · 暂未识别到相关支出。`)
      continue
    }
    lines.push(`**${title} · ${yuan(group.reduce((sum, r) => sum + r.amount, 0))}**`)
    lines.push(group.map(row => {
      const name = row.name.replace(/[\r\n]+/g, ' ').replace(/[\\`*_{}[\]()<>#~|]/g, '\\$&')
      return `- ${name} · **${yuan(row.amount)}**（${partial ? '本月至今' : '月均'} ${yuan(row.average)}）`
    }).join('\n'))
  }
  lines.push('按分类名称初步区分。房租等固定项按最近一次有支出的月份预留，可调整项按' +
    (partial ? '本月至今支出' : '有预算内支出月份的分类均值') + '的 90% 试算。请核对必要开销和一次性消费，建议未写入账本。')
  return lines.join('\n\n')
}

