import type { BudgetSummary } from '../../api/budget'
import type { Flow } from '../../api/flow'
import { monthKey } from '../../utils/calendarMonth.ts'
import { diagnose, cents, spendingPosition } from '../../utils/coach.ts'
import { budgetAdvice, nextBudgetQuery, yuan } from './spending.ts'

export const reviewPrompt = [
  '请分析我本月的支出，找出占比最高的三类消费，和上月同期相比有哪些变化？',
  'Compare my top three spending categories this month with the same period last month.',
] as const

export const savingsPrompt = [
  '根据我最近三个月的收支，每月存下多少钱比较可行？',
  'Based on the last three months, how much could I save each month?',
] as const

const goalTemplates = [
  ['我的目标是', '。请根据我的收支，分解成每周可以执行的储蓄计划。'],
  ['My goal is ', '. Build a weekly savings plan using my income and expenses.'],
] as const

export function goalPrompt(goal: string): [string, string] {
  const [zh, en] = goalTemplates.map(([start, end]) => start + goal + end)
  return [zh, en]
}

export type Shortcut = {reviewDraft?:import('../../stores/reviewDraft').ReviewDraft;kind:'review'|'budget'|'status'|'savings'|'purchase'|'health';amount?:number;month?:string;goal?:string}

type Request = { kind: 'review' | 'budget' | 'status' } | { kind: 'savings'; goal?: string }

export function ledgerQuestion(input: string): Request | undefined {
  const text = input.trim()
  // 优先识别带目标的整句，避免把目标文字中的“下月预算”当成指令。
  for (const [start, end] of goalTemplates) {
    if (text.startsWith(start) && text.endsWith(end)) {
      return {kind: 'savings', goal: text.slice(start.length, -end.length).trim()}
    }
  }
  if (reviewPrompt.some(q => q === text) || /^复盘本月支出[。？]?$/.test(text)) return {kind:'review'}
  if (savingsPrompt.some(q => q === text) || /^制定储蓄计划[。？]?$/.test(text)) return {kind:'savings'}
  if (nextBudgetQuery(text)) return {kind:'budget'}
  const compact = text.replace(/[，、。？?\s]/g, '')
  if (/预算|超支|还能花|还可以花/.test(compact) && /剩|超|多少|结余|还能花|还可以花/.test(compact)
    && !compact.replace(/请|帮我|查一下|看看|这个月|本月|本期|现在|已|是否|有没有|我|预算|超支|超|剩余|剩|结余|收入|支出|还|每天|日均|能花|可以花|用了|花了|多少|和|的|各|是|钱|元|吗|了/g, '')) {
    return {kind:'status'}
  }
}

type Month = ReturnType<typeof diagnose>['rows'][number]

function plain(value: string) {
  return value.replace(/[\r\n]+/g, ' ').replace(/[\\`*_{}[\]()<>#~|]/g, '\\$&')
}

function change(current: number, previous: number) {
  const diff = current - previous
  if (!diff) return '持平'
  return (diff > 0 ? '增加 ' : '减少 ') + yuan(Math.abs(diff)) +
    (previous > 0 ? '（' + (Math.abs(diff) / previous * 100).toFixed(1) + '%）' : '')
}

function review(current: Month, previous: Month, today: string, lastDay: string) {
  const lines = [`**本月支出 ${yuan(current.expense)}**（${current.month}-01 至 ${today}）`]
  if (previous.bills.size) {
    lines.push(`上月同期（${previous.month}-01 至 ${lastDay}）支出 ${yuan(previous.expense)}，本月${change(current.expense, previous.expense)}。`)
  } else {
    lines.push('上月同期没有可统计的支出，暂不计算增减。')
  }
  if (current.expense <= 0) {
    lines.push('本月暂无正支出可供排名。')
  } else {
    const top = [...current.categories].filter(([,n]) => n > 0).sort((a,b) => b[1]-a[1]).slice(0,3)
    lines.push('**本月支出占比排名**')
    lines.push(top.map(([name, amount], index) => {
      const before = previous.categories.get(name)
      const comparison = before == null ? '上月同期无记录' : `上月同期 ${yuan(before)}，${change(amount, before)}`
      return `${index+1}. **${plain(name)}** ${yuan(amount)}（占 ${(amount/current.expense*100).toFixed(1)}%），${comparison}。`
    }).join('\n'))
  }
  return lines.join('\n\n')
}

function savings(rows: Month[], goal?: string, onTotal?:(n:number)=>void) {
  const active = rows.filter(row => row.count)
  if (!active.length) return '最近三个完整自然月没有可统计的收支，暂时无法估算储蓄额。请先补充收入和支出记录。'
  const lines = goal ? [`**储蓄目标 · ${plain(goal)}**`] : []
  const total = (key: 'income' | 'expense') => active.reduce((sum, row) => sum + row[key], 0)
  const income = total('income'), expense = total('expense')
  const net = Math.round((income - expense) / active.length)
  lines.push(`最近三个完整自然月中，${active.map(row => row.month).join('、')} 有记录。按这 ${active.length} 个月计算，月均收入 ${yuan(Math.round(income/active.length))}，月均支出 ${yuan(Math.round(expense/active.length))}，月均结余 **${yuan(net)}**。`)
  if (income <= 0 || expense <= 0) {
    lines.push(`缺少有效的${income <= 0 ? '收入' : '支出'}记录，暂不估算固定储蓄额。请核对流水后再试。`)
  } else if (net <= 0) {
    lines.push(net < 0 ? `每月平均还差 ${yuan(-net)} 才能收支平衡，建议先缩小缺口，暂不安排每周固定储蓄。` : '月均收支持平，暂不安排每周固定储蓄。')
  } else {
    const monthly = Math.floor(net * 0.8)
    onTotal?.(monthly)
    const weekly = Math.floor(monthly * 12 / 52)
    lines.push(`**每月试存 ${yuan(monthly)}，折合每周 ${yuan(weekly)}**（按全年 52 周折算）。`)
    lines.push(`按月均结余的 80% 试算，平均每月留 ${yuan(net-monthly)} 备用。每周末先核对下周必要开销，余款充足再存入${goal ? '目标账户' : '储蓄账户'}，当周不足就少存或暂停。月底按实际结余调整。`)
    if (active.some(row => !row.income || !row.expense || row.income < row.expense)) {
      lines.push('部分月份只有单侧收支或出现赤字，请先核对漏记情况，避免按平均值固定转账。')
    }
  }
  return lines.join('\n\n')
}

export async function ledgerAnswer(request: Request, read: (month: string) => Promise<Flow[]>, now = new Date(), readBudget?: () => Promise<BudgetSummary>, onTotal?:(n:number)=>void) {
  const year = now.getFullYear(), month = now.getMonth()
  const monthAt = (offset: number) => monthKey(new Date(year, month + offset, 1))
  const cutoff = (offset: number) => monthAt(offset) + '-' +
    String(Math.min(now.getDate(), new Date(year, month + offset + 1, 0).getDate())).padStart(2, '0')
  async function load(offset: number) {
    const key = monthAt(offset)
    const flows = await read(key)
    const end = cutoff(offset)
    return {month: key, flows: request.kind === 'review' || offset === 0
      ? flows.filter(flow => flow.fdate.slice(0,10) <= end) : flows}
  }
  if (request.kind === 'status') {
    if (!readBudget) throw Error('缺少预算数据')
    const [monthData, b] = await Promise.all([load(0),readBudget()])
    const row = diagnose([monthData]).rows[0]
    const p = spendingPosition(row.income,row.expense,b.configured ? cents(b.budget) : null,cents(b.spent))
    const lines = [row.count
      ? `本月截至今天，已记收入 ${yuan(row.income)}，实际支出 ${yuan(row.expense)}，**实际结余 ${yuan(p.balance)}**。`
      : '本月暂无可统计的收支记录。']
    if (p.budgetLeft == null) lines.push('未设置生活预算，暂不判断是否超支。')
    else {
      lines.push(`预算周期 ${b.cycleStart} 至 ${b.cycleEnd}，自定预算 ${yuan(cents(b.budget))}，预算内支出 ${yuan(cents(b.spent))}，**${p.budgetLeft<0?'已超预算':'预算剩余'} ${yuan(Math.abs(p.budgetLeft))}**。`)
      lines.push(`预留待付 ${yuan(cents(b.planned))} 后，预算余量为 ${yuan(p.budgetLeft-cents(b.planned))}，日均可用 ${yuan(cents(b.dailyAvailable))}。这是消费额度，不代表账户余额。`)
    }
    return lines.join('\n\n')
  }
  if (request.kind === 'review') {
    const {rows} = diagnose(await Promise.all([-1,0].map(load)))
    return review(rows[1], rows[0], cutoff(0), cutoff(-1))
  }
  const {rows} = diagnose(await Promise.all([-3,-2,-1].map(load)))
  if (request.kind === 'savings') return savings(rows, request.goal,onTotal)
  const partial = !rows.some(row => [...row.budgetSpending.values()].some(v => v > 0))
  return budgetAdvice(monthAt(1), partial ? diagnose([await load(0)]).rows : rows, partial,onTotal)
}
